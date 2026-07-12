package com.mynosql;

import com.mynosql.cache.LRUCache;
import com.mynosql.common.ValueWrapper;
import com.mynosql.index.IndexManager;
import com.mynosql.storage.KVEngine;
import com.mynosql.storage.StorageManager;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * KVEngineTest —— 存储引擎单元测试
 *
 * 【知识点：JUnit 5 单元测试】
 * @Test 标记测试方法
 * @BeforeEach 每个测试前执行（初始化）
 * @AfterEach 每个测试后执行（清理）
 * assertEquals 断言相等
 */
public class KVEngineTest {

    private KVEngine engine;

    @BeforeEach
    void setUp() {
        engine = new KVEngine();
        StorageManager.resetInstance();
    }

    @AfterEach
    void tearDown() {
        engine.clear();
        StorageManager.resetInstance();
    }

    // ========== 基本 CRUD ==========

    @Test
    @DisplayName("测试 put 和 get 基本操作")
    void testPutAndGet() {
        engine.put("name", new ValueWrapper("张三"));
        ValueWrapper result = engine.get("name");
        assertNotNull(result);
        assertEquals("张三", result.getValueAsString());
    }

    @Test
    @DisplayName("测试 put 返回旧值")
    void testPutReturnsOldValue() {
        engine.put("key", new ValueWrapper("old"));
        ValueWrapper old = engine.put("key", new ValueWrapper("new"));
        assertNotNull(old);
        assertEquals("old", old.getValueAsString());
    }

    @Test
    @DisplayName("测试 get 不存在的 key 返回 null")
    void testGetNonExistent() {
        assertNull(engine.get("不存在的key"));
    }

    @Test
    @DisplayName("测试 delete 操作")
    void testDelete() {
        engine.put("key", new ValueWrapper("value"));
        ValueWrapper deleted = engine.delete("key");
        assertNotNull(deleted);
        assertEquals("value", deleted.getValueAsString());
        assertNull(engine.get("key"));
    }

    @Test
    @DisplayName("测试 update 操作")
    void testUpdate() {
        engine.put("key", new ValueWrapper("old"));
        ValueWrapper old = engine.update("key", new ValueWrapper("new"));
        assertNotNull(old);
        assertEquals("old", old.getValueAsString());
        assertEquals("new", engine.get("key").getValueAsString());
    }

    @Test
    @DisplayName("测试 update 不存在的 key 返回 null")
    void testUpdateNonExistent() {
        assertNull(engine.update("不存在", new ValueWrapper("value")));
    }

    @Test
    @DisplayName("测试 exists 操作")
    void testExists() {
        engine.put("key", new ValueWrapper("value"));
        assertTrue(engine.exists("key"));
        assertFalse(engine.exists("不存在"));
    }

    @Test
    @DisplayName("测试 keys 操作")
    void testKeys() {
        engine.put("a", new ValueWrapper("1"));
        engine.put("b", new ValueWrapper("2"));
        assertEquals(2, engine.keys().size());
        assertTrue(engine.keys().contains("a"));
        assertTrue(engine.keys().contains("b"));
    }

    // ========== 多类型支持 ==========

    @Test
    @DisplayName("测试不同类型值的存取")
    void testDifferentTypes() {
        engine.put("str", new ValueWrapper("hello"));
        engine.put("int", new ValueWrapper(42));
        engine.put("long", new ValueWrapper(100L));
        engine.put("double", new ValueWrapper(3.14));
        engine.put("bool", new ValueWrapper(true));

        assertEquals("hello", engine.get("str").getValueAsString());
        assertEquals("42", engine.get("int").getValueAsString());
        assertEquals("100", engine.get("long").getValueAsString());
        assertEquals("3.14", engine.get("double").getValueAsString());
        assertEquals("true", engine.get("bool").getValueAsString());
    }

    // ========== LRU 缓存 ==========

    @Test
    @DisplayName("测试 LRU 缓存基本功能")
    void testLRUCache() {
        LRUCache cache = new LRUCache(3);
        cache.put("a", new ValueWrapper("1"));
        cache.put("b", new ValueWrapper("2"));
        cache.put("c", new ValueWrapper("3"));

        assertNotNull(cache.get("a"));
        assertEquals(1, cache.getHitCount());

        // 添加第4个，应该淘汰最久没用的（b，因为 a 被 get 过了）
        cache.put("d", new ValueWrapper("4"));
        assertNull(cache.get("b"));  // b 被淘汰了
        assertEquals(2, cache.getMissCount());
    }

    @Test
    @DisplayName("测试 LRU 缓存命中率")
    void testCacheHitRate() {
        LRUCache cache = new LRUCache(10);
        cache.put("a", new ValueWrapper("1"));
        cache.get("a");  // 命中
        cache.get("a");  // 命中
        cache.get("b");  // 未命中

        assertEquals(2, cache.getHitCount());
        assertEquals(1, cache.getMissCount());
        // 命中率 = 2/3 ≈ 66.67%
        assertTrue(cache.getHitRate() > 66 && cache.getHitRate() < 67);
    }

    // ========== 索引 ==========

    @Test
    @DisplayName("测试索引创建和查询")
    void testIndex() {
        IndexManager idx = new IndexManager();
        idx.createIndex("name");
        idx.addToIndex("name", "张三", "user1");
        idx.addToIndex("name", "张三", "user2");
        idx.addToIndex("name", "李四", "user3");

        var result = idx.findByIndex("name", "张三");
        assertEquals(2, result.size());
        assertTrue(result.contains("user1"));
        assertTrue(result.contains("user2"));

        var result2 = idx.findByIndex("name", "李四");
        assertEquals(1, result2.size());
    }

    @Test
    @DisplayName("测试索引删除")
    void testIndexDrop() {
        IndexManager idx = new IndexManager();
        idx.createIndex("field");
        assertTrue(idx.hasIndex("field"));
        idx.dropIndex("field");
        assertFalse(idx.hasIndex("field"));
    }
}
