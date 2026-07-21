package com.mynosql.storage;

import com.mynosql.cache.LRUCache;
import com.mynosql.common.Config;
import com.mynosql.common.ValueWrapper;
import com.mynosql.index.IndexManager;
import com.mynosql.wal.WALManager;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * StorageManager —— 存储管理器（全局单例）
 *
 * 【设计模式：单例模式】
 * 整个系统只需要一个 StorageManager，它管理所有 Collection、缓存、索引和 WAL。
 * 使用双重检查锁实现延迟初始化单例。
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
     * 【知识点：volatile + 双重检查锁】
     * 第一次访问时创建实例，volatile 保证多线程可见性。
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
        if (instance != null) {
            instance.walManager.close();
        }
        instance = null;
    }

    // ========== 核心组件 ==========

    /** 所有集合的容器：key = 集合名，value = Collection 对象 */
    private final Map<String, Collection> collections = new ConcurrentHashMap<>();

    /**
     * 当前线程正在使用的集合名。集合选择属于客户端会话状态，不能由多个
     * 连接共享，否则一个客户端执行 use 会影响另一个客户端的后续命令。
     */
    private final ThreadLocal<String> currentCollectionName =
            ThreadLocal.withInitial(() -> Config.DEFAULT_COLLECTION);

    /** LRU 缓存 */
    private final LRUCache cache;

    /** 每个 Collection 独立维护索引，避免同名 key 在不同集合间互相污染。 */
    private final Map<String, IndexManager> indexManagers = new ConcurrentHashMap<>();

    /** WAL 日志管理器 */
    private final WALManager walManager;

    /** 服务器启动时间 */
    private final long startTime = System.currentTimeMillis();

    /** 操作计数器（用于 info 命令） */
    private final AtomicLong operationCount = new AtomicLong();

    /** 快照加载和 WAL 回放只允许初始化一次。 */
    private volatile boolean recoveryInitialized;

    /**
     * 私有构造方法（单例模式，外部不能 new）
     */
    private StorageManager() {
        // 创建默认集合
        Collection defaultCollection = new Collection(Config.DEFAULT_COLLECTION);
        collections.put(Config.DEFAULT_COLLECTION, defaultCollection);
        indexManagers.put(Config.DEFAULT_COLLECTION, new IndexManager());

        // 初始化缓存、索引、WAL
        this.cache = new LRUCache(Config.DEFAULT_CACHE_SIZE);
        this.walManager = new WALManager(Config.WAL_FILE);

        // 初始化 WAL
        try {
            walManager.init();
        } catch (Exception e) {
            System.err.println("[StorageManager] WAL 初始化失败: " + e.getMessage());
        }

    }

    /**
     * 快照加载后执行 WAL 恢复。顺序必须是“先快照、后日志”，否则旧快照会
     * 覆盖刚刚回放的新数据。
     */
    public synchronized void initializeAfterSnapshotLoad() {
        if (recoveryInitialized) return;

        if (!walManager.isCleanShutdown()) {
            System.out.println("[StorageManager] 检测到上次非正常关闭，回放 WAL 日志...");
            java.util.List<String[]> records = walManager.replay();
            int applied = 0;
            for (String[] record : records) {
                String operation = record[0];
                String colName = record[1];
                String key = record[2];
                String typeName = record[3];
                String value = record[4];

                switch (operation) {
                    case "CREATE_COLLECTION" -> {
                        collections.computeIfAbsent(colName, Collection::new);
                        indexManagers.computeIfAbsent(colName, ignored -> new IndexManager());
                    }
                    case "DROP_COLLECTION" -> {
                        if (!Config.DEFAULT_COLLECTION.equals(colName)) {
                            collections.remove(colName);
                            indexManagers.remove(colName);
                        }
                    }
                    case "PUT", "UPDATE" -> {
                        Collection col = collections.computeIfAbsent(colName, Collection::new);
                        indexManagers.computeIfAbsent(colName, ignored -> new IndexManager());
                        ValueWrapper vw = typeName == null
                                ? ValueWrapper.autoDetect(value)
                                : ValueWrapper.fromPersistedString(
                                        value, ValueWrapper.ValueType.valueOf(typeName));
                        col.put(key, vw);
                    }
                    case "DELETE" -> {
                        Collection col = collections.get(colName);
                        if (col != null) col.delete(key);
                    }
                    default -> {
                        continue;
                    }
                }
                applied++;
            }
            System.out.println("[StorageManager] WAL 恢复完成，回放 " + applied + " 条记录");
        } else {
            // 快照已经包含正常关闭前的全部数据，清理可能遗留的旧日志。
            walManager.checkpoint();
        }
        walManager.initCleanFlag();
        recoveryInitialized = true;
    }

    // ========== Collection 管理 ==========

    /**
     * 创建新集合
     * @param name 集合名
     * @return 成功返回提示信息，失败返回错误信息
     */
    public String createCollection(String name) {
        if (name == null || !name.matches("[A-Za-z0-9_\\-]{1,32}")) {
            return "错误：集合名只能包含字母、数字、下划线或短横线，长度 1-32";
        }
        if (collections.containsKey(name)) {
            return "错误：集合 '" + name + "' 已存在";
        }
        requireWal(walManager.writeLog("CREATE_COLLECTION", name, "", null, null));
        collections.put(name, new Collection(name));
        indexManagers.put(name, new IndexManager());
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
        requireWal(walManager.writeLog("DROP_COLLECTION", name, "", null, null));
        collections.remove(name);
        indexManagers.remove(name);
        cache.removeByPrefix(name + ":");
        // 如果删的是当前集合，自动切回默认集合
        if (name.equals(currentCollectionName.get())) {
            currentCollectionName.set(Config.DEFAULT_COLLECTION);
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
        currentCollectionName.set(name);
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
            String marker = name.equals(currentCollectionName.get()) ? " ← 当前" : "";
            sb.append("  - ").append(name).append(" (").append(size).append(" 条数据)").append(marker).append("\n");
        }
        return sb.toString().trim();
    }

    /** 获取当前集合 */
    public Collection getCurrentCollection() {
        return collections.get(currentCollectionName.get());
    }

    /** 获取当前集合名 */
    public String getCurrentCollectionName() {
        return currentCollectionName.get();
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
        indexManagers.computeIfAbsent(name, ignored -> new IndexManager());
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
        operationCount.incrementAndGet();
        // 1. 写 WAL
        String collectionName = currentCollectionName.get();
        requireWal(walManager.writeLog("PUT", collectionName, key,
                value.getType().name(), value.getValueAsString()));
        // 2. 写入存储
        ValueWrapper old = getCurrentCollection().put(key, value);
        // 3. 更新缓存（write-through：写穿透，同时更新缓存）
        cache.put(collectionName + ":" + key, value);
        // 4. 更新索引：对所有已建索的字段，用 value 的字符串值作为索引 key
        IndexManager indexManager = getCurrentIndexManager();
        for (String field : indexManager.listIndexes()) {
            if (old != null) {
                indexManager.removeFromIndex(field, old.getValueAsString(), key);
            }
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
        operationCount.incrementAndGet();
        String cacheKey = currentCollectionName.get() + ":" + key;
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
        operationCount.incrementAndGet();
        String collectionName = currentCollectionName.get();
        ValueWrapper existing = getCurrentCollection().get(key);
        if (existing == null) return null;
        // 确认记录存在后再写 WAL，避免恢复时产生无效操作。
        requireWal(walManager.writeLog("DELETE", collectionName, key, null, null));
        // 删除存储
        ValueWrapper deleted = getCurrentCollection().delete(key);
        // 删除缓存
        cache.remove(collectionName + ":" + key);
        // 删除索引
        if (deleted != null) {
            IndexManager indexManager = getCurrentIndexManager();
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
        operationCount.incrementAndGet();
        String collectionName = currentCollectionName.get();
        ValueWrapper existing = getCurrentCollection().get(key);
        if (existing == null) return null;
        requireWal(walManager.writeLog("UPDATE", collectionName, key,
                newValue.getType().name(), newValue.getValueAsString()));
        ValueWrapper old = getCurrentCollection().update(key, newValue);
        if (old != null) {
            cache.put(collectionName + ":" + key, newValue);
            IndexManager indexManager = getCurrentIndexManager();
            for (String field : indexManager.listIndexes()) {
                indexManager.removeFromIndex(field, old.getValueAsString(), key);
                indexManager.addToIndex(field, newValue.getValueAsString(), key);
            }
        }
        return old;
    }

    /** 判断 key 是否存在（先查缓存） */
    public boolean exists(String key) {
        String cacheKey = currentCollectionName.get() + ":" + key;
        if (cache.get(cacheKey) != null) return true;
        return getCurrentCollection().exists(key);
    }

    /** 列出当前集合的所有 key */
    public Set<String> keys() {
        return getCurrentCollection().keys();
    }

    /** 当前集合数据快照，供 scan 和 GUI 一次性读取。 */
    public Map<String, ValueWrapper> getCurrentEntries() {
        return getCurrentCollection().getAll();
    }

    // ========== 代理方法：缓存、索引、WAL ==========

    public LRUCache getCache() { return cache; }
    public IndexManager getIndexManager() { return getCurrentIndexManager(); }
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
        IndexManager indexManager = getCurrentIndexManager();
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
        IndexManager indexManager = getCurrentIndexManager();
        boolean dropped = indexManager.dropIndex(field);
        return dropped ? "索引 '" + field + "' 已删除" : "索引 '" + field + "' 不存在";
    }

    /** 按索引查询 */
    public String findByIndex(String field, String value) {
        IndexManager indexManager = getCurrentIndexManager();
        Set<String> result = indexManager.findByIndex(field, value);
        if (result.isEmpty()) return "没有找到匹配的数据";
        StringBuilder sb = new StringBuilder("索引查询结果:\n");
        for (String key : result) {
            ValueWrapper v = getCurrentCollection().get(key);
            sb.append("  ").append(key).append(" = ").append(v != null ? v.getValueAsString() : "null").append("\n");
        }
        return sb.toString().trim();
    }

    /** 列出当前集合的索引。 */
    public String listIndexes() {
        Set<String> indexes = getCurrentIndexManager().listIndexes();
        return indexes.isEmpty() ? "当前集合没有索引" : "当前集合索引: " + String.join(", ", indexes);
    }

    private IndexManager getCurrentIndexManager() {
        return indexManagers.computeIfAbsent(
                currentCollectionName.get(), ignored -> new IndexManager());
    }

    /** checkpoint：由网络层在完成落盘后调用，用于清空 WAL。 */
    public boolean checkpoint() {
        return walManager.checkpoint();
    }

    private void requireWal(boolean written) {
        if (!written) {
            throw new IllegalStateException("WAL 写入失败，已取消数据修改");
        }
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
            collections.size(), currentCollectionName.get(), totalKeys,
            operationCount.get(), cache.getStats(), uptime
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

    /** 连接关闭时释放线程池工作线程上的会话状态。 */
    public void clearSession() {
        currentCollectionName.remove();
    }
}
