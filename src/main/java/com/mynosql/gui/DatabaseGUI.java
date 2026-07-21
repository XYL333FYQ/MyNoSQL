package com.mynosql.gui;

import com.mynosql.client.MyNoSQLClient;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import javax.swing.plaf.basic.BasicButtonUI;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/**
 * MyNoSQL Swing 管理控制台。
 *
 * <p>界面只通过公开的 Socket API 访问数据库，因此 GUI、CLI 和 Java API
 * 使用的是同一套服务端逻辑。</p>
 */
public class DatabaseGUI extends JFrame {

    private static final Color BACKGROUND = new Color(247, 248, 250);
    private static final Color SURFACE = Color.WHITE;
    private static final Color TEXT = new Color(32, 35, 39);
    private static final Color MUTED = new Color(96, 103, 112);
    private static final Color BORDER = new Color(218, 222, 228);
    private static final Color PRIMARY = new Color(37, 99, 235);
    private static final Color ACCENT = new Color(24, 122, 91);
    private static final Color DANGER = new Color(190, 50, 50);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private MyNoSQLClient client;
    private boolean connected;
    private boolean busy;
    private boolean suppressCollectionEvents;
    private String host = "localhost";
    private int port = 9527;
    private String currentCollection = "default";

    private final DefaultListModel<String> collectionModel = new DefaultListModel<>();
    private JList<String> collectionList;
    private DefaultTableModel tableModel;
    private JTable dataTable;
    private JLabel connectionLabel;
    private JLabel activityLabel;
    private JLabel collectionLabel;
    private JLabel countLabel;
    private JButton connectButton;
    private JTabbedPane tabs;
    private JTextField commandField;
    private JTextArea consoleArea;
    private JTextArea statusArea;
    private final List<String> commandHistory = new ArrayList<>();
    private int historyIndex = -1;

