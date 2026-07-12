package com.mynosql.gui;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.net.Socket;

/**
 * DatabaseGUI —— Swing 图形界面
 *
 * 【界面布局】
 * ┌──────────────────────────────────────────────────────┐
 * │  菜单栏：连接设置 / 数据导入导出                        │
 * ├──────────┬───────────────────────────────────────────┤
 * │          │  命令输入区 [输入框] [执行]                  │
 * │ Collection├───────────────────────────────────────────┤
 * │  列表    │  结果表格（key-value 表格形式展示）          │
 * │          │                                            │
 * │          │                                            │
 * ├──────────┴───────────────────────────────────────────┤
 * │  状态栏：连接状态 | 缓存命中率                          │
 * └──────────────────────────────────────────────────────┘
 *
 * 【知识点：Swing GUI、JTable、JList、事件监听、布局管理器】
 * Swing 是 Java 自带的 GUI 库（课堂可能简单提过）。
 */
public class DatabaseGUI extends JFrame {

    /** Socket 连接 */
    private Socket socket;
    private BufferedReader in;
    private PrintWriter out;
    private boolean connected = false;

    // ========== 界面组件 ==========

    /** 左侧：Collection 列表 */
    private DefaultListModel<String> collectionListModel;
    private JList<String> collectionList;

    /** 右上：命令输入区 */
    private JTextField commandField;
    private JButton executeButton;

    /** 右下：结果表格 */
    private DefaultTableModel tableModel;
    private JTable resultTable;

    /** 底部：状态栏 */
    private JLabel statusLabel;
    private JLabel cacheLabel;

    /** 连接信息 */
    private String host = "localhost";
    private int port = 9527;

    /**
     * 构造方法：初始化界面
     */
    public DatabaseGUI() {
        super("MyNoSQL 数据库管理器");
        initUI();
    }

