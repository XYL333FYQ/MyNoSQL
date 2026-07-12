package com.mynosql.common;

import java.io.Serializable;

/**
 * Response —— 服务器响应封装类
 *
 * 所有 Server 返回给 Client 的数据都用这个类包装。
 * 统一格式，方便解析。
 *
 * 格式示例：
 *   STATUS:OK\nDATA:hello
 *   STATUS:ERROR\nMESSAGE:key not found
 */
public class Response implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 状态码 */
    public enum Status {
        OK,         // 成功
        ERROR       // 失败
    }

    /** 响应状态 */
    private Status status;

    /** 成功时返回的数据 */
    private String data;

    /** 失败时的错误信息 */
    private String message;

    // ========== 工厂方法：快速创建成功/失败响应 ==========

    /**
     * 创建成功响应（带数据）
     */
    public static Response ok(String data) {
        Response r = new Response();
        r.status = Status.OK;
        r.data = data;
        return r;
    }

    /**
     * 创建成功响应（无数据，比如 put/delete 操作）
     */
    public static Response ok() {
        return ok(null);
    }

    /**
     * 创建错误响应
     */
    public static Response error(String message) {
        Response r = new Response();
        r.status = Status.ERROR;
        r.message = message;
        return r;
    }

    /**
     * 转成网络传输格式的字符串
     * 通过 TCP Socket 发送的就是这个格式
     */
    public String toProtocolString() {
        StringBuilder sb = new StringBuilder();
        sb.append("STATUS:").append(status.name()).append("\n");
        if (status == Status.OK && data != null) {
            sb.append("DATA:").append(data);
        } else if (status == Status.ERROR && message != null) {
            sb.append("MESSAGE:").append(message);
        }
        return sb.toString();
    }

    /**
     * 从协议字符串解析 Response
     * Client 收到数据后用这个方法还原成 Response 对象
     *
     * 协议格式：
     *   STATUS:OK           ← 状态行
     *   DATA:第一行内容      ← 数据行（可多行）
     *   续行内容             ← 没有前缀的行追加到上一个字段
     *   MESSAGE:错误信息     ← 错误信息（可多行）
     */
    public static Response fromProtocolString(String protocol) {
        Response r = new Response();
        String[] lines = protocol.split("\n");
        String lastField = null;  // 记录上一个字段类型，用于处理多行内容
        for (String line : lines) {
            if (line.startsWith("STATUS:")) {
                r.status = Status.valueOf(line.substring(7));
                lastField = "STATUS";
            } else if (line.startsWith("DATA:")) {
                r.data = line.substring(5);
                lastField = "DATA";
            } else if (line.startsWith("MESSAGE:")) {
                r.message = line.substring(8);
                lastField = "MESSAGE";
            } else if (lastField != null) {
                // 没有前缀的行：属于上一个字段的续行（多行数据支持）
                switch (lastField) {
                    case "DATA" -> r.data = r.data + "\n" + line;
                    case "MESSAGE" -> r.message = r.message + "\n" + line;
                    // STATUS 不会有续行，忽略
                }
            }
        }
        return r;
    }

    // ========== getter ==========

    public Status getStatus() { return status; }
    public String getData() { return data; }
    public String getMessage() { return message; }

    /** 判断是否成功 */
    public boolean isOk() { return status == Status.OK; }

    @Override
    public String toString() {
        return toProtocolString();
    }
}
