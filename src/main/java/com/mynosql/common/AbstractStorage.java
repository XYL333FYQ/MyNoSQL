package com.mynosql.storage;

import com.mynosql.common.Storage;
import com.mynosql.common.ValueWrapper;

import java.util.*;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * AbstractStorage —— 抽象存储基类
 *
 * 【设计模式：继承 + 模板方法】
 * 提供通用的读写锁保护和数据校验逻辑，子类（KVEngine）只需关注核心存储实现。
 *
 * 【知识点：抽象类、ReentrantReadWriteLock】
 * 抽象类可以有具体方法和抽象方法，是接口和普通类之间的折中。
 * 读写锁：多个线程可以同时读（共享锁），但写的时候必须独占（排他锁）。
 */
public abstract class AbstractStorage implements Storage {

    /**
     * 【知识点：ReentrantReadWriteLock 读写锁】
     * 读操作用 readLock（多个线程可以同时读）
     * 写操作用 writeLock（同一时刻只能有一个线程写）
     * 这比 synchronized 更高效，适合"读多写少"的场景
     */
    protected final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    /**
     * 模板方法：带锁保护的 put 操作
     * 子类不用自己加锁，父类已经处理好了
     */
    @Override
    public ValueWrapper put(String key, ValueWrapper value) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key 不能为空");
        }
        if (value == null) {
            throw new IllegalArgumentException("value 不能为空");
        }
        lock.writeLock().lock();  // 写操作加排他锁
        try {
            return putInternal(key, value);  // 调用子类的实际实现
        } finally {
            lock.writeLock().unlock();  // 无论成功失败，一定要释放锁
        }
    }

    @Override
    public ValueWrapper get(String key) {
        lock.readLock().lock();  // 读操作加共享锁
        try {
            return getInternal(key);
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public ValueWrapper delete(String key) {
        lock.writeLock().lock();
        try {
            return deleteInternal(key);
        } finally {
            lock.writeLock().unlock();
        }
    }

    @Override
    public ValueWrapper update(String key, ValueWrapper newValue) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key 不能为空");
        }
        lock.writeLock().lock();
        try {
            return updateInternal(key, newValue);
        } finally {
            lock.writeLock().unlock();
        }
    }

    @Override
    public boolean exists(String key) {
        lock.readLock().lock();
        try {
            return existsInternal(key);
        } finally {
            lock.readLock().unlock();
        }
    }

    // ========== 子类需要实现的抽象方法（不带锁的原始操作） ==========

    /** 子类实现：实际的 put 逻辑 */
    protected abstract ValueWrapper putInternal(String key, ValueWrapper value);

    /** 子类实现：实际的 get 逻辑 */
    protected abstract ValueWrapper getInternal(String key);

    /** 子类实现：实际的 delete 逻辑 */
    protected abstract ValueWrapper deleteInternal(String key);

    /** 子类实现：实际的 update 逻辑 */
    protected abstract ValueWrapper updateInternal(String key, ValueWrapper newValue);

    /** 子类实现：实际的 exists 逻辑 */
    protected abstract boolean existsInternal(String key);

    /** 获取读锁（子类在特殊场景下需要手动控制锁） */
    public ReentrantReadWriteLock getLock() { return lock; }
}