    /**
     * 初始化 GUI 界面
     * 【知识点：Swing 布局管理器】
     * - BorderLayout：东南西北中五区域布局（主框架）
     * - GridLayout：网格布局（表格区域）
     * - FlowLayout：流式布局（按钮区域）
     */
    private void initUI() {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(900, 600);
        setLocationRelativeTo(null);  // 居中显示

        // ========== 菜单栏 ==========
        JMenuBar menuBar = new JMenuBar();

        // 连接菜单
        JMenu connectionMenu = new JMenu("连接");
        JMenuItem connectItem = new JMenuItem("连接服务器");
        connectItem.addActionListener(e -> showConnectDialog());
        JMenuItem disconnectItem = new JMenuItem("断开连接");
        disconnectItem.addActionListener(e -> disconnect());
        connectionMenu.add(connectItem);
        connectionMenu.add(disconnectItem);

        // 数据菜单
        JMenu dataMenu = new JMenu("数据");
        JMenuItem exportItem = new JMenuItem("导出数据");
        exportItem.addActionListener(e -> exportData());
        JMenuItem importItem = new JMenuItem("导入数据");
        importItem.addActionListener(e -> importData());
        dataMenu.add(exportItem);
        dataMenu.add(importItem);

        menuBar.add(connectionMenu);
        menuBar.add(dataMenu);
        setJMenuBar(menuBar);

        // ========== 左侧面板：Collection 列表 ==========
        JPanel leftPanel = new JPanel(new BorderLayout());
        leftPanel.setPreferredSize(new Dimension(180, 0));
        leftPanel.setBorder(BorderFactory.createTitledBorder("集合列表"));

        collectionListModel = new DefaultListModel<>();
        collectionListModel.addElement("default");
        collectionList = new JList<>(collectionListModel);
        collectionList.setSelectedIndex(0);
        collectionList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                String selected = collectionList.getSelectedValue();
                if (selected != null) {
                    sendCommand("use " + selected);
                    refreshData();
                }
            }
        });

        // 集合操作按钮
        JPanel colButtonPanel = new JPanel(new GridLayout(1, 2, 2, 2));
        JButton addColBtn = new JButton("新建");
        addColBtn.addActionListener(e -> {
            String name = JOptionPane.showInputDialog(this, "集合名称:", "新建集合", JOptionPane.PLAIN_MESSAGE);
            if (name != null && !name.isBlank()) {
                sendCommand("createCollection " + name.trim());
                refreshCollections();
            }
        });
        JButton delColBtn = new JButton("删除");
        delColBtn.addActionListener(e -> {
            String selected = collectionList.getSelectedValue();
            if (selected != null && !"default".equals(selected)) {
                sendCommand("dropCollection " + selected);
                refreshCollections();
            }
        });
        colButtonPanel.add(addColBtn);
        colButtonPanel.add(delColBtn);

        leftPanel.add(new JScrollPane(collectionList), BorderLayout.CENTER);
        leftPanel.add(colButtonPanel, BorderLayout.SOUTH);

        // ========== 右上面板：命令输入区 ==========
        JPanel topPanel = new JPanel(new BorderLayout(5, 5));
        topPanel.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));

        commandField = new JTextField();
        commandField.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        commandField.addActionListener(e -> executeCommand());  // 回车执行
        commandField.setToolTipText("输入命令后按回车或点击执行按钮");

        executeButton = new JButton("执行");
        executeButton.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        executeButton.setBackground(new Color(66, 133, 244));
        executeButton.setForeground(Color.WHITE);
        executeButton.addActionListener(e -> executeCommand());

        // 快捷命令按钮面板
        JPanel quickPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 0));
        String[] quickCmds = {"keys", "showCollections", "cacheStats", "info", "help"};
        for (String cmd : quickCmds) {
            JButton btn = new JButton(cmd);
            btn.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
            btn.addActionListener(e -> {
                commandField.setText(cmd);
                executeCommand();
            });
            quickPanel.add(btn);
        }

        JPanel inputPanel = new JPanel(new BorderLayout(5, 0));
        inputPanel.add(commandField, BorderLayout.CENTER);
        inputPanel.add(executeButton, BorderLayout.EAST);

        topPanel.add(inputPanel, BorderLayout.CENTER);
        topPanel.add(quickPanel, BorderLayout.SOUTH);

        // ========== 右下面板：结果表格 ==========
        tableModel = new DefaultTableModel(new String[]{"Key", "Value", "Type"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;  // 表格不可编辑
            }
        };
        resultTable = new JTable(tableModel);
        resultTable.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        resultTable.setRowHeight(25);
        resultTable.getTableHeader().setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));

        JPanel tablePanel = new JPanel(new BorderLayout());
        tablePanel.setBorder(BorderFactory.createTitledBorder("数据浏览"));
        tablePanel.add(new JScrollPane(resultTable), BorderLayout.CENTER);

        // ========== 右侧组合面板 ==========
        JPanel rightPanel = new JPanel(new BorderLayout());
        rightPanel.add(topPanel, BorderLayout.NORTH);
        rightPanel.add(tablePanel, BorderLayout.CENTER);

        // ========== 底部状态栏 ==========
        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setBorder(BorderFactory.createEtchedBorder());
        statusLabel = new JLabel("  状态：未连接");
        cacheLabel = new JLabel("缓存：--  ");
        statusBar.add(statusLabel, BorderLayout.WEST);
        statusBar.add(cacheLabel, BorderLayout.EAST);

        // ========== 主框架组装 ==========
        JPanel mainPanel = new JPanel(new BorderLayout());
        mainPanel.add(leftPanel, BorderLayout.WEST);
        mainPanel.add(rightPanel, BorderLayout.CENTER);

        getContentPane().add(mainPanel, BorderLayout.CENTER);
        getContentPane().add(statusBar, BorderLayout.SOUTH);
    }

    // ========== 网络通信 ==========

    /**
     * 显示连接对话框
     */
    private void showConnectDialog() {
        JPanel panel = new JPanel(new GridLayout(2, 2, 5, 5));
        JTextField hostField = new JTextField(host);
        JTextField portField = new JTextField(String.valueOf(port));
        panel.add(new JLabel("服务器地址:"));
        panel.add(hostField);
        panel.add(new JLabel("端口:"));
        panel.add(portField);

        int result = JOptionPane.showConfirmDialog(this, panel, "连接服务器",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);

        if (result == JOptionPane.OK_OPTION) {
            host = hostField.getText().trim();
            port = Integer.parseInt(portField.getText().trim());
            connect();
        }
    }

    /**
     * 连接到服务器
     */
    private void connect() {
        try {
            disconnect();  // 先断开旧连接
            socket = new Socket(host, port);
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), "UTF-8"));
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), "UTF-8"), true);
            connected = true;
            statusLabel.setText("  状态：已连接 " + host + ":" + port);
            refreshCollections();
            refreshData();
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, "连接失败: " + e.getMessage(),
                    "错误", JOptionPane.ERROR_MESSAGE);
            statusLabel.setText("  状态：连接失败");
        }
    }

    /**
     * 断开连接
     */
    private void disconnect() {
        try {
            if (socket != null && !socket.isClosed()) socket.close();
        } catch (IOException ignored) {}
        connected = false;
        statusLabel.setText("  状态：未连接");
    }

    /**
     * 发送命令并获取响应
     */
    private String sendCommand(String command) {
        if (!connected) return "未连接";
        try {
            out.println(command);
            // 给服务器一点时间完成响应
            try { Thread.sleep(50); } catch (InterruptedException ignored) {}
            // 读取响应：第一行 STATUS，后续行 DATA/MESSAGE，空行结束
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = in.readLine()) != null) {
                if (line.isEmpty()) break;
                sb.append(line).append("\n");
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return "STATUS:ERROR\nMESSAGE:" + e.getMessage();
        }
    }

    // ========== UI 操作 ==========

    /**
     * 执行命令（按钮/回车触发）
     */
    private void executeCommand() {
        String command = commandField.getText().trim();
        if (command.isEmpty()) return;

        String response = sendCommand(command);
        displayResponse(command, response);
        commandField.setText("");

        // 刷新集合列表和数据
        refreshCollections();
        if (!command.startsWith("get") && !command.startsWith("keys") &&
            !command.startsWith("info") && !command.startsWith("help") &&
            !command.startsWith("cache") && !command.startsWith("show")) {
            refreshData();
        }

        // 更新缓存统计
        updateCacheStats();
    }

    /**
     * 在表格中显示响应结果
     */
    private void displayResponse(String command, String response) {
        tableModel.setRowCount(0);

        if (response.contains("STATUS:OK")) {
            String data = extractData(response);
            if (data != null) {
                // 尝试解析 key-value 格式
                String[] lines = data.split("\n");
                for (String line : lines) {
                    line = line.trim();
                    if (line.contains(" = ")) {
                        String[] kv = line.split(" = ", 2);
                        tableModel.addRow(new Object[]{kv[0], kv[1], "String"});
                    } else if (line.startsWith("  - ")) {
                        tableModel.addRow(new Object[]{line.substring(4), "", ""});
                    } else if (!line.isEmpty()) {
                        tableModel.addRow(new Object[]{"→", line, ""});
                    }
                }
            }
        } else {
            String msg = extractMessage(response);
            tableModel.addRow(new Object[]{"错误", msg != null ? msg : response, ""});
        }
    }

    /**
     * 从响应中提取完整 DATA 部分（支持多行续行）
     * 协议格式：DATA:第一行 后续行可无前缀续行
     */
    private String extractData(String response) {
        StringBuilder sb = new StringBuilder();
        boolean found = false;
        for (String line : response.split("\n")) {
            if (line.startsWith("DATA:")) {
                if (found) sb.append("\n");  // 多个 DATA 行之间换行
                sb.append(line.substring(5));
                found = true;
            } else if (found && !line.startsWith("STATUS:") && !line.startsWith("MESSAGE:")) {
                sb.append("\n").append(line);  // 无前缀的续行
            } else if (found) {
                break;  // 遇到下一个字段，停止
            }
        }
        return found ? sb.toString() : null;
    }

    /**
     * 从响应中提取完整 MESSAGE 部分（支持多行续行）
     */
    private String extractMessage(String response) {
        StringBuilder sb = new StringBuilder();
        boolean found = false;
        for (String line : response.split("\n")) {
            if (line.startsWith("MESSAGE:")) {
                if (found) sb.append("\n");
                sb.append(line.substring(8));
                found = true;
            } else if (found && !line.startsWith("STATUS:") && !line.startsWith("DATA:")) {
                sb.append("\n").append(line);
            } else if (found) {
                break;
            }
        }
        return found ? sb.toString() : null;
    }

    /**
     * 刷新集合列表
     */
    private void refreshCollections() {
        String response = sendCommand("showCollections");
        collectionListModel.clear();
        String data = extractData(response);
        if (data != null) {
            for (String line : data.split("\n")) {
                line = line.trim();
                if (line.startsWith("- ")) {
                    // 格式：- default (0 条数据) ← 当前
                    String name = line.substring(2).split(" \\(")[0].trim();
                    collectionListModel.addElement(name);
                }
            }
        }
    }

    /**
     * 刷新当前集合的数据（用 keys + get 加载到表格）
     */
    private void refreshData() {
        tableModel.setRowCount(0);
        String keysResponse = sendCommand("keys");
        String keysData = extractData(keysResponse);
        if (keysData == null || keysData.contains("没有数据")) return;

        for (String line : keysData.split("\n")) {
            line = line.trim();
            if (line.startsWith("- ")) {
                String key = line.substring(2);
                String getResponse = sendCommand("get " + key);
                String valData = extractData(getResponse);
                if (valData != null && valData.contains(" = ")) {
                    String[] kv = valData.split(" = ", 2);
                    tableModel.addRow(new Object[]{kv[0], kv[1], ""});
                }
            }
        }
    }

    /** 更新缓存统计 */
    private void updateCacheStats() {
        String stats = sendCommand("cacheStats");
        String data = extractData(stats);
        if (data != null) {
            cacheLabel.setText(data + "  ");
        }
    }

    // ========== 数据导入导出 ==========

    /** 导出数据到文件 */
    private void exportData() {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new java.io.File("mynosql_export.txt"));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try (java.io.PrintWriter pw = new java.io.PrintWriter(chooser.getSelectedFile(), "UTF-8")) {
                String response = sendCommand("keys");
                String data = extractData(response);
                if (data != null) {
                    for (String line : data.split("\n")) {
                        line = line.trim();
                        if (line.startsWith("- ")) {
                            String key = line.substring(2);
                            String val = sendCommand("get " + key);
                            pw.println(key + " = " + extractData(val));
                        }
                    }
                }
                JOptionPane.showMessageDialog(this, "导出完成！");
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this, "导出失败: " + e.getMessage());
            }
        }
    }

    /** 从文件导入数据 */
    private void importData() {
        JFileChooser chooser = new JFileChooser();
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(new FileInputStream(chooser.getSelectedFile()), "UTF-8"))) {
                String line;
                int count = 0;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    if (line.contains("=")) {
                        String[] parts = line.split("=", 2);
                        sendCommand("put " + parts[0].trim() + " " + parts[1].trim());
                        count++;
                    }
                }
                refreshData();
                JOptionPane.showMessageDialog(this, "导入完成，共 " + count + " 条数据");
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this, "导入失败: " + e.getMessage());
            }
        }
    }

    /**
     * 程序入口
     */
    public static void main(String[] args) {
        // 【知识点：SwingUtilities.invokeLater 确保 GUI 在事件分发线程创建】
        SwingUtilities.invokeLater(() -> {
            DatabaseGUI gui = new DatabaseGUI();
            gui.setVisible(true);
        });
    }
}
