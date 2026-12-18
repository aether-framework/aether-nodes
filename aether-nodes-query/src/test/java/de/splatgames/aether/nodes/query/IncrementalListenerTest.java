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
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies incremental trace event ordering, listener isolation and fatal callback propagation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncrementalListenerTest {

    @Test
    @DisplayName("listener observes literal execution, reuse, backdate, failure and lifecycle order")
    void recordsEventSequence() {
        final RecordingListener listener = new RecordingListener();
        final InputDef<String, String> text = InputDef.of("text");
        final InputDef<String, Integer> lowNoise = InputDef.of("lowNoise");
        final InputDef<String, Integer> highNoise = InputDef.of("highNoise");
        final QueryDef<String, Integer> value = QueryDef.of("value", (context, key) ->
                context.input(text, key).trim().length());
        final QueryDef<String, Integer> failure = QueryDef.of("failure", (context, key) -> {
            throw new IllegalArgumentException("broken");
        });
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder().listener(listener).build();
        engine.update(writer -> {
            writer.set(text, "k", "abc", Durability.HIGH);
            writer.set(lowNoise, "k", 0, Durability.LOW);
            writer.set(highNoise, "k", 0, Durability.HIGH);
        });
        listener.events.clear();

        try (Snapshot snapshot = engine.snapshot()) {
            assertThat(snapshot.get(value, "k")).isEqualTo(3);
            assertThat(snapshot.get(value, "k")).isEqualTo(3);
        }
        engine.update(writer -> writer.set(lowNoise, "k", 1, Durability.LOW));
        try (Snapshot snapshot = engine.snapshot()) {
            assertThat(snapshot.get(value, "k")).isEqualTo(3);
        }
        engine.update(writer -> writer.set(highNoise, "k", 1, Durability.HIGH));
        try (Snapshot snapshot = engine.snapshot()) {
            assertThat(snapshot.get(value, "k")).isEqualTo(3);
        }
        engine.update(writer -> writer.set(text, "k", "abc ", Durability.HIGH));
        try (Snapshot snapshot = engine.snapshot()) {
            assertThat(snapshot.get(value, "k")).isEqualTo(3);
            assertThatThrownBy(() -> snapshot.get(failure, "k"))
                    .hasRootCauseMessage("broken");
        }
        engine.close();

        assertThat(listener.events).containsExactly(
                "executed:value(k)",
                "cancelled:2:NEW_REVISION", "revision:3:1", "reused:value(k):false",
                "cancelled:3:NEW_REVISION", "revision:4:1", "reused:value(k):true",
                "cancelled:4:NEW_REVISION", "revision:5:1",
                "executed:value(k)", "backdated:value(k)",
                "failed:failure(k):QueryFailedException",
                "cancelled:5:CLOSED");
    }

    @Test
    @DisplayName("accumulator walk reports shallow reuse for a stale reachable memo")
    void reportsAccumulatorWalkReuse() {
        final RecordingListener listener = new RecordingListener();
        final Accumulator<String> messages = Accumulator.of("messages");
        final InputDef<String, Integer> value = InputDef.of("value");
        final InputDef<String, Integer> noise = InputDef.of("noise");
        final QueryDef<String, Integer> child = QueryDef.of("child", (context, key) -> {
            context.accumulate(messages, "child");
            return context.input(value, key);
        });
        final QueryDef<String, Integer> root = QueryDef.of("root", (context, key) -> context.get(child, key));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().listener(listener).build()) {
            engine.update(writer -> {
                writer.set(value, "k", 1, Durability.HIGH);
                writer.set(noise, "k", 0, Durability.LOW);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.accumulated(root, "k", messages)).containsExactly("child");
            }
            engine.update(writer -> writer.set(noise, "k", 1, Durability.LOW));
            listener.events.clear();
            final long shallowBefore = engine.statistics().shallowVerifications();
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.accumulated(root, "k", messages)).containsExactly("child");
            }

            assertAll(
                    () -> assertThat(listener.events).containsExactly(
                            "reused:root(k):false", "reused:child(k):false"),
                    () -> assertThat(engine.statistics().shallowVerifications() - shallowBefore).isEqualTo(2L));
        }
    }

    @Test
    @DisplayName("ordinary listener failure disables only that registration")
    void disablesThrowingListener() {
        final AtomicInteger throwingCalls = new AtomicInteger();
        final AtomicInteger healthyCalls = new AtomicInteger();
        final IncrementalQueryListener throwing = new IncrementalQueryListener() {
            /* Throws on every callback if it remains enabled. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void executed(@NotNull final QueryFrame frame, final long durationNanos) {
                throwingCalls.incrementAndGet();
                throw new IllegalStateException("listener");
            }
        };
        final IncrementalQueryListener healthy = new IncrementalQueryListener() {
            /* Counts every provider publication. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void executed(@NotNull final QueryFrame frame, final long durationNanos) {
                healthyCalls.incrementAndGet();
            }
        };
        final QueryDef<Integer, Integer> query = QueryDef.of("query", (context, key) -> key);
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .listener(throwing).listener(healthy).build(); Snapshot snapshot = engine.snapshot()) {
            assertThat(snapshot.get(query, 1)).isEqualTo(1);
            assertThat(snapshot.get(query, 2)).isEqualTo(2);
            assertThat(throwingCalls).hasValue(1);
            assertThat(healthyCalls).hasValue(2);
        }
    }

    @Test
    @DisplayName("virtual machine error from listener propagates out of root read")
    void propagatesVirtualMachineError() {
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Throws the fatal test signal. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void executed(@NotNull final QueryFrame frame, final long durationNanos) {
                throw new OutOfMemoryError("listener test");
            }
        };
        final QueryDef<Integer, Integer> query = QueryDef.of("query", (context, key) -> key);
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().listener(listener).build();
             Snapshot snapshot = engine.snapshot()) {
            assertThatThrownBy(() -> snapshot.get(query, 1))
                    .isInstanceOf(OutOfMemoryError.class)
                    .hasMessage("listener test");
            assertThat(engine.inspect(query, 1).state()).isEqualTo("MEMO");
        }
    }

    @Test
    @DisplayName("eviction events follow revision start and ascending definition order")
    void reportsEvictionsInDefinitionOrder() {
        final InputDef<String, Integer> noise = InputDef.of("noise");
        final QueryDef<Integer, Integer> first = QueryDef.of("first", (context, key) -> key);
        final QueryDef<Integer, Integer> second = QueryDef.of("second", (context, key) -> key);
        final List<String> events = new ArrayList<>();
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Records revision and eviction ordering on the updating thread. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void revisionStarted(final long revision, final int changedInputs) {
                events.add("revision:" + revision);
            }

            /* Records one per-definition eviction event. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void evicted(@NotNull final QueryDef<?, ?> query, final int count) {
                events.add("evicted:" + query.name() + ":" + count);
            }
        };
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .lru(second, 1).lru(first, 1).listener(listener).build()) {
            engine.update(writer -> writer.set(noise, "n", 0));
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(first, 0);
                snapshot.get(first, 1);
                snapshot.get(second, 0);
                snapshot.get(second, 1);
            }
            events.clear();

            engine.update(writer -> writer.set(noise, "n", 1));

            assertThat(events).containsExactly(
                    "revision:3", "evicted:first:1", "evicted:second:1");
        }
    }

    @Test
    @DisplayName("a throwing eviction listener is disabled and does not fail the update")
    void disablesThrowingEvictionListener() {
        final QueryDef<Integer, Integer> first = QueryDef.of("first", (context, key) -> key);
        final QueryDef<Integer, Integer> second = QueryDef.of("second", (context, key) -> key);
        final AtomicInteger throwingCalls = new AtomicInteger();
        final AtomicInteger healthyValues = new AtomicInteger();
        final IncrementalQueryListener throwing = new IncrementalQueryListener() {
            /* Throws on the first maintenance event. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void evicted(@NotNull final QueryDef<?, ?> query, final int count) {
                throwingCalls.incrementAndGet();
                throw new IllegalStateException("listener");
            }
        };
        final IncrementalQueryListener healthy = new IncrementalQueryListener() {
            /* Counts every dropped value. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void evicted(@NotNull final QueryDef<?, ?> query, final int count) {
                healthyValues.addAndGet(count);
            }
        };
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .lru(first, 1).lru(second, 1).listener(throwing).listener(healthy).build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(first, 0);
                snapshot.get(first, 1);
                snapshot.get(second, 0);
                snapshot.get(second, 1);
            }

            engine.update(writer -> {
            });

            assertAll(
                    () -> assertThat(throwingCalls).hasValue(1),
                    () -> assertThat(healthyValues).hasValue(2));
        }
    }

    /**
     * Thread-safe event recorder used by the literal-order scenario.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingListener implements IncrementalQueryListener {

        /**
         * Recorded events in callback order.
         */
        @NotNull
        private final List<String> events = Collections.synchronizedList(new ArrayList<>());

        /**
         * Records one successful provider publication.
         *
         * @param frame the completed frame
         * @param durationNanos the measured duration
         */
        @Override
        public void executed(@NotNull final QueryFrame frame, final long durationNanos) {
            this.events.add("executed:" + frame.description());
        }

        /**
         * Records one failed provider invocation.
         *
         * @param frame the failed frame
         * @param failure the terminal failure
         */
        @Override
        public void failed(@NotNull final QueryFrame frame, @NotNull final Throwable failure) {
            this.events.add("failed:" + frame.description() + ":" + failure.getClass().getSimpleName());
        }

        /**
         * Records one proof of memo reuse.
         *
         * @param frame the reused frame
         * @param deepVerified whether dependency traversal was required
         */
        @Override
        public void reused(@NotNull final QueryFrame frame, final boolean deepVerified) {
            this.events.add("reused:" + frame.description() + ":" + deepVerified);
        }

        /**
         * Records one successful backdate.
         *
         * @param frame the re-executed frame
         */
        @Override
        public void backdated(@NotNull final QueryFrame frame) {
            this.events.add("backdated:" + frame.description());
        }

        /**
         * Records one applying revision.
         *
         * @param revision the new revision
         * @param changedInputs the changed-pair count
         */
        @Override
        public void revisionStarted(final long revision, final int changedInputs) {
            this.events.add("revision:" + revision + ":" + changedInputs);
        }

        /**
         * Records one engine-originated cancellation.
         *
         * @param revision the cancelled revision
         * @param reason the reason
         */
        @Override
        public void cancelled(final long revision, @NotNull final CancelReason reason) {
            this.events.add("cancelled:" + revision + ":" + reason);
        }
    }
}
