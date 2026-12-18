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

import de.splatgames.aether.nodes.pipeline.query.CycleStrategy;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryCycle;
import de.splatgames.aether.nodes.pipeline.query.QueryCycleException;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cycle-strategy parity, cleanup, catch boundaries and listener events.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncrementalCycleTest {

    @Test
    @DisplayName("self cycle reports once, leaves an empty slot and retries later")
    void reportsSelfCycleAndCleansUp() {
        final AtomicReference<QueryDef<String, Integer>> reference = new AtomicReference<>();
        final AtomicInteger executions = new AtomicInteger();
        final QueryDef<String, Integer> recursive = QueryDef.of("f", (context, key) -> {
            executions.incrementAndGet();
            return context.get(reference.get(), key);
        });
        reference.set(recursive);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertThatThrownBy(() -> snapshot.get(recursive, "k"))
                        .isInstanceOf(QueryCycleException.class)
                        .satisfies(failure -> {
                            final QueryCycleException cycle = (QueryCycleException) failure;
                            assertAll(
                                    () -> assertThat(cycle.cycle().frames())
                                            .extracting(frame -> frame.description())
                                            .containsExactly("f(k)"),
                                    () -> assertThat(cycle.cycle().render()).isEqualTo("""
                                            cycle detected while f(k)
                                              which again requires f(k)"""));
                        });
            }
            assertAll(
                    () -> assertThat(engine.statistics().cycles()).isEqualTo(1L),
                    () -> assertThat(engine.inspect(recursive, "k").state()).isEqualTo("EMPTY"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThatThrownBy(() -> snapshot.get(recursive, "k"))
                        .isInstanceOf(QueryCycleException.class);
            }
            assertThat(executions).hasValue(2);
        }
    }

    @Test
    @DisplayName("two-query cycle normalization matches the batch evaluator")
    void matchesBatchCycleNormalization() {
        final AtomicReference<QueryDef<String, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> bRef = new AtomicReference<>();
        final QueryDef<String, Integer> a = QueryDef.of("a", (context, key) -> context.get(bRef.get(), key));
        final QueryDef<String, Integer> b = QueryDef.of("b", (context, key) -> context.get(aRef.get(), key));
        aRef.set(a);
        bRef.set(b);

        final QueryCycleException batch = org.junit.jupiter.api.Assertions.assertThrows(
                QueryCycleException.class, () -> QueryEvaluator.create().get(a, "k"));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            final QueryCycleException incremental = org.junit.jupiter.api.Assertions.assertThrows(
                    QueryCycleException.class, () -> snapshot.get(a, "k"));
            assertThat(incremental.cycle().normalized())
                    .extracting(frame -> frame.description())
                    .containsExactlyElementsOf(batch.cycle().normalized().stream()
                            .map(frame -> frame.description()).toList());
        }
    }

    @Test
    @DisplayName("verification reruns a parent that can catch a re-executed dependency cycle")
    void rerunsCatchingParentAfterDependencyCycleDuringVerification() {
        final InputDef<String, String> mode = InputDef.of("mode");
        final AtomicReference<QueryDef<String, Integer>> cRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> dRef = new AtomicReference<>();
        final QueryDef<String, Integer> c = QueryDef.of("c", (context, key) ->
                context.input(mode, key).equals("loop") ? context.get(dRef.get(), key) : 1);
        final QueryDef<String, Integer> d = QueryDef.of("d", (context, key) -> context.get(cRef.get(), key));
        cRef.set(c);
        dRef.set(d);
        final QueryDef<String, Integer> parent = QueryDef.of("parent", (context, key) -> {
            try {
                return context.get(c, key);
            } catch (final QueryCycleException ignored) {
                return -1;
            }
        });

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(mode, "k", "plain"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(parent, "k")).isEqualTo(1);
            }
            engine.update(writer -> writer.set(mode, "k", "loop"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(parent, "k")).isEqualTo(-1);
            }
        }
    }

    @Test
    @DisplayName("provider outside a cycle re-executes after a low-durability edit removes it")
    void permitsCatchOutsideCycle() {
        final InputDef<String, String> mode = InputDef.of("mode");
        final AtomicReference<QueryDef<String, Integer>> cRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> dRef = new AtomicReference<>();
        final QueryDef<String, Integer> c = QueryDef.of("c", (context, key) ->
                context.input(mode, key).equals("loop") ? context.get(dRef.get(), key) : 3);
        final QueryDef<String, Integer> d = QueryDef.of("d", (context, key) -> context.get(cRef.get(), key));
        cRef.set(c);
        dRef.set(d);
        final QueryDef<String, Integer> catcher = QueryDef.of("catcher", (context, key) -> {
            try {
                return context.get(c, key);
            } catch (final QueryCycleException ignored) {
                return -1;
            }
        });

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(mode, "k", "plain", Durability.HIGH));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(catcher, "k")).isEqualTo(3);
            }
            engine.update(writer -> writer.set(mode, "k", "loop"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(catcher, "k")).isEqualTo(-1);
            }
            assertAll(
                    () -> assertThat(engine.inspect(catcher, "k").durability()).isZero(),
                    () -> assertThat(engine.inspect(catcher, "k").dependencies()).isEqualTo(1));
            engine.update(writer -> writer.set(mode, "k", "plain"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(catcher, "k")).isEqualTo(3);
            }
        }
    }

    @Test
    @DisplayName("fallback and fixpoint cycle heads recover and memoize")
    void fallbackAndFixpointHeadsRecover() {
        final AtomicReference<QueryDef<String, Integer>> fallbackRef = new AtomicReference<>();
        final QueryDef<String, Integer> fallback = QueryDef.<String, Integer>builder(
                "fallback", (context, key) -> context.get(fallbackRef.get(), key) + 1)
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> 0))
                .build();
        fallbackRef.set(fallback);

        final AtomicReference<QueryDef<String, Integer>> fixpointRef = new AtomicReference<>();
        final QueryDef<String, Integer> fixpoint = QueryDef.<String, Integer>builder(
                "fixpoint", (context, key) -> context.get(fixpointRef.get(), key))
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, Integer::max))
                .build();
        fixpointRef.set(fixpoint);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertAll(
                    () -> assertThat(snapshot.get(fallback, "k")).isZero(),
                    () -> assertThat(snapshot.get(fallback, "k")).isZero(),
                    () -> assertThat(snapshot.get(fixpoint, "k")).isZero(),
                    () -> assertThat(snapshot.get(fixpoint, "k")).isZero(),
                    () -> assertThat(engine.inspect(fallback, "k").state()).isEqualTo("MEMO"),
                    () -> assertThat(engine.inspect(fixpoint, "k").state()).isEqualTo("MEMO"));
        }
    }

    @Test
    @DisplayName("listener receives the detected cycle and selected head strategy once")
    void notifiesCycleListenerOnce() {
        final AtomicReference<QueryDef<String, Integer>> reference = new AtomicReference<>();
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<CycleStrategy<?, ?>> observed = new AtomicReference<>();
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Records one cycle callback. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void cycle(@NotNull final QueryCycle cycle, @NotNull final CycleStrategy<?, ?> headStrategy) {
                calls.incrementAndGet();
                observed.set(headStrategy);
            }
        };
        final QueryDef<String, Integer> recursive = QueryDef.of("f", (context, key) ->
                context.get(reference.get(), key));
        reference.set(recursive);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().listener(listener).build();
             Snapshot snapshot = engine.snapshot()) {
            assertThatThrownBy(() -> snapshot.get(recursive, "k"))
                    .isInstanceOf(QueryCycleException.class);
            assertAll(
                    () -> assertThat(calls).hasValue(1),
                    () -> assertThat(observed.get()).isSameAs(recursive.cycleStrategy()));
        }
    }
}
