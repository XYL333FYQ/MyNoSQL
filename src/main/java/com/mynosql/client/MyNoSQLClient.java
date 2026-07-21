package com.mynosql.client;

import com.mynosql.common.Response;

import java.io.*;
import java.net.Socket;
import java.util.Map;

/**
 * MyNoSQLClient —— Java API 客户端（Jar 包接口）
 *
 * 【用途】
 * 其他 Java 程序可以直接用这个类操作 MyNoSQL 数据库：
 *
 *   MyNoSQLClient client = new MyNoSQLClient("localhost", 9527);
 *   client.put("name", "张三");
 *   String val = client.get("name");
 *   client.close();
 *
 * 【知识点：Socket 客户端编程、封装】
 * 把底层的 Socket 通信细节封装起来，对外提供简洁的 API。
 * 这就是"封装"的价值：使用者不需要知道底层怎么通信，只需要调用方法。
 */
public class MyNoSQLClient implements AutoCloseable {

    /** Socket 连接 */
    private Socket socket;

    /** 输入流（读取服务器响应） */
    private BufferedReader in;

    /** 输出流（发送命令） */
    private PrintWriter out;

    /** 服务器地址 */
    private final String host;

    /** 服务器端口 */
    private final int port;

    /** 是否已连接 */
    private boolean connected = false;

    /**
     * 构造方法（自动连接）
     *
     * @param host 服务器地址
     * @param port 服务器端口
     * @throws IOException 连接失败时抛出
     */
    public MyNoSQLClient(String host, int port) throws IOException {
        this.host = host;
        this.port = port;
        connect();
    }

    /**
     * 建立连接
     */
    private void connect() throws IOException {
        socket = new Socket(host, port);
        in = new BufferedReader(new InputStreamReader(socket.getInputStream(), "UTF-8"));
        out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), "UTF-8"), true);
        connected = true;
    }

    /**
     * 发送命令并获取响应文本
     */
    public String execute(String command) throws IOException {
        if (!connected) throw new IOException("未连接到服务器");

        out.println(command);

        // 读取响应：第一行 STATUS，后续行 DATA/MESSAGE，空行结束
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = in.readLine()) != null) {
            if (line.isEmpty()) break;
            sb.append(line).append("\n");
        }

        Response response = Response.fromProtocolString(sb.toString().trim());
        if (response.isOk()) {
            return response.getData();
        } else {
            throw new IOException("服务器错误: " + response.getMessage());
        }
    }

    // ========== 公开 API 方法 ==========

    /**
     * 存入数据
     * @param key   键
     * @param value 值（自动转字符串）
     */
    public void put(String key, String value) throws IOException {
        execute("put " + token(key, "key") + " " + value);
    }

    public void putTyped(String key, String type, String value) throws IOException {
        execute("putTyped " + token(key, "key") + " " + token(type, "type") + " " + value);
    }

    /**
     * 获取数据
     * @param key 键
     * @return 值的字符串形式，不存在返回 null
     */
    public String get(String key) throws IOException {
        String result = execute("get " + token(key, "key"));
        if (result == null || result.contains("不存在")) return null;
        // 解析 "key = value" 格式
        int eq = result.indexOf(" = ");
        return eq >= 0 ? result.substring(eq + 3) : result;
    }

    /**
     * 删除数据
     * @return 是否删除成功
     */
    public boolean delete(String key) throws IOException {
        String result = execute("delete " + token(key, "key"));
        return result != null && !result.contains("不存在");
    }

    /**
     * 更新数据
     */
    public boolean update(String key, String newValue) throws IOException {
        String result = execute("update " + token(key, "key") + " " + newValue);
        return result != null && !result.contains("不存在");
    }

    /**
     * 判断 key 是否存在
     */
    public boolean exists(String key) throws IOException {
        String result = execute("exists " + token(key, "key"));
        return result != null && result.startsWith("true");
    }

    /**
     * 创建集合
     */
    public void createCollection(String name) throws IOException {
        execute("createCollection " + token(name, "collection"));
    }

    /**
     * 切换集合
     */
    public void use(String collectionName) throws IOException {
        execute("use " + token(collectionName, "collection"));
    }

    /**
     * 获取数据库信息
     */
    public String info() throws IOException {
        return execute("info");
    }

    public void dropCollection(String name) throws IOException {
        execute("dropCollection " + token(name, "collection"));
    }

    public String showCollections() throws IOException {
        return execute("showCollections");
    }

    public String scan() throws IOException {
        return execute("scan");
    }

    public void addToList(String key, String element) throws IOException {
        execute("putL " + token(key, "key") + " " + element);
    }

    public void addToSet(String key, String element) throws IOException {
        execute("putS " + token(key, "key") + " " + element);
    }

    public void putMapEntry(String key, String mapKey, String mapValue) throws IOException {
        execute("putM " + token(key, "key") + " " + token(mapKey, "mapKey") + " " + mapValue);
    }

    public void batchPut(Map<String, ?> values) throws IOException {
        StringBuilder command = new StringBuilder("batchPut");
        for (Map.Entry<String, ?> entry : values.entrySet()) {
            command.append(' ').append(token(entry.getKey(), "key"))
                    .append(' ').append(String.valueOf(entry.getValue()));
        }
        execute(command.toString());
    }

    public void createValueIndex(String name) throws IOException {
        execute("createIndex " + token(name, "index"));
    }

    public String findByIndex(String name, String value) throws IOException {
        return execute("findByIndex " + token(name, "index") + " " + value);
    }

    public String cacheStats() throws IOException {
        return execute("cacheStats");
    }

    public void save() throws IOException {
        execute("save");
    }

    public void checkpoint() throws IOException {
        execute("checkpoint");
    }

    private String token(String value, String label) {
        if (value == null || value.isBlank() || value.matches(".*\\s+.*")) {
            throw new IllegalArgumentException(label + " 不能为空或包含空白字符");
        }
        return value;
    }

    /**
     * 关闭连接
     * 实现了 AutoCloseable，可以用 try-with-resources 自动关闭
     */
    @Override
    public void close() {
        try {
            if (connected) {
                execute("exit");
            }
        } catch (IOException ignored) {}
        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (IOException ignored) {}
        connected = false;
    }
}
