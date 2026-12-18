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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies revisions, durability, backdating and engine-local memo state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncrementalQueryEngineTest {

    @Test
    @DisplayName("new engine starts at revision one and only changed pairs advance it")
    void advancesOnlyForChanges() {
        final InputDef<String, Integer> input = InputDef.of("number");
        final List<String> revisions = new ArrayList<>();
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Records applying revisions and changed-pair counts. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void revisionStarted(final long revision, final int changedInputs) {
                revisions.add(revision + ":" + changedInputs);
            }
        };
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().listener(listener).build()) {
            assertAll(
                    () -> assertThat(engine.revision()).isEqualTo(1L),
                    () -> assertThat(engine.openSnapshots()).isZero(),
                    () -> assertThat(engine.toString())
                            .isEqualTo("IncrementalQueryEngine[revision=1, openSnapshots=0, memos=0]"));

            engine.update(writer -> {
                writer.set(input, "a", 1);
                writer.set(input, "b", 2);
            });
            engine.update(writer -> writer.set(input, "a", 1));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.isCancelled()).isFalse();
            }

            assertAll(
                    () -> assertThat(engine.revision()).isEqualTo(2L),
                    () -> assertThat(revisions).containsExactly("2:2"));
        }
    }

    @Test
    @DisplayName("equivalent child backdates and cuts off its caller")
    void backdatesEquivalentValues() {
        final InputDef<String, String> text = InputDef.of("text");
        final AtomicInteger lengthExecutions = new AtomicInteger();
        final AtomicInteger reportExecutions = new AtomicInteger();
        final QueryDef<String, Integer> length = QueryDef.of("length", (context, key) -> {
            lengthExecutions.incrementAndGet();
            return context.input(text, key).trim().length();
        });
        final QueryDef<String, String> report = QueryDef.of("report", (context, key) -> {
            reportExecutions.incrementAndGet();
            return "length=" + context.get(length, key);
        });

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(text, "doc", "abc"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(report, "doc")).isEqualTo("length=3");
            }
            engine.update(writer -> writer.set(text, "doc", "abc "));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(report, "doc")).isEqualTo("length=3");
            }

            assertAll(
                    () -> assertThat(lengthExecutions).hasValue(2),
                    () -> assertThat(reportExecutions).hasValue(1),
                    () -> assertThat(engine.statistics().backdates()).isEqualTo(1L),
                    () -> assertThat(engine.inspect(length, "doc"))
                            .isEqualTo(new MemoInfo("MEMO", 2L, 3L, 0, 1)),
                    () -> assertThat(engine.inspect(report, "doc"))
                            .isEqualTo(new MemoInfo("MEMO", 2L, 3L, 0, 1)));
        }
    }

    @Test
    @DisplayName("noBackdate propagates equivalent recomputation to callers")
    void honorsNoBackdate() {
        final InputDef<String, String> text = InputDef.of("text");
        final AtomicInteger reportExecutions = new AtomicInteger();
        final QueryDef<String, Integer> length = QueryDef.<String, Integer>builder("length", (context, key) ->
                context.input(text, key).trim().length()).noBackdate().build();
        final QueryDef<String, Integer> report = QueryDef.of("report", (context, key) -> {
            reportExecutions.incrementAndGet();
            return context.get(length, key);
        });

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(text, "doc", "abc"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(report, "doc")).isEqualTo(3);
            }
            engine.update(writer -> writer.set(text, "doc", "abc "));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(report, "doc")).isEqualTo(3);
            }
            assertThat(reportExecutions).hasValue(2);
        }
    }

    @Test
    @DisplayName("durability vector chooses shallow and deep verification")
    void verifiesByDurability() {
        final InputDef<String, Integer> values = InputDef.of("values");
        final InputDef<String, Integer> noise = InputDef.of("noise");
        final AtomicInteger highExecutions = new AtomicInteger();
        final AtomicInteger lowExecutions = new AtomicInteger();
        final QueryDef<String, Integer> high = QueryDef.of("high", (context, key) -> {
            highExecutions.incrementAndGet();
            return context.input(values, key);
        });
        final QueryDef<String, Integer> low = QueryDef.of("low", (context, key) -> {
            lowExecutions.incrementAndGet();
            return context.input(values, key);
        });

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> {
                writer.set(values, "high", 1, Durability.HIGH);
                writer.set(values, "low", 2, Durability.LOW);
                writer.set(noise, "low", 0, Durability.LOW);
                writer.set(noise, "high", 0, Durability.HIGH);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(high, "high")).isEqualTo(1);
                assertThat(snapshot.get(low, "low")).isEqualTo(2);
            }
            final long shallowBefore = engine.statistics().shallowVerifications();
            final long deepBefore = engine.statistics().deepVerifications();

            engine.update(writer -> writer.set(noise, "low", 1, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(high, "high")).isEqualTo(1);
            }
            assertAll(
                    () -> assertThat(engine.statistics().shallowVerifications() - shallowBefore).isEqualTo(1L),
                    () -> assertThat(engine.statistics().deepVerifications() - deepBefore).isZero(),
                    () -> assertThat(highExecutions).hasValue(1));

            final long deepSecondBefore = engine.statistics().deepVerifications();
            engine.update(writer -> writer.set(noise, "high", 1, Durability.HIGH));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(low, "low")).isEqualTo(2);
            }
            assertAll(
                    () -> assertThat(engine.statistics().deepVerifications() - deepSecondBefore).isEqualTo(1L),
                    () -> assertThat(lowExecutions).hasValue(1));
        }
    }

    @Test
    @DisplayName("durability downgrade changes a memo even when its value is equivalent")
    void refusesBackdatingAfterDurabilityDowngrade() {
        final InputDef<String, Integer> input = InputDef.of("number");
        final QueryDef<String, Integer> value = QueryDef.of("value", (context, key) -> context.input(input, key));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(input, "k", 1, Durability.HIGH));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(value, "k")).isEqualTo(1);
            }
            engine.update(writer -> writer.set(input, "k", 1, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(value, "k")).isEqualTo(1);
            }

            assertAll(
                    () -> assertThat(engine.inspect(value, "k").changedAt()).isEqualTo(3L),
                    () -> assertThat(engine.inspect(value, "k").durability()).isZero(),
                    () -> assertThat(engine.statistics().backdates()).isZero());
        }
    }

    @Test
    @DisplayName("a value change remains visible when durability decreases")
    void invalidatesAfterValueAndDurabilityChange() {
        final InputDef<String, String> input = InputDef.of("text");
        final AtomicInteger executions = new AtomicInteger();
        final QueryDef<String, String> value = QueryDef.of("value", (context, key) -> {
            executions.incrementAndGet();
            return context.input(input, key);
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(input, "k", "a", Durability.HIGH));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(value, "k")).isEqualTo("a");
            }
            engine.update(writer -> writer.set(input, "k", "b", Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(value, "k")).isEqualTo("b");
            }

            assertAll(
                    () -> assertThat(executions).hasValue(2),
                    () -> assertThat(engine.inspect(value, "k"))
                            .isEqualTo(new MemoInfo("MEMO", 3L, 3L, 0, 1)));
        }
    }

    @Test
    @DisplayName("durability-only upgrade backdates a child and cuts off its caller")
    void revalidatesDurabilityOnlyChange() {
        final InputDef<String, Integer> input = InputDef.of("number");
        final AtomicInteger childExecutions = new AtomicInteger();
        final AtomicInteger parentExecutions = new AtomicInteger();
        final QueryDef<String, Integer> child = QueryDef.of("child", (context, key) -> {
            childExecutions.incrementAndGet();
            return context.input(input, key);
        });
        final QueryDef<String, Integer> parent = QueryDef.of("parent", (context, key) -> {
            parentExecutions.incrementAndGet();
            return context.get(child, key);
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(input, "k", 1, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(parent, "k")).isEqualTo(1);
            }
            engine.update(writer -> writer.set(input, "k", 1, Durability.HIGH));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(parent, "k")).isEqualTo(1);
            }

            assertAll(
                    () -> assertThat(engine.revision()).isEqualTo(3L),
                    () -> assertThat(childExecutions).hasValue(2),
                    () -> assertThat(parentExecutions).hasValue(1),
                    () -> assertThat(engine.statistics().backdates()).isEqualTo(1L),
                    () -> assertThat(engine.inspect(child, "k"))
                            .isEqualTo(new MemoInfo("MEMO", 2L, 3L, 2, 1)));
        }
    }

    @Test
    @DisplayName("equivalent value is not backdated when the dependency branch becomes less durable")
    void doesNotBackdateLessDurableBranch() {
        final InputDef<String, String> high = InputDef.of("high");
        final InputDef<String, String> low = InputDef.of("low");
        final AtomicInteger parentExecutions = new AtomicInteger();
        final QueryDef<String, Integer> child = QueryDef.of("child", (context, key) ->
                "a".equals(context.input(high, key)) ? 1 : context.input(low, key).length());
        final QueryDef<String, Integer> parent = QueryDef.of("parent", (context, key) -> {
            parentExecutions.incrementAndGet();
            return context.get(child, key);
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> {
                writer.set(high, "k", "a", Durability.HIGH);
                writer.set(low, "k", "x", Durability.LOW);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(parent, "k")).isEqualTo(1);
            }
            engine.update(writer -> writer.set(high, "k", "b", Durability.HIGH));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(parent, "k")).isEqualTo(1);
            }
            engine.update(writer -> writer.set(low, "k", "yy", Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(parent, "k")).isEqualTo(2);
            }

            assertAll(
                    () -> assertThat(engine.statistics().backdates()).isZero(),
                    () -> assertThat(parentExecutions).hasValue(3),
                    () -> assertThat(engine.inspect(parent, "k").durability()).isZero());
        }
    }

    @Test
    @DisplayName("untracked, absent, removed and zero-dependency memos follow revision rules")
    void handlesDependencyEdgeCases() {
        final InputDef<String, Integer> input = InputDef.of("number");
        final AtomicInteger untrackedExecutions = new AtomicInteger();
        final AtomicInteger constantExecutions = new AtomicInteger();
        final QueryDef<String, Integer> optional = QueryDef.of("optional", (context, key) -> {
            final Integer result = context.inputOrNull(input, key);
            return result == null ? 0 : result;
        });
        final QueryDef<String, Integer> untracked = QueryDef.of("untracked", (context, key) -> {
            context.reportUntrackedRead();
            return untrackedExecutions.incrementAndGet();
        });
        final QueryDef<String, Integer> constant = QueryDef.of("constant", (context, key) -> {
            constantExecutions.incrementAndGet();
            return 7;
        });

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(optional, "k")).isZero();
                assertThat(snapshot.get(untracked, "k")).isEqualTo(1);
                assertThat(snapshot.get(untracked, "k")).isEqualTo(1);
                assertThat(snapshot.get(constant, "k")).isEqualTo(7);
            }
            engine.update(writer -> writer.set(input, "k", 4, Durability.HIGH));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(optional, "k")).isEqualTo(4);
                assertThat(snapshot.get(untracked, "k")).isEqualTo(2);
                assertThat(snapshot.get(constant, "k")).isEqualTo(7);
            }
            engine.update(writer -> writer.remove(input, "k"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(optional, "k")).isZero();
                assertThat(snapshot.get(untracked, "k")).isEqualTo(3);
                assertThat(snapshot.get(constant, "k")).isEqualTo(7);
            }
            engine.update(writer -> writer.remove(input, "k"));

            assertAll(
                    () -> assertThat(engine.revision()).isEqualTo(3L),
                    () -> assertThat(constantExecutions).hasValue(1),
                    () -> assertThat(engine.inspect(constant, "k").durability()).isEqualTo(2),
                    () -> assertThat(engine.inspect(optional, "k").durability()).isZero());
        }
    }

    @Test
    @DisplayName("definition identities retain independent state in different engines")
    void isolatesEngines() {
        final InputDef<String, Integer> input = InputDef.of("number");
        final QueryDef<String, Integer> value = QueryDef.of("value", (context, key) -> context.input(input, key));
        try (IncrementalQueryEngine first = IncrementalQueryEngine.builder().build();
             IncrementalQueryEngine second = IncrementalQueryEngine.builder().build()) {
            first.update(writer -> writer.set(input, "k", 1));
            second.update(writer -> writer.set(input, "k", 2));
            try (Snapshot firstSnapshot = first.snapshot(); Snapshot secondSnapshot = second.snapshot()) {
                assertAll(
                        () -> assertThat(firstSnapshot.get(value, "k")).isEqualTo(1),
                        () -> assertThat(secondSnapshot.get(value, "k")).isEqualTo(2));
            }
        }
    }
}
