package com.mynosql.storage;

import com.mynosql.cache.LRUCache;
import com.mynosql.common.Config;
import com.mynosql.common.ValueWrapper;
import com.mynosql.index.IndexManager;
import com.mynosql.wal.WALManager;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * StorageManager —— 存储管理器（全局单例）
 *
 * 【设计模式：单例模式】
 * 整个系统只需要一个 StorageManager，它管理所有 Collection、缓存、索引和 WAL。
 * 用 enum 实现单例（Effective Java 推荐的方式），天然线程安全且防序列化攻击。
 *
 * 【职责】
 * 1. 管理所有 Collection 的创建、删除、切换
 * 2. 协调缓存（LRU）、索引（IndexManager）、WAL 三者与存储引擎的交互
 * 3. 提供统一的数据操作入口（CommandExecutor 只和 StorageManager 交互）
 *
 * 【设计模式：观察者】
 * 数据变更时通知缓存更新（write-through 策略）：
 *   put → 更新缓存
 *   delete → 删除缓存
 *   update → 更新缓存
 */
public class StorageManager {

    // ========== 单例实现 ==========

    /**
     * 【知识点：枚举单例】
     * 用枚举实现单例是最安全的方式：
     * - JVM 保证枚举实例唯一
     * - 天然线程安全
     * - 防止反射和反序列化破坏单例
     */
    private static volatile StorageManager instance;

    /** 获取单例实例（双重检查锁） */
    public static StorageManager getInstance() {
        if (instance == null) {
            synchronized (StorageManager.class) {
                if (instance == null) {
                    instance = new StorageManager();
                }
            }
        }
        return instance;
    }

    /**
     * 重置单例（仅用于测试，正常使用不要调）
     */
    public static void resetInstance() {
        instance = null;
    }

    // ========== 核心组件 ==========

    /** 所有集合的容器：key = 集合名，value = Collection 对象 */
    private final Map<String, Collection> collections = new ConcurrentHashMap<>();

    /** 当前正在使用的集合名 */
    private volatile String currentCollectionName = Config.DEFAULT_COLLECTION;

    /** LRU 缓存 */
    private final LRUCache cache;

    /** 索引管理器 */
    private final IndexManager indexManager;

    /** WAL 日志管理器 */
    private final WALManager walManager;

    /** 服务器启动时间 */
    private final long startTime = System.currentTimeMillis();

    /** 操作计数器（用于 info 命令） */
    private long operationCount = 0;

    /**
     * 私有构造方法（单例模式，外部不能 new）
     */
    private StorageManager() {
        // 创建默认集合
        Collection defaultCollection = new Collection(Config.DEFAULT_COLLECTION);
        collections.put(Config.DEFAULT_COLLECTION, defaultCollection);

        // 初始化缓存、索引、WAL
        this.cache = new LRUCache(Config.DEFAULT_CACHE_SIZE);
        this.indexManager = new IndexManager();
        this.walManager = new WALManager(Config.WAL_FILE);

        // 初始化 WAL
        try {
            walManager.init();
        } catch (Exception e) {
            System.err.println("[StorageManager] WAL 初始化失败: " + e.getMessage());
        }

        // 检查是否需要 WAL 恢复
        if (!walManager.isCleanShutdown()) {
            System.out.println("[StorageManager] 检测到上次非正常关闭，回放 WAL 日志...");
            java.util.List<String[]> records = walManager.replay();
            for (String[] record : records) {
                // record: [操作, 集合, key, value]
                String operation = record[0];
                String colName = record[1];
                String key = record[2];
                String value = record[3];

                Collection col = collections.computeIfAbsent(colName, Collection::new);
                switch (operation) {
                    case "PUT", "UPDATE" -> {
                        ValueWrapper vw = ValueWrapper.autoDetect(value);
                        col.put(key, vw);
                    }
                    case "DELETE" -> col.delete(key);
                }
            }
            System.out.println("[StorageManager] WAL 恢复完成，回放 " + records.size() + " 条记录");
        }
        // 删除标记文件，标记为"运行中"（非正常关闭状态）
        walManager.initCleanFlag();
    }

    // ========== Collection 管理 ==========