    public DatabaseGUI() {
        super("MyNoSQL 管理控制台");
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(980, 640));
        setSize(1180, 760);
        setLocationRelativeTo(null);
        setIconImage(createAppIcon());
        buildUI();
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                closeClient();
                dispose();
            }
        });
    }

    private void buildUI() {
        setJMenuBar(buildMenuBar());
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(BACKGROUND);
        root.add(buildHeader(), BorderLayout.NORTH);

        JPanel workspace = new JPanel(new BorderLayout());
        workspace.setBackground(BACKGROUND);
        workspace.add(buildCollectionPanel(), BorderLayout.WEST);
        workspace.add(buildMainArea(), BorderLayout.CENTER);
        root.add(workspace, BorderLayout.CENTER);
        root.add(buildStatusBar(), BorderLayout.SOUTH);
        setContentPane(root);
    }

    private JMenuBar buildMenuBar() {
        JMenuBar bar = new JMenuBar();
        JMenu connection = new JMenu("连接");
        JMenuItem connect = new JMenuItem("连接服务器");
        connect.addActionListener(e -> showConnectDialog());
        JMenuItem disconnect = new JMenuItem("断开连接");
        disconnect.addActionListener(e -> disconnect());
        connection.add(connect);
        connection.add(disconnect);

        JMenu data = new JMenu("数据");
        JMenuItem importItem = new JMenuItem("导入当前集合");
        importItem.addActionListener(e -> importData());
        JMenuItem exportItem = new JMenuItem("导出当前集合");
        exportItem.addActionListener(e -> exportData());
        data.add(importItem);
        data.add(exportItem);

        JMenu help = new JMenu("帮助");
        JMenuItem commands = new JMenuItem("打开命令帮助");
        commands.addActionListener(e -> {
            tabs.setSelectedIndex(1);
            executeConsoleCommand("help");
        });
        JMenuItem about = new JMenuItem("关于 MyNoSQL");
        about.addActionListener(e -> JOptionPane.showMessageDialog(this,
                "MyNoSQL 1.0\nJava 轻量级键值数据库课程设计",
                "关于", JOptionPane.INFORMATION_MESSAGE));
        help.add(commands);
        help.add(about);

        bar.add(connection);
        bar.add(data);
        bar.add(help);
        return bar;
    }

    private JComponent buildHeader() {
        JPanel header = new JPanel(new BorderLayout(16, 0));
        header.setBackground(SURFACE);
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, BORDER),
                new EmptyBorder(14, 20, 14, 20)));

        JPanel titleBlock = new JPanel(new GridLayout(2, 1, 0, 2));
        titleBlock.setOpaque(false);
        JLabel title = new JLabel("MyNoSQL 管理控制台");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 21f));
        title.setForeground(TEXT);
        JLabel subtitle = new JLabel("本地数据库工作区");
        subtitle.setForeground(MUTED);
        titleBlock.add(title);
        titleBlock.add(subtitle);

        JPanel connectionBlock = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 1));
        connectionBlock.setOpaque(false);
        connectionLabel = new JLabel("未连接");
        connectionLabel.setForeground(MUTED);
        connectButton = createButton("连接", PRIMARY, Color.WHITE);
        connectButton.setPreferredSize(new Dimension(88, 34));
        connectButton.addActionListener(e -> {
            if (connected) disconnect(); else showConnectDialog();
        });
        connectionBlock.add(connectionLabel);
        connectionBlock.add(connectButton);

        header.add(titleBlock, BorderLayout.WEST);
        header.add(connectionBlock, BorderLayout.EAST);
        return header;
    }

    private JComponent buildCollectionPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.setPreferredSize(new Dimension(230, 0));
        panel.setBackground(SURFACE);
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 0, 1, BORDER),
                new EmptyBorder(16, 14, 14, 14)));

        JPanel heading = new JPanel(new BorderLayout());
        heading.setOpaque(false);
        JLabel label = new JLabel("集合");
        label.setFont(label.getFont().deriveFont(Font.BOLD, 15f));
        label.setForeground(TEXT);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        actions.setOpaque(false);
        JButton add = createToolButton("+", "创建集合");
        JButton remove = createToolButton("-", "删除选中的集合");
        add.addActionListener(e -> createCollection());
        remove.addActionListener(e -> dropCollection());
        actions.add(add);
        actions.add(remove);
        heading.add(label, BorderLayout.WEST);
        heading.add(actions, BorderLayout.EAST);

        collectionModel.addElement("default");
        collectionList = new JList<>(collectionModel);
        collectionList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        collectionList.setSelectedIndex(0);
        collectionList.setFixedCellHeight(34);
        collectionList.setBorder(new EmptyBorder(4, 3, 4, 3));
        collectionList.setSelectionBackground(new Color(225, 235, 252));
        collectionList.setSelectionForeground(TEXT);
        collectionList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !suppressCollectionEvents) {
                String selected = collectionList.getSelectedValue();
                if (selected != null && !selected.equals(currentCollection)) {
                    switchCollection(selected);
                }
            }
        });
        JScrollPane scroll = new JScrollPane(collectionList);
        scroll.setBorder(BorderFactory.createLineBorder(BORDER));

        panel.add(heading, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private JComponent buildMainArea() {
        tabs = new JTabbedPane();
        tabs.setBorder(new EmptyBorder(10, 12, 8, 12));
        tabs.addTab("数据", buildDataTab());
        tabs.addTab("命令", buildConsoleTab());
        tabs.addTab("运行状态", buildStatusTab());
        return tabs;
    }

    private JComponent buildDataTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.setBackground(BACKGROUND);
        panel.setBorder(new EmptyBorder(10, 8, 8, 8));

        JPanel toolbar = new JPanel(new BorderLayout());
        toolbar.setOpaque(false);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 0));
        left.setOpaque(false);
        JButton add = createButton("新增", ACCENT, Color.WHITE);
        JButton edit = createButton("编辑", SURFACE, TEXT);
        JButton delete = createButton("删除", SURFACE, DANGER);
        JButton refresh = createButton("刷新", SURFACE, TEXT);
        add.addActionListener(e -> showRecordDialog(false));
        edit.addActionListener(e -> showRecordDialog(true));
        delete.addActionListener(e -> deleteSelectedRecord());
        refresh.addActionListener(e -> refreshWorkspace());
        left.add(add);
        left.add(edit);
        left.add(delete);
        left.add(refresh);

        JButton more = createButton("更多", SURFACE, TEXT);
        JPopupMenu menu = new JPopupMenu();
        addMenuItem(menu, "批量操作", this::showBatchDialog);
        addMenuItem(menu, "索引管理", this::showIndexDialog);
        menu.addSeparator();
        addMenuItem(menu, "导入数据", this::importData);
        addMenuItem(menu, "导出数据", this::exportData);
        more.addActionListener(e -> menu.show(more, 0, more.getHeight()));

        collectionLabel = new JLabel("当前集合: default");
        collectionLabel.setForeground(MUTED);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        right.setOpaque(false);
        right.add(collectionLabel);
        right.add(more);
        toolbar.add(left, BorderLayout.WEST);
        toolbar.add(right, BorderLayout.EAST);

        tableModel = new DefaultTableModel(new String[]{"Key", "Value", "Type"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        dataTable = new JTable(tableModel);
        dataTable.setRowHeight(31);
        dataTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        dataTable.setAutoCreateRowSorter(true);
        dataTable.setShowVerticalLines(false);
        dataTable.setGridColor(BORDER);
        dataTable.setSelectionBackground(new Color(225, 235, 252));
        dataTable.setSelectionForeground(TEXT);
        dataTable.getTableHeader().setReorderingAllowed(false);
        dataTable.getTableHeader().setPreferredSize(new Dimension(0, 34));
        dataTable.getColumnModel().getColumn(0).setPreferredWidth(190);
        dataTable.getColumnModel().getColumn(1).setPreferredWidth(560);
        dataTable.getColumnModel().getColumn(2).setPreferredWidth(110);
        dataTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) showRecordDialog(true);
            }
        });

        JScrollPane scroll = new JScrollPane(dataTable);
        scroll.setBorder(BorderFactory.createLineBorder(BORDER));
        scroll.getViewport().setBackground(SURFACE);
        countLabel = new JLabel("0 条记录");
        countLabel.setForeground(MUTED);

        panel.add(toolbar, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        panel.add(countLabel, BorderLayout.SOUTH);
        return panel;
    }

    private JComponent buildConsoleTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.setBackground(BACKGROUND);
        panel.setBorder(new EmptyBorder(10, 8, 8, 8));

        commandField = new JTextField();
        commandField.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        commandField.setToolTipText("输入命令，按 Enter 执行；上下方向键可浏览历史");
        commandField.addActionListener(e -> executeConsoleCommand(null));
        commandField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_UP) browseHistory(-1);
                if (e.getKeyCode() == KeyEvent.VK_DOWN) browseHistory(1);
            }
        });
        JButton execute = createButton("执行", PRIMARY, Color.WHITE);
        execute.addActionListener(e -> executeConsoleCommand(null));

        String[] examples = {
                "常用命令", "put name 张三", "get name", "scan", "showCollections",
                "putS tags Java", "putM profile city Shanghai", "cacheStats", "info"
        };
        JComboBox<String> exampleBox = new JComboBox<>(examples);
        exampleBox.setPreferredSize(new Dimension(190, 34));
        exampleBox.addActionListener(e -> {
            if (exampleBox.getSelectedIndex() > 0) {
                commandField.setText(String.valueOf(exampleBox.getSelectedItem()));
                commandField.requestFocusInWindow();
                exampleBox.setSelectedIndex(0);
            }
        });
        JButton clear = createButton("清空输出", SURFACE, TEXT);
        clear.addActionListener(e -> consoleArea.setText(""));

        JPanel input = new JPanel(new BorderLayout(8, 0));
        input.setOpaque(false);
        input.add(exampleBox, BorderLayout.WEST);
        input.add(commandField, BorderLayout.CENTER);
        JPanel inputActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 7, 0));
        inputActions.setOpaque(false);
        inputActions.add(clear);
        inputActions.add(execute);
        input.add(inputActions, BorderLayout.EAST);

        consoleArea = new JTextArea();
        consoleArea.setEditable(false);
        consoleArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        consoleArea.setLineWrap(true);
        consoleArea.setWrapStyleWord(true);
        consoleArea.setMargin(new Insets(12, 12, 12, 12));
        JScrollPane scroll = new JScrollPane(consoleArea);
        scroll.setBorder(BorderFactory.createLineBorder(BORDER));

        panel.add(input, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private JComponent buildStatusTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.setBackground(BACKGROUND);
        panel.setBorder(new EmptyBorder(10, 8, 8, 8));

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 0));
        toolbar.setOpaque(false);
        JButton refresh = createButton("刷新状态", SURFACE, TEXT);
        JButton clearCache = createButton("清空缓存", SURFACE, TEXT);
        JButton save = createButton("保存快照", ACCENT, Color.WHITE);
        JButton checkpoint = createButton("执行 Checkpoint", PRIMARY, Color.WHITE);
        JButton rotate = createButton("归档压缩", SURFACE, TEXT);
        refresh.addActionListener(e -> refreshStatus());
        clearCache.addActionListener(e -> runCommand("清空缓存", "clearCache", r -> refreshStatus()));
        save.addActionListener(e -> runCommand("保存数据", "save", this::showOperationResult));
        checkpoint.addActionListener(e -> runCommand("执行 Checkpoint", "checkpoint", this::showOperationResult));
        rotate.addActionListener(e -> runCommand("归档压缩", "rotate", this::showOperationResult));
        toolbar.add(refresh);
        toolbar.add(clearCache);
        toolbar.add(save);
        toolbar.add(checkpoint);
        toolbar.add(rotate);

        statusArea = new JTextArea();
        statusArea.setEditable(false);
        statusArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        statusArea.setMargin(new Insets(16, 16, 16, 16));
        statusArea.setText("连接服务器后显示数据库、缓存和索引状态。");
        JScrollPane scroll = new JScrollPane(statusArea);
        scroll.setBorder(BorderFactory.createLineBorder(BORDER));
        panel.add(toolbar, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private JComponent buildStatusBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(SURFACE);
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, BORDER),
                new EmptyBorder(7, 14, 7, 14)));
        activityLabel = new JLabel("就绪");
        activityLabel.setForeground(MUTED);
        JLabel version = new JLabel("MyNoSQL 1.0 | JDK 17+");
        version.setForeground(MUTED);
        bar.add(activityLabel, BorderLayout.WEST);
        bar.add(version, BorderLayout.EAST);
        return bar;
    }

    private void showConnectDialog() {
        JTextField hostField = new JTextField(host, 18);
        JTextField portField = new JTextField(String.valueOf(port), 8);
        JPanel form = formPanel();
        addFormRow(form, 0, "服务器", hostField);
        addFormRow(form, 1, "端口", portField);
        int result = JOptionPane.showConfirmDialog(this, form, "连接服务器",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (result != JOptionPane.OK_OPTION) return;
        try {
            int selectedPort = Integer.parseInt(portField.getText().trim());
            if (selectedPort < 1 || selectedPort > 65535) throw new NumberFormatException();
            host = hostField.getText().trim();
            port = selectedPort;
            connectToServer(true);
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(this, "端口必须是 1-65535 之间的数字",
                    "连接参数错误", JOptionPane.WARNING_MESSAGE);
        }
    }

    private void connectToServer(boolean showFailureDialog) {
        if (busy) return;
        setBusy(true, "正在连接 " + host + ":" + port + "...");
        new SwingWorker<MyNoSQLClient, Void>() {
            @Override
            protected MyNoSQLClient doInBackground() throws Exception {
                return new MyNoSQLClient(host, port);
            }

            @Override
            protected void done() {
                try {
                    closeClient();
                    client = get();
                    connected = true;
                    connectionLabel.setText("已连接  " + host + ":" + port);
                    connectionLabel.setForeground(ACCENT);
                    connectButton.setText("断开");
                    appendConsole("已连接到 " + host + ":" + port);
                    setBusy(false, "连接成功");
                    refreshWorkspace();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    setDisconnected("连接已中断");
                } catch (ExecutionException e) {
                    setDisconnected("未连接");
                    if (showFailureDialog) {
                        JOptionPane.showMessageDialog(DatabaseGUI.this,
                                "无法连接到 " + host + ":" + port + "\n" + rootMessage(e),
                                "连接失败", JOptionPane.ERROR_MESSAGE);
                    }
                }
            }
        }.execute();
    }

    private void disconnect() {
        closeClient();
        setDisconnected("已断开连接");
        tableModel.setRowCount(0);
        statusArea.setText("连接服务器后显示数据库、缓存和索引状态。");
    }

    private void closeClient() {
        MyNoSQLClient old = client;
        client = null;
        connected = false;
        if (old != null) old.close();
    }

    private void setDisconnected(String message) {
        connected = false;
        connectionLabel.setText("未连接");
        connectionLabel.setForeground(MUTED);
        connectButton.setText("连接");
        setBusy(false, message);
    }

    private void refreshWorkspace() {
        if (!requireConnection() || busy) return;
        setBusy(true, "正在刷新工作区...");
        new SwingWorker<Snapshot, Void>() {
            @Override
            protected Snapshot doInBackground() throws Exception {
                return new Snapshot(send("showCollections"), send("scan"),
                        send("info"), send("cacheStats"), send("listIndexes"));
            }

            @Override
            protected void done() {
                try {
                    Snapshot snapshot = get();
                    applyCollections(snapshot.collections());
                    applyScan(snapshot.scan());
                    applyStatus(snapshot.info(), snapshot.cache(), snapshot.indexes());
                    setBusy(false, "数据已刷新");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    setBusy(false, "刷新已中断");
                } catch (ExecutionException e) {
                    handleCommunicationFailure(e);
                }
            }
        }.execute();
    }

    private void refreshStatus() {
        if (!requireConnection() || busy) return;
        setBusy(true, "正在读取运行状态...");
        new SwingWorker<String[], Void>() {
            @Override
            protected String[] doInBackground() throws Exception {
                return new String[]{send("info"), send("cacheStats"), send("listIndexes")};
            }

            @Override
            protected void done() {
                try {
                    String[] values = get();
                    applyStatus(values[0], values[1], values[2]);
                    setBusy(false, "状态已刷新");
                } catch (Exception e) {
                    handleCommunicationFailure(e);
                }
            }
        }.execute();
    }

    private synchronized String send(String command) throws IOException {
        if (client == null) throw new IOException("客户端未连接");
        return client.execute(command);
    }

    private void runCommand(String activity, String command, Consumer<String> onSuccess) {
        if (!requireConnection() || busy) return;
        setBusy(true, activity + "...");
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                return send(command);
            }

            @Override
            protected void done() {
                try {
                    String response = get();
                    setBusy(false, activity + "完成");
                    onSuccess.accept(response);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    setBusy(false, activity + "已中断");
                } catch (ExecutionException e) {
                    setBusy(false, activity + "失败");
                    JOptionPane.showMessageDialog(DatabaseGUI.this, rootMessage(e),
                            activity + "失败", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void createCollection() {
        if (!requireConnection()) return;
        String name = JOptionPane.showInputDialog(this, "集合名称", "创建集合",
                JOptionPane.PLAIN_MESSAGE);
        if (name == null || name.isBlank()) return;
        runCommand("创建集合", "createCollection " + name.trim(), response -> {
            showOperationResult(response);
            refreshWorkspace();
        });
    }

    private void dropCollection() {
        String selected = collectionList.getSelectedValue();
        if (!requireConnection() || selected == null) return;
        if ("default".equals(selected)) {
            JOptionPane.showMessageDialog(this, "default 是系统默认集合，不能删除。",
                    "无法删除", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int choice = JOptionPane.showConfirmDialog(this,
                "删除集合 " + selected + " 及其中全部数据？", "删除集合",
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice == JOptionPane.YES_OPTION) {
            runCommand("删除集合", "dropCollection " + selected, response -> {
                currentCollection = "default";
                showOperationResult(response);
                refreshWorkspace();
            });
        }
    }

    private void switchCollection(String name) {
        runCommand("切换集合", "use " + name, response -> {
            currentCollection = name;
            collectionLabel.setText("当前集合: " + name);
            refreshWorkspace();
        });
    }

    private void showRecordDialog(boolean editing) {
        if (!requireConnection()) return;
        int modelRow = -1;
        String oldKey = "";
        String oldType = "STRING";
        String oldValue = "";
        if (editing) {
            int selected = dataTable.getSelectedRow();
            if (selected < 0) {
                JOptionPane.showMessageDialog(this, "请先选择一条记录。",
                        "编辑记录", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            modelRow = dataTable.convertRowIndexToModel(selected);
            oldKey = String.valueOf(tableModel.getValueAt(modelRow, 0));
            oldValue = String.valueOf(tableModel.getValueAt(modelRow, 1));
            oldType = String.valueOf(tableModel.getValueAt(modelRow, 2));
        }

        JTextField keyField = new JTextField(oldKey, 24);
        keyField.setEnabled(!editing);
        JComboBox<String> typeBox = new JComboBox<>(new String[]{
                "STRING", "INTEGER", "LONG", "DOUBLE", "BOOLEAN", "LIST", "SET", "MAP"
        });
        typeBox.setSelectedItem(oldType);
        JTextArea valueArea = new JTextArea(displayValueForEditor(oldType, oldValue), 6, 30);
        valueArea.setLineWrap(true);
        valueArea.setWrapStyleWord(true);
        valueArea.setToolTipText("List/Set 可输入逗号分隔值；Map 可输入 key=value,key2=value2");

        JPanel form = formPanel();
        addFormRow(form, 0, "Key", keyField);
        addFormRow(form, 1, "类型", typeBox);
        GridBagConstraints labelConstraints = constraints(0, 2);
        labelConstraints.anchor = GridBagConstraints.NORTHWEST;
        form.add(new JLabel("Value"), labelConstraints);
        GridBagConstraints valueConstraints = constraints(1, 2);
        valueConstraints.weighty = 1;
        valueConstraints.fill = GridBagConstraints.BOTH;
        form.add(new JScrollPane(valueArea), valueConstraints);

        int choice = JOptionPane.showConfirmDialog(this, form,
                editing ? "编辑记录" : "新增记录",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) return;

        try {
            String key = keyField.getText().trim();
            if (key.isEmpty() || key.matches(".*\\s+.*")) {
                throw new IllegalArgumentException("Key 不能为空或包含空白字符");
            }
            String type = String.valueOf(typeBox.getSelectedItem());
            String value = normalizeTypedValue(type, valueArea.getText());
            runCommand(editing ? "更新记录" : "新增记录",
                    "putTyped " + key + " " + type + " " + value,
                    response -> {
                        showOperationResult(response);
                        refreshWorkspace();
                    });
        } catch (IllegalArgumentException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "输入错误",
                    JOptionPane.WARNING_MESSAGE);
        }
    }

    private void deleteSelectedRecord() {
        if (!requireConnection()) return;
        int row = dataTable.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(this, "请先选择一条记录。",
                    "删除记录", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int modelRow = dataTable.convertRowIndexToModel(row);
        String key = String.valueOf(tableModel.getValueAt(modelRow, 0));
        int choice = JOptionPane.showConfirmDialog(this, "删除 key = " + key + "？",
                "删除记录", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice == JOptionPane.YES_OPTION) {
            runCommand("删除记录", "delete " + key, response -> {
                showOperationResult(response);
                refreshWorkspace();
            });
        }
    }

    private void showBatchDialog() {
        if (!requireConnection()) return;
        JComboBox<String> mode = new JComboBox<>(new String[]{"批量插入", "批量更新", "批量删除"});
        JTextArea input = new JTextArea(9, 34);
        input.setToolTipText("插入/更新每行 key=value；删除每行一个 key。批量值不包含空格。");
        JPanel form = formPanel();
        addFormRow(form, 0, "操作", mode);
        GridBagConstraints lc = constraints(0, 1);
        lc.anchor = GridBagConstraints.NORTHWEST;
        form.add(new JLabel("数据"), lc);
        GridBagConstraints vc = constraints(1, 1);
        vc.weighty = 1;
        vc.fill = GridBagConstraints.BOTH;
        form.add(new JScrollPane(input), vc);
        int choice = JOptionPane.showConfirmDialog(this, form, "批量操作",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) return;
        try {
            String command = buildBatchCommand(mode.getSelectedIndex(), input.getText());
            runCommand("批量操作", command, response -> {
                showOperationResult(response);
                refreshWorkspace();
            });
        } catch (IllegalArgumentException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "批量数据错误",
                    JOptionPane.WARNING_MESSAGE);
        }
    }

    private void showIndexDialog() {
        if (!requireConnection()) return;
        JComboBox<String> action = new JComboBox<>(new String[]{"创建", "查询", "删除", "列出"});
        JTextField name = new JTextField("value", 18);
        JTextField value = new JTextField(18);
        name.setToolTipText("索引名称，演示时建议使用 value");
        JPanel form = formPanel();
        addFormRow(form, 0, "操作", action);
        addFormRow(form, 1, "索引名称", name);
        addFormRow(form, 2, "查询值", value);
        int choice = JOptionPane.showConfirmDialog(this, form, "索引管理",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) return;
        String command = switch (action.getSelectedIndex()) {
            case 0 -> "createIndex " + name.getText().trim();
            case 1 -> "findByIndex " + name.getText().trim() + " " + value.getText();
            case 2 -> "dropIndex " + name.getText().trim();
            default -> "listIndexes";
        };
        runCommand("索引操作", command, response -> {
            appendConsole("> " + command + "\n" + response);
            tabs.setSelectedIndex(1);
            refreshStatus();
        });
    }

    private void executeConsoleCommand(String supplied) {
        String command = supplied == null ? commandField.getText().trim() : supplied;
        if (command.isEmpty()) return;
        if (commandHistory.isEmpty() || !commandHistory.get(commandHistory.size() - 1).equals(command)) {
            commandHistory.add(command);
        }
        historyIndex = -1;
        commandField.setText("");
        appendConsole("> " + command);
        runCommand("执行命令", command, response -> {
            appendConsole(response);
            if (isMutation(command)) refreshWorkspace();
        });
    }

    private void browseHistory(int direction) {
        if (commandHistory.isEmpty()) return;
        if (historyIndex < 0) historyIndex = commandHistory.size();
        historyIndex = Math.max(0, Math.min(commandHistory.size(), historyIndex + direction));
        commandField.setText(historyIndex == commandHistory.size()
                ? "" : commandHistory.get(historyIndex));
    }

    private void exportData() {
        if (!requireConnection()) return;
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("导出当前集合");
        chooser.setFileFilter(new FileNameExtensionFilter("TSV 数据文件", "tsv"));
        chooser.setSelectedFile(new java.io.File(currentCollection + ".tsv"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path file = chooser.getSelectedFile().toPath();
        List<String> lines = new ArrayList<>();
        lines.add("KEY\tTYPE\tVALUE");
        for (int i = 0; i < tableModel.getRowCount(); i++) {
            lines.add(tableModel.getValueAt(i, 0) + "\t" + tableModel.getValueAt(i, 2)
                    + "\t" + String.valueOf(tableModel.getValueAt(i, 1)).replace("\n", "\\n"));
        }
        try {
            Files.write(file, lines, StandardCharsets.UTF_8);
            setBusy(false, "已导出到 " + file.getFileName());
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "导出失败", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void importData() {
        if (!requireConnection()) return;
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("导入到当前集合");
        chooser.setFileFilter(new FileNameExtensionFilter("TSV 数据文件", "tsv", "txt"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path file = chooser.getSelectedFile().toPath();
        if (busy) return;
        setBusy(true, "正在导入 " + file.getFileName() + "...");
        new SwingWorker<Integer, Void>() {
            @Override
            protected Integer doInBackground() throws Exception {
                int count = 0;
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    if (line.isBlank() || line.startsWith("KEY\t")) continue;
                    String[] parts = line.split("\t", 3);
                    if (parts.length != 3) throw new IOException("无效数据行: " + line);
                    send("putTyped " + parts[0] + " " + parts[1] + " " + parts[2]);
                    count++;
                }
                return count;
            }

            @Override
            protected void done() {
                try {
                    int count = get();
                    setBusy(false, "已导入 " + count + " 条记录");
                    refreshWorkspace();
                } catch (Exception e) {
                    setBusy(false, "导入失败");
                    JOptionPane.showMessageDialog(DatabaseGUI.this, rootMessage(e),
                            "导入失败", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void applyCollections(String data) {
        suppressCollectionEvents = true;
        collectionModel.clear();
        String detectedCurrent = currentCollection;
        for (String raw : data.split("\\R")) {
            String line = raw.trim();
            if (!line.startsWith("- ")) continue;
            String name = line.substring(2).split(" \\(", 2)[0].trim();
            collectionModel.addElement(name);
            if (line.contains("当前")) detectedCurrent = name;
        }
        if (collectionModel.isEmpty()) collectionModel.addElement("default");
        currentCollection = detectedCurrent;
        collectionList.setSelectedValue(currentCollection, true);
        if (collectionList.getSelectedIndex() < 0) collectionList.setSelectedIndex(0);
        collectionLabel.setText("当前集合: " + currentCollection);
        suppressCollectionEvents = false;
    }

    private void applyScan(String data) {
        tableModel.setRowCount(0);
        if (!data.startsWith("KEY\tTYPE\tVALUE")) {
            countLabel.setText("0 条记录");
            return;
        }
        String[] lines = data.split("\\R");
        for (int i = 1; i < lines.length; i++) {
            String[] parts = lines[i].split("\t", 3);
            if (parts.length == 3) tableModel.addRow(new Object[]{parts[0], parts[2], parts[1]});
        }
        countLabel.setText(tableModel.getRowCount() + " 条记录");
    }

    private void applyStatus(String info, String cache, String indexes) {
        statusArea.setText(info + "\n\n" + cache + "\n\n" + indexes
                + "\n\n数据目录: 由服务器启动参数 -Dmynosql.data.dir 指定");
        statusArea.setCaretPosition(0);
    }

    private String normalizeTypedValue(String type, String raw) {
        String value = raw.replace("\r", " ").replace("\n", " ").trim();
        if (value.isEmpty()) throw new IllegalArgumentException("Value 不能为空");
        return switch (type) {
            case "LIST", "SET" -> value.startsWith("[") ? value : jsonArray(value);
            case "MAP" -> value.startsWith("{") ? value : jsonObject(value);
            default -> value;
        };
    }

    private String displayValueForEditor(String type, String value) {
        if (("LIST".equals(type) || "SET".equals(type)) && value.startsWith("[") && value.endsWith("]")) {
            return value.substring(1, value.length() - 1).replace("\"", "");
        }
        if ("MAP".equals(type) && value.startsWith("{") && value.endsWith("}")) {
            return value.substring(1, value.length() - 1)
                    .replace("\":\"", "=").replace("\"", "");
        }
        return value;
    }

    private String jsonArray(String csv) {
        String[] values = csv.split(",");
        StringBuilder result = new StringBuilder("[");
        for (int i = 0; i < values.length; i++) {
            if (i > 0) result.append(',');
            result.append(jsonQuote(values[i].trim()));
        }
        return result.append(']').toString();
    }

    private String jsonObject(String pairs) {
        StringBuilder result = new StringBuilder("{");
        int count = 0;
        for (String pair : pairs.split(",")) {
            String[] entry = pair.split("=", 2);
            if (entry.length != 2 || entry[0].isBlank()) {
                throw new IllegalArgumentException("Map 请输入 key=value,key2=value2");
            }
            if (count++ > 0) result.append(',');
            result.append(jsonQuote(entry[0].trim())).append(':').append(jsonQuote(entry[1].trim()));
        }
        return result.append('}').toString();
    }

    private String jsonQuote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private String buildBatchCommand(int mode, String raw) {
        StringBuilder command = new StringBuilder(switch (mode) {
            case 0 -> "batchPut";
            case 1 -> "batchUpdate";
            default -> "batchDelete";
        });
        int count = 0;
        for (String sourceLine : raw.split("\\R")) {
            String line = sourceLine.trim();
            if (line.isEmpty()) continue;
            if (mode == 2) {
                if (line.matches(".*\\s+.*")) throw new IllegalArgumentException("Key 不能包含空格: " + line);
                command.append(' ').append(line);
            } else {
                String[] pair = line.split("=", 2);
                if (pair.length != 2 || pair[0].isBlank() || pair[1].isBlank()) {
                    throw new IllegalArgumentException("每行应为 key=value: " + line);
                }
                if (pair[0].matches(".*\\s+.*") || pair[1].matches(".*\\s+.*")) {
                    throw new IllegalArgumentException("批量演示中的 key 和 value 不能包含空格: " + line);
                }
                command.append(' ').append(pair[0]).append(' ').append(pair[1]);
            }
            count++;
        }
        if (count == 0) throw new IllegalArgumentException("请至少输入一行数据");
        return command.toString();
    }

    private boolean isMutation(String command) {
        String lower = command.toLowerCase(Locale.ROOT);
        return lower.startsWith("put") || lower.startsWith("update")
                || lower.startsWith("delete") || lower.startsWith("batch")
                || lower.startsWith("create") || lower.startsWith("drop")
                || lower.startsWith("use ") || lower.startsWith("clear");
    }

    private boolean requireConnection() {
        if (connected && client != null) return true;
        setBusy(false, "请先连接服务器");
        return false;
    }

    private void setBusy(boolean value, String message) {
        busy = value;
        activityLabel.setText(message);
        setCursor(value ? Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR) : Cursor.getDefaultCursor());
    }

    private void showOperationResult(String response) {
        setBusy(false, response == null ? "操作完成" : response.replace('\n', ' '));
    }

    private void appendConsole(String text) {
        consoleArea.append("[" + LocalTime.now().format(TIME) + "] " + text + "\n\n");
        consoleArea.setCaretPosition(consoleArea.getDocument().getLength());
    }

    private void handleCommunicationFailure(Exception e) {
        String message = rootMessage(e);
        closeClient();
        setDisconnected("通信失败: " + message);
        JOptionPane.showMessageDialog(this, message, "服务器通信失败", JOptionPane.ERROR_MESSAGE);
    }

    private String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null) current = current.getCause();
        return current.getMessage() == null ? current.toString() : current.getMessage();
    }

    private JButton createButton(String text, Color background, Color foreground) {
        JButton button = new JButton(text);
        button.setUI(new BasicButtonUI());
        button.setFocusPainted(false);
        button.setOpaque(true);
        button.setContentAreaFilled(true);
        button.setBorderPainted(true);
        button.setBackground(background);
        button.setForeground(foreground);
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(background.equals(SURFACE) ? BORDER : background),
                new EmptyBorder(7, 13, 7, 13)));
        return button;
    }

    private JButton createToolButton(String text, String tooltip) {
        JButton button = createButton(text, SURFACE, TEXT);
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER),
                new EmptyBorder(3, 9, 3, 9)));
        button.setToolTipText(tooltip);
        button.setPreferredSize(new Dimension(38, 30));
        button.setFont(button.getFont().deriveFont(Font.BOLD, 16f));
        return button;
    }

    private void addMenuItem(JPopupMenu menu, String label, Runnable action) {
        JMenuItem item = new JMenuItem(label);
        item.addActionListener(e -> action.run());
        menu.add(item);
    }

    private JPanel formPanel() {
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(new EmptyBorder(8, 8, 8, 8));
        return form;
    }

    private void addFormRow(JPanel panel, int row, String label, JComponent value) {
        GridBagConstraints lc = constraints(0, row);
        lc.anchor = GridBagConstraints.WEST;
        panel.add(new JLabel(label), lc);
        GridBagConstraints vc = constraints(1, row);
        vc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(value, vc);
    }

    private GridBagConstraints constraints(int x, int y) {
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = x;
        constraints.gridy = y;
        constraints.weightx = x == 1 ? 1 : 0;
        constraints.insets = new Insets(5, 5, 5, 8);
        return constraints;
    }

    private Image createAppIcon() {
        java.awt.image.BufferedImage icon = new java.awt.image.BufferedImage(
                32, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = icon.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setColor(ACCENT);
        graphics.fillRoundRect(2, 2, 28, 28, 6, 6);
        graphics.setColor(Color.WHITE);
        graphics.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
        graphics.drawString("N", 9, 23);
        graphics.dispose();
        return icon;
    }

    private record Snapshot(String collections, String scan, String info,
                            String cache, String indexes) {
    }

    public void autoConnect() {
        connectToServer(false);
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                Font font = new Font("Microsoft YaHei UI", Font.PLAIN, 13);
                for (Object key : UIManager.getDefaults().keySet()) {
                    if (key.toString().endsWith(".font")) UIManager.put(key, font);
                }
            } catch (Exception ignored) {
                // 使用 Swing 默认外观。
            }
            DatabaseGUI gui = new DatabaseGUI();
            gui.setVisible(true);
            gui.autoConnect();
        });
    }
}
