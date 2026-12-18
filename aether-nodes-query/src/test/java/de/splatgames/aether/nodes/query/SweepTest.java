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
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies revision-age sweeping of query slots and retained input-slot dependencies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SweepTest {

    @Test
    @DisplayName("a memo survives the exact age boundary and is removed one revision later")
    void removesUnverifiedMemos() {
        final InputDef<String, Integer> noise = InputDef.of("noise");
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> key.length());
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().sweepAfter(1).build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(query, "a")).isEqualTo(1);
            }
            engine.update(writer -> writer.set(noise, "n", 1));
            assertAll(
                    () -> assertThat(engine.revision()).isEqualTo(2L),
                    () -> assertThat(engine.inspect(query, "a").state()).isEqualTo("MEMO"));

            engine.update(writer -> writer.set(noise, "n", 2));

            assertAll(
                    () -> assertThat(engine.revision()).isEqualTo(3L),
                    () -> assertThat(engine.inspect(query, "a").state()).isEqualTo("EMPTY"),
                    () -> assertThat(engine.statistics().liveMemos()).isZero(),
                    () -> assertThat(engine.statistics().evictions()).isEqualTo(1L));
        }
    }

    @Test
    @DisplayName("a parent reexecutes after sweep removes the dependency slot retained by its old memo")
    void dependentOfRemovedSlotReexecutes() {
        final InputDef<String, Integer> value = InputDef.of("value");
        final InputDef<String, Integer> lowNoise = InputDef.of("lowNoise");
        final InputDef<String, Integer> highNoise = InputDef.of("highNoise");
        final QueryDef<String, Integer> child = QueryDef.of("child", (context, key) -> context.input(value, key));
        final AtomicInteger parentExecutions = new AtomicInteger();
        final QueryDef<String, Integer> parent = QueryDef.of("parent", (context, key) -> {
            parentExecutions.incrementAndGet();
            return context.get(child, key) + 1;
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().sweepAfter(1).build()) {
            engine.update(writer -> {
                writer.set(value, "k", 1, Durability.HIGH);
                writer.set(lowNoise, "n", 0, Durability.LOW);
                writer.set(highNoise, "n", 0, Durability.HIGH);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(parent, "k");
            }
            engine.update(writer -> writer.set(lowNoise, "n", 1, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(parent, "k");
            }
            engine.update(writer -> writer.set(lowNoise, "n", 2, Durability.LOW));
            assertThat(engine.inspect(child, "k").state()).isEqualTo("EMPTY");
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(parent, "k");
            }
            final int before = parentExecutions.get();

            engine.update(writer -> writer.set(highNoise, "n", 1, Durability.HIGH));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(parent, "k")).isEqualTo(2);
            }

            assertAll(
                    () -> assertThat(parentExecutions.get() - before).isEqualTo(1),
                    () -> assertThat(engine.inspect(child, "k").state()).isEqualTo("MEMO"));
        }
    }

    @Test
    @DisplayName("accumulations reload a swept dependency of a shallow-verified parent")
    void accumulatedReloadsSweptDependencyOfShallowVerifiedParent() {
        final Accumulator<String> trace = Accumulator.of("trace");
        final InputDef<String, Integer> value = InputDef.of("value");
        final InputDef<String, Integer> lowNoise = InputDef.of("lowNoise");
        final AtomicInteger childExecutions = new AtomicInteger();
        final QueryDef<String, Integer> child = QueryDef.of("child", (context, key) -> {
            childExecutions.incrementAndGet();
            context.accumulate(trace, "child-" + key);
            return context.input(value, key);
        });
        final QueryDef<String, Integer> parent = QueryDef.of("parent", (context, key) -> context.get(child, key));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().sweepAfter(1).build()) {
            engine.update(writer -> {
                writer.set(value, "k", 1, Durability.HIGH);
                writer.set(lowNoise, "n", 0, Durability.LOW);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.accumulated(parent, "k", trace)).containsExactly("child-k");
            }
            engine.update(writer -> writer.set(lowNoise, "n", 1, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(parent, "k")).isEqualTo(1);
            }
            engine.update(writer -> writer.set(lowNoise, "n", 2, Durability.LOW));

            assertAll(
                    () -> assertThat(engine.inspect(parent, "k").state()).isEqualTo("MEMO"),
                    () -> assertThat(engine.inspect(child, "k").state()).isEqualTo("EMPTY"));
            final int before = childExecutions.get();
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.accumulated(parent, "k", trace)).containsExactly("child-k");
            }
            assertAll(
                    () -> assertThat(childExecutions.get() - before).isEqualTo(1),
                    () -> assertThat(engine.inspect(child, "k").state()).isEqualTo("MEMO"));
        }
    }

    @Test
    @DisplayName("sweep removes empty slots left by failed executions")
    void removesEmptySlots() {
        final InputDef<String, Integer> noise = InputDef.of("noise");
        final QueryDef<String, Integer> failing = QueryDef.of("failing", (context, key) -> {
            throw new IllegalStateException("failed");
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().sweepAfter(1).build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertThatThrownBy(() -> snapshot.get(failing, "k"))
                        .isInstanceOf(QueryFailedException.class);
            }
            assertThat(engine.querySlotCount(failing)).isEqualTo(1L);

            engine.update(writer -> writer.set(noise, "n", 1));

            assertAll(
                    () -> assertThat(engine.querySlotCount(failing)).isZero(),
                    () -> assertThat(engine.statistics().evictions()).isZero());
        }
    }

    @Test
    @DisplayName("no-change updates do not sweep query slots")
    void noSweepOnNoChangeUpdate() {
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> 1);
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().sweepAfter(1).build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(query, "k");
            }
            engine.update(writer -> {
            });

            assertAll(
                    () -> assertThat(engine.revision()).isEqualTo(1L),
                    () -> assertThat(engine.inspect(query, "k").state()).isEqualTo("MEMO"));
        }
    }

    @Test
    @DisplayName("sweeping an already evicted memo does not count the value twice")
    void sweepCountsOnlyValues() {
        final InputDef<String, Integer> noise = InputDef.of("noise");
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> key.length());
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .lru(query, 1).sweepAfter(1).build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(query, "a");
                snapshot.get(query, "bb");
            }
            engine.update(writer -> {
            });
            assertThat(engine.statistics().evictions()).isEqualTo(1L);

            engine.update(writer -> writer.set(noise, "n", 1));
            engine.update(writer -> writer.set(noise, "n", 2));

            assertAll(
                    () -> assertThat(engine.querySlotCount(query)).isZero(),
                    () -> assertThat(engine.statistics().evictions()).isEqualTo(2L),
                    () -> assertThat(engine.statistics().liveMemos()).isZero());
        }
    }

    @Test
    @DisplayName("sweeps never remove absent input slots needed by a repeatedly verified reader")
    void inputSlotsAreNotSwept() {
        final InputDef<String, Integer> absent = InputDef.of("absent");
        final InputDef<String, Integer> noise = InputDef.of("noise");
        final AtomicInteger executions = new AtomicInteger();
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> {
            executions.incrementAndGet();
            return context.inputOrNull(absent, key) == null ? 0 : 1;
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().sweepAfter(1).build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(query, "k");
            }
            for (int revision = 2; revision <= 5; revision++) {
                final int value = revision;
                engine.update(writer -> writer.set(noise, "n", value));
                try (Snapshot snapshot = engine.snapshot()) {
                    assertThat(snapshot.get(query, "k")).isZero();
                }
            }

            assertThat(executions).hasValue(1);
        }
    }
}
