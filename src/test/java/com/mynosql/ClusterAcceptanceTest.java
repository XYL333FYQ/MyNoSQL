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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 可独立运行的 1 Master + 2 Slave 集群验收测试。 */
public final class ClusterAcceptanceTest {

    private ClusterAcceptanceTest() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Usage: ClusterAcceptanceTest <jar>");
        Path jar = Path.of(args[0]).toAbsolutePath();
        Path root = Files.createTempDirectory("mynosql-cluster-");
        List<Process> processes = new ArrayList<>();
        try {
            int masterPort = availablePort();
            int slave1Port = distinctPort(masterPort);
            int slave2Port = distinctPort(masterPort, slave1Port);
            Path config = root.resolve("cluster.conf");
            Files.writeString(config,
                    "master=localhost:" + masterPort + "\n"
                            + "slave1=localhost:" + slave1Port + "\n"
                            + "slave2=localhost:" + slave2Port + "\n",
                    StandardCharsets.UTF_8);

            processes.add(startNode(jar, root, "slave1", "slave", slave1Port, null));
            processes.add(startNode(jar, root, "slave2", "slave", slave2Port, null));
            waitForServer(slave1Port);
            waitForServer(slave2Port);
            processes.add(startNode(jar, root, "master", "master", masterPort, config));
            waitForServer(masterPort);

            try (Connection master = new Connection(masterPort)) {
                expect(master.send("createCollection replicated"), "STATUS:OK");
                expect(master.send("use replicated"), "STATUS:OK");
                expect(master.send("put answer 42"), "STATUS:OK");
                expect(master.send("putS skills Java"), "STATUS:OK");
            }

            waitForValue(slave1Port, "replicated", "answer", "42");
            waitForValue(slave2Port, "replicated", "answer", "42");
            waitForValue(slave1Port, "replicated", "skills", "Java");

            try (Connection slave = new Connection(slave1Port)) {
                String response = slave.send("put forbidden value");
                expect(response, "STATUS:ERROR");
                expect(response, "只读备份");
            }
            System.out.println("CLUSTER_ACCEPTANCE_TEST_PASSED");
        } finally {
            for (Process process : processes) stop(process);
            deleteRecursively(root);
        }
    }

    private static Process startNode(Path jar, Path root, String name, String role,
                                     int port, Path config) throws IOException {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        List<String> command = new ArrayList<>();
        command.add(java);
        command.add("-Dmynosql.data.dir=" + root.resolve(name + "-data"));
        command.add("-jar");
        command.add(jar.toString());
        command.add("--role");
        command.add(role);
        command.add("--port");
        command.add(String.valueOf(port));
        if (config != null) {
            command.add("--config");
            command.add(config.toString());
        }
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(root.toFile());
        builder.redirectErrorStream(true);
        builder.redirectOutput(root.resolve(name + ".log").toFile());
        return builder.start();
    }

    private static void waitForValue(int port, String collection, String key, String value)
            throws Exception {
        for (int attempt = 0; attempt < 60; attempt++) {
            try (Connection connection = new Connection(port)) {
                String use = connection.send("use " + collection);
                if (use.contains("STATUS:OK") && connection.send("get " + key).contains(value)) return;
            } catch (IOException ignored) {
                // 节点可能仍在启动或复制任务尚未完成。
            }
            Thread.sleep(100);
        }
        throw new AssertionError("replication timeout for " + collection + "/" + key);
    }

    private static void waitForServer(int port) throws Exception {
        for (int attempt = 0; attempt < 50; attempt++) {
            try (Socket ignored = new Socket("127.0.0.1", port)) {
                return;
            } catch (IOException ignored) {
                Thread.sleep(100);
            }
        }
        throw new AssertionError("server did not start on port " + port);
    }

    private static int distinctPort(int... used) throws IOException {
        while (true) {
            int candidate = availablePort();
            boolean duplicate = false;
            for (int port : used) duplicate |= candidate == port;
            if (!duplicate) return candidate;
        }
    }

    private static int availablePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static void expect(String response, String expected) {
        if (!response.contains(expected)) {
            throw new AssertionError("Expected '" + expected + "' but received:\n" + response);
        }
    }

    private static void stop(Process process) throws InterruptedException {
        if (process == null || !process.isAlive()) return;
        process.destroyForcibly();
        process.waitFor();
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) return;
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
            reader = new BufferedReader(new InputStreamReader(
                    socket.getInputStream(), StandardCharsets.UTF_8));
            writer = new PrintWriter(new OutputStreamWriter(
                    socket.getOutputStream(), StandardCharsets.UTF_8), true);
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
