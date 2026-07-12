package com.mynosql.cluster;

import com.mynosql.common.Config;

import java.io.*;
import java.util.*;

/**
 * ClusterConfig —— 集群配置解析器
 *
 * 【职责】
 * 解析 cluster.conf 配置文件，获取 Master 和 Slave 的地址信息。
 *
 * 配置文件格式：
 *   master=localhost:9527
 *   slave1=localhost:9528
 *   slave2=localhost:9529
 *
 * 【知识点：文件读取、Properties、字符串解析】
 */
public class ClusterConfig {

    /** Master 地址（host:port） */
    private String masterAddress;

    /** Master 端口 */
    private int masterPort = Config.DEFAULT_PORT;

    /** Slave 列表：每个元素是 [host, port] */
    private final List<String[]> slaves = new ArrayList<>();

    /**
     * 从配置文件加载集群配置
     * @param filePath 配置文件路径
     */
    public void loadFromFile(String filePath) {
        File file = new File(filePath);
        if (!file.exists()) {
            System.out.println("[ClusterConfig] 配置文件不存在: " + filePath + "，使用默认配置");
            return;
        }

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                // 跳过空行和注释
                if (line.isEmpty() || line.startsWith("#")) continue;

                // 解析 key=value
                if (line.contains("=")) {
                    String[] parts = line.split("=", 2);
                    String key = parts[0].trim();
                    String value = parts[1].trim();

                    if ("master".equals(key)) {
                        masterAddress = value;
                        String[] hp = parseHostPort(value);
                        masterPort = Integer.parseInt(hp[1]);
                    } else if (key.startsWith("slave")) {
                        slaves.add(parseHostPort(value));
                    }
                }
            }
            System.out.println("[ClusterConfig] 加载配置: Master=" + masterAddress +
                    ", Slave 数量=" + slaves.size());
        } catch (IOException e) {
            System.err.println("[ClusterConfig] 读取配置失败: " + e.getMessage());
        }
    }

    /**
     * 解析 host:port 格式
     * @return [host, port]
     */
    private String[] parseHostPort(String address) {
        String[] parts = address.split(":");
        if (parts.length != 2) {
            throw new IllegalArgumentException("地址格式错误: " + address + "，应为 host:port");
        }
        return new String[]{parts[0].trim(), parts[1].trim()};
    }

    /**
     * 从命令行参数加载配置
     * 用法：--role master --port 9527
     *       --role slave --port 9528 --master localhost:9527
     */
    public void loadFromArgs(String[] args) {
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--role" -> {
                    // 下一个参数是角色
                }
                case "--port" -> {
                    if (i + 1 < args.length) {
                        masterPort = Integer.parseInt(args[++i]);
                    }
                }
                case "--master" -> {
                    if (i + 1 < args.length) {
                        masterAddress = args[++i];
                    }
                }
            }
        }
    }

    // ========== getter ==========

    public String getMasterAddress() { return masterAddress; }
    public int getMasterPort() { return masterPort; }
    public List<String[]> getSlaves() { return slaves; }

    /** 获取 Master 的 host 部分 */
    public String getMasterHost() {
        if (masterAddress == null) return "localhost";
        return masterAddress.split(":")[0];
    }

    /** 是否有集群配置 */
    public boolean hasClusterConfig() {
        return masterAddress != null || !slaves.isEmpty();
    }
}
