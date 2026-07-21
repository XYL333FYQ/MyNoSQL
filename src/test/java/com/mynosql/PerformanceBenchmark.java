package com.mynosql;

import com.mynosql.common.ValueWrapper;
import com.mynosql.storage.KVEngine;

/**
 * 核心 KV 引擎的可重复性能测试。
 *
 * <p>运行：{@code java -cp out-test;out com.mynosql.PerformanceBenchmark 100000}</p>
 */
public final class PerformanceBenchmark {

    private PerformanceBenchmark() {
    }

    public static void main(String[] args) {
        int records = args.length == 0 ? 100_000 : Integer.parseInt(args[0]);
        if (records <= 0) {
            throw new IllegalArgumentException("records must be positive");
        }

        KVEngine engine = new KVEngine();
        long writeStart = System.nanoTime();
        for (int i = 0; i < records; i++) {
            engine.put("key-" + i, new ValueWrapper("value-" + i));
        }
        long writeNanos = System.nanoTime() - writeStart;

        long readStart = System.nanoTime();
        for (int i = 0; i < records; i++) {
            if (engine.get("key-" + i) == null) {
                throw new AssertionError("missing key-" + i);
            }
        }
        long readNanos = System.nanoTime() - readStart;

        System.out.printf("records=%d, write=%.2f ops/s, read=%.2f ops/s%n",
                records, throughput(records, writeNanos), throughput(records, readNanos));
    }

    private static double throughput(int operations, long elapsedNanos) {
        return operations * 1_000_000_000.0 / elapsedNanos;
    }
}
