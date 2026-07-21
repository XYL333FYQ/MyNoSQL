package com.mynosql.server;

import com.mynosql.cluster.ClusterConfig;
import com.mynosql.cluster.ReplicationManager;
import com.mynosql.command.CommandExecutor;
import com.mynosql.common.Config;
import com.mynosql.storage.FileManager;
import com.mynosql.storage.StorageManager;

import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Server —— 服务器主类（程序入口）
 *
 * 【职责】
 * 1. 解析命令行参数（--role / --port）
 * 2. 初始化存储管理器、加载数据
 * 3. 启动 TCP ServerSocket 监听端口
 * 4. 每来一个客户端连接，创建一个 ClientHandler 线程处理
 * 5. 退出时保存数据、关闭资源
 *
 * 【知识点：ServerSocket、多线程、线程池、关闭钩子】
 *
 * 启动方式：
 *   Master: java -cp out com.mynosql.server.Server --role master --port 9527
 *   Slave:  java -cp out com.mynosql.server.Server --role slave --port 9528 --master localhost:9527
 */
public class Server {

    /** 服务器角色：master 或 slave */
    private String role = "master";

    /** 监听端口 */
    private int port = Config.DEFAULT_PORT;

    /** Master 地址（Slave 模式下需要） */
    private String masterAddress = null;

    /** 集群配置路径。 */
    private String clusterConfigPath = Config.CLUSTER_CONF;

    /** 存储管理器 */
    private StorageManager storageManager;

    /** 文件管理器 */
    private FileManager fileManager;

    /** 命令执行器 */
    private CommandExecutor commandExecutor;

    /** 复制管理器（Master 模式下使用） */
    private ReplicationManager replicationManager;

    /**
     * 线程池：管理客户端连接线程
     * 【知识点：ExecutorService 线程池】
     * 用线程池比手动 new Thread 更专业：
     * - 线程复用，减少创建销毁开销
     * - 可以控制最大并发数
     * - 自动管理线程生命周期
     */
    private ExecutorService threadPool;

    private final AtomicBoolean shuttingDown = new AtomicBoolean();

    /**
     * 解析命令行参数
     * --role master/slave
     * --port 端口号
     * --master host:port（slave 模式需要）
     */
    private void parseArgs(String[] args) {
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--role" -> {
                    if (i + 1 < args.length) role = args[++i];
                }
                case "--port" -> {
                    if (i + 1 < args.length) port = Integer.parseInt(args[++i]);
                }
                case "--master" -> {
                    if (i + 1 < args.length) masterAddress = args[++i];
                }
                case "--config" -> {
                    if (i + 1 < args.length) clusterConfigPath = args[++i];
                }
            }
        }
    }

    /**
     * 初始化所有组件
     */
    private void init() {
        System.out.println("╔══════════════════════════════════════════╗");
        System.out.println("║         MyNoSQL 数据库服务器             ║");
        System.out.println("╚══════════════════════════════════════════╝");
        System.out.println("[Server] 角色: " + role.toUpperCase());
        System.out.println("[Server] 端口: " + port);

        // 1. 获取 StorageManager 单例
        storageManager = StorageManager.getInstance();

        // 2. 初始化 FileManager，从磁盘加载数据
        fileManager = new FileManager();
        fileManager.load(storageManager);
        storageManager.initializeAfterSnapshotLoad();

        // 3. 创建命令执行器
        commandExecutor = new CommandExecutor(storageManager);

        // 4. 初始化集群配置
        if ("master".equalsIgnoreCase(role)) {
            replicationManager = new ReplicationManager();
            ClusterConfig clusterConfig = new ClusterConfig();
            // 尝试从配置文件加载
            clusterConfig.loadFromFile(clusterConfigPath);
            replicationManager.loadFromConfig(clusterConfig);
            System.out.println("[Server] Master 模式，已注册 " + replicationManager.getSlaveCount() + " 个 Slave");
        } else {
            System.out.println("[Server] Slave 模式，Master 地址: " + masterAddress);
        }

        // 5. 创建线程池
        threadPool = Executors.newFixedThreadPool(Config.MAX_CLIENTS);

        // 6. 注册关闭钩子：JVM 退出时自动保存数据
        // 【知识点：Runtime.addShutdownHook 关闭钩子】
        // 关闭钩子在 JVM 正常退出时执行（Ctrl+C 也会触发）
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("\n[Server] 正在关闭...");
            shutdown();
        }, "ShutdownHook"));
    }

    /**
     * 启动服务器（主循环）
     *
     * 【知识点：ServerSocket 监听端口】
     * ServerSocket 监听指定端口，等待客户端连接。
     * accept() 是阻塞方法：没有连接时会等待，有连接时返回一个 Socket 对象。
     * 每个 Socket 交给一个 ClientHandler 线程去处理，主线程继续等下一个连接。
     */
    private void start() {
        try (ServerSocket serverSocket = new ServerSocket(port)) {
            System.out.println("[Server] 服务器已启动，监听端口 " + port);
            System.out.println("[Server] 等待客户端连接...\n");

            // 主循环：持续接受客户端连接
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    // accept() 阻塞等待连接
                    Socket clientSocket = serverSocket.accept();

                    // 创建客户端处理线程
                    ClientHandler handler = new ClientHandler(
                            clientSocket, commandExecutor, fileManager, storageManager,
                            "slave".equalsIgnoreCase(role));

                    // 如果是 Master，给 handler 设置复制管理器
                    if (replicationManager != null) {
                        handler.setReplicationManager(replicationManager);
                    }

                    // 提交到线程池执行
                    threadPool.submit(handler);

                } catch (IOException e) {
                    System.err.println("[Server] 接受连接失败: " + e.getMessage());
                }
            }

        } catch (IOException e) {
            System.err.println("[Server] 启动失败（端口 " + port + " 可能被占用）: " + e.getMessage());
            System.exit(1);
        }
    }

    /**
     * 关闭服务器（释放所有资源）
     */
    private void shutdown() {
        if (!shuttingDown.compareAndSet(false, true)) return;
        // 保存数据到磁盘
        if (fileManager != null && storageManager != null
                && fileManager.save(storageManager)) {
            if (!storageManager.checkpoint()) {
                System.err.println("[Server] 关闭时清理 WAL 失败，快照已保存");
            }
        }

        // 关闭 WAL
        if (storageManager != null) storageManager.shutdown();

        // 关闭复制管理器
        if (replicationManager != null) {
            replicationManager.shutdown();
        }

        // 关闭线程池
        if (threadPool != null) {
            threadPool.shutdown();
        }

        System.out.println("[Server] 服务器已关闭");
    }

    /**
     * 程序入口
     *
     * 启动方式：
     *   java com.mynosql.server.Server
     *   java com.mynosql.server.Server --role master --port 9527
     *   java com.mynosql.server.Server --role slave --port 9528 --master localhost:9527
     */
    public static void main(String[] args) {
        Server server = new Server();
        server.parseArgs(args);
        server.init();
        server.start();
    }
}
