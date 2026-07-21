package com.mynosql;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

/**
 * 可独立运行的端到端验收测试，不依赖 Maven 或 JUnit。
 *
 * <p>覆盖多客户端集合隔离、索引更新一致性、复杂值更新与 checkpoint 后重启恢复。
 * 运行示例：
 * {@code java -cp out com.mynosql.AcceptanceSmokeTest dist/MyNoSQL-1.0.0.jar}</p>
 */
public final class AcceptanceSmokeTest {

    private AcceptanceSmokeTest() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            throw new IllegalArgumentException("Usage: AcceptanceSmokeTest <path-to-MyNoSQL.jar>");
        }

        Path jar = Path.of(args[0]).toAbsolutePath();
        if (!Files.isRegularFile(jar)) {
            throw new IllegalArgumentException("Jar not found: " + jar);
        }

        Path workDir = Files.createTempDirectory("mynosql-acceptance-");
        int port = availablePort();
        Process server = null;
        try {
            server = startServer(jar, workDir, port);
            waitForServer(port);

            try (Connection first = new Connection(port); Connection second = new Connection(port)) {
                expect(first.send("createCollection alpha"), "STATUS:OK");
                expect(first.send("use alpha"), "STATUS:OK");
                expect(first.send("put scoped alpha-value"), "STATUS:OK");
                expect(second.send("put scoped default-value"), "STATUS:OK");
                expect(first.send("get scoped"), "alpha-value");
                expect(second.send("get scoped"), "default-value");

                expect(first.send("createIndex value"), "STATUS:OK");
                expect(first.send("put indexed old"), "STATUS:OK");
                expect(first.send("update indexed new"), "STATUS:OK");
                expect(first.send("findByIndex value old"), "没有找到");
                expect(first.send("findByIndex value new"), "indexed = new");

                expect(first.send("putL tags blue"), "STATUS:OK");
                expect(first.send("putL tags green"), "STATUS:OK");
                expect(first.send("get tags"), "green");
                expect(first.send("putS skills Java"), "STATUS:OK");
                expect(first.send("putS skills Java"), "元素已存在");
                expect(first.send("putTyped code STRING 001"), "(STRING)");
                expect(first.send("REST PUT /collections/alpha/restKey rest-value"), "STATUS:OK");
                expect(first.send("REST GET /collections/alpha/restKey"), "rest-value");
                expect(first.send("scan"), "skills\tSET\t");
                expect(first.send("rotate"), "GZIP");
                expect(first.send("checkpoint"), "WAL checkpoint 完成");

                // checkpoint 后制造未落盘变更，验证真正的崩溃恢复顺序。
                expect(first.send("update indexed newest"), "STATUS:OK");
                expect(first.send("putS crashSet one"), "STATUS:OK");
                expect(first.send("putS crashSet two"), "STATUS:OK");
                expect(first.send("update neverCreated value"), "不存在");
            }

            stop(server);
            server = startServer(jar, workDir, port);
            waitForServer(port);
            try (Connection restarted = new Connection(port)) {
                expect(restarted.send("use alpha"), "STATUS:OK");
                expect(restarted.send("get scoped"), "alpha-value");
                expect(restarted.send("get indexed"), "newest");
                expect(restarted.send("get tags"), "green");
                expect(restarted.send("get skills"), "Java");
                expect(restarted.send("get code"), "001");
                expect(restarted.send("get restKey"), "rest-value");
                expect(restarted.send("get crashSet"), "two");
                expect(restarted.send("get neverCreated"), "不存在");
            }

            try (var files = Files.list(workDir.resolve("data"))) {
                if (files.noneMatch(path -> path.getFileName().toString().endsWith(".gz"))) {
                    throw new AssertionError("rotate did not create a .gz archive");
                }
            }

            System.out.println("ACCEPTANCE_SMOKE_TEST_PASSED");
        } finally {
            stop(server);
            deleteRecursively(workDir);
        }
    }

    private static Process startServer(Path jar, Path workDir, int port) throws IOException {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        ProcessBuilder builder = new ProcessBuilder(java, "-jar", jar.toString(), "--port", String.valueOf(port));
        builder.directory(workDir.toFile());
        builder.redirectErrorStream(true);
        builder.redirectOutput(workDir.resolve("server.log").toFile());
        return builder.start();
    }

    private static void waitForServer(int port) throws Exception {
        for (int attempt = 0; attempt < 50; attempt++) {
            try (Socket ignored = new Socket("127.0.0.1", port)) {
                return;
            } catch (IOException ignored) {
                Thread.sleep(100);
            }
        }
        throw new AssertionError("Server did not become available on port " + port);
    }

    private static int availablePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static void expect(String response, String expectedText) {
        if (!response.contains(expectedText)) {
            throw new AssertionError("Expected '" + expectedText + "' but received:\n" + response);
        }
    }

    private static void stop(Process process) throws InterruptedException {
        if (process == null || !process.isAlive()) {
            return;
        }
        process.destroyForcibly();
        process.waitFor();
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (var paths = Files.walk(root)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }

    private static final class Connection implements AutoCloseable {
        private final Socket socket;
        private final BufferedReader reader;
        private final PrintWriter writer;

        private Connection(int port) throws IOException {
            socket = new Socket("127.0.0.1", port);
            reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            writer = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
        }

        private String send(String command) throws IOException {
            writer.println(command);
            StringBuilder response = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null && !line.isEmpty()) {
                response.append(line).append('\n');
            }
            return response.toString();
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
