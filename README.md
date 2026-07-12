# MyNoSQL — 轻量级 NoSQL 数据库系统

一个基于 Java 的轻量级 NoSQL 数据库系统，支持 C/S 架构、多线程并发、数据持久化、LRU 缓存、索引、WAL 日志和集群主从复制。

## 功能特性

| 特性 | 说明 |
|------|------|
| 键值存储 | 支持 String/Integer/Long/Double/Boolean/List/Map 多种类型 |
| Collection | 类似 MySQL 的表，数据隔离 |
| LRU 缓存 | LinkedHashMap 实现，write-through 策略，命中率统计 |
| 索引 | HashMap + Set，O(1) 查找 |
| WAL 日志 | 预写日志，崩溃恢复 |
| 文件 Rotate | 数据文件超 10MB 自动 GZIP 压缩归档 |
| 集群复制 | 1 Master + 2 Slave，主写主读从备份 |
| 多接口 | CLI / 脚本 / Java API / Swing GUI |

## 编译与运行

### 方式一：IDEA 开发（推荐）

1. 用 IDEA 打开项目根目录（自动识别 Maven 项目）
2. 等待依赖下载完成
3. 运行 Server：右键 `Server.java` → Run
4. 运行 Client：右键 `Client.java` → Run
5. 运行 GUI：右键 `DatabaseGUI.java` → Run

### 方式二：命令行编译

```bash
# 编译所有源码
javac -encoding UTF-8 -d out $(find src/main/java -name "*.java")

# 启动 Server（Master 模式）
java -cp out com.mynosql.server.Server --role master --port 9527

# 启动 Client（另一个终端）
java -cp out com.mynosql.client.Client

# 启动 GUI
java -cp out com.mynosql.gui.DatabaseGUI
```

### 方式三：Maven

```bash
mvn clean compile
mvn exec:java -Dexec.mainClass="com.mynosql.server.Server"
```

## 命令列表

```
=== 基本操作 ===
put <key> <value>                    存入数据
get <key>                            获取数据
update <key> <newValue>              更新数据
delete <key>                         删除数据
keys                                 列出所有 key
exists <key>                         判断 key 是否存在

=== Collection ===
createCollection <name>              创建集合
dropCollection <name>                删除集合
use <name>                           切换集合
showCollections                      列出所有集合

=== 批量操作 ===
batchPut <k1> <v1> <k2> <v2> ...     批量插入
batchDelete <k1> <k2> ...            批量删除
batchUpdate <k1> <v1> <k2> <v2> ...  批量更新

=== 复杂类型 ===
putL <key> <element>                 List 追加元素
putM <key> <mk> <mv>                 Map 添加键值对

=== 索引 ===
createIndex <key>                    创建索引
dropIndex <key>                      删除索引
findByIndex <key> <value>            按索引查询

=== 缓存 ===
cacheStats                           缓存统计信息
clearCache                           清空缓存

=== 持久化 ===
save                                 手动保存到磁盘
checkpoint                           WAL 检查点（刷盘+清日志）
info                                 显示数据库信息

=== 系统 ===
help                                 显示帮助
exit / quit                          退出
```

## 项目结构

```
MyNoSQL/
├── pom.xml                              Maven 配置
├── .gitignore
├── README.md
├── data/                                数据文件目录
├── src/main/java/com/mynosql/
│   ├── common/                          基础层
│   │   ├── ValueWrapper.java            值封装类（支持多种类型）
│   │   ├── SimpleJson.java              手写 JSON 序列化
│   │   ├── Response.java                响应封装类
│   │   ├── CommandType.java             命令类型枚举
│   │   ├── Config.java                  全局配置
│   │   ├── Storage.java                 存储接口
│   │   └── AbstractStorage.java         抽象存储基类（读写锁）
│   ├── storage/                         存储层
│   │   ├── KVEngine.java                核心存储引擎
│   │   ├── Collection.java              集合实现
│   │   ├── StorageManager.java          存储管理器（单例）
│   │   └── FileManager.java             文件管理（持久化+压缩）
│   ├── cache/
│   │   └── LRUCache.java               LRU 缓存
│   ├── index/
│   │   └── IndexManager.java            索引管理
│   ├── wal/
│   │   └── WALManager.java              WAL 日志管理
│   ├── command/                         命令层
│   │   ├── CommandInfo.java             自定义注解
│   │   ├── CommandParser.java           命令解析器
│   │   └── CommandExecutor.java         命令执行器
│   ├── server/                          服务端
│   │   ├── Server.java                  服务器主类
│   │   └── ClientHandler.java           客户端处理线程
│   ├── client/                          客户端
│   │   ├── Client.java                  交互式命令行
│   │   └── MyNoSQLClient.java           Java API
│   ├── cluster/                         集群
│   │   ├── ClusterConfig.java           集群配置
│   │   └── ReplicationManager.java      主从复制
│   └── gui/
│       └── DatabaseGUI.java             Swing 图形界面
└── src/test/java/com/mynosql/
    └── KVEngineTest.java                单元测试
```

## 集群部署

```bash
# 启动 Master
java -cp out com.mynosql.server.Server --role master --port 9527

# 启动 Slave 1
java -cp out com.mynosql.server.Server --role slave --port 9528 --master localhost:9527

# 启动 Slave 2
java -cp out com.mynosql.server.Server --role slave --port 9529 --master localhost:9527
```

## OOP 设计亮点

| 设计原则 | 体现位置 |
|---------|---------|
| 封装 | ValueWrapper 统一封装多种类型的值 |
| 继承 | AbstractStorage → KVEngine |
| 多态 | Storage 接口，Collection 和 KVEngine 都实现 |
| 单例模式 | StorageManager 全局唯一 |
| 策略模式 | CommandExecutor 的命令分发 |
| 观察者模式 | 数据变更自动通知缓存更新 |
| 工厂模式 | CommandParser 根据字符串创建命令对象 |

## 创新点

1. LRU 缓存 + 命中率统计 — 课堂没教
2. WAL 日志 + 崩溃恢复 — 课堂没教
3. 文件 Rotate + GZIP 压缩 — 课堂没教
4. RESTful 风格 Socket 协议 — 课堂没教
5. MVC 分层架构 — GUI + 逻辑 + 存储分离
6. Swing GUI 图形界面 — 课堂可能只简单提过
