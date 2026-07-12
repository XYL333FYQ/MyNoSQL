package com.mynosql.common;

/**
 * SimpleJson —— 手写简易 JSON 序列化工具
 *
 * 【为什么手写？】
 * 课设要求"不引入第三方库，体现 Java 基础"。
 * 只需处理 List 和 Map 两种容器类型，够用就行。
 *
 * 【知识点：StringBuilder 拼接字符串】
 */
public class SimpleJson {

    /**
     * 把 Java 对象转成 JSON 字符串
     * 支持：String、Number、Boolean、List、Map、null
     */
    public static String toJson(Object obj) {
        if (obj == null) return "null";

        // 字符串：加双引号
        if (obj instanceof String s) {
            return "\"" + escapeJson(s) + "\"";
        }

        // 数字和布尔：直接 toString
        if (obj instanceof Number || obj instanceof Boolean) {
            return obj.toString();
        }

        // List：遍历每个元素，用逗号连接，外面套方括号
        if (obj instanceof java.util.List<?> list) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(",");
                sb.append(toJson(list.get(i)));
            }
            sb.append("]");
            return sb.toString();
        }

        // Map：遍历每个 entry，key 用引号，value 递归序列化，外面套花括号
        if (obj instanceof java.util.Map<?, ?> map) {
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (java.util.Map.Entry<?, ?> entry : map.entrySet()) {
                if (!first) sb.append(",");
                first = false;
                sb.append("\"").append(escapeJson(entry.getKey().toString())).append("\":");
                sb.append(toJson(entry.getValue()));
            }
            sb.append("}");
            return sb.toString();
        }

        // 其他类型：直接 toString
        return "\"" + obj.toString() + "\"";
    }

    /**
     * 简单的 JSON 字符串转义
     * 处理双引号、反斜杠、换行等特殊字符
     */
    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
