package com.mynosql.common;

import java.io.Serializable;

/**
 * Config —— 全局配置类
 *
 * 把所有可配置的参数集中到一个地方，方便修改。
 * 用 static final 常量，也可以改成从配置文件读取。
 *
 * 【知识点：常量、文件路径、端口配置】
 */
public class Config implements Serializable {

    private static final long serialVersionUID = 1L;

    // ========== 服务器配置 ==========

    /** 默认服务器端口 */
    public static final int DEFAULT_PORT = 9527;

    /** 最大同时连接客户端数 */
    public static final int MAX_CLIENTS = 50;

    // ========== 存储配置 ==========

    /** 数据文件目录，可通过 -Dmynosql.data.dir=... 覆盖。 */
    public static final String DATA_DIR = System.getProperty("mynosql.data.dir", "data");

    /** 主数据文件名 */
    public static final String DATA_FILE = DATA_DIR + "/mynosql.dat";

    /** WAL 日志文件路径 */
    public static final String WAL_FILE = DATA_DIR + "/wal.log";

    /** 默认集合名称 */
    public static final String DEFAULT_COLLECTION = "default";

    // ========== 缓存配置 ==========

    /** LRU 缓存默认容量 */
    public static final int DEFAULT_CACHE_SIZE = 1000;

    // ========== 文件 Rotate 配置 ==========

    /** 数据文件触发 Rotate 的大小阈值（10MB） */
    public static final long ROTATE_THRESHOLD = Long.getLong(
            "mynosql.rotate.threshold", 10L * 1024 * 1024);

    /** 压缩文件后缀 */
    public static final String GZIP_SUFFIX = ".gz";

    // ========== 集群配置 ==========

    /** 集群配置文件路径 */
    public static final String CLUSTER_CONF = System.getProperty(
            "mynosql.cluster.config", "cluster.conf");

    /** 复制超时时间（毫秒） */
    public static final int REPLICATION_TIMEOUT = 5000;
}
