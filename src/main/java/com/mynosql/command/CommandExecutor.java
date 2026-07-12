package com.mynosql.command;

import com.mynosql.common.CommandType;
import com.mynosql.common.ValueWrapper;
import com.mynosql.storage.StorageManager;

import java.util.*;

/**
 * CommandExecutor —— 命令执行器
 *
 * 【职责】
 * 接收解析好的命令（ParsedCommand），根据命令类型分发到对应的处理方法。
 * 是整个系统的"调度中心"，CommandParser 解析，CommandExecutor 执行。
 *
 * 【设计模式：策略模式 + 工厂模式】
 * - 策略模式：每种命令的处理逻辑是独立的"策略"，通过 switch 分发
 * - 工厂模式：根据命令类型创建不同的执行路径
 *
 * 【知识点：switch 表达式（JDK 21 新特性）、反射（可通过反射动态加载命令处理器）】
 * 注解 @CommandInfo 标记在处理方法上，虽然当前用 switch 分发，
 * 但注释说明"可以用反射 + 注解实现动态命令注册，这是策略模式的高级用法"。
 */
public class CommandExecutor {

    /** 存储管理器（单例） */
    private final StorageManager manager;

    /**
     * 构造方法
     * @param manager 存储管理器实例
     */
    public CommandExecutor(StorageManager manager) {
        this.manager = manager;
    }

    /**
     * 执行命令（核心分发方法）
     *
     * @param parsed 解析后的命令对象
     * @return 执行结果字符串
     */
    public String execute(CommandParser.ParsedCommand parsed) {
        // 命令解析失败
        if (parsed == null) {
            return "错误：无法解析命令";
        }
        // 不认识的命令
        if (parsed.getType() == null) {
            return "错误：未知命令 '" + parsed.getArg(0) + "'，输入 help 查看可用命令";
        }

        // 【设计模式：工厂 + 策略】
        // 根据命令类型分发到对应的处理方法
        // 这里用 switch，注释说明可以用反射优化：
        // Method method = this.getClass().getMethod("execute" + type.name(), ParsedCommand.class);
        // CommandInfo info = method.getAnnotation(CommandInfo.class);
        // method.invoke(this, parsed);
        try {
            return switch (parsed.getType()) {
                // === 基本 CRUD ===
                case PUT           -> executePut(parsed);
                case GET           -> executeGet(parsed);
                case DELETE        -> executeDelete(parsed);
                case UPDATE        -> executeUpdate(parsed);
                case KEYS          -> executeKeys(parsed);
                case EXISTS        -> executeExists(parsed);

                // === Collection ===
                case CREATE_COLLECTION -> executeCreateCollection(parsed);
                case DROP_COLLECTION   -> executeDropCollection(parsed);
                case USE               -> executeUse(parsed);
                case SHOW_COLLECTIONS  -> executeShowCollections(parsed);

                // === 批量操作 ===
                case BATCH_PUT    -> executeBatchPut(parsed);
                case BATCH_DELETE -> executeBatchDelete(parsed);
                case BATCH_UPDATE -> executeBatchUpdate(parsed);

                // === 复杂类型 ===
                case PUT_LIST -> executePutList(parsed);
                case PUT_MAP  -> executePutMap(parsed);

                // === 索引 ===
                case CREATE_INDEX  -> executeCreateIndex(parsed);
                case DROP_INDEX    -> executeDropIndex(parsed);
                case FIND_BY_INDEX -> executeFindByIndex(parsed);

                // === 缓存 ===
                case CACHE_STATS -> manager.getCacheStats();
                case CLEAR_CACHE -> manager.clearCache();

                // === 持久化 ===
                case SAVE       -> executeSave(parsed);
                case CHECKPOINT -> manager.checkpoint();
                case INFO       -> manager.getInfo();

                // === 系统 ===
                case HELP  -> executeHelp(parsed);
                case EXIT, QUIT -> "EXIT";  // 返回特殊标记，上层收到后断开连接
            };
        } catch (Exception e) {
            return "执行错误: " + e.getMessage();
        }
    }

    // ========== 基本 CRUD ==========

