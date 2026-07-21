package com.mynosql.common;

/**
 * CommandType —— 命令类型枚举
 *
 * 把所有支持的命令都列在这里，CommandParser 解析时会匹配。
 * 用枚举而不是字符串常量，好处是编译时检查、不会拼错。
 *
 * 【知识点：枚举】
 * Java 枚举本质上是一个特殊的类，可以有字段、方法和构造方法。
 */
public enum CommandType {

    // === 基本 CRUD ===
    PUT("put", "存入数据: put <key> <value>"),
    PUT_TYPED("putTyped", "按指定类型存入: putTyped <key> <type> <value>"),
    GET("get", "获取数据: get <key>"),
    DELETE("delete", "删除数据: delete <key>"),
    UPDATE("update", "更新数据: update <key> <newValue>"),
    KEYS("keys", "列出所有 key"),
    EXISTS("exists", "判断 key 是否存在: exists <key>"),
    SCAN("scan", "列出当前集合的全部键值和类型"),

    // === Collection 操作 ===
    CREATE_COLLECTION("createCollection", "创建集合: createCollection <name>"),
    DROP_COLLECTION("dropCollection", "删除集合: dropCollection <name>"),
    USE("use", "切换集合: use <name>"),
    SHOW_COLLECTIONS("showCollections", "列出所有集合"),

    // === 批量操作 ===
    BATCH_PUT("batchPut", "批量插入: batchPut <k1> <v1> <k2> <v2> ..."),
    BATCH_DELETE("batchDelete", "批量删除: batchDelete <k1> <k2> ..."),
    BATCH_UPDATE("batchUpdate", "批量更新: batchUpdate <k1> <v1> <k2> <v2> ..."),

    // === 复杂类型 ===
    PUT_LIST("putL", "List 追加元素: putL <key> <element>"),
    PUT_SET("putS", "Set 添加元素: putS <key> <element>"),
    PUT_MAP("putM", "Map 添加键值对: putM <key> <mapKey> <mapValue>"),

    // === 索引 ===
    CREATE_INDEX("createIndex", "创建索引: createIndex <key>"),
    DROP_INDEX("dropIndex", "删除索引: dropIndex <key>"),
    FIND_BY_INDEX("findByIndex", "按索引查询: findByIndex <key> <value>"),
    LIST_INDEXES("listIndexes", "列出当前集合的索引"),

    // === 缓存 ===
    CACHE_STATS("cacheStats", "查看缓存统计"),
    CLEAR_CACHE("clearCache", "清空缓存"),

    // === 持久化 ===
    SAVE("save", "手动保存到磁盘"),
    CHECKPOINT("checkpoint", "WAL 检查点（刷盘 + 清日志）"),
    ROTATE("rotate", "立即归档并压缩数据快照"),
    INFO("info", "显示数据库信息"),

    // === 系统 ===
    HELP("help", "显示帮助信息"),
    EXIT("exit", "退出"),
    QUIT("quit", "退出（别名）");

    /** 命令的文本形式（用户输入的就是这个） */
    private final String command;

    /** 命令的帮助说明 */
    private final String description;

    CommandType(String command, String description) {
        this.command = command;
        this.description = description;
    }

    /** 根据用户输入的字符串，匹配对应的枚举值 */
    public static CommandType fromString(String input) {
        if (input == null || input.isBlank()) return null;
        String cmd = input.trim().toLowerCase();
        for (CommandType type : values()) {
            if (type.command.equalsIgnoreCase(cmd)) {
                return type;
            }
        }
        return null;  // 不认识的命令返回 null
    }

    public String getCommand() { return command; }
    public String getDescription() { return description; }
}
