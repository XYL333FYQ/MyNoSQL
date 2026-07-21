package com.mynosql.cluster;

import com.mynosql.common.Config;

import java.io.*;
import java.net.Socket;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * ReplicationManager —— 主从复制管理器
 *
 * 【集群模式说明】
 * 采用"主写主读，从仅作备份"方案：
 * - Master 负责所有读写操作
 * - Slave 只接收 Master 转发的写命令，保持数据同步
 * - Slave 不直接服务客户端（只作备份）
 *
 * 【复制流程】
 * 1. Client 发写命令给 Master
 * 2. Master 执行写操作
 * 3. Master 把同样的命令转发给所有 Slave
 * 4. Slave 收到后执行同样的写操作
 *
 * 【知识点：Socket 网络通信、线程池、异步复制】
 * 转发操作用线程池异步执行，不阻塞 Master 的主线程响应。
 */
public class ReplicationManager {

    /** Slave 节点列表（每个元素是 [host, port]） */
    private final List<String[]> slaves = new ArrayList<>();

    /**
     * 线程池：用于并发向多个 Slave 发送复制命令
     * 【知识点：ExecutorService 线程池】
     * 单线程执行器既保持异步，又保证同一批写操作按提交顺序复制。
     */
    private final ExecutorService replicationPool = Executors.newSingleThreadExecutor();

    /**
     * 添加 Slave 节点
     * @param host Slave 的主机地址
     * @param port Slave 的端口
     */
    public void addSlave(String host, int port) {
        slaves.add(new String[]{host, String.valueOf(port)});
        System.out.println("[复制] 已注册 Slave: " + host + ":" + port);
    }

    /**
     * 从集群配置加载 Slave 列表
     */
    public void loadFromConfig(ClusterConfig config) {
        for (String[] slave : config.getSlaves()) {
            addSlave(slave[0], Integer.parseInt(slave[1]));
        }
    }

    /**
     * 向所有 Slave 转发写命令（异步执行）
     *
     * Master 每次收到写命令（put/update/delete/batchPut 等）后调用。
     * 用线程池并发发送，不阻塞主流程。
     *
     * @param command 原始命令字符串（如 "put name 张三"）
     */
    public void replicateToSlaves(String collection, String command) {
        if (slaves.isEmpty()) return;  // 没有配置 Slave，跳过

        // 遍历所有 Slave，用线程池异步发送
        for (String[] slave : slaves) {
            replicationPool.submit(() -> sendToSlave(
                    slave[0], Integer.parseInt(slave[1]), collection, command));
        }
    }

    /**
     * 向单个 Slave 发送命令
     *
     * 【知识点：Socket 客户端通信】
     * 1. 创建 Socket 连接到 Slave
     * 2. 通过 PrintWriter 发送命令
     * 3. 关闭连接
     */
    private void sendToSlave(String host, int port, String collection, String command) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), Config.REPLICATION_TIMEOUT);
            socket.setSoTimeout(Config.REPLICATION_TIMEOUT);
            try (BufferedReader in = new BufferedReader(
                         new InputStreamReader(socket.getInputStream(), "UTF-8"));
             PrintWriter out = new PrintWriter(
                     new OutputStreamWriter(socket.getOutputStream(), "UTF-8"), true)) {

                // 每次复制连接都携带 Collection 上下文，避免写入 Slave 的 default。
                out.println("REPLICATE:" + collection + "\t" + command);
                String status = in.readLine();
                if (!"STATUS:OK".equals(status)) {
                    throw new IOException("Slave 返回异常: " + status);
                }
            }

        } catch (IOException e) {
            System.err.println("[复制] 发送到 Slave " + host + ":" + port + " 失败: " + e.getMessage());
        }
    }

    /**
     * 关闭复制管理器（释放线程池资源）
     */
    public void shutdown() {
        replicationPool.shutdown();
        System.out.println("[复制] ReplicationManager 已关闭");
    }

    /** 获取 Slave 数量 */
    public int getSlaveCount() { return slaves.size(); }
}
