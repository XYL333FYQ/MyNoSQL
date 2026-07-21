package com.mynosql.command;

import com.mynosql.common.CommandType;

/**
 * CommandParser —— 命令解析器
 *
 * 【职责】
 * 把用户输入的原始字符串（如 "put name 张三"）解析成结构化的命令对象。
 * 解析结果包括：命令类型 + 参数列表。
 *
 * 【解析规则】
 * 1. 按空格分割输入字符串
 * 2. 第一个词匹配 CommandType 枚举
 * 3. 剩余的词作为参数
 * 4. 特殊处理：value 中可能包含空格（如 "put msg hello world"）
 *    → 命令名和 key 按空格分割，value 取剩余部分
 *
 * 【知识点：字符串处理、split、trim】
 */
public class CommandParser {

    /**
     * 解析结果内部类
     * 包含命令类型和参数数组
     */
    public static class ParsedCommand {
        /** 命令类型（枚举） */
        private final CommandType type;

        /** 命令参数（不含命令名本身） */
        private final String[] args;

        /** 原始输入（保留用于日志和调试） */
        private final String rawInput;

        public ParsedCommand(CommandType type, String[] args, String rawInput) {
            this.type = type;
            this.args = args;
            this.rawInput = rawInput;
        }

        public CommandType getType() { return type; }
        public String[] getArgs() { return args; }
        public String getRawInput() { return rawInput; }

        /** 判断是否有参数 */
        public boolean hasArgs() { return args != null && args.length > 0; }

        /** 获取第 i 个参数（从 0 开始），越界返回 null */
        public String getArg(int i) {
            if (args == null || i < 0 || i >= args.length) return null;
            return args[i];
        }
    }

    /**
     * 解析用户输入的命令字符串
     *
     * @param input 用户输入（如 "put name 张三"）
     * @return 解析结果 ParsedCommand，命令不认识返回 null
     */
    public static ParsedCommand parse(String input) {
        if (input == null || input.isBlank()) {
            return null;
        }

        // 去掉首尾空格
        String trimmed = input.trim();
        // 按空格分割（限制为 2 段：第一段是命令名，第二段是剩余部分）
        String[] parts = trimmed.split("\\s+", 2);

        // 第一个词匹配命令类型
        CommandType type = CommandType.fromString(parts[0]);
        if (type == null) {
            return new ParsedCommand(null, new String[]{parts[0]}, trimmed);
        }

        // 解析参数
        String[] args = new String[0];
        if (parts.length > 1 && !parts[1].isBlank()) {
            args = parseArgs(type, parts[1]);
        }

        return new ParsedCommand(type, args, trimmed);
    }

    /**
     * 根据命令类型解析参数
     *
     * 不同命令的参数格式不同：
     * - put/update: 第一个参数是 key，剩余全部是 value（value 可能有空格）
     * - batchPut/batchUpdate: key-value 成对出现
     * - batchDelete: 全部是 key
     * - get/delete/exists: 只有一个参数 key
     * - 其他: 按空格正常分割
     */
    private static String[] parseArgs(CommandType type, String argStr) {
        return switch (type) {
            // put <key> <value可能有空格> → 分割出 key，剩余全部当 value
            case PUT, UPDATE -> {
                String[] split = argStr.split("\\s+", 2);
                if (split.length == 2) {
                    yield new String[]{split[0], split[1]};
                } else {
                    yield split;  // 只有 key 没有 value
                }
            }

            // putTyped <key> <type> <value可能有空格>
            case PUT_TYPED -> argStr.split("\\s+", 3);

            // batchPut/batchUpdate: key-value 成对 → 按空格全分割
            case BATCH_PUT, BATCH_UPDATE -> argStr.split("\\s+");

            // batchDelete: 多个 key → 按空格全分割
            case BATCH_DELETE -> argStr.split("\\s+");

            // putM <key> <mapKey> <mapValue> → 按空格最多分3段
            case PUT_MAP -> argStr.split("\\s+", 3);

            // putL <key> <element> → 按空格最多分2段
            case PUT_LIST, PUT_SET -> argStr.split("\\s+", 2);

            // 其他命令：按空格正常分割
            default -> argStr.split("\\s+");
        };
    }
}
