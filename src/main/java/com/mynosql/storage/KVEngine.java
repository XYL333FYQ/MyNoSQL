package com.mynosql.storage;

import com.mynosql.common.AbstractStorage;
import com.mynosql.common.ValueWrapper;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * KVEngine —— 核心键值存储引擎
 *
 * 【设计模式：继承 + 泛型】
 * 继承 AbstractStorage，获得读写锁保护。
 * 内部用 ConcurrentHashMap 存储数据，线程安全。
 *
 * 【知识点：HashMap、ConcurrentHashMap、泛型】
 * ConcurrentHashMap 是线程安全的 HashMap，适合多线程环境。
 * 虽然父类已经有读写锁保护，但 ConcurrentHashMap 提供额外的安全保障。
 *
 * 这是整个数据库最底层的存储实现，所有数据最终都存在这里。
 */
public class KVEngine extends AbstractStorage {

    /**
     * 核心数据存储
     * key: 字符串类型的键
     * value: ValueWrapper 封装的值
     *
     * 用 ConcurrentHashMap 而不是普通 HashMap，因为：
     * 1. 多线程环境下 ConcurrentHashMap 不会抛 ConcurrentModificationException
     * 2. 它内部用分段锁（CAS + synchronized），并发性能更好
     */
    private final ConcurrentHashMap<String, ValueWrapper> store = new ConcurrentHashMap<>();

    /**
     * 实际的 put 操作（已由父类加锁保护）
     * @return 旧值（如果 key 已存在）
     */
    @Override
    protected ValueWrapper putInternal(String key, ValueWrapper value) {
        return store.put(key, value);
    }

    /**
     * 实际的 get 操作
     */
    @Override
    protected ValueWrapper getInternal(String key) {
        return store.get(key);
    }

    /**
     * 实际的 delete 操作
     * @return 被删除的值
     */
    @Override
    protected ValueWrapper deleteInternal(String key) {
        return store.remove(key);
    }

    /**
     * 实际的 update 操作
     * 如果 key 不存在返回 null
     */
    @Override
    protected ValueWrapper updateInternal(String key, ValueWrapper newValue) {
        if (!store.containsKey(key)) {
            return null;  // key 不存在，更新失败
        }
        return store.put(key, newValue);  // put 返回旧值
    }

    /**
     * 判断 key 是否存在
     */
    @Override
    protected boolean existsInternal(String key) {
        return store.containsKey(key);
    }

    /**
     * 列出所有 key
     * 返回的是 key 的集合快照（不会随 store 变化而变化）
     */
    @Override
    public Set<String> keys() {
        lock.readLock().lock();
        try {
            return new HashSet<>(store.keySet());  // 返回副本，防止外部修改
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * 返回存储中的条目数量
     */
    @Override
    public int size() {
        return store.size();
    }

    /**
     * 清空所有数据
     */
    @Override
    public void clear() {
        lock.writeLock().lock();
        try {
            store.clear();
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * 获取所有数据（用于持久化、复制、序列化）
     * 返回的是副本，修改不会影响原始数据
     */
    @Override
    public Map<String, ValueWrapper> getAll() {
        lock.readLock().lock();
        try {
            return new HashMap<>(store);  // 返回副本
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * 批量加载数据（用于从磁盘恢复数据时）
     * @param data 完整的 key-value 数据
     */
    public void loadAll(Map<String, ValueWrapper> data) {
        lock.writeLock().lock();
        try {
            store.clear();
            store.putAll(data);
        } finally {
            lock.writeLock().unlock();
        }
    }
}
