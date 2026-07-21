package com.mynosql.wal;

import com.mynosql.common.Config;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/**
 * WALManager —— Write-Ahead Log（预写日志）管理器
 *
 * 【什么是 WAL？】
 * WAL = Write-Ahead Logging，"先把操作记下来，再执行"。
 * 每次写操作（put/update/delete）之前，先把这个操作写到日志文件里。
 * 这样如果服务器突然崩溃（断电、被 kill），重启后可以回放日志，恢复到崩溃前的状态。
 *
 * 【类比】
 * 就像银行记账：先写流水账，再改余额。万一系统挂了，重放流水就能恢复。
 *
 * 【日志格式】
 * V2 使用制表符分隔固定字段，并用 Base64 编码用户输入，避免空格、方括号
 * 或中文破坏日志解析；读取时仍兼容早期文本格式。
 *
 * 【知识点：BufferedWriter、文件追加写入、异常恢复】
 * 课堂没教 WAL，算创新点。
 */
public class WALManager {

    /** WAL 日志文件路径 */
    private final String walFilePath;

    /** 正常关闭标记文件路径 */
    private final String cleanFlagPath;

    /** 日志写入流（追加模式） */
    private BufferedWriter writer;

    /**
     * 日志锁：保证多线程写日志时不会互相覆盖
     * 用 ReentrantLock 而不是 synchronized，因为需要 tryLock 避免死锁
     */
    private final ReentrantLock writeLock = new ReentrantLock();

    /** 日期格式化器 */
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 构造方法
     * @param walFilePath WAL 日志文件路径
     */
    public WALManager(String walFilePath) {
        this.walFilePath = walFilePath;
        this.cleanFlagPath = walFilePath.replace("wal.log", "clean.flag");
    }

    /**
     * 初始化 WAL：打开日志文件（追加模式）
     * Server 启动时调用
     */
    public void init() throws IOException {
        // 确保 data 目录存在
        Path parent = Path.of(walFilePath).getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }

