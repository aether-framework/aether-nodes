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

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lazy incremental input loading, reload semantics, durability and failure handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InputLoaderTest {

    @Test
    @DisplayName("root and provider reads share one loaded value across revisions")
    void loadsOnceAndMemoises() {
        final AtomicInteger loads = new AtomicInteger();
        final InputDef<String, String> file = InputDef.<String, String>builder("file")
                .loader(key -> {
                    loads.incrementAndGet();
                    return "abc";
                }).build();
        final InputDef<String, Integer> noise = InputDef.of("noise");
        final QueryDef<String, Integer> length = QueryDef.of(
                "length", (context, key) -> context.input(file, key).length());
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertAll(
                        () -> assertThat(snapshot.inputOrNull(file, "a.cfg")).isEqualTo("abc"),
                        () -> assertThat(snapshot.get(length, "a.cfg")).isEqualTo(3),
                        () -> assertThat(snapshot.get(length, "a.cfg")).isEqualTo(3));
            }
            engine.update(writer -> writer.set(noise, "n", 1));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(length, "a.cfg")).isEqualTo(3);
            }

            assertThat(loads).hasValue(1);
        }
    }

    @Test
    @DisplayName("loaded absence is memoized for optional reads and required reads fail without reloading")
    void loadedAbsence() {
        final AtomicInteger loads = new AtomicInteger();
        final InputDef<String, String> file = InputDef.<String, String>builder("file")
                .loader(key -> {
                    loads.incrementAndGet();
                    return null;
                }).build();
        final QueryDef<String, String> required = QueryDef.of(
                "required", (context, key) -> context.input(file, key));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertAll(
                    () -> assertThat(snapshot.inputOrNull(file, "missing")).isNull(),
                    () -> assertThatThrownBy(() -> snapshot.get(required, "missing"))
                            .isInstanceOf(QueryFailedException.class)
                            .hasRootCauseInstanceOf(NoSuchElementException.class)
                            .hasRootCauseMessage("no value for input \"file\" and key missing"),
                    () -> assertThat(snapshot.inputOrNull(file, "missing")).isNull(),
                    () -> assertThat(loads).hasValue(1),
                    () -> assertThat(engine.inspectInput(file, "missing").state())
                            .isEqualTo("LOADED_ABSENT"));
        }
    }

    @Test
    @DisplayName("reload changes only a retained state and refetches lazily")
    void reloadIsChangeOnlyWhenLoadedAndRefetches() {
        final AtomicReference<String> disk = new AtomicReference<>("one");
        final AtomicInteger loads = new AtomicInteger();
        final InputDef<String, String> file = InputDef.<String, String>builder("file")
                .loader(key -> {
                    loads.incrementAndGet();
                    return disk.get();
                }).build();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.reload(file, "never"));
            assertThat(engine.revision()).isEqualTo(1L);
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.inputOrNull(file, "k")).isEqualTo("one");
            }
            disk.set("two");
            engine.update(writer -> writer.reload(file, "k"));
            assertThat(engine.revision()).isEqualTo(2L);
            assertThat(loads).hasValue(1);

            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.inputOrNull(file, "k")).isEqualTo("two");
            }
            engine.update(writer -> writer.reload(file, "k"));
            engine.update(writer -> writer.reload(file, "k"));

            assertAll(
                    () -> assertThat(engine.revision()).isEqualTo(3L),
                    () -> assertThat(loads).hasValue(2));
        }
    }

    @Test
    @DisplayName("reload of a high-durability loaded absence invalidates its high-durability reader")
    void reloadOfLoadedAbsenceBumpsLoaderDurability() {
        final AtomicReference<String> disk = new AtomicReference<>();
        final InputDef<String, String> file = InputDef.<String, String>builder("file")
                .loader(key -> disk.get()).build();
        final AtomicInteger executions = new AtomicInteger();
        final QueryDef<String, Integer> exists = QueryDef.of("exists", (context, key) -> {
            executions.incrementAndGet();
            return context.inputOrNull(file, key) == null ? 0 : 1;
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .loaderDurability(file, Durability.HIGH).build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(exists, "k")).isZero();
            }
            assertThat(engine.inspect(exists, "k").durability()).isEqualTo(2);
            disk.set("present");

            engine.update(writer -> writer.reload(file, "k"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(exists, "k")).isEqualTo(1);
            }

            assertAll(
                    () -> assertThat(engine.revision()).isEqualTo(2L),
                    () -> assertThat(executions).hasValue(2));
        }
    }

    @Test
    @DisplayName("set, remove and reload obey last-operation-wins semantics")
    void setRemoveAndReloadOperations() {
        final AtomicReference<String> disk = new AtomicReference<>("disk");
        final AtomicInteger loads = new AtomicInteger();
        final InputDef<String, String> file = InputDef.<String, String>builder("file")
                .loader(key -> {
                    loads.incrementAndGet();
                    return disk.get();
                }).build();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(file, "k", "set"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.inputOrNull(file, "k")).isEqualTo("set");
            }
            engine.update(writer -> writer.remove(file, "k"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.inputOrNull(file, "k")).isEqualTo("disk");
            }
            engine.update(writer -> {
                writer.set(file, "k", "ignored");
                writer.reload(file, "k");
            });
            disk.set("reloaded");
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.inputOrNull(file, "k")).isEqualTo("reloaded");
            }
            engine.update(writer -> {
                writer.reload(file, "k");
                writer.set(file, "k", "last");
            });
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.inputOrNull(file, "k")).isEqualTo("last");
            }

            assertThat(loads).hasValue(2);
        }
    }

    @Test
    @DisplayName("an equivalent set at loader durability keeps the loaded status")
    void equalSetKeepsLoadedStatus() {
        final InputDef<String, String> file = InputDef.<String, String>builder("file")
                .loader(key -> "same").build();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.inputOrNull(file, "k");
            }
            engine.update(writer -> writer.set(file, "k", "same"));

            assertAll(
                    () -> assertThat(engine.revision()).isEqualTo(1L),
                    () -> assertThat(engine.inspectInput(file, "k").state()).isEqualTo("LOADED"));
        }
    }

    @Test
    @DisplayName("loader durability defaults to low and explicit high durability is retained")
    void loaderDurabilityDefaultIsLow() {
        final InputDef<String, Integer> low = InputDef.<String, Integer>builder("low")
                .loader(key -> 1).build();
        final InputDef<String, Integer> high = InputDef.<String, Integer>builder("high")
                .loader(key -> 2).build();
        final QueryDef<String, Integer> lowQuery = QueryDef.of("lowQuery", (context, key) -> context.input(low, key));
        final QueryDef<String, Integer> highQuery = QueryDef.of(
                "highQuery", (context, key) -> context.input(high, key));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .loaderDurability(high, Durability.HIGH).build(); Snapshot snapshot = engine.snapshot()) {
            snapshot.get(lowQuery, "k");
            snapshot.get(highQuery, "k");

            assertAll(
                    () -> assertThat(engine.inspect(lowQuery, "k").durability()).isZero(),
                    () -> assertThat(engine.inspect(highQuery, "k").durability()).isEqualTo(2));
        }
    }

    @Test
    @DisplayName("loader failures remain exact at roots, are wrapped at providers and are retried")
    void loaderFailuresPreserveBoundariesAndRetry() {
        final UnsupportedOperationException failure = new UnsupportedOperationException("disk");
        final AtomicInteger loads = new AtomicInteger();
        final InputDef<String, Integer> file = InputDef.<String, Integer>builder("file")
                .loader(key -> {
                    if (loads.getAndIncrement() < 2) {
                        throw failure;
                    }
                    return 7;
                }).build();
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> context.input(file, key));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertThatThrownBy(() -> snapshot.inputOrNull(file, "root")).isSameAs(failure);
                assertThatThrownBy(() -> snapshot.get(query, "provider"))
                        .isInstanceOfSatisfying(QueryFailedException.class, failed -> assertAll(
                                () -> assertThat(failed.getCause()).isSameAs(failure),
                                () -> assertThat(failed.frames())
                                        .extracting(frame -> frame.description())
                                        .containsExactly("query(provider)")));
            }
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.inputOrNull(file, "retry")).isEqualTo(7);
            }

            assertThat(loads).hasValue(3);
        }
    }

    @Test
    @DisplayName("a provider that catches loader failure publishes an untracked memo and retries next revision")
    void caughtLoaderFailureMakesMemoUntracked() {
        final AtomicBoolean fail = new AtomicBoolean(true);
        final InputDef<String, Integer> file = InputDef.<String, Integer>builder("file")
                .loader(key -> {
                    if (fail.getAndSet(false)) {
                        throw new IllegalStateException("disk");
                    }
                    return 4;
                }).build();
        final InputDef<String, Integer> noise = InputDef.of("noise");
        final AtomicInteger executions = new AtomicInteger();
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> {
            executions.incrementAndGet();
            try {
                return context.input(file, key);
            } catch (final IllegalStateException ignored) {
                return -1;
            }
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(query, "k")).isEqualTo(-1);
            }
            engine.update(writer -> writer.set(noise, "n", 1));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(query, "k")).isEqualTo(4);
            }

            assertAll(
                    () -> assertThat(executions).hasValue(2),
                    () -> assertThat(engine.inspect(query, "k").state()).isEqualTo("MEMO"));
        }
    }

    @Test
    @DisplayName("reload after a caught loader failure advances the revision and refreshes the untracked memo")
    void reloadAfterCaughtLoaderFailureRefreshesMemo() {
        final AtomicBoolean fail = new AtomicBoolean(true);
        final InputDef<String, Integer> file = InputDef.<String, Integer>builder("file")
                .loader(key -> {
                    if (fail.getAndSet(false)) {
                        throw new IllegalStateException("disk");
                    }
                    return 5;
                }).build();
        final AtomicInteger executions = new AtomicInteger();
        final QueryDef<String, Integer> size = QueryDef.of("size", (context, key) -> {
            executions.incrementAndGet();
            try {
                return context.input(file, key);
            } catch (final IllegalStateException ignored) {
                return -1;
            }
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(size, "a")).isEqualTo(-1);
            }
            final long revisionBeforeReload = engine.revision();

            engine.update(writer -> writer.reload(file, "a"));

            try (Snapshot snapshot = engine.snapshot()) {
                assertAll(
                        () -> assertThat(snapshot.get(size, "a")).isEqualTo(5),
                        () -> assertThat(snapshot.inputOrNull(file, "a")).isEqualTo(5),
                        () -> assertThat(snapshot.get(size, "a")).isEqualTo(5));
            }
            assertAll(
                    () -> assertThat(engine.revision()).isEqualTo(revisionBeforeReload + 1L),
                    () -> assertThat(executions).hasValue(2));
        }
    }

    @Test
    @DisplayName("remove after a caught loader failure advances the revision and refreshes the untracked memo")
    void removeAfterCaughtLoaderFailureRefreshesMemo() {
        final AtomicBoolean fail = new AtomicBoolean(true);
        final InputDef<String, Integer> file = InputDef.<String, Integer>builder("file")
                .loader(key -> {
                    if (fail.getAndSet(false)) {
                        throw new IllegalStateException("disk");
                    }
                    return 7;
                }).build();
        final QueryDef<String, Integer> size = QueryDef.of("size", (context, key) -> {
            try {
                return context.input(file, key);
            } catch (final IllegalStateException ignored) {
                return -1;
            }
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(size, "a")).isEqualTo(-1);
            }
            final long revisionBeforeRemove = engine.revision();

            engine.update(writer -> writer.remove(file, "a"));

            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(size, "a")).isEqualTo(7);
            }
            assertThat(engine.revision()).isEqualTo(revisionBeforeRemove + 1L);
        }
    }

    @Test
    @DisplayName("verification of a reloaded dependency executes its provider before loading once")
    void verificationDoesNotLoad() {
        final AtomicReference<Integer> disk = new AtomicReference<>(1);
        final AtomicInteger loads = new AtomicInteger();
        final AtomicInteger executions = new AtomicInteger();
        final InputDef<String, Integer> file = InputDef.<String, Integer>builder("file")
                .loader(key -> {
                    loads.incrementAndGet();
                    return disk.get();
                }).build();
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> {
            executions.incrementAndGet();
            return context.input(file, key);
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(query, "k");
            }
            disk.set(2);
            engine.update(writer -> writer.reload(file, "k"));
            final int loadsBefore = loads.get();
            final int executionsBefore = executions.get();

            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(query, "k")).isEqualTo(2);
            }

            assertAll(
                    () -> assertThat(loads.get() - loadsBefore).isEqualTo(1),
                    () -> assertThat(executions.get() - executionsBefore).isEqualTo(1));
        }
    }

    @Test
    @DisplayName("loader same-engine reentry fails with the literal contract and leaves the pair unloaded")
    void loaderReentryRejected() {
        final AtomicReference<Snapshot> snapshotRef = new AtomicReference<>();
        final AtomicReference<InputDef<String, Integer>> inputRef = new AtomicReference<>();
        final InputDef<String, Integer> input = InputDef.<String, Integer>builder("input")
                .loader(key -> snapshotRef.get().inputOrNull(inputRef.get(), key)).build();
        inputRef.set(input);
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            snapshotRef.set(snapshot);

            assertThatIllegalStateException().isThrownBy(() -> snapshot.inputOrNull(input, "k"))
                    .withMessage("a query provider or input loader of this incremental engine is running "
                            + "on this thread; providers read through QueryContext.get and loaders "
                            + "must not call the engine");
            assertThat(engine.inspectInput(input, "k").state()).isEqualTo("UNLOADED");
        }
    }

    @Test
    @DisplayName("reload on a loader-less input aborts the callback and leaves the revision usable")
    void reloadWithoutLoaderRejected() {
        final InputDef<String, Integer> plain = InputDef.of("plain");
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> engine.update(writer -> writer.reload(plain, "k")))
                    .withMessage("input \"plain\" has no loader");

            assertThat(engine.revision()).isEqualTo(1L);
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.inputOrNull(plain, "k")).isNull();
            }
        }
    }
}
