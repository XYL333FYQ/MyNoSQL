package com.mynosql.common;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Storage —— 存储接口
 *
 * 【设计模式：接口 + 多态】
 * 定义存储操作的标准契约，KVEngine 和 Collection 都实现这个接口。
 * 这样上层代码（CommandExecutor）面向接口编程，不关心底层实现细节。
 *
 * 【知识点：接口、泛型】
 * 接口里的方法默认 public abstract，字段默认 public static final。
 */
public interface Storage {

    /**
     * 存入数据
     * @param key   键（字符串）
     * @param value 值（已封装的 ValueWrapper）
     * @return 旧值（如果 key 已存在），否则返回 null
     */
    ValueWrapper put(String key, ValueWrapper value);

    /**
     * 获取数据
     * @param key 键
     * @return 对应的值，不存在返回 null
     */
    ValueWrapper get(String key);

    /**
     * 删除数据
     * @param key 键
     * @return 被删除的值，不存在返回 null
     */
    ValueWrapper delete(String key);

    /**
     * 更新数据（key 必须已存在）
     * @param key      键
     * @param newValue 新值
     * @return 旧值，key 不存在返回 null
     */
    ValueWrapper update(String key, ValueWrapper newValue);

    /**
     * 判断 key 是否存在
     */
    boolean exists(String key);

    /**
     * 列出所有 key
     */
    Set<String> keys();

    /**
     * 返回存储中的条目数量
     */
    int size();

    /**
     * 清空所有数据
     */
    void clear();

    /**
     * 获取所有数据（用于持久化和复制）
     * @return 不可修改的 Map 视图
     */
    Map<String, ValueWrapper> getAll();
}