    /**
     * put <key> <value> —— 存入数据
     *
     * 流程：
     * 1. 校验参数
     * 2. 自动检测值的类型（Boolean → Integer → Long → Double → String）
     * 3. 调用 StorageManager.put（自动处理缓存 + WAL + 索引）
     * 4. 返回结果
     */
    @CommandInfo(name = "put", usage = "put <key> <value>", description = "存入数据")
    private String executePut(CommandParser.ParsedCommand parsed) {
        if (parsed.getArgs().length < 2) {
            return "用法: put <key> <value>";
        }
        String key = parsed.getArg(0);
        String rawValue = parsed.getArg(1);

        // 自动推断类型：输入 "123" → Integer，"true" → Boolean，等等
        ValueWrapper value = ValueWrapper.autoDetect(rawValue);
        manager.put(key, value);

        return "OK: " + key + " = " + value.getValueAsString() +
               " (" + value.getType().name() + ")";
    }

    /**
     * get <key> —— 获取数据
     * 先查缓存，缓存没有查内存
     */
    @CommandInfo(name = "get", usage = "get <key>", description = "获取数据")
    private String executeGet(CommandParser.ParsedCommand parsed) {
        if (parsed.getArgs().length < 1) {
            return "用法: get <key>";
        }
        String key = parsed.getArg(0);
        ValueWrapper value = manager.get(key);
        if (value == null) {
            return "null (key '" + key + "' 不存在)";
        }
        return key + " = " + value.getValueAsString();
    }

    /**
     * delete <key> —— 删除数据
     */
    @CommandInfo(name = "delete", usage = "delete <key>", description = "删除数据")
    private String executeDelete(CommandParser.ParsedCommand parsed) {
        if (parsed.getArgs().length < 1) {
            return "用法: delete <key>";
        }
        String key = parsed.getArg(0);
        ValueWrapper deleted = manager.delete(key);
        if (deleted == null) {
            return "key '" + key + "' 不存在";
        }
        return "已删除: " + key + " (原值: " + deleted.getValueAsString() + ")";
    }

    /**
     * update <key> <newValue> —— 更新数据
     */
    @CommandInfo(name = "update", usage = "update <key> <newValue>", description = "更新数据")
    private String executeUpdate(CommandParser.ParsedCommand parsed) {
        if (parsed.getArgs().length < 2) {
            return "用法: update <key> <newValue>";
        }
        String key = parsed.getArg(0);
        String rawValue = parsed.getArg(1);
        ValueWrapper newValue = ValueWrapper.autoDetect(rawValue);
        ValueWrapper old = manager.update(key, newValue);
        if (old == null) {
            return "key '" + key + "' 不存在，请先用 put 创建";
        }
        return "已更新: " + key + " = " + newValue.getValueAsString() +
               " (原值: " + old.getValueAsString() + ")";
    }

    /**
     * keys —— 列出当前集合的所有 key
     */
    @CommandInfo(name = "keys", usage = "keys", description = "列出所有 key")
    private String executeKeys(CommandParser.ParsedCommand parsed) {
        Set<String> keys = manager.keys();
        if (keys.isEmpty()) {
            return "当前集合没有数据";
        }
        StringBuilder sb = new StringBuilder("所有 key (" + keys.size() + " 个):\n");
        for (String key : keys) {
            sb.append("  - ").append(key).append("\n");
        }
        return sb.toString().trim();
    }

    /**
     * exists <key> —— 判断 key 是否存在
     */
    @CommandInfo(name = "exists", usage = "exists <key>", description = "判断 key 是否存在")
    private String executeExists(CommandParser.ParsedCommand parsed) {
        if (parsed.getArgs().length < 1) {
            return "用法: exists <key>";
        }
        String key = parsed.getArg(0);
        return manager.exists(key) ? "true: key '" + key + "' 存在" : "false: key '" + key + "' 不存在";
    }

    // ========== Collection 操作 ==========

    @CommandInfo(name = "createCollection", usage = "createCollection <name>", description = "创建集合")
    private String executeCreateCollection(CommandParser.ParsedCommand parsed) {
        if (parsed.getArgs().length < 1) return "用法: createCollection <name>";
        return manager.createCollection(parsed.getArg(0));
    }

    @CommandInfo(name = "dropCollection", usage = "dropCollection <name>", description = "删除集合")
    private String executeDropCollection(CommandParser.ParsedCommand parsed) {
        if (parsed.getArgs().length < 1) return "用法: dropCollection <name>";
        return manager.dropCollection(parsed.getArg(0));
    }

    @CommandInfo(name = "use", usage = "use <name>", description = "切换集合")
    private String executeUse(CommandParser.ParsedCommand parsed) {
        if (parsed.getArgs().length < 1) return "用法: use <name>";
        return manager.useCollection(parsed.getArg(0));
    }

