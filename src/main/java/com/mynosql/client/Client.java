package com.mynosql.client;

import com.mynosql.common.Response;

import java.io.*;
import java.net.Socket;
import java.util.Scanner;

/**
 * Client —— 交互式命令行客户端
 *
 * 【职责】
 * 连接到 MyNoSQL Server，提供交互式命令行界面（REPL）。
 * 用户输入命令 → 发送给 Server → 接收并显示结果。
 *
 * 【使用方式】
 *   java com.mynosql.client.Client [host] [port]
 *   默认连接 localhost:9527
 *
 * 【知识点：Socket 客户端、Scanner、BufferedReader/PrintWriter】
 */
public class Client {

    /** 服务器地址 */
    private final String host;

    /** 服务器端口 */
    private final int port;

    /** Socket 连接 */
    private Socket socket;

    /** 用于接收服务器响应 */
    private BufferedReader in;

    /** 用于发送命令给服务器 */
    private PrintWriter out;

    /**
     * 构造方法
     * @param host 服务器地址
     * @param port 服务器端口
     */
    public Client(String host, int port) {
        this.host = host;
        this.port = port;
    }

    /**
     * 连接到服务器
     */
    public boolean connect() {
        try {
            socket = new Socket(host, port);
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), "UTF-8"));
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), "UTF-8"), true);
            return true;
        } catch (IOException e) {
            System.err.println("无法连接到 " + host + ":" + port + " — " + e.getMessage());
            return false;
        }
    }

    /**
     * 发送命令并接收响应
     * @param command 命令字符串
     * @return 服务器响应的 Response 对象
     */
    public Response sendCommand(String command) {
        try {
            // 发送命令
            out.println(command);

            // 读取响应（可能多行，STATUS 行 + DATA/MESSAGE 行）
            StringBuilder responseBuilder = new StringBuilder();
            String line;
            while ((line = in.readLine()) != null) {
                responseBuilder.append(line).append("\n");
                // 如果已经读到 STATUS 行，检查是否需要继续读
                if (line.startsWith("STATUS:")) {
                    // 继续读下一行（DATA 或 MESSAGE）
                    // 用 ready() 检查是否有更多数据，短暂等待
                    Thread.sleep(10);
                    if (!in.ready()) break;
                } else {
                    break;
                }
            }

            return Response.fromProtocolString(responseBuilder.toString().trim());

        } catch (IOException e) {
            return Response.error("通信错误: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Response.error("中断");
        }
    }

    /**
     * 运行交互式命令行（REPL）
     *
     * 【什么是 REPL？】
     * REPL = Read-Eval-Print Loop（读取-求值-输出-循环）
     * 就是"读用户输入 → 解析执行 → 输出结果 → 循环"的过程。
     * 命令行工具（如 MySQL 客户端、Redis CLI）都是 REPL。
     */
    public void run() {
        if (!connect()) return;

        Scanner scanner = new Scanner(System.in, "UTF-8");

        // 打印欢迎信息
        printBanner();

        // REPL 主循环
        while (true) {
            System.out.print("mynosql> ");
            if (!scanner.hasNextLine()) break;

            String input = scanner.nextLine().trim();
            if (input.isEmpty()) continue;

            // 发送命令到服务器
            Response response = sendCommand(input);

            // 显示结果
            if (response.isOk()) {
                if (response.getData() != null) {
                    System.out.println(response.getData());
                } else {
                    System.out.println("OK");
                }
            } else {
                System.out.println("[错误] " + response.getMessage());
            }

            // 检查是否退出
            if ("exit".equalsIgnoreCase(input) || "quit".equalsIgnoreCase(input)) {
                break;
            }
        }

        close();
        scanner.close();
        System.out.println("已断开连接");
    }

    /**
     * 执行脚本文件（Shell 模式）
     * 脚本里每行一条命令，顺序执行
     *
     * @param scriptFile 脚本文件路径
     */
    public void runScript(String scriptFile) {
        if (!connect()) return;

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(scriptFile), "UTF-8"))) {

            String line;
            int lineNum = 0;
            while ((line = reader.readLine()) != null) {
                lineNum++;
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;  // 跳过空行和注释

                System.out.print("mynosql> " + line + "\n→ ");
                Response response = sendCommand(line);

                if (response.isOk()) {
                    System.out.println(response.getData() != null ? response.getData() : "OK");
                } else {
                    System.out.println("[错误] " + response.getMessage());
                }
            }

            System.out.println("\n脚本执行完成，共 " + lineNum + " 行");

        } catch (IOException e) {
            System.err.println("读取脚本失败: " + e.getMessage());
        }

        close();
    }

    /** 关闭连接 */
    public void close() {
        try {
            if (socket != null && !socket.isClosed()) {
                out.println("exit");
                socket.close();
            }
        } catch (IOException ignored) {}
    }

    /** 打印欢迎信息 */
    private void printBanner() {
        System.out.println("╔══════════════════════════════════════════╗");
        System.out.println("║       MyNoSQL 命令行客户端               ║");
        System.out.println("║   连接到 " + host + ":" + port + "              ║");
        System.out.println("║   输入 help 查看命令列表                 ║");
        System.out.println("║   输入 exit 退出                         ║");
        System.out.println("╚══════════════════════════════════════════╝");
    }

    /**
     * 程序入口
     *
     * 用法：
     *   java com.mynosql.client.Client                    → 连接 localhost:9527
     *   java com.mynosql.client.Client localhost 9527     → 指定地址
     *   java com.mynosql.client.Client script.txt         → 执行脚本
     */
    public static void main(String[] args) {
        String host = "localhost";
        int port = 9527;
        String scriptFile = null;

        // 解析参数
        if (args.length == 1) {
            // 一个参数：可能是脚本文件，也可能是 host
            if (new File(args[0]).exists()) {
                scriptFile = args[0];
            } else {
                host = args[0];
            }
        } else if (args.length == 2) {
            host = args[0];
            try {
                port = Integer.parseInt(args[1]);
            } catch (NumberFormatException e) {
                // 第二个参数可能是脚本文件
                scriptFile = args[1];
            }
        }

        Client client = new Client(host, port);

        if (scriptFile != null) {
            client.runScript(scriptFile);  // 脚本模式
        } else {
            client.run();  // 交互模式
        }
    }
}
