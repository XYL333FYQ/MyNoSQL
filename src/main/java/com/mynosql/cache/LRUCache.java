package com.mynosql.cache;

import com.mynosql.common.ValueWrapper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * LRUCache —— LRU 缓存实现
 *
 * 【什么是 LRU？】
 * LRU = Least Recently Used（最近最少使用）
 * 当缓存满了，淘汰最久没被访问的数据。
 *
 * 【实现原理】
 * 利用 LinkedHashMap 的 accessOrder=true 特性：
 * - LinkedHashMap 继承自 HashMap，额外维护一个双向链表
 * - accessOrder=true 时，每次 get/put 都会把该节点移到链表尾部
 * - 链表头部就是"最久没访问"的元素，满了就删它
 *
 * 【知识点：LinkedHashMap、缓存策略、命中率】
 * 这个缓存课堂没教，算创新点。
 */
public class LRUCache {

    /**
     * 核心数据结构：accessOrder=true 的 LinkedHashMap
     *
     * 参数说明：
     * - 初始容量 16
     * - 负载因子 0.75
     * - accessOrder=true（关键！按访问顺序排序，不是插入顺序）
     */
    private final LinkedHashMap<String, ValueWrapper> cache;

    /** 缓存最大容量 */
    private final int capacity;

    // ========== 命中率统计 ==========

    /** 缓存命中次数（在缓存中找到了数据） */
    private long hitCount = 0;

    /** 缓存未命中次数（缓存中没有，需要去磁盘/内存查） */
    private long missCount = 0;

    /**
     * 构造方法
     * @param capacity 缓存最大容量
     */
    public LRUCache(int capacity) {
        this.capacity = capacity;

        /**
         * 创建 LinkedHashMap，关键参数：
         * - capacity + 1：多 1 个空间，因为 removeEldestEntry 在 put 后才判断
         * - 0.75f：负载因子，满了 75% 就扩容
         * - true：accessOrder 模式，按访问时间排序
         */
        this.cache = new LinkedHashMap<String, ValueWrapper>(capacity + 1, 0.75f, true) {
            /**
             * 这是一个匿名内部类，重写了 removeEldestEntry 方法。
             * 每次 put 新元素后，LinkedHashMap 会自动调用这个方法。
             * 返回 true 就表示"最老的那个元素可以删了"——这就是 LRU 淘汰机制！
             */
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, ValueWrapper> eldest) {
                return size() > capacity;  // 超过容量就淘汰最老的
            }
        };
    }

    /**
     * 从缓存获取数据
     * @param key 键
     * @return 缓存中的值，不存在返回 null
     */
    public synchronized ValueWrapper get(String key) {
        ValueWrapper value = cache.get(key);
        if (value != null) {
            hitCount++;   // 命中！
        } else {
            missCount++;  // 未命中
        }
        return value;
    }

    /**
     * 向缓存写入数据（write-through 策略的"写缓存"部分）
     * 如果 key 已存在则更新，不存在则新增
     */
    public synchronized void put(String key, ValueWrapper value) {
        cache.put(key, value);
    }

    /**
     * 从缓存删除数据
     * 写操作（delete）时需要同步删除缓存中的对应项
     */
    public synchronized void remove(String key) {
        cache.remove(key);
    }

    /** 删除某个 Collection 对应的全部缓存项。 */
    public synchronized void removeByPrefix(String prefix) {
        cache.keySet().removeIf(key -> key.startsWith(prefix));
    }

    /**
     * 清空缓存
     */
    public synchronized void clear() {
        cache.clear();
        hitCount = 0;
        missCount = 0;
    }

    /**
     * 计算缓存命中率
     * 命中率 = 命中次数 / (命中次数 + 未命中次数)
     * @return 命中率百分比（0.0 ~ 100.0）
     */
    public synchronized double getHitRate() {
        long total = hitCount + missCount;
        if (total == 0) return 0.0;
        return (double) hitCount / total * 100.0;
    }

    /** 获取当前缓存中的条目数 */
    public synchronized int size() { return cache.size(); }

    /** 获取缓存容量 */
    public int getCapacity() { return capacity; }

    /** 获取命中次数 */
    public synchronized long getHitCount() { return hitCount; }

    /** 获取未命中次数 */
    public synchronized long getMissCount() { return missCount; }

    /**
     * 返回缓存统计信息的字符串（cacheStats 命令用）
     */
    public synchronized String getStats() {
        return String.format(
            "缓存容量: %d | 当前条目: %d | 命中: %d | 未命中: %d | 命中率: %.2f%%",
            capacity, cache.size(), hitCount, missCount, getHitRate()
        );
    }
}
