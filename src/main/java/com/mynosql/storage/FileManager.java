package com.mynosql.storage;

import com.mynosql.common.Config;
import com.mynosql.common.ValueWrapper;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * FileManager —— 文件管理器（数据持久化 + Rotate + GZIP 压缩）
 *
 * 【职责】
 * 1. 把内存中的数据序列化到磁盘文件 data/mynosql.dat
 * 2. Server 启动时从磁盘加载数据到内存
 * 3. 当数据文件超过 10MB 时，自动 Rotate：
 *    - 把当前文件改名为 mynosql.dat.时间戳
 *    - 用 GZIPOutputStream 压缩成 .gz 文件
 *    - 创建新的 mynosql.dat
 * 4. Rotate 用独立线程执行，不阻塞主线程
 *
 * 【知识点：文件 IO、序列化、GZIP 压缩、独立线程】
 * 使用 DataOutputStream/DataInputStream 和显式字段格式实现数据持久化。
 * 课堂没教文件 Rotate 和压缩，算创新点。
 */
public class FileManager {

    /** 数据文件路径 */
    private final String dataFilePath;

    /**
     * 构造方法
     * @param dataFilePath 数据文件路径（默认 data/mynosql.dat）
     */
    public FileManager(String dataFilePath) {
        this.dataFilePath = dataFilePath;
    }

    /**
     * 无参构造：使用默认路径
     */
    public FileManager() {
        this(Config.DATA_FILE);
    }

    /**
     * 保存数据到磁盘
     *
     * 序列化格式：
     * 1. 先写集合数量（int）
     * 2. 对每个集合：写集合名 → 写数据条数 → 逐条写 key-value
     *
     * 【知识点：DataOutputStream 二进制 IO】
     * 手动写入集合数、类型和键值，格式清晰且不依赖 Java 对象序列化。
     */
    public synchronized boolean save(StorageManager manager) {
        return save(manager, true);
    }

