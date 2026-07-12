package com.mynosql.index;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * IndexManager —— 索引管理器
 *
 * 【什么是索引？】
 * 类比：书的目录。想翻到某一章，不用从第一页翻起，直接查目录找到页码。
 * 索引也是这样：想查某个 key 对应的 value，不用遍历所有数据，通过索引 O(1) 定位。
 *
 * 【实现原理】
 * 索引结构：HashMap<String, Set<String>>
 * - key = 索引字段名（比如 "name"）
 * - value = 一个 Set，里面存了所有包含这个字段的 key
 *
 * 举例：有数据 {"user1": {"name":"张三"}, "user2": {"name":"李四"}, "user3": {"name":"张三"}}
 * 创建 "name" 索引后：
 *   index["张三"] = {"user1", "user3"}
 *   index["李四"] = {"user2"}
 *
 * 【知识点：HashMap、Set、O(1) 查找】
 * 课堂没教索引实现，算创新点。
 */
public class IndexManager {

    /**
     * 索引数据结构
     * 外层 Map：key = 索引字段名
     * 内层 Map：key = 字段值，value = 包含该值的所有数据 key 的集合
     *
     * 例如：indexes["name"]["张三"] = {"user1", "user3"}
     */
    private final Map<String, Map<String, Set<String>>> indexes = new ConcurrentHashMap<>();

    /**
     * 创建索引
     * @param field 要建索引的字段名（在 KV 系统中就是 key 名的模式）
     * @return 创建成功返回 true，已存在返回 false
     */
    public boolean createIndex(String field) {
        if (indexes.containsKey(field)) {
            return false;  // 索引已存在
        }
        indexes.put(field, new ConcurrentHashMap<>());
        return true;
    }

    /**
     * 删除索引
     * @param field 索引字段名
     * @return 删除成功返回 true，不存在返回 false
     */
    public boolean dropIndex(String field) {
        return indexes.remove(field) != null;
    }

    /**
     * 向索引中添加一条记录
     * 当数据写入（put/update）时调用
     *
     * @param field 索引字段名
     * @param value 字段的值（作为索引的 key）
     * @param dataKey 数据的 key（记录"哪些数据拥有这个值"）
     */
    public void addToIndex(String field, String value, String dataKey) {
        Map<String, Set<String>> fieldIndex = indexes.get(field);
        if (fieldIndex == null) return;  // 该字段没有建索引

        // computeIfAbsent：如果 value 对应的 Set 不存在就创建一个
        fieldIndex.computeIfAbsent(value, k -> ConcurrentHashMap.newKeySet()).add(dataKey);
    }

    /**
     * 从索引中删除一条记录
     * 当数据删除（delete）时调用
     */
    public void removeFromIndex(String field, String value, String dataKey) {
        Map<String, Set<String>> fieldIndex = indexes.get(field);
        if (fieldIndex == null) return;

        Set<String> keys = fieldIndex.get(value);
        if (keys != null) {
            keys.remove(dataKey);
            if (keys.isEmpty()) {
                fieldIndex.remove(value);  // 没有数据引用这个值了，清理掉
            }
        }
    }

    /**
     * 按索引查询
     * O(1) 时间找到所有拥有指定值的数据 key
     *
     * @param field 索引字段名
     * @param value 要查的值
     * @return 包含该值的所有数据 key 集合，没有结果返回空集合
     */
    public Set<String> findByIndex(String field, String value) {
        Map<String, Set<String>> fieldIndex = indexes.get(field);
        if (fieldIndex == null) {
            return Collections.emptySet();  // 没有这个索引
        }
        Set<String> result = fieldIndex.get(value);
        return result != null ? new HashSet<>(result) : Collections.emptySet();
    }

    /**
     * 判断索引是否存在
     */
    public boolean hasIndex(String field) {
        return indexes.containsKey(field);
    }

    /**
     * 列出所有已创建的索引字段名
     */
    public Set<String> listIndexes() {
        return indexes.keySet();
    }

    /**
     * 清空所有索引
     */
    public void clear() {
        indexes.clear();
    }
}
