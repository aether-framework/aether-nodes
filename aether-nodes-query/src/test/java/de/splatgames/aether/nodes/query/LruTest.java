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

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.CycleStrategy;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic LRU value eviction and evicted-memo restoration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LruTest {

    @Test
    @DisplayName("LRU evicts the least recently verified value and breaks ties by slot creation order")
    void evictsLeastRecentlyVerified() {
        final InputDef<String, String> text = InputDef.of("text");
        final InputDef<String, Integer> noise = InputDef.of("noise");
        final QueryDef<String, Integer> length = QueryDef.of(
                "length", (context, key) -> context.input(text, key).length());
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().lru(length, 1).build()) {
            engine.update(writer -> {
                writer.set(text, "a", "a");
                writer.set(text, "b", "bb");
                writer.set(noise, "n", 0);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                assertAll(
                        () -> assertThat(snapshot.get(length, "a")).isEqualTo(1),
                        () -> assertThat(snapshot.get(length, "b")).isEqualTo(2));
            }

            engine.update(writer -> writer.set(noise, "n", 1));

            assertAll(
                    () -> assertThat(engine.inspect(length, "a").state()).isEqualTo("EVICTED"),
                    () -> assertThat(engine.inspect(length, "b").state()).isEqualTo("MEMO"),
                    () -> assertThat(engine.statistics().evictions()).isEqualTo(1L),
                    () -> assertThat(engine.statistics().liveMemos()).isEqualTo(1L));
        }
    }

    @Test
    @DisplayName("a current evicted memo executes once and retains its changed revision")
    void currentEvictedMemoReexecutes() {
        final AtomicInteger executions = new AtomicInteger();
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> {
            executions.incrementAndGet();
            return key.length();
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().lru(query, 1).build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(query, "a");
                snapshot.get(query, "bb");
            }
            final long changedAt = engine.inspect(query, "a").changedAt();
            assertThat(engine.tryUpdate(writer -> {
            }, Duration.ofSeconds(1L))).isTrue();
            final long before = engine.statistics().executions();

            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(query, "a")).isEqualTo(1);
            }

            assertAll(
                    () -> assertThat(engine.statistics().executions() - before).isEqualTo(1L),
                    () -> assertThat(engine.inspect(query, "a").changedAt()).isEqualTo(changedAt),
                    () -> assertThat(engine.statistics().backdates()).isZero());
        }
    }

    @Test
    @DisplayName("a shallow-verifiable evicted memo counts verification and executes without a reuse event")
    void shallowEvictedMemoReexecutes() {
        final InputDef<String, Integer> stable = InputDef.of("stable");
        final InputDef<String, Integer> noise = InputDef.of("noise");
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> context.input(stable, key));
        final AtomicInteger reused = new AtomicInteger();
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Counts reuse events, which restoring an evicted root must not emit. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void reused(@NotNull final de.splatgames.aether.nodes.pipeline.query.QueryFrame frame,
                               final boolean deepVerified) {
                reused.incrementAndGet();
            }
        };
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .lru(query, 1).listener(listener).build()) {
            engine.update(writer -> {
                writer.set(stable, "a", 1, Durability.HIGH);
                writer.set(stable, "b", 2, Durability.HIGH);
                writer.set(noise, "n", 0, Durability.LOW);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(query, "a");
                snapshot.get(query, "b");
            }
            engine.update(writer -> writer.set(noise, "n", 1, Durability.LOW));
            final long shallowBefore = engine.statistics().shallowVerifications();
            final long executionsBefore = engine.statistics().executions();

            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(query, "a")).isEqualTo(1);
            }

            assertAll(
                    () -> assertThat(engine.statistics().shallowVerifications() - shallowBefore).isEqualTo(1L),
                    () -> assertThat(engine.statistics().executions() - executionsBefore).isEqualTo(1L),
                    () -> assertThat(reused).hasValue(0));
        }
    }

    @Test
    @DisplayName("a clean evicted dependency stays evicted while its parent verifies without execution")
    void evictedDependencyKeepsDependentsGreen() {
        final InputDef<String, Integer> value = InputDef.of("value");
        final InputDef<String, Integer> noise = InputDef.of("noise");
        final QueryDef<String, Integer> parse = QueryDef.of("parse", (context, key) -> context.input(value, key));
        final QueryDef<String, Integer> check = QueryDef.of("check", (context, key) -> context.get(parse, key) + 1);
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().lru(parse, 1).build()) {
            engine.update(writer -> {
                writer.set(value, "a", 1, Durability.HIGH);
                writer.set(value, "b", 2, Durability.HIGH);
                writer.set(noise, "n", 0, Durability.HIGH);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(check, "a");
                snapshot.get(parse, "b");
            }
            engine.update(writer -> writer.set(noise, "n", 1, Durability.HIGH));
            final long evictedChangedAt = engine.inspect(parse, "a").changedAt();
            final long executionsBefore = engine.statistics().executions();
            final long deepBefore = engine.statistics().deepVerifications();
            final long backdatesBefore = engine.statistics().backdates();

            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(check, "a")).isEqualTo(2);
            }
            assertAll(
                    () -> assertThat(engine.statistics().executions() - executionsBefore).isZero(),
                    () -> assertThat(engine.statistics().deepVerifications() - deepBefore).isEqualTo(2L),
                    () -> assertThat(engine.inspect(parse, "a").state()).isEqualTo("EVICTED"),
                    () -> assertThat(engine.inspect(parse, "a").verifiedAt()).isEqualTo(engine.revision()));

            final long memoHitsBefore = engine.statistics().memoHits();
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(parse, "a")).isEqualTo(1);
            }
            assertAll(
                    () -> assertThat(engine.statistics().executions() - executionsBefore).isEqualTo(1L),
                    () -> assertThat(engine.statistics().memoHits()).isEqualTo(memoHitsBefore),
                    () -> assertThat(engine.inspect(parse, "a").changedAt()).isEqualTo(evictedChangedAt),
                    () -> assertThat(engine.statistics().backdates()).isEqualTo(backdatesBefore));
        }
    }

    @Test
    @DisplayName("restoring an evicted untracked memo marks its newly computed value as changed")
    void restoringEvictedUntrackedMemoUsesCurrentChangedRevision() {
        final AtomicInteger external = new AtomicInteger(1);
        final InputDef<String, Integer> noise = InputDef.of("noise");
        final QueryDef<String, Integer> child = QueryDef.of("child", (context, key) -> {
            context.reportUntrackedRead();
            return external.get();
        });
        final QueryDef<String, Integer> parent = QueryDef.of(
                "parent", (context, key) -> context.get(child, "a"));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().lru(child, 1).build()) {
            engine.update(writer -> writer.set(noise, "n", 0));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(parent, "p")).isEqualTo(1);
            }
            engine.update(writer -> writer.set(noise, "n", 1));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(parent, "p")).isEqualTo(1);
                assertThat(snapshot.get(child, "b")).isEqualTo(1);
            }
            engine.update(writer -> {
            });
            assertThat(engine.inspect(child, "a").state()).isEqualTo("EVICTED");
            external.set(2);

            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(child, "a")).isEqualTo(2);
            }

            assertThat(engine.inspect(child, "a").changedAt()).isEqualTo(engine.revision());
        }
    }

    @Test
    @DisplayName("a deeply verified evicted root executes once without a hit, backdate or changed revision")
    void deeplyVerifiedEvictedRootRestoresOnce() {
        final InputDef<String, Integer> stable = InputDef.of("stable");
        final InputDef<String, Integer> noise = InputDef.of("noise");
        final AtomicInteger executions = new AtomicInteger();
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> {
            executions.incrementAndGet();
            return context.input(stable, key);
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().lru(query, 1).build()) {
            engine.update(writer -> {
                writer.set(stable, "a", 1, Durability.HIGH);
                writer.set(stable, "b", 2, Durability.HIGH);
                writer.set(noise, "n", 0, Durability.HIGH);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(query, "a")).isEqualTo(1);
                assertThat(snapshot.get(query, "b")).isEqualTo(2);
            }
            final long changedAt = engine.inspect(query, "a").changedAt();
            engine.update(writer -> {
            });
            assertThat(engine.inspect(query, "a").state()).isEqualTo("EVICTED");
            engine.update(writer -> writer.set(noise, "n", 1, Durability.HIGH));
            final long executionsBefore = engine.statistics().executions();
            final long deepBefore = engine.statistics().deepVerifications();
            final long hitsBefore = engine.statistics().memoHits();
            final long backdatesBefore = engine.statistics().backdates();

            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(query, "a")).isEqualTo(1);
            }

            assertAll(
                    () -> assertThat(engine.statistics().executions() - executionsBefore).isEqualTo(1L),
                    () -> assertThat(engine.statistics().deepVerifications() - deepBefore).isEqualTo(1L),
                    () -> assertThat(engine.statistics().memoHits()).isEqualTo(hitsBefore),
                    () -> assertThat(engine.statistics().backdates()).isEqualTo(backdatesBefore),
                    () -> assertThat(engine.inspect(query, "a").changedAt()).isEqualTo(changedAt));
        }
    }

    @Test
    @DisplayName("a dirty evicted memo never passes a missing value to equivalence")
    void dirtyEvictedMemoTakesNewRevision() {
        final InputDef<String, Integer> value = InputDef.of("value");
        final InputDef<String, Integer> noise = InputDef.of("noise");
        final QueryDef<String, Integer> query = QueryDef.<String, Integer>builder(
                        "query", (context, key) -> context.input(value, key))
                .equivalence((previous, next) -> {
                    throw new AssertionError("equivalence must not run for an evicted memo");
                }).build();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().lru(query, 1).build()) {
            engine.update(writer -> {
                writer.set(value, "a", 1, Durability.HIGH);
                writer.set(value, "b", 2, Durability.HIGH);
                writer.set(noise, "n", 0, Durability.HIGH);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(query, "a");
                snapshot.get(query, "b");
            }
            engine.update(writer -> {
                writer.set(value, "a", 3, Durability.HIGH);
                writer.set(noise, "n", 1, Durability.HIGH);
            });

            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(query, "a")).isEqualTo(3);
            }
            assertThat(engine.inspect(query, "a").changedAt()).isEqualTo(engine.revision());
        }
    }

    @Test
    @DisplayName("capacity boundaries and evicted-heavy tables do not overcount values")
    void capacityBoundary() {
        final QueryDef<Integer, Integer> query = QueryDef.of("query", (context, key) -> key);
        final AtomicInteger events = new AtomicInteger();
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Counts dropped values. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void evicted(@NotNull final QueryDef<?, ?> definition, final int count) {
                events.addAndGet(count);
            }
        };
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .lru(query, 2).listener(listener).build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(query, 0);
                snapshot.get(query, 1);
            }
            engine.update(writer -> {
            });
            assertAll(
                    () -> assertThat(engine.statistics().evictions()).isZero(),
                    () -> assertThat(events).hasValue(0));

            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(query, 2);
            }
            engine.update(writer -> {
            });
            engine.update(writer -> {
            });
            assertAll(
                    () -> assertThat(engine.statistics().evictions()).isEqualTo(1L),
                    () -> assertThat(engine.statistics().liveMemos()).isEqualTo(2L),
                    () -> assertThat(events).hasValue(1));
        }
    }

    @Test
    @DisplayName("evicted memo retains accumulated values for a current parent walk")
    void evictedMemoKeepsAccumulations() {
        final Accumulator<String> trace = Accumulator.of("trace");
        final QueryDef<String, Integer> child = QueryDef.of("child", (context, key) -> {
            context.accumulate(trace, key);
            return key.length();
        });
        final QueryDef<List<String>, Integer> parent = QueryDef.of("parent", (context, keys) ->
                context.get(child, keys.getFirst()) + context.get(child, keys.getLast()));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().lru(child, 1).build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.accumulated(parent, List.of("a", "bb"), trace))
                        .containsExactly("a", "bb");
            }
            engine.update(writer -> {
            });

            final long before = engine.statistics().executions();
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.accumulated(parent, List.of("a", "bb"), trace))
                        .containsExactly("a", "bb");
            }
            assertThat(engine.statistics().executions() - before).isZero();
        }
    }

    @Test
    @DisplayName("evicted previous memos in fallback recovery take the current changed revision")
    void evictedPreviousInFallbackRegion() {
        final InputDef<String, Integer> input = InputDef.of("input");
        final AtomicReference<QueryDef<String, Integer>> firstRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> secondRef = new AtomicReference<>();
        final QueryDef<String, Integer> first = QueryDef.<String, Integer>builder("first", (context, key) -> {
                    context.input(input, key);
                    return context.get(secondRef.get(), key);
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> -1))
                .equivalence((previous, next) -> {
                    throw new AssertionError("an evicted fallback memo has no comparable value");
                })
                .build();
        final QueryDef<String, Integer> second = QueryDef.<String, Integer>builder(
                        "second", (context, key) -> context.get(firstRef.get(), key))
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> -1))
                .equivalence((previous, next) -> {
                    throw new AssertionError("an evicted fallback memo has no comparable value");
                })
                .build();
        firstRef.set(first);
        secondRef.set(second);
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .lru(first, 1).lru(second, 1).build()) {
            engine.update(writer -> {
                writer.set(input, "a", 1);
                writer.set(input, "b", 1);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(first, "a")).isEqualTo(-1);
                assertThat(snapshot.get(first, "b")).isEqualTo(-1);
            }
            engine.update(writer -> {
            });
            assertAll(
                    () -> assertThat(engine.inspect(first, "a").state()).isEqualTo("EVICTED"),
                    () -> assertThat(engine.inspect(second, "a").state()).isEqualTo("EVICTED"));
            engine.update(writer -> writer.set(input, "a", 2));

            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(first, "a")).isEqualTo(-1);
            }

            assertAll(
                    () -> assertThat(engine.inspect(first, "a").changedAt()).isEqualTo(engine.revision()),
                    () -> assertThat(engine.inspect(second, "a").changedAt()).isEqualTo(engine.revision()));
        }
    }

    @Test
    @DisplayName("live memo statistics match retained value states through eviction, sweep and republish rounds")
    void liveMemosMatchesMemoStates() {
        final int keyCount = 10;
        final InputDef<Integer, Integer> values = InputDef.of("values");
        final QueryDef<Integer, Integer> query = QueryDef.of(
                "query", (context, key) -> context.input(values, key));
        final Random random = new Random(0x5eedL);
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .lru(query, 3).sweepAfter(2).build()) {
            engine.update(writer -> {
                for (int key = 0; key < keyCount; key++) {
                    writer.set(values, key, key);
                }
            });
            for (int round = 0; round < 50; round++) {
                final int changedKey = random.nextInt(keyCount);
                final int changedValue = random.nextInt(1000);
                engine.update(writer -> writer.set(values, changedKey, changedValue));
                try (Snapshot snapshot = engine.snapshot()) {
                    snapshot.get(query, random.nextInt(keyCount));
                }
                long live = 0L;
                for (int key = 0; key < keyCount; key++) {
                    if ("MEMO".equals(engine.inspect(query, key).state())) {
                        live++;
                    }
                }
                assertThat(engine.statistics().liveMemos())
                        .as("round %s", round)
                        .isEqualTo(live)
                        .isNotNegative();
            }
        }
    }
}