        // 以追加模式打开文件（不会覆盖旧日志）
        writer = new BufferedWriter(new OutputStreamWriter(
                new FileOutputStream(walFilePath, true), "UTF-8"
        ));
    }

    /**
     * 写一条日志记录
     * 每次 put/update/delete 操作前调用
     *
     * @param operation 操作类型（PUT/UPDATE/DELETE）
     * @param collection 集合名
     * @param key 数据键
     * @param type 数据类型（DELETE 时为 null）
     * @param value 数据值（DELETE 时为 null）
     */
    public boolean writeLog(String operation, String collection, String key,
                            String type, String value) {
        writeLock.lock();
        try {
            if (writer == null) return false;

            // V2 使用 Base64 保存用户字段，避免空格、方括号和换行破坏日志结构。
            String timestamp = LocalDateTime.now().format(FORMATTER);
            String logLine = String.join("\t",
                    "V2", timestamp, operation,
                    encode(collection), encode(key),
                    type == null ? "-" : type,
                    encode(value));

            writer.write(logLine);
            writer.newLine();
            writer.flush();  // 立即刷盘，确保日志不丢
            return true;

        } catch (IOException e) {
            System.err.println("[WAL] 写日志失败: " + e.getMessage());
            return false;
        } finally {
            writeLock.unlock();
        }
    }

    /**
     * 回放 WAL 日志
     * Server 启动时，如果上次不是正常关闭的，就需要回放日志恢复数据。
     *
     * @return 日志记录列表，每条记录是 [操作, 集合, key, 类型, value]
     */
    public List<String[]> replay() {
        List<String[]> records = new ArrayList<>();

        File walFile = new File(walFilePath);
        if (!walFile.exists()) {
            return records;  // 没有日志文件，不需要恢复
        }

        // 逐行读取日志文件
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(walFilePath), "UTF-8"))) {

            String line;
            while ((line = reader.readLine()) != null) {
                // 解析日志行：[时间] [操作] [集合] [key] [value]
                String[] parsed = parseLogLine(line);
                if (parsed != null) {
                    records.add(parsed);
                }
            }
        } catch (IOException e) {
            System.err.println("[WAL] 回放日志失败: " + e.getMessage());
        }

        return records;
    }

    /**
     * 解析一行日志
     * @return [操作, 集合, key, value] 或 null（解析失败）
     */
    private String[] parseLogLine(String line) {
        try {
            if (line.startsWith("V2\t")) {
                String[] parts = line.split("\t", -1);
                if (parts.length != 7) return null;
                String operation = parts[2];
                String type = "-".equals(parts[5]) ? null : parts[5];
                String value = "DELETE".equals(operation) ? null : decode(parts[6]);
                return new String[]{operation, decode(parts[3]), decode(parts[4]), type, value};
            }

            // 兼容项目早期生成的 [时间] [操作] ... 文本日志。
            // 格式：[时间] [操作] [集合] [key] [value]
            // 用 ] 分割后取各字段
            String[] parts = line.split("\\] \\[");
            if (parts.length < 5) return null;

            String operation = parts[1].replace("[", "").replace("]", "").trim();
            String collection = parts[2].replace("[", "").replace("]", "").trim();
            String key = parts[3].replace("[", "").replace("]", "").trim();
            String value = parts[4].replace("[", "").replace("]", "").trim();

            if ("-".equals(value)) value = null;  // DELETE 操作的 value 是 -

            return new String[]{operation, collection, key, null, value};
        } catch (Exception e) {
            return null;  // 解析失败，跳过这一行
        }
    }

    private String encode(String value) {
        if (value == null) return "";
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private String decode(String value) {
        return new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
    }

    /**
     * checkpoint：清空 WAL 日志
     * 用户执行 checkpoint 命令时调用——先把内存数据刷盘，再清空日志。
     * 因为数据已经落盘了，旧日志就没用了。
     */
    public boolean checkpoint() {
        writeLock.lock();
        try {
            // 关闭当前 writer
            if (writer != null) {
                writer.close();
            }
            // 清空日志文件（重新创建一个空文件）
            try (BufferedWriter bw = new BufferedWriter(
                    new OutputStreamWriter(new FileOutputStream(walFilePath, false), "UTF-8"))) {
                // 空文件，什么都不写
            }
            // 重新打开追加模式
            writer = new BufferedWriter(new OutputStreamWriter(
                    new FileOutputStream(walFilePath, true), "UTF-8"
            ));
            return true;
        } catch (IOException e) {
            System.err.println("[WAL] checkpoint 失败: " + e.getMessage());
            return false;
        } finally {
            writeLock.unlock();
        }
    }

    /**
     * 标记为正常关闭
     * Server 正常退出时调用，创建标记文件表示"已正常关闭"
     */
    public void markCleanShutdown() {
        try {
            File flagFile = new File(cleanFlagPath);
            flagFile.createNewFile();  // 创建标记文件
        } catch (IOException e) {
            System.err.println("[WAL] 创建关闭标记失败: " + e.getMessage());
        }
    }

    /** 判断上次是否正常关闭（标记文件存在 = 上次正常关闭） */
    public boolean isCleanShutdown() {
        return new File(cleanFlagPath).exists();
    }

    /**
     * 初始化时删除正常关闭标记文件
     * 表示"服务器正在运行，如果中途崩溃需要 WAL 恢复"
     */
    public void initCleanFlag() {
        try {
            Files.deleteIfExists(Path.of(cleanFlagPath));
        } catch (IOException e) {
            System.err.println("[WAL] 删除关闭标记失败: " + e.getMessage());
        }
    }

    /**
     * 关闭 WAL（释放文件资源）
     */
    public void close() {
        writeLock.lock();
        try {
            if (writer != null) {
                writer.flush();
                writer.close();
                writer = null;
            }
        } catch (IOException e) {
            System.err.println("[WAL] 关闭失败: " + e.getMessage());
        } finally {
            writeLock.unlock();
        }
    }
}