    @CommandInfo(name = "showCollections", usage = "showCollections", description = "列出所有集合")
    private String executeShowCollections(CommandParser.ParsedCommand parsed) {
        return manager.showCollections();
    }

    // ========== 批量操作 ==========

    /**
     * batchPut <k1> <v1> <k2> <v2> ... —— 批量插入
     * 参数必须是偶数个（key-value 成对）
     */
    @CommandInfo(name = "batchPut", usage = "batchPut <k1> <v1> <k2> <v2> ...", description = "批量插入")
    private String executeBatchPut(CommandParser.ParsedCommand parsed) {
        String[] args = parsed.getArgs();
        if (args.length < 2 || args.length % 2 != 0) {
            return "用法: batchPut <key1> <value1> <key2> <value2> ...\n参数必须成对出现";
        }
        int count = 0;
        for (int i = 0; i < args.length; i += 2) {
            String key = args[i];
            String rawValue = args[i + 1];
            manager.put(key, ValueWrapper.autoDetect(rawValue));
            count++;
        }
        return "批量插入完成，共 " + count + " 条数据";
    }

    /**
     * batchDelete <k1> <k2> ... —— 批量删除
     */
    @CommandInfo(name = "batchDelete", usage = "batchDelete <key1> <key2> ...", description = "批量删除")
    private String executeBatchDelete(CommandParser.ParsedCommand parsed) {
        String[] args = parsed.getArgs();
        if (args.length < 1) return "用法: batchDelete <key1> <key2> ...";
        int count = 0;
        for (String key : args) {
            if (manager.delete(key) != null) count++;
        }
        return "批量删除完成，成功删除 " + count + " 条数据";
    }

    /**
     * batchUpdate <k1> <v1> <k2> <v2> ... —— 批量更新
     */
    @CommandInfo(name = "batchUpdate", usage = "batchUpdate <k1> <v1> <k2> <v2> ...", description = "批量更新")
    private String executeBatchUpdate(CommandParser.ParsedCommand parsed) {
        String[] args = parsed.getArgs();
        if (args.length < 2 || args.length % 2 != 0) {
            return "用法: batchUpdate <key1> <value1> <key2> <value2> ...";
        }
        int count = 0;
        for (int i = 0; i < args.length; i += 2) {
            if (manager.update(args[i], ValueWrapper.autoDetect(args[i + 1])) != null) count++;
        }
        return "批量更新完成，成功更新 " + count + " 条数据";
    }

    // ========== 复杂类型操作 ==========

    /**
     * putL <key> <element> —— 往 List 类型的 value 追加元素
     * 如果 key 不存在，创建新 List；已存在且是 List 类型，追加元素
     */
    @CommandInfo(name = "putL", usage = "putL <key> <element>", description = "List 追加元素")
    private String executePutList(CommandParser.ParsedCommand parsed) {
        if (parsed.getArgs().length < 2) return "用法: putL <key> <element>";
        String key = parsed.getArg(0);
        String element = parsed.getArg(1);

        ValueWrapper existing = manager.get(key);
        if (existing == null) {
            // key 不存在，创建新 List
            List<String> newList = new ArrayList<>();
            newList.add(element);
            manager.put(key, new ValueWrapper(newList, ValueWrapper.ValueType.LIST));
            return "创建 List: " + key + " = [" + element + "]";
        }
        if (existing.getType() != ValueWrapper.ValueType.LIST) {
            return "错误: key '" + key + "' 不是 List 类型 (是 " + existing.getType().name() + ")";
        }
        // 已有 List，追加元素
        @SuppressWarnings("unchecked")
        List<String> list = (List<String>) existing.getValue();
        list.add(element);
        return "已追加: " + key + " = " + existing.getValueAsString();
    }

    /**
     * putM <key> <mapKey> <mapValue> —— 往 Map 类型的 value 添加键值对
     */
    @CommandInfo(name = "putM", usage = "putM <key> <mapKey> <mapValue>", description = "Map 添加键值对")
    private String executePutMap(CommandParser.ParsedCommand parsed) {
        if (parsed.getArgs().length < 3) return "用法: putM <key> <mapKey> <mapValue>";
        String key = parsed.getArg(0);
        String mapKey = parsed.getArg(1);
        String mapValue = parsed.getArg(2);

        ValueWrapper existing = manager.get(key);
        if (existing == null) {
            // key 不存在，创建新 Map
            Map<String, String> newMap = new HashMap<>();
            newMap.put(mapKey, mapValue);
            manager.put(key, new ValueWrapper(newMap, ValueWrapper.ValueType.MAP));
            return "创建 Map: " + key + " = {" + mapKey + ": " + mapValue + "}";
        }
        if (existing.getType() != ValueWrapper.ValueType.MAP) {
            return "错误: key '" + key + "' 不是 Map 类型 (是 " + existing.getType().name() + ")";
        }
        @SuppressWarnings("unchecked")
        Map<String, String> map = (Map<String, String>) existing.getValue();
        map.put(mapKey, mapValue);
        return "已添加: " + key + " = " + existing.getValueAsString();
    }

