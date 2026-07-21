package com.mynosql.server;

import com.mynosql.cluster.ReplicationManager;
import com.mynosql.command.CommandExecutor;
import com.mynosql.command.CommandParser;
import com.mynosql.command.RestDispatcher;
import com.mynosql.common.CommandType;
import com.mynosql.storage.FileManager;
import com.mynosql.storage.StorageManager;

import java.io.*;
import java.net.Socket;
import java.util.Set;

/**
 * ClientHandler —— 客户端处理线程
 *
 * 【职责】
 * 每个连接到 Server 的 Client，都会创建一个 ClientHandler 线程来处理。
 * 负责：读取客户端命令 → 解析 → 执行 → 返回结果。
 *
 * 【知识点：多线程、Runnable 接口、Socket 通信】
 * 实现 Runnable 接口，可以被 Thread 包装执行。
 * 每个 ClientHandler 独立运行，互不影响，这就是"多线程并发服务多个客户端"。
 *
 * 【网络协议】
 * 请求：客户端发送一行文本命令（如 "put name 张三"）
 * 响应：服务端返回 STATUS:OK\nDATA:xxx 或 STATUS:ERROR\nMESSAGE:xxx
 */
public class ClientHandler implements Runnable {

    /** 客户端 Socket 连接 */
    private final Socket clientSocket;

    /** 命令执行器 */
    private final CommandExecutor executor;

    /** 文件管理器（用于 save 命令） */
    private final FileManager fileManager;

    /** 存储管理器（用于 save 命令） */
    private final StorageManager storageManager;

    /** 复制管理器（可选，Master 节点才有） */
    private ReplicationManager replicationManager;

    /** 客户端地址（用于日志） */
    private final String clientAddress;

    /** Slave 节点拒绝普通客户端直接写入。 */
    private final boolean slaveNode;

    /**
     * 构造方法
     */
    public ClientHandler(Socket clientSocket, CommandExecutor executor,
                         FileManager fileManager, StorageManager storageManager) {
        this(clientSocket, executor, fileManager, storageManager, false);
    }

    public ClientHandler(Socket clientSocket, CommandExecutor executor,
                         FileManager fileManager, StorageManager storageManager,
                         boolean slaveNode) {
        this.clientSocket = clientSocket;
        this.executor = executor;
        this.fileManager = fileManager;
        this.storageManager = storageManager;
        this.slaveNode = slaveNode;
        this.clientAddress = clientSocket.getInetAddress().getHostAddress() + ":" + clientSocket.getPort();
    }

    /** 设置复制管理器（Master 节点调用） */
    public void setReplicationManager(ReplicationManager replicationManager) {
        this.replicationManager = replicationManager;
    }

