/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.nodes.examples.snippets.query;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.query.Durability;
import de.splatgames.aether.nodes.query.IncrementalQueryEngine;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.query.Snapshot;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Supplies complete incremental-query examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class IncrementalSnippets {

    /**
     * Text supplied by a host update.
     */
    private static final InputDef<String, String> TEXT = InputDef.of("text");

    /**
     * Plain text-length projection.
     */
    private static final QueryDef<String, Integer> LENGTH = QueryDef.of(
            "length", (context, key) -> context.input(TEXT, key).length());

    /**
     * Whitespace-insensitive length used to demonstrate backdating.
     */
    private static final QueryDef<String, Integer> TRIMMED_LENGTH = QueryDef.of(
            "trimmedLength", (context, key) -> context.input(TEXT, key).trim().length());

    /**
     * Caller whose execution is cut off after the child backdates.
     */
    private static final QueryDef<String, String> REPORT = QueryDef.of(
            "report", (context, key) -> "length=" + context.get(TRIMMED_LENGTH, key));

    /**
     * Concurrent fan-out caller whose result remains key ordered.
     */
    private static final QueryDef<List<String>, Integer> TOTAL_LENGTH = QueryDef.of(
            "totalLength", IncrementalSnippets::totalLength);

    /**
     * Prevents construction of the snippet container.
     */
    private IncrementalSnippets() {
    }

    /**
     * Publishes one input revision and reads a derived query.
     *
     * @return {@code 3}
     */
    public static int incrementalEngine() {
        // @formatter:off
        // @start region="incrementalEngine"
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(TEXT, "a.cfg", "abc"));
            try (Snapshot snapshot = engine.snapshot()) {
                return snapshot.get(LENGTH, "a.cfg");
            }
        }
        // @end
        // @formatter:on
    }

    /**
     * Runs concurrent roots and key-ordered fan-out on a caller-owned executor.
     *
     * @return {@code 7}
     * @throws Exception if the concurrent root cannot complete
     * @throws IllegalStateException if the executor does not stop after cancellation
     */
    public static int incrementalConcurrent() throws Exception {
        // @formatter:off
        // @start region="incrementalConcurrent"
        final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().executor(executor).build()) {
            engine.update(writer -> {
                writer.set(TEXT, "a.cfg", "abc");
                writer.set(TEXT, "b.cfg", "de");
            });
            try (Snapshot snapshot = engine.snapshot()) {
                final Future<Integer> other = executor.submit(() -> snapshot.get(LENGTH, "b.cfg"));
                return snapshot.get(TOTAL_LENGTH, List.of("a.cfg", "b.cfg")) + other.get(2L, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(2L, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                    if (!executor.awaitTermination(2L, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("the concurrent example executor did not stop");
                    }
                }
            } catch (final InterruptedException failure) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
                throw failure;
            }
        }
        // @end
        // @formatter:on
    }

    /**
     * Revalidates a caller after an equivalent child result backdates.
     *
     * @return {@code 1}
     */
    public static long incrementalBackdating() {
        // @formatter:off
        // @start region="incrementalBackdating"
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(TEXT, "a.cfg", "abc"));
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(REPORT, "a.cfg");
            }
            engine.update(writer -> writer.set(TEXT, "a.cfg", "abc  "));
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(REPORT, "a.cfg");
                return snapshot.statistics().backdates();
            }
        }
        // @end
        // @formatter:on
    }

    /**
     * Records stable and frequently changing inputs with explicit durability.
     *
     * @return {@code 2}
     */
    public static long incrementalDurability() {
        // @formatter:off
        // @start region="incrementalDurability"
        final String text = "library";
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> {
                writer.set(TEXT, "lib.cfg", text, Durability.HIGH);
                writer.set(TEXT, "open.cfg", "draft", Durability.LOW);
            });
            return engine.revision();
        }
        // @end
        // @formatter:on
    }

    /**
     * Maps every incremental cancellation reason at an API boundary.
     *
     * @return {@code "none"}
     */
    @NotNull
    public static String incrementalCancellation() {
        // @formatter:off
        // @start region="incrementalCancellation"
        final CancellationSource request = CancellationSource.create();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(TEXT, "a.cfg", "abc"));
            try (Snapshot snapshot = engine.snapshot(request.token())) {
                snapshot.get(LENGTH, "a.cfg");
                return "none";
            } catch (final QueryCancelledException cancelled) {
                return switch (cancelled.reason()) {
                    case NEW_REVISION -> "content modified";
                    case REQUESTED -> "request cancelled";
                    case CLOSED -> "server shutting down";
                };
            }
        }
        // @end
        // @formatter:on
    }

    /**
     * Applies an update only when the writer gate is available within a deadline.
     *
     * @return {@code true}
     */
    public static boolean incrementalTryUpdate() {
        // @formatter:off
        // @start region="incrementalTryUpdate"
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            return engine.tryUpdate(
                    writer -> writer.set(TEXT, "a.cfg", "abc"), Duration.ofMillis(100));
        }
        // @end
        // @formatter:on
    }

    /**
     * Reloads one loader-backed input after its external content changes.
     *
     * @return {@code 6}
     */
    public static int incrementalLoader() {
        // @formatter:off
        // @start region="incrementalLoader"
        final ConcurrentHashMap<String, String> disk = new ConcurrentHashMap<>();
        disk.put("a.cfg", "abc");
        final InputDef<String, String> file = InputDef.<String, String>builder("file")
                .loader(disk::get)
                .build();
        final QueryDef<String, Integer> size = QueryDef.of(
                "size", (context, path) -> context.input(file, path).length());
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .loaderDurability(file, Durability.MEDIUM)
                .build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(size, "a.cfg");
            }
            disk.put("a.cfg", "abcdef");
            engine.update(writer -> writer.reload(file, "a.cfg"));
            try (Snapshot snapshot = engine.snapshot()) {
                return snapshot.get(size, "a.cfg");
            }
        }
        // @end
        // @formatter:on
    }

    /**
     * Bounds retained query values while preserving metadata until the sweep age expires.
     *
     * @return {@code 1}
     */
    public static long incrementalMemory() {
        // @formatter:off
        // @start region="incrementalMemory"
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .lru(LENGTH, 1)
                .sweepAfter(64)
                .build()) {
            engine.update(writer -> {
                writer.set(TEXT, "a.cfg", "abc");
                writer.set(TEXT, "b.cfg", "de");
            });
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(LENGTH, "a.cfg");
                snapshot.get(LENGTH, "b.cfg");
            }
            engine.update(writer -> writer.set(TEXT, "c.cfg", "x"));
            return engine.statistics().evictions();
        }
        // @end
        // @formatter:on
    }

    /**
     * Dumps one retained query and its input dependency as Graphviz DOT.
     *
     * @return the deterministic graph text
     * @throws IOException if the in-memory append destination throws
     */
    @NotNull
    public static String incrementalDumpGraph() throws IOException {
        // @formatter:off
        // @start region="incrementalDumpGraph"
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(TEXT, "a.cfg", "abc"));
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(LENGTH, "a.cfg");
            }
            final StringBuilder dot = new StringBuilder();
            engine.dumpGraph(dot);
            return dot.toString();
        }
        // @end
        // @formatter:on
    }

    /**
     * Sums file lengths through key-ordered fan-out.
     *
     * @param context the active query context
     * @param files the file keys
     * @return the total length
     */
    private static int totalLength(@NotNull final QueryContext context, @NotNull final List<String> files) {
        return context.forkAll(LENGTH, files).stream().mapToInt(Integer::intValue).sum();
    }
}