    // ========== 索引操作 ==========

    @CommandInfo(name = "createIndex", usage = "createIndex <key>", description = "创建索引")
    private String executeCreateIndex(CommandParser.ParsedCommand parsed) {
        if (parsed.getArgs().length < 1) return "用法: createIndex <key>";
        return manager.createIndex(parsed.getArg(0));
    }

    @CommandInfo(name = "dropIndex", usage = "dropIndex <key>", description = "删除索引")
    private String executeDropIndex(CommandParser.ParsedCommand parsed) {
        if (parsed.getArgs().length < 1) return "用法: dropIndex <key>";
        return manager.dropIndex(parsed.getArg(0));
    }

    @CommandInfo(name = "findByIndex", usage = "findByIndex <key> <value>", description = "按索引查询")
    private String executeFindByIndex(CommandParser.ParsedCommand parsed) {
        if (parsed.getArgs().length < 2) return "用法: findByIndex <key> <value>";
        return manager.findByIndex(parsed.getArg(0), parsed.getArg(1));
    }

    // ========== 持久化 ==========

    /**
     * save —— 手动触发保存
     */
    @CommandInfo(name = "save", usage = "save", description = "手动保存数据到磁盘")
    private String executeSave(CommandParser.ParsedCommand parsed) {
        // FileManager 的 save 方法通过 Server 调用，这里返回提示
        // 实际保存逻辑在 Server 端触发
        return "SAVE_TRIGGER";  // 特殊标记，Server 端收到后执行 FileManager.save()
    }

    // ========== 系统命令 ==========

    /**
     * help —— 显示所有可用命令
     */
    @CommandInfo(name = "help", usage = "help", description = "显示帮助信息")
    private String executeHelp(CommandParser.ParsedCommand parsed) {
        return """
                ╔══════════════════════════════════════════════════════════╗
                ║              MyNoSQL 命令帮助                           ║
                ╠══════════════════════════════════════════════════════════╣
                ║ === 基本操作 ===                                        ║
                ║ put <key> <value>             存入数据                   ║
                ║ get <key>                     获取数据                   ║
                ║ update <key> <newValue>       更新数据                   ║
                ║ delete <key>                  删除数据                   ║
                ║ keys                          列出所有 key              ║
                ║ exists <key>                  判断 key 是否存在         ║
                ║                                                         ║
                ║ === Collection ===                                      ║
                ║ createCollection <name>       创建集合                   ║
                ║ dropCollection <name>         删除集合                   ║
                ║ use <name>                    切换集合                   ║
                ║ showCollections               列出所有集合              ║
                ║                                                         ║
                ║ === 批量操作 ===                                        ║
                ║ batchPut <k1> <v1> ...        批量插入                   ║
                ║ batchDelete <k1> <k2> ...     批量删除                   ║
                ║ batchUpdate <k1> <v1> ...     批量更新                   ║
                ║                                                         ║
                ║ === 复杂类型 ===                                        ║
                ║ putL <key> <element>          List 追加元素             ║
                ║ putM <key> <mk> <mv>          Map 添加键值对            ║
                ║                                                         ║
                ║ === 索引 ===                                            ║
                ║ createIndex <key>             创建索引                   ║
                ║ dropIndex <key>               删除索引                   ║
                ║ findByIndex <key> <value>     按索引查询                ║
                ║                                                         ║
                ║ === 缓存 ===                                            ║
                ║ cacheStats                    缓存统计信息              ║
                ║ clearCache                    清空缓存                   ║
                ║                                                         ║
                ║ === 持久化 ===                                          ║
                ║ save                          手动保存到磁盘            ║
                ║ checkpoint                    WAL 检查点                 ║
                ║ info                          显示数据库信息            ║
                ║                                                         ║
                ║ === 系统 ===                                            ║
                ║ help                          显示帮助                   ║
                ║ exit / quit                   退出                       ║
                ╚══════════════════════════════════════════════════════════╝
                """;
    }
}