    /**
     * 线程主循环
     *
     * 【知识点：BufferedReader/PrintWriter 网络 IO】
     * BufferedReader：从 Socket 读取客户端发来的数据（按行读取）
     * PrintWriter：向 Socket 写入响应数据（发送给客户端）
     *
     * 循环读取命令 → 执行 → 返回结果，直到客户端断开或发送 exit
     */
    @Override
    public void run() {
        System.out.println("[Server] 新客户端连接: " + clientAddress);

        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(clientSocket.getInputStream(), "UTF-8"));
             PrintWriter out = new PrintWriter(
                new OutputStreamWriter(clientSocket.getOutputStream(), "UTF-8"), true)) {

            String inputLine;
            // 持续读取客户端命令
            while ((inputLine = in.readLine()) != null) {
                String trimmed = inputLine.trim();
                if (trimmed.isEmpty()) continue;

                System.out.println("[Server] 收到命令 [" + clientAddress + "]: " + trimmed);

                // 处理复制命令（来自 Master 的转发）
                if (trimmed.startsWith("REPLICATE:")) {
                    String replicationResult = handleReplication(trimmed.substring(10));
                    out.println(replicationResult.startsWith("错误") ? "STATUS:ERROR" : "STATUS:OK");
                    out.println(replicationResult.startsWith("错误")
                            ? "MESSAGE:" + replicationResult : "DATA:REPLICATED");
                    out.println();
                    continue;
                }

                if (RestDispatcher.isRestRequest(trimmed)) {
                    try {
                        RestDispatcher.Request request = RestDispatcher.parse(trimmed);
                        String switched = storageManager.useCollection(request.collection());
                        if (switched.startsWith("错误")) {
                            out.println("STATUS:ERROR");
                            out.println("MESSAGE:" + switched);
                            out.println();
                            continue;
                        }
                        trimmed = request.command();
                    } catch (IllegalArgumentException e) {
                        out.println("STATUS:ERROR");
                        out.println("MESSAGE:" + e.getMessage());
                        out.println();
                        continue;
                    }
                }

                if (slaveNode && isWriteCommand(trimmed)) {
                    out.println("STATUS:ERROR");
                    out.println("MESSAGE:Slave 节点为只读备份，请连接 Master 写入");
                    out.println();
                    continue;
                }

                // 解析并执行命令
                CommandParser.ParsedCommand parsed = CommandParser.parse(trimmed);
                String result = executor.execute(parsed);

                // 处理特殊标记
                if ("EXIT".equals(result)) {
                    out.println("STATUS:OK");
                    out.println("DATA:再见！");
                    out.println();  // 空行标记响应结束
                    break;  // 退出循环，关闭连接
                }

                if ("SAVE_TRIGGER".equals(result)) {
                    // 手动保存命令：执行 FileManager.save()
                    boolean saved = fileManager.save(storageManager);
                    out.println(saved ? "STATUS:OK" : "STATUS:ERROR");
                    out.println(saved ? "DATA:数据已保存到磁盘" : "MESSAGE:数据保存失败，WAL 日志已保留");
                    out.println();
                    continue;
                }

                if ("CHECKPOINT_TRIGGER".equals(result)) {
                    boolean saved = fileManager.save(storageManager);
                    boolean checkpointed = saved && storageManager.checkpoint();
                    out.println(checkpointed ? "STATUS:OK" : "STATUS:ERROR");
                    out.println(checkpointed ? "DATA:WAL checkpoint 完成"
                            : "MESSAGE:checkpoint 失败：数据或 WAL 未安全落盘，日志已保留");
                    out.println();
                    continue;
                }

                if ("ROTATE_TRIGGER".equals(result)) {
                    boolean rotated = fileManager.rotateNow(storageManager);
                    out.println(rotated ? "STATUS:OK" : "STATUS:ERROR");
                    out.println(rotated ? "DATA:数据快照已归档并使用 GZIP 压缩"
                            : "MESSAGE:数据归档压缩失败，请查看服务器日志");
                    out.println();
                    continue;
                }

                // 写命令转发给 Slave（主从复制）
                if (replicationManager != null && isWriteCommand(trimmed)
                        && !isErrorResult(result)) {
                    replicationManager.replicateToSlaves(
                            storageManager.getCurrentCollectionName(), trimmed);
                }

                // 构造响应并发送
                // 【协议格式】
                // STATUS:OK 或 STATUS:ERROR  （第一行，状态）
                // DATA:xxx 或 MESSAGE:xxx     （第二行起，数据，可多行）
                // 空行                        （响应结束标记）
                if (result != null && !result.isEmpty()) {
                    if (result.startsWith("错误") || result.startsWith("用法") || result.startsWith("执行错误")) {
                        out.println("STATUS:ERROR");
                        out.println("MESSAGE:" + result);
                    } else {
                        out.println("STATUS:OK");
                        out.println("DATA:" + result);
                    }
                } else {
                    out.println("STATUS:OK");
                }
                out.println();  // 空行标记响应结束
            }

        } catch (IOException e) {
            System.err.println("[Server] 客户端连接异常 [" + clientAddress + "]: " + e.getMessage());
        } finally {
            storageManager.clearSession();
            // 关闭连接
            try {
                clientSocket.close();
            } catch (IOException ignored) {}
            System.out.println("[Server] 客户端断开: " + clientAddress);
        }
    }

    /**
     * 处理来自 Master 的复制命令
     * Slave 收到 REPLICATE:put name 张三 后，执行 put name 张三
     */
    private String handleReplication(String payload) {
        String[] parts = payload.split("\t", 2);
        if (parts.length != 2) return "错误：复制协议格式不正确";
        String collection = parts[0];
        String command = parts[1];
        System.out.println("[复制] 执行复制命令: " + command);
        if (!storageManager.getCurrentCollectionName().equals(collection)
                && storageManager.getCollection(collection) != null) {
            storageManager.useCollection(collection);
        }
        CommandParser.ParsedCommand parsed = CommandParser.parse(command);
        return executor.execute(parsed);
    }

    /**
     * 判断是否为写命令（需要复制到 Slave 的命令）
     * 只有写命令需要复制，读命令不需要
     */
    private boolean isWriteCommand(String command) {
        String cmd = command.trim().split("\\s+")[0].toLowerCase();
        return switch (cmd) {
            case "put", "puttyped", "update", "delete",
                 "batchput", "batchupdate", "batchdelete",
                 "putl", "puts", "putm", "createcollection", "dropcollection" -> true;
            default -> false;
        };
    }

    private boolean isErrorResult(String result) {
        return result == null || result.startsWith("错误")
                || result.startsWith("用法") || result.startsWith("执行错误")
                || result.contains("不存在，请先用 put");
    }
}
