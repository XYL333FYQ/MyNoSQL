package com.mynosql.common;

import java.io.Serializable;

/**
 * ValueWrapper —— 值封装类
 *
 * 【设计模式：封装】
 * 不直接用 Object 存储值，而是用 ValueWrapper 统一封装。
 * 这样可以在一个类里处理 String/Integer/Long/Double/Boolean/List/Set/Map 等多种类型，
 * 同时记录类型信息，取值时能正确还原。
 *
 * 【知识点：泛型 + 序列化】
 * 实现 Serializable 接口，支持持久化到磁盘。
 */
public class ValueWrapper implements Serializable {

    /** 序列化版本号，保证持久化兼容性 */
    private static final long serialVersionUID = 1L;

    /**
     * 值的类型枚举
     * 用来标记当前存的是什么类型，取值时根据类型做转换
     */
    public enum ValueType {
        STRING,     // 字符串
        INTEGER,    // 整数
        LONG,       // 长整数
        DOUBLE,     // 浮点数
        BOOLEAN,    // 布尔值
        LIST,       // 列表（用 java.util.ArrayList 存储）
        SET,        // 集合（用 java.util.LinkedHashSet 存储）
        MAP         // 映射（用 java.util.HashMap 存储）
    }

    /** 实际存储的值（Object 类型，可以装任意东西） */
    private Object value;

    /** 值的类型标记 */
    private ValueType type;

    /**
     * 构造方法：传入值，自动判断类型
     * @param value 要存储的值
     */
    public ValueWrapper(Object value) {
        this.value = value;
        this.type = detectType(value);
    }

    /**
     * 带类型指定的构造方法
     * @param value 要存储的值
     * @param type  值的类型
     */
    public ValueWrapper(Object value, ValueType type) {
        this.value = value;
        this.type = type;
    }

    /**
     * 自动检测值的类型
     * 根据 Java 对象的实际类型，映射到我们的 ValueType 枚举
     */
    private ValueType detectType(Object value) {
        if (value instanceof String)  return ValueType.STRING;
        if (value instanceof Integer) return ValueType.INTEGER;
        if (value instanceof Long)    return ValueType.LONG;
        if (value instanceof Double)  return ValueType.DOUBLE;
        if (value instanceof Boolean) return ValueType.BOOLEAN;
        if (value instanceof java.util.List) return ValueType.LIST;
        if (value instanceof java.util.Set)  return ValueType.SET;
        if (value instanceof java.util.Map)  return ValueType.MAP;
        // 默认当字符串处理
        return ValueType.STRING;
    }

    // ========== getter 方法 ==========

    /** 获取实际值 */
    public Object getValue() { return value; }

    /** 获取值的类型 */
    public ValueType getType() { return type; }

    /**
     * 获取字符串形式的值（用于显示和网络传输）
     * List 和 Map 用 JSON 格式输出
     */
    public String getValueAsString() {
        if (value == null) return "null";
        if (type == ValueType.LIST || type == ValueType.SET || type == ValueType.MAP) {
            return SimpleJson.toJson(value);  // 用我们自己的 JSON 工具
        }
        return value.toString();
    }

    /**
     * 设置新值（更新时用）
     * @param newValue 新的值
     */
    public void setValue(Object newValue) {
        this.value = newValue;
        this.type = detectType(newValue);
    }