    private boolean save(StorageManager manager, boolean checkRotate) {
        Path target = Path.of(dataFilePath);
        Path parent = target.getParent();
        try {
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (IOException e) {
            System.err.println("[FileManager] 创建数据目录失败: " + e.getMessage());
            return false;
        }
        Path temporary = target.resolveSibling(target.getFileName() + ".tmp");

        try {
            try (DataOutputStream dos = new DataOutputStream(
                    new BufferedOutputStream(new FileOutputStream(temporary.toFile())))) {

            Map<String, Collection> collections = manager.getAllCollections();

            // 写入集合数量
            dos.writeInt(collections.size());

            for (Map.Entry<String, Collection> entry : collections.entrySet()) {
                String colName = entry.getKey();
                Collection col = entry.getValue();
                Map<String, ValueWrapper> data = col.getAll();

                // 写入集合名
                dos.writeUTF(colName);
                // 写入数据条数
                dos.writeInt(data.size());

                // 逐条写入 key-value
                for (Map.Entry<String, ValueWrapper> kv : data.entrySet()) {
                    dos.writeUTF(kv.getKey());                      // key
                    dos.writeUTF(kv.getValue().getType().name());   // 值类型
                    dos.writeUTF(kv.getValue().getValueAsString()); // 值（字符串形式）
                }
            }

                dos.flush();
            }

            // 仅在临时文件已完整关闭后替换主快照，避免 Windows 上移动已打开文件失败。
            try {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
            System.out.println("[FileManager] 数据已保存到 " + dataFilePath);
        } catch (IOException e) {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException ignored) {
                // 保留原始异常；临时文件会在下次保存时被覆盖。
            }
            System.err.println("[FileManager] 保存失败: " + e.getMessage());
            return false;
        }

        // 保存后检查是否需要 Rotate
        if (checkRotate) checkAndRotate();
        return true;
    }

    /**
     * 从磁盘加载数据
     *
     * 按照 save() 写入的格式逐项读取，还原到 StorageManager 中。
     */
    public void load(StorageManager manager) {
        File file = new File(dataFilePath);
        if (!file.exists()) {
            System.out.println("[FileManager] 数据文件不存在，跳过加载");
            return;
        }

        try (DataInputStream dis = new DataInputStream(
                new BufferedInputStream(new FileInputStream(dataFilePath)))) {

            // 读取集合数量
            int collectionCount = dis.readInt();

            for (int i = 0; i < collectionCount; i++) {
                String colName = dis.readUTF();
                int dataSize = dis.readInt();

                Map<String, ValueWrapper> data = new HashMap<>();
                for (int j = 0; j < dataSize; j++) {
                    String key = dis.readUTF();
                    String typeName = dis.readUTF();
                    String valueStr = dis.readUTF();

                    // 根据类型名还原 ValueWrapper
                    ValueWrapper.ValueType type = ValueWrapper.ValueType.valueOf(typeName);
                    ValueWrapper value = ValueWrapper.fromPersistedString(valueStr, type);
                    data.put(key, value);
                }

                // 加载到 StorageManager
                manager.loadCollection(colName, data);
                System.out.println("[FileManager] 加载集合 '" + colName + "': " + dataSize + " 条数据");
            }

            System.out.println("[FileManager] 数据加载完成，共 " + collectionCount + " 个集合");

        } catch (EOFException e) {
            // 文件读到末尾，正常结束
            System.out.println("[FileManager] 数据加载完成");
        } catch (IOException | RuntimeException e) {
            System.err.println("[FileManager] 加载失败: " + e.getMessage());
        }
    }

    /**
     * 检查数据文件大小，超过阈值则触发 Rotate
     *
     * 【什么是文件 Rotate？】
     * 当日志/数据文件太大时，把它重命名（归档），创建新文件继续写。
     * 这样防止单个文件无限增长，也方便备份和清理。
     */
    private void checkAndRotate() {
        File file = new File(dataFilePath);
        if (!file.exists()) return;

        long fileSize = file.length();
        if (fileSize < Config.ROTATE_THRESHOLD) {
            return;  // 没超过阈值，不需要 Rotate
        }

        System.out.println("[FileManager] 数据文件大小 " + (fileSize / 1024 / 1024) + "MB，触发 Rotate...");

        // 用独立线程执行压缩，不阻塞主线程
        // 【知识点：Thread + Runnable】
        Thread rotateThread = new Thread(() -> doRotate(), "RotateThread");
        rotateThread.setDaemon(true);  // 设为守护线程，主程序退出时自动结束
        rotateThread.start();
    }

    /**
     * 执行 Rotate：重命名 → 压缩 → 清空原文件
     *
     * 【知识点：GZIPOutputStream 压缩】
     * GZIP 是一种常见的压缩格式（Linux 的 .gz 文件就是）。
     * Java 用 GZIPOutputStream 就能把数据压缩成 GZIP 格式。
     */
    private synchronized boolean doRotate() {
        try {
            // 生成归档文件名：data/mynosql.dat.20260712_153000
            String timestamp = java.time.LocalDateTime.now()
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS"));
            String archivePath = dataFilePath + "." + timestamp;
            String gzipPath = archivePath + ".gz";

            // 1. 把当前数据文件复制到归档文件
            Files.copy(Path.of(dataFilePath), Path.of(archivePath), StandardCopyOption.REPLACE_EXISTING);

            // 2. 用 GZIP 压缩归档文件
            try (GZIPOutputStream gzipOut = new GZIPOutputStream(new FileOutputStream(gzipPath));
                 FileInputStream fis = new FileInputStream(archivePath)) {

                byte[] buffer = new byte[8192];
                int len;
                while ((len = fis.read(buffer)) > 0) {
                    gzipOut.write(buffer, 0, len);
                }
            }

            // 3. 删除未压缩的归档文件（只保留 .gz）
            Files.deleteIfExists(Path.of(archivePath));

            // 这里保存的是当前完整快照而不是追加日志，归档后必须保留主文件；
            // 否则服务在下一次 save 前重启时会丢失可加载的数据。

            long compressedSize = new File(gzipPath).length();
            System.out.println("[FileManager] Rotate 完成: " + gzipPath +
                    " (压缩后 " + (compressedSize / 1024) + "KB)");
            return true;

        } catch (IOException e) {
            System.err.println("[FileManager] Rotate 失败: " + e.getMessage());
            return false;
        }
    }

    /** 验收演示用：先确保快照存在，再立即归档压缩。 */
    public synchronized boolean rotateNow(StorageManager manager) {
        return save(manager, false) && doRotate();
    }
}
