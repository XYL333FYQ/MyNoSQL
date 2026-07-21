package com.mynosql.command;

/**
 * 把 Socket 上的 REST 风格请求转换为内部命令。
 *
 * <p>示例：{@code REST PUT /collections/default/name 张三}</p>
 */
public final class RestDispatcher {

    private RestDispatcher() {
    }

    public static boolean isRestRequest(String input) {
        return input != null && input.regionMatches(true, 0, "REST ", 0, 5);
    }

    public static Request parse(String input) {
        String[] parts = input.trim().split("\\s+", 4);
        if (parts.length < 3) {
            throw new IllegalArgumentException(
                    "REST 用法: REST <GET|PUT|PATCH|DELETE> /collections/<集合>/<key> [value]");
        }

        String method = parts[1].toUpperCase();
        String[] path = parts[2].split("/");
        if (path.length != 4 || !"collections".equalsIgnoreCase(path[1])
                || path[2].isBlank() || path[3].isBlank()) {
            throw new IllegalArgumentException("REST 路径应为 /collections/<集合>/<key>");
        }

        String value = parts.length == 4 ? parts[3] : null;
        String command = switch (method) {
            case "GET" -> "get " + path[3];
            case "DELETE" -> "delete " + path[3];
            case "PUT" -> {
                requireValue(value, method);
                yield "put " + path[3] + " " + value;
            }
            case "PATCH" -> {
                requireValue(value, method);
                yield "update " + path[3] + " " + value;
            }
            default -> throw new IllegalArgumentException("不支持的 REST 方法: " + method);
        };
        return new Request(path[2], command);
    }

    private static void requireValue(String value, String method) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(method + " 请求缺少 value");
        }
    }

    public record Request(String collection, String command) {
    }
}
