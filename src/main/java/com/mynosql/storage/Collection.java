package com.mynosql.storage;

import com.mynosql.common.Storage;
import com.mynosql.common.ValueWrapper;

import java.util.*;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Collection —— 集合（类似 MySQL 的表）
 *
 * 【概念类比】
 * MySQL：数据库 → 表 → 行（id, name, age）
 * MyNoSQL：默认空间 → Collection → KV（key → value）
 *
 * 每个 Collection 内部持有一个独立的 KVEngine，数据互相隔离。
 * "use collectionName" 就是切换到对应的 Collection 对象。
 *
 * 【知识点：组合模式】
 * Collection 内部组合了一个 KVEngine，把 Storage 接口的方法委托给它。
 * 这是"组合优于继承"的体现。
 */
public class Collection implements Storage {

    /** 集合名称 */
    private final String name;

    /**
     * 内部存储引擎（每个 Collection 独享一个 KVEngine）
     * 【设计模式：组合】Collection "有一个" KVEngine
     */
    private final KVEngine engine;

    /** 集合的创建时间 */
    private final long createTime;

    /** 集合自己的读写锁（保护集合级别的操作） */
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    /**
     * 构造方法
     * @param name 集合名称
     */
    public Collection(String name) {
        this.name = name;
        this.engine = new KVEngine();
        this.createTime = System.currentTimeMillis();
    }

    // ========== Storage 接口方法：全部委托给内部的 KVEngine ==========

    @Override
    public ValueWrapper put(String key, ValueWrapper value) {
        return engine.put(key, value);
    }

    @Override
    public ValueWrapper get(String key) {
        return engine.get(key);
    }

    @Override
    public ValueWrapper delete(String key) {
        return engine.delete(key);
    }

    @Override
    public ValueWrapper update(String key, ValueWrapper newValue) {
        return engine.update(key, newValue);
    }

    @Override
    public boolean exists(String key) {
        return engine.exists(key);
    }

    @Override
    public Set<String> keys() {
        return engine.keys();
    }

    @Override
    public int size() {
        return engine.size();
    }

    @Override
    public void clear() {
        engine.clear();
    }

    @Override
    public Map<String, ValueWrapper> getAll() {
        return engine.getAll();
    }

    // ========== Collection 自身的方法 ==========

    /** 获取集合名称 */
    public String getName() { return name; }

    /** 获取内部的 KVEngine（持久化和恢复时需要直接访问） */
    public KVEngine getEngine() { return engine; }

    /** 获取创建时间 */
    public long getCreateTime() { return createTime; }

    /**
     * 批量加载数据到这个集合（从磁盘恢复时用）
     */
    public void loadAll(Map<String, ValueWrapper> data) {
        engine.loadAll(data);
    }

    @Override
    public String toString() {
        return "Collection{name='" + name + "', size=" + size() + "}";
    }
}