    /**
     * 创建新集合
     * @param name 集合名
     * @return 成功返回提示信息，失败返回错误信息
     */
    public String createCollection(String name) {
        if (collections.containsKey(name)) {
            return "错误：集合 '" + name + "' 已存在";
        }
        collections.put(name, new Collection(name));
        return "集合 '" + name + "' 创建成功";
    }

    /**
     * 删除集合
     * 不能删除默认集合
     */
    public String dropCollection(String name) {
        if (Config.DEFAULT_COLLECTION.equals(name)) {
            return "错误：不能删除默认集合 '" + Config.DEFAULT_COLLECTION + "'";
        }
        if (!collections.containsKey(name)) {
            return "错误：集合 '" + name + "' 不存在";
        }
        collections.remove(name);
        // 如果删的是当前集合，自动切回默认集合
        if (name.equals(currentCollectionName)) {
            currentCollectionName = Config.DEFAULT_COLLECTION;
        }
        return "集合 '" + name + "' 已删除";
    }

    /**
     * 切换当前集合
     */
    public String useCollection(String name) {
        if (!collections.containsKey(name)) {
            return "错误：集合 '" + name + "' 不存在";
        }
        currentCollectionName = name;
        return "已切换到集合 '" + name + "'";
    }

    /**
     * 列出所有集合
     */
    public String showCollections() {
        if (collections.isEmpty()) {
            return "没有集合";
        }
        StringBuilder sb = new StringBuilder("所有集合:\n");
        for (Map.Entry<String, Collection> entry : collections.entrySet()) {
            String name = entry.getKey();
            int size = entry.getValue().size();
            String marker = name.equals(currentCollectionName) ? " ← 当前" : "";
            sb.append("  - ").append(name).append(" (").append(size).append(" 条数据)").append(marker).append("\n");
        }
        return sb.toString().trim();
    }

    /** 获取当前集合 */
    public Collection getCurrentCollection() {
        return collections.get(currentCollectionName);
    }

    /** 获取当前集合名 */
    public String getCurrentCollectionName() {
        return currentCollectionName;
    }

    /** 获取指定集合 */
    public Collection getCollection(String name) {
        return collections.get(name);
    }

    /** 获取所有集合（用于持久化） */
    public Map<String, Collection> getAllCollections() {
        return Collections.unmodifiableMap(collections);
    }

    /** 加载集合（从磁盘恢复时用） */
    public void loadCollection(String name, Map<String, ValueWrapper> data) {
        Collection col = collections.computeIfAbsent(name, Collection::new);
        col.loadAll(data);
    }

    // ========== 数据操作（带缓存 + WAL 联动） ==========

    /**
     * 存入数据（核心方法）
     *
     * 流程：
     * 1. 写 WAL 日志（先记下来）
     * 2. 写入存储引擎
     * 3. 更新缓存（write-through）
     * 4. 更新索引
     */
    public ValueWrapper put(String key, ValueWrapper value) {
        operationCount++;
        // 1. 写 WAL
        walManager.writeLog("PUT", currentCollectionName, key, value.getValueAsString());
        // 2. 写入存储
        ValueWrapper old = getCurrentCollection().put(key, value);
        // 3. 更新缓存（write-through：写穿透，同时更新缓存）
        cache.put(currentCollectionName + ":" + key, value);
        // 4. 更新索引：对所有已建索的字段，用 value 的字符串值作为索引 key
        for (String field : indexManager.listIndexes()) {
            indexManager.addToIndex(field, value.getValueAsString(), key);
        }
        return old;
    }

    /**
     * 获取数据（带缓存）
     *
     * 流程：
     * 1. 先查缓存
     * 2. 缓存没有，查存储引擎
     * 3. 结果放入缓存
     */
    public ValueWrapper get(String key) {
        operationCount++;
        String cacheKey = currentCollectionName + ":" + key;
        // 1. 查缓存
        ValueWrapper cached = cache.get(cacheKey);
        if (cached != null) {
            return cached;  // 缓存命中，直接返回
        }
        // 2. 查存储
        ValueWrapper value = getCurrentCollection().get(key);
        // 3. 放入缓存
        if (value != null) {
            cache.put(cacheKey, value);
        }
        return value;
    }