    /**
     * 根据字符串和目标类型，创建对应的 ValueWrapper
     * 命令解析时用：用户输入的都是字符串，需要转成对应的 Java 类型
     *
     * @param rawValue 用户输入的原始字符串
     * @param targetType 目标类型
     * @return 类型正确的 ValueWrapper
     */
    public static ValueWrapper fromString(String rawValue, ValueType targetType) {
        return switch (targetType) {
            case STRING  -> new ValueWrapper(rawValue, ValueType.STRING);
            case INTEGER -> {
                try {
                    yield new ValueWrapper(Integer.parseInt(rawValue), ValueType.INTEGER);
                } catch (NumberFormatException e) {
                    yield autoDetect(rawValue);  // 超出 int 范围时回退到自动检测
                }
            }
            case LONG    -> new ValueWrapper(Long.parseLong(rawValue), ValueType.LONG);
            case DOUBLE  -> new ValueWrapper(Double.parseDouble(rawValue), ValueType.DOUBLE);
            case BOOLEAN -> {
                if (!"true".equalsIgnoreCase(rawValue) && !"false".equalsIgnoreCase(rawValue)) {
                    throw new IllegalArgumentException("Boolean 只能是 true 或 false");
                }
                yield new ValueWrapper(Boolean.parseBoolean(rawValue), ValueType.BOOLEAN);
            }
            case LIST    -> {
                // 创建一个新 List，把原始值作为第一个元素
                java.util.List<String> list = new java.util.ArrayList<>();
                list.add(rawValue);
                yield new ValueWrapper(list, ValueType.LIST);
            }
            case SET -> {
                java.util.Set<String> set = new java.util.LinkedHashSet<>();
                set.add(rawValue);
                yield new ValueWrapper(set, ValueType.SET);
            }
            case MAP -> {
                // 创建一个新 Map
                java.util.Map<String, String> map = new java.util.HashMap<>();
                yield new ValueWrapper(map, ValueType.MAP);
            }
        };
    }

    /**
     * 从持久化字符串还原 ValueWrapper（用于从磁盘加载数据）
     * 与 fromString 不同：List/Map 类型用 JSON 解析还原，而不是把字符串当元素
     */
    public static ValueWrapper fromPersistedString(String rawValue, ValueType type) {
        if (type == ValueType.LIST) {
            // 用手写 JSON 解析器还原 List（不依赖 Gson，体现 Java 基础）
            Object parsed = SimpleJson.fromJson(rawValue);
            if (parsed instanceof java.util.List<?> list) {
                return new ValueWrapper(list, ValueType.LIST);
            }
            // 解析失败，回退：创建单元素 List
            java.util.List<String> fallback = new java.util.ArrayList<>();
            fallback.add(rawValue);
            return new ValueWrapper(fallback, ValueType.LIST);
        }
        if (type == ValueType.SET) {
            Object parsed = SimpleJson.fromJson(rawValue);
            java.util.Set<Object> set = new java.util.LinkedHashSet<>();
            if (parsed instanceof java.util.List<?> list) {
                set.addAll(list);
            } else if (parsed != null) {
                set.add(parsed);
            }
            return new ValueWrapper(set, ValueType.SET);
        }
        if (type == ValueType.MAP) {
            Object parsed = SimpleJson.fromJson(rawValue);
            if (parsed instanceof java.util.Map<?, ?> map) {
                return new ValueWrapper(map, ValueType.MAP);
            }
            return new ValueWrapper(new java.util.HashMap<>(), ValueType.MAP);
        }
        // 其他类型走原来的 fromString
        return fromString(rawValue, type);
    }

    /**
     * 自动推断类型并创建 ValueWrapper
     * 尝试按  Boolean → Integer → Long → Double → String 的顺序解析
     */
    public static ValueWrapper autoDetect(String rawValue) {
        // 先试布尔
        if ("true".equalsIgnoreCase(rawValue) || "false".equalsIgnoreCase(rawValue)) {
            return new ValueWrapper(Boolean.parseBoolean(rawValue), ValueType.BOOLEAN);
        }
        // 再试整数
        try {
            return new ValueWrapper(Integer.parseInt(rawValue), ValueType.INTEGER);
        } catch (NumberFormatException ignored) {}
        // 再试长整数
        try {
            return new ValueWrapper(Long.parseLong(rawValue), ValueType.LONG);
        } catch (NumberFormatException ignored) {}
        // 再试浮点数
        try {
            return new ValueWrapper(Double.parseDouble(rawValue), ValueType.DOUBLE);
        } catch (NumberFormatException ignored) {}
        // 都不行就当字符串
        return new ValueWrapper(rawValue, ValueType.STRING);
    }

    @Override
    public String toString() {
        return "ValueWrapper{type=" + type + ", value=" + getValueAsString() + "}";
    }
}
