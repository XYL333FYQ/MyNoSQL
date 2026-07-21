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

        // Set 使用 JSON 数组表示，LinkedHashSet 可保持稳定的展示顺序。
        if (obj instanceof java.util.Set<?> set) {
            return toJson(new java.util.ArrayList<>(set));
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

    // ========== JSON 反序列化（从字符串还原 Java 对象） ==========

    /**
     * 把 JSON 字符串解析成 Java 对象
     * 支持：List、Map、String、Number、Boolean、null
     *
     * 【知识点：递归下降解析器】
     * 遇到 [ 开始解析 List，遇到 { 开始解析 Map，遇到 " 解析字符串，
     * 遇到数字/布尔解析标量。解析嵌套结构时递归调用自身。
     */
    public static Object fromJson(String json) {
        if (json == null || json.isBlank()) return null;
        JsonParser parser = new JsonParser(json.trim());
        return parser.parseValue();
    }

    /**
     * 内部 JSON 解析器（递归下降法）
     * 不依赖第三方库，纯手写实现
     */
    private static class JsonParser {
        private final String input;
        private int pos;  // 当前解析位置

        JsonParser(String input) {
            this.input = input;
            this.pos = 0;
        }

        /** 解析一个 JSON 值（根据首字符判断类型） */
        Object parseValue() {
            skipWhitespace();
            if (pos >= input.length()) return null;
            char c = input.charAt(pos);
            return switch (c) {
                case '"'  -> parseString();
                case '['  -> parseArray();
                case '{'  -> parseObject();
                case 't', 'f' -> parseBoolean();
                case 'n'  -> parseNull();
                default   -> {
                    if (c == '-' || Character.isDigit(c)) yield parseNumber();
                    yield null;
                }
            };
        }

        /** 解析 JSON 字符串 "..." */
        String parseString() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (pos < input.length() && input.charAt(pos) != '"') {
                if (input.charAt(pos) == '\\') {
                    pos++;
                    if (pos < input.length()) {
                        char escaped = input.charAt(pos);
                        sb.append(switch (escaped) {
                            case 'n' -> '\n';
                            case 'r' -> '\r';
                            case 't' -> '\t';
                            case '\\' -> '\\';
                            case '"' -> '"';
                            default -> escaped;
                        });
                    }
                } else {
                    sb.append(input.charAt(pos));
                }
                pos++;
            }
            expect('"');
            return sb.toString();
        }

        /** 解析 JSON 数组 [...] */
        java.util.List<Object> parseArray() {
            expect('[');
            java.util.List<Object> list = new java.util.ArrayList<>();
            skipWhitespace();
            if (pos < input.length() && input.charAt(pos) == ']') {
                pos++;
                return list;  // 空数组
            }
            while (pos < input.length()) {
                list.add(parseValue());
                skipWhitespace();
                if (pos < input.length() && input.charAt(pos) == ',') {
                    pos++;  // 跳过逗号
                } else {
                    break;
                }
            }
            expect(']');
            return list;
        }

        /** 解析 JSON 对象 {...} */
        java.util.Map<String, Object> parseObject() {
            expect('{');
            java.util.Map<String, Object> map = new java.util.LinkedHashMap<>();
            skipWhitespace();
            if (pos < input.length() && input.charAt(pos) == '}') {
                pos++;
                return map;  // 空对象
            }
            while (pos < input.length()) {
                skipWhitespace();
                String key = parseString();
                skipWhitespace();
                expect(':');
                Object value = parseValue();
                map.put(key, value);
                skipWhitespace();
                if (pos < input.length() && input.charAt(pos) == ',') {
                    pos++;
                } else {
                    break;
                }
            }
            expect('}');
            return map;
        }

        /** 解析数字（整数或浮点数） */
        Number parseNumber() {
            int start = pos;
            if (pos < input.length() && input.charAt(pos) == '-') pos++;
            while (pos < input.length() && (Character.isDigit(input.charAt(pos)))) pos++;
            boolean isFloat = false;
            if (pos < input.length() && input.charAt(pos) == '.') {
                isFloat = true;
                pos++;
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) pos++;
            }
            String numStr = input.substring(start, pos);
            if (isFloat) return Double.parseDouble(numStr);
            long val = Long.parseLong(numStr);
            if (val >= Integer.MIN_VALUE && val <= Integer.MAX_VALUE) return (int) val;
            return val;
        }

        /** 解析布尔值 */
        Boolean parseBoolean() {
            if (input.startsWith("true", pos)) { pos += 4; return true; }
            if (input.startsWith("false", pos)) { pos += 5; return false; }
            return null;
        }

        /** 解析 null */
        Object parseNull() {
            if (input.startsWith("null", pos)) { pos += 4; return null; }
            return null;
        }

        /** 跳过空白字符 */
        void skipWhitespace() {
            while (pos < input.length() && Character.isWhitespace(input.charAt(pos))) pos++;
        }

        /** 期望当前字符是 c，否则抛异常 */
        void expect(char c) {
            if (pos >= input.length() || input.charAt(pos) != c) {
                throw new IllegalArgumentException(
                    "JSON 解析错误：期望 '" + c + "' 但在位置 " + pos + " 遇到 '" +
                    (pos < input.length() ? input.charAt(pos) : "EOF") + "'");
            }
            pos++;
        }
    }
}