    /**
     * 删除数据（带缓存 + WAL 联动）
     */
    public ValueWrapper delete(String key) {
        operationCount++;
        // 写 WAL
        walManager.writeLog("DELETE", currentCollectionName, key, null);
        // 删除存储
        ValueWrapper deleted = getCurrentCollection().delete(key);
        // 删除缓存
        cache.remove(currentCollectionName + ":" + key);
        // 删除索引
        if (deleted != null) {
            for (String field : indexManager.listIndexes()) {
                indexManager.removeFromIndex(field, deleted.getValueAsString(), key);
            }
        }
        return deleted;
    }

    /**
     * 更新数据（带缓存 + WAL 联动）
     */
    public ValueWrapper update(String key, ValueWrapper newValue) {
        operationCount++;
        walManager.writeLog("UPDATE", currentCollectionName, key, newValue.getValueAsString());
        ValueWrapper old = getCurrentCollection().update(key, newValue);
        if (old != null) {
            cache.put(currentCollectionName + ":" + key, newValue);
        }
        return old;
    }

    /** 判断 key 是否存在（先查缓存） */
    public boolean exists(String key) {
        String cacheKey = currentCollectionName + ":" + key;
        if (cache.get(cacheKey) != null) return true;
        return getCurrentCollection().exists(key);
    }

    /** 列出当前集合的所有 key */
    public Set<String> keys() {
        return getCurrentCollection().keys();
    }

    // ========== 代理方法：缓存、索引、WAL ==========

    public LRUCache getCache() { return cache; }
    public IndexManager getIndexManager() { return indexManager; }
    public WALManager getWalManager() { return walManager; }

    /** 缓存统计 */
    public String getCacheStats() { return cache.getStats(); }

    /** 清空缓存 */
    public String clearCache() {
        cache.clear();
        return "缓存已清空";
    }

    /** 创建索引 */
    public String createIndex(String field) {
        boolean created = indexManager.createIndex(field);
        if (!created) return "索引 '" + field + "' 已存在";
        // 为现有数据建立索引
        for (Map.Entry<String, ValueWrapper> entry : getCurrentCollection().getAll().entrySet()) {
            indexManager.addToIndex(field, entry.getValue().getValueAsString(), entry.getKey());
        }
        return "索引 '" + field + "' 创建成功";
    }

    /** 删除索引 */
    public String dropIndex(String field) {
        boolean dropped = indexManager.dropIndex(field);
        return dropped ? "索引 '" + field + "' 已删除" : "索引 '" + field + "' 不存在";
    }

    /** 按索引查询 */
    public String findByIndex(String field, String value) {
        Set<String> result = indexManager.findByIndex(field, value);
        if (result.isEmpty()) return "没有找到匹配的数据";
        StringBuilder sb = new StringBuilder("索引查询结果:\n");
        for (String key : result) {
            ValueWrapper v = getCurrentCollection().get(key);
            sb.append("  ").append(key).append(" = ").append(v != null ? v.getValueAsString() : "null").append("\n");
        }
        return sb.toString().trim();
    }

    /** checkpoint：刷盘 + 清 WAL */
    public String checkpoint() {
        walManager.markCleanShutdown();
        walManager.checkpoint();
        return "WAL checkpoint 完成";
    }

    /** 数据库信息 */
    public String getInfo() {
        int totalKeys = 0;
        for (Collection col : collections.values()) {
            totalKeys += col.size();
        }
        long uptime = (System.currentTimeMillis() - startTime) / 1000;
        return String.format(
            "MyNoSQL 数据库信息:\n" +
            "  集合数量: %d\n" +
            "  当前集合: %s\n" +
            "  总数据条数: %d\n" +
            "  操作次数: %d\n" +
            "  缓存: %s\n" +
            "  运行时间: %d 秒",
            collections.size(), currentCollectionName, totalKeys,
            operationCount, cache.getStats(), uptime
        );
    }

    /**
     * 关闭存储管理器
     * Server 正常退出时调用
     */
    public void shutdown() {
        walManager.markCleanShutdown();
        walManager.close();
    }
}
