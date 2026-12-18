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
import de.splatgames.aether.nodes.pipeline.query.QueryCycle;
import de.splatgames.aether.nodes.pipeline.query.QueryCycleException;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.pipeline.query.QueryStatistics;
import de.splatgames.aether.nodes.pipeline.query.engine.ScheduleHook;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies incremental metadata and verification restart around fallback and fixpoint recovery.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
@SuppressWarnings({"EnumOrdinal", "ReferenceEquality"})
class IncrementalCycleStrategyTest {

    @Test
    @DisplayName("throwing descriptions do not strand fixpoint holds or mask provider failures")
    void throwingDescriptionsDoNotStrandFixpointHolds() throws Exception {
        final AtomicBoolean failProvider = new AtomicBoolean(true);
        final IllegalArgumentException providerFailure = new IllegalArgumentException("provider throws");
        final IllegalArgumentException descriptionFailure = new IllegalArgumentException("describe throws");
        final AtomicReference<QueryDef<String, Integer>> headReference = new AtomicReference<>();
        final QueryDef<String, Integer> participant = QueryDef
                .<String, Integer>builder("participant", (context, key) -> context.get(headReference.get(), "head"))
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        final QueryDef<String, Integer> failing = QueryDef
                .<String, Integer>builder("failing", (context, key) -> {
                    if (failProvider.getAndSet(false)) {
                        throw providerFailure;
                    }
                    return 0;
                })
                .describe(key -> {
                    throw descriptionFailure;
                })
                .build();
        final QueryDef<String, Integer> head = fixpoint("head", (context, key) ->
                context.get(participant, "participant") + context.get(failing, "failing"));
        headReference.set(head);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            assertThatThrownBy(() -> snapshot.get(head, "head"))
                    .isInstanceOf(QueryFailedException.class)
                    .hasCause(providerFailure);
            assertThat(engine.inspect(participant, "participant").state()).isEqualTo("EMPTY");
            final Future<Integer> retry = executor.submit(() -> snapshot.get(head, "head"));
            assertThat(retry.get(60L, TimeUnit.SECONDS)).isZero();
        }
    }

    @Test
    @DisplayName("fixpoint region shares its least durable member")
    void fixpointRegionUsesMinimumDurability() {
        final InputDef<String, Integer> high = InputDef.of("high");
        final InputDef<String, Integer> low = InputDef.of("low");
        final AtomicReference<QueryDef<String, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> bRef = new AtomicReference<>();
        final QueryDef<String, Integer> a = fixpoint("a", (context, key) ->
                Math.max(context.get(bRef.get(), key), context.input(high, key)));
        final QueryDef<String, Integer> b = fixpoint("b", (context, key) ->
                Math.max(context.get(aRef.get(), key), context.input(low, key)));
        aRef.set(a);
        bRef.set(b);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> {
                writer.set(high, "k", 1, Durability.HIGH);
                writer.set(low, "k", 2, Durability.LOW);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(a, "k")).isEqualTo(2);
            }
            assertAll(
                    () -> assertThat(engine.inspect(a, "k").durability()).isZero(),
                    () -> assertThat(engine.inspect(b, "k").durability()).isZero());

            engine.update(writer -> writer.set(low, "k", 5, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(a, "k")).isEqualTo(5);
            }
        }
    }

    @Test
    @DisplayName("all-high fixpoint region is shallow verified after unrelated low edit")
    void allHighRegionIsShallowVerified() {
        final InputDef<String, Integer> left = InputDef.of("left");
        final InputDef<String, Integer> right = InputDef.of("right");
        final InputDef<String, Integer> unrelated = InputDef.of("unrelated");
        final AtomicReference<QueryDef<String, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> bRef = new AtomicReference<>();
        final QueryDef<String, Integer> a = fixpoint("a", (context, key) ->
                Math.max(context.get(bRef.get(), key), context.input(left, key)));
        final QueryDef<String, Integer> b = fixpoint("b", (context, key) ->
                Math.max(context.get(aRef.get(), key), context.input(right, key)));
        aRef.set(a);
        bRef.set(b);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> {
                writer.set(left, "k", 1, Durability.HIGH);
                writer.set(right, "k", 2, Durability.HIGH);
                writer.set(unrelated, "k", 0, Durability.LOW);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(a, "k")).isEqualTo(2);
            }
            final QueryStatistics before = engine.statistics();
            engine.update(writer -> writer.set(unrelated, "k", 1, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(a, "k")).isEqualTo(2);
            }
            final QueryStatistics after = engine.statistics();
            assertAll(
                    () -> assertThat(engine.inspect(a, "k").durability())
                            .isEqualTo(Durability.HIGH.ordinal()),
                    () -> assertThat(after.executions() - before.executions()).isZero(),
                    () -> assertThat(after.deepVerifications() - before.deepVerifications()).isZero(),
                    () -> assertThat(after.shallowVerifications() - before.shallowVerifications()).isEqualTo(1L));
        }
    }

    @Test
    @DisplayName("verification restart reruns a region, backdates members and cuts off its dependent")
    void regionRerunBackdatesAndCutsOffDependent() {
        final InputDef<String, Integer> left = InputDef.of("left");
        final InputDef<String, Integer> right = InputDef.of("right");
        final AtomicReference<QueryDef<String, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> bRef = new AtomicReference<>();
        final QueryDef<String, Integer> a = fixpoint("a", (context, key) ->
                Math.max(context.get(bRef.get(), key), context.input(left, key)));
        final QueryDef<String, Integer> b = fixpoint("b", (context, key) ->
                Math.max(context.get(aRef.get(), key), context.input(right, key)));
        aRef.set(a);
        bRef.set(b);
        final AtomicInteger dependentExecutions = new AtomicInteger();
        final QueryDef<String, Integer> dependent = QueryDef.of("dependent", (context, key) -> {
            dependentExecutions.incrementAndGet();
            return context.get(a, key) * 10;
        });

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> {
                writer.set(left, "k", 1, Durability.HIGH);
                writer.set(right, "k", 2, Durability.HIGH);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(dependent, "k")).isEqualTo(20);
            }
            engine.update(writer -> writer.set(left, "k", 0, Durability.HIGH));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(dependent, "k")).isEqualTo(20);
            }
            assertAll(
                    () -> assertThat(dependentExecutions).hasValue(1),
                    () -> assertThat(engine.inspect(a, "k").changedAt()).isEqualTo(2L),
                    () -> assertThat(engine.inspect(b, "k").changedAt()).isEqualTo(2L),
                    () -> assertThat(engine.inspect(a, "k").verifiedAt()).isEqualTo(3L),
                    () -> assertThat(engine.inspect(b, "k").verifiedAt()).isEqualTo(3L));
        }
    }

    @Test
    @DisplayName("fallback cycle reached through verification restarts each verifier once")
    void cycleFormedThroughVerificationRestartsExecutions() {
        final InputDef<String, Boolean> flag = InputDef.of("flag");
        final AtomicReference<QueryDef<String, Integer>> hRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> pRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> qRef = new AtomicReference<>();
        final QueryDef<String, Integer> h = fallback("h", (context, key) -> context.get(pRef.get(), key) + 1);
        final QueryDef<String, Integer> p = fallback("p", (context, key) -> context.get(qRef.get(), key) + 1);
        final QueryDef<String, Integer> q = fallback("q", (context, key) ->
                context.input(flag, key) ? context.get(hRef.get(), key) : 0);
        hRef.set(h);
        pRef.set(p);
        qRef.set(q);
        final AtomicInteger cycleEvents = new AtomicInteger();
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Counts recoverable cycle events. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void cycle(@NotNull final QueryCycle cycle,
                              @NotNull final CycleStrategy<?, ?> headStrategy) {
                cycleEvents.incrementAndGet();
            }
        };

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().listener(listener).build()) {
            engine.update(writer -> writer.set(flag, "k", false, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(h, "k")).isEqualTo(2);
            }
            final QueryStatistics before = engine.statistics();
            engine.update(writer -> writer.set(flag, "k", true, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertAll(
                        () -> assertThat(snapshot.get(h, "k")).isEqualTo(-1),
                        () -> assertThat(snapshot.get(p, "k")).isEqualTo(-1),
                        () -> assertThat(snapshot.get(q, "k")).isEqualTo(-1));
            }
            final QueryStatistics after = engine.statistics();
            assertAll(
                    () -> assertThat(after.executions() - before.executions()).isEqualTo(5L),
                    () -> assertThat(after.deepVerifications() - before.deepVerifications()).isEqualTo(6L),
                    () -> assertThat(after.cycles() - before.cycles()).isEqualTo(1L),
                    () -> assertThat(cycleEvents).hasValue(1));
        }
    }

    @Test
    @DisplayName("nested verification restarts stay inside deep verification")
    void nestedVerificationRestartsStayInsideDeepVerification() {
        final InputDef<String, Boolean> flag = InputDef.of("flag");
        final AtomicReference<QueryDef<String, Integer>> xRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> yRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> zRef = new AtomicReference<>();
        final QueryDef<String, Integer> x = fallback("x", (context, key) -> context.get(yRef.get(), key) + 1);
        final QueryDef<String, Integer> y = fixpoint("y", (context, key) -> {
            final int z = context.get(zRef.get(), key);
            return context.input(flag, key) ? z + context.get(xRef.get(), key) : z + 1;
        });
        final QueryDef<String, Integer> z = QueryDef.of("z", (context, key) ->
                context.input(flag, key) ? context.get(yRef.get(), key) : 0);
        xRef.set(x);
        yRef.set(y);
        zRef.set(z);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(flag, "k", false, Durability.LOW));
            try (Snapshot initial = engine.snapshot()) {
                assertThat(initial.get(x, "k")).isEqualTo(2);
            }
            engine.update(writer -> writer.set(flag, "k", true, Durability.LOW));
            try (Snapshot current = engine.snapshot()) {
                assertAll(
                        () -> assertThat(current.get(x, "k")).isEqualTo(-1),
                        () -> assertThat(current.get(x, "k")).isEqualTo(-1));
            }
        }
    }

    @Test
    @DisplayName("verification retry reaches a non-participating parent after a restarted cycle")
    @SuppressWarnings("UnnecessaryAsync") // Self-referential definitions require initialization indirection.
    void restartedVerificationCycleRetriesNonParticipatingParent() {
        final InputDef<String, Boolean> flag = InputDef.of("flag");
        final AtomicReference<QueryDef<String, Integer>> xRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> yRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> zRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> wRef = new AtomicReference<>();
        final QueryDef<String, Integer> x = QueryDef.of("x", (context, key) -> {
            try {
                return context.get(yRef.get(), key) + 1;
            } catch (final QueryCycleException ignored) {
                return -5;
            }
        });
        final QueryDef<String, Integer> y = fixpoint("y", (context, key) -> {
            final int z = context.get(zRef.get(), key);
            return context.input(flag, key) ? z + context.get(wRef.get(), key) : z + 1;
        });
        final QueryDef<String, Integer> z = QueryDef.of("z", (context, key) ->
                context.input(flag, key) ? context.get(yRef.get(), key) : 0);
        final QueryDef<String, Integer> w = QueryDef.of("w", (context, key) -> context.get(wRef.get(), key));
        xRef.set(x);
        yRef.set(y);
        zRef.set(z);
        wRef.set(w);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(flag, "k", false, Durability.LOW));
            try (Snapshot initial = engine.snapshot()) {
                assertThat(initial.get(x, "k")).isEqualTo(2);
            }
            engine.update(writer -> writer.set(flag, "k", true, Durability.LOW));
            try (Snapshot current = engine.snapshot()) {
                assertAll(
                        () -> assertThat(current.get(x, "k")).isEqualTo(-5),
                        () -> assertThat(current.get(x, "k")).isEqualTo(-5));
            }
        }
    }

    @Test
    @DisplayName("fallback recovery retains a participant renewed by same-chain takeover")
    void fallbackRecoveryRetainsRenewedParticipant() {
        final AtomicInteger participantFallbacks = new AtomicInteger();
        final AtomicReference<QueryDef<String, Integer>> headRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> participantRef = new AtomicReference<>();
        final QueryDef<String, Integer> head = QueryDef
                .<String, Integer>builder("head", (context, key) -> {
                    try {
                        return context.get(participantRef.get(), key) + 1;
                    } catch (final RuntimeException ignored) {
                        return context.get(participantRef.get(), key) + 2;
                    }
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> -1))
                .build();
        final QueryDef<String, Integer> participant = QueryDef
                .<String, Integer>builder("participant", (context, key) -> context.get(headRef.get(), key) * 10)
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> {
                    participantFallbacks.incrementAndGet();
                    return -7;
                }))
                .build();
        headRef.set(head);
        participantRef.set(participant);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertAll(
                    () -> assertThat(snapshot.get(head, "k")).isEqualTo(-1),
                    () -> assertThat(snapshot.get(participant, "k")).isEqualTo(-7),
                    () -> assertThat(participantFallbacks).hasValue(1));
        }
    }

    @Test
    @DisplayName("iteration-limit abort restores the previous memo for later backdating")
    void fixpointAbortRestoresPreviousMemo() {
        final InputDef<String, Boolean> flag = InputDef.of("flag");
        final AtomicReference<QueryDef<String, Integer>> reference = new AtomicReference<>();
        final QueryDef<String, Integer> query = fixpoint("a", (context, key) ->
                context.input(flag, key) ? 1 - context.get(reference.get(), key) : 7);
        reference.set(query);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(flag, "k", false, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(query, "k")).isEqualTo(7);
            }
            final QueryStatistics before = engine.statistics();
            engine.update(writer -> writer.set(flag, "k", true, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThatThrownBy(() -> snapshot.get(query, "k"))
                        .isInstanceOf(QueryCycleException.class)
                        .satisfies(failure -> assertThat(
                                ((QueryCycleException) failure).iterationLimitExceeded()).isTrue());
            }
            final MemoInfo restored = engine.inspect(query, "k");
            assertAll(
                    () -> assertThat(restored.state()).isEqualTo("MEMO"),
                    () -> assertThat(restored.changedAt()).isEqualTo(2L),
                    () -> assertThat(restored.verifiedAt()).isEqualTo(2L),
                    () -> assertThat(engine.statistics().executions() - before.executions()).isEqualTo(200L));

            engine.update(writer -> writer.set(flag, "k", false, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(query, "k")).isEqualTo(7);
            }
            assertThat(engine.inspect(query, "k").changedAt()).isEqualTo(2L);
        }
    }

    @Test
    @DisplayName("fallback memos are low, verified and backdated after an equivalent rerun")
    void fallbackMemoMetadataIsIncremental() {
        final InputDef<String, Integer> revisionInput = InputDef.of("revisionInput");
        final AtomicReference<QueryDef<String, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> bRef = new AtomicReference<>();
        final QueryDef<String, Integer> a = fallback("a", (context, key) -> {
            context.input(revisionInput, key);
            return context.get(bRef.get(), key);
        });
        final QueryDef<String, Integer> b = fallback("b", (context, key) -> context.get(aRef.get(), key));
        aRef.set(a);
        bRef.set(b);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(revisionInput, "k", 1, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(a, "k")).isEqualTo(-1);
            }
            engine.update(writer -> writer.set(revisionInput, "k", 2, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(a, "k")).isEqualTo(-1);
            }
            final MemoInfo aMemo = engine.inspect(a, "k");
            final MemoInfo bMemo = engine.inspect(b, "k");
            assertAll(
                    () -> assertThat(aMemo.durability()).isZero(),
                    () -> assertThat(bMemo.durability()).isZero(),
                    () -> assertThat(aMemo.verifiedAt()).isEqualTo(3L),
                    () -> assertThat(bMemo.verifiedAt()).isEqualTo(3L),
                    () -> assertThat(aMemo.changedAt()).isEqualTo(2L),
                    () -> assertThat(bMemo.changedAt()).isEqualTo(2L));
        }
    }

    @Test
    @DisplayName("stale provisional takeover backdates against the pre-loop memo")
    void staleTakeoverKeepsPreLoopMemo() {
        final InputDef<String, Boolean> flag = InputDef.of("flag");
        final AtomicReference<QueryDef<String, Integer>> ownerRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> participantRef = new AtomicReference<>();
        final QueryDef<String, Integer> owner = fixpoint(
                "owner", (context, key) -> context.get(participantRef.get(), key));
        final QueryDef<String, Integer> participant = QueryDef.of("participant", (context, key) -> {
            if (context.input(flag, key)) {
                return Math.min(1, context.get(ownerRef.get(), key) + 1);
            }
            return 1;
        });
        ownerRef.set(owner);
        participantRef.set(participant);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(flag, "k", false, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(participant, "k")).isOne();
            }
            assertThat(engine.inspect(participant, "k").changedAt()).isEqualTo(2L);

            engine.update(writer -> writer.set(flag, "k", true, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(owner, "k")).isOne();
            }
            final MemoInfo memo = engine.inspect(participant, "k");
            assertAll(
                    () -> assertThat(memo.changedAt()).isEqualTo(2L),
                    () -> assertThat(memo.verifiedAt()).isEqualTo(3L),
                    () -> assertThat(engine.statistics().backdates()).isGreaterThanOrEqualTo(1L));
        }
    }

    @Test
    @DisplayName("merged fixpoint holds retain each slot's previous memo")
    void mergedHoldsKeepEachPreviousMemo() {
        final InputDef<Integer, Boolean> flag = InputDef.of("flag");
        final Set<String> complete = Set.of("a", "b", "c");
        final AtomicReference<QueryDef<Integer, Set<String>>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Set<String>>> bRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Set<String>>> cRef = new AtomicReference<>();
        final QueryDef<Integer, Set<String>> a = QueryDef
                .<Integer, Set<String>>builder("a", (context, key) -> {
                    if (!context.input(flag, key)) {
                        return complete;
                    }
                    return add("a", context.get(bRef.get(), key));
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), IncrementalCycleStrategyTest::union))
                .build();
        final QueryDef<Integer, Set<String>> b = QueryDef
                .<Integer, Set<String>>builder("b", (context, key) -> {
                    if (!context.input(flag, key)) {
                        return complete;
                    }
                    return add("b", union(context.get(bRef.get(), key), context.get(cRef.get(), key)));
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), IncrementalCycleStrategyTest::union))
                .build();
        final QueryDef<Integer, Set<String>> c = QueryDef
                .<Integer, Set<String>>builder("c", (context, key) -> {
                    if (!context.input(flag, key)) {
                        return complete;
                    }
                    return add("c", context.get(aRef.get(), key));
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), IncrementalCycleStrategyTest::union))
                .build();
        aRef.set(a);
        bRef.set(b);
        cRef.set(c);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(flag, 0, false, Durability.LOW));
            try (Snapshot initial = engine.snapshot()) {
                assertAll(
                        () -> assertThat(initial.get(a, 0)).containsExactlyInAnyOrder("a", "b", "c"),
                        () -> assertThat(initial.get(b, 0)).containsExactlyInAnyOrder("a", "b", "c"),
                        () -> assertThat(initial.get(c, 0)).containsExactlyInAnyOrder("a", "b", "c"));
            }
            engine.update(writer -> writer.set(flag, 0, true, Durability.LOW));
            try (Snapshot current = engine.snapshot()) {
                assertThat(current.get(a, 0)).containsExactly("a", "b", "c");
            }

            assertAll(
                    () -> assertThat(engine.inspect(a, 0).changedAt()).isEqualTo(2L),
                    () -> assertThat(engine.inspect(b, 0).changedAt()).isEqualTo(2L),
                    () -> assertThat(engine.inspect(c, 0).changedAt()).isEqualTo(2L),
                    () -> assertThat(engine.inspect(a, 0).verifiedAt()).isEqualTo(3L),
                    () -> assertThat(engine.inspect(b, 0).verifiedAt()).isEqualTo(3L),
                    () -> assertThat(engine.inspect(c, 0).verifiedAt()).isEqualTo(3L));
        }
    }

    @Test
    @DisplayName("fixpoint finalization prepares every backdate before publishing any member")
    void finalizationFailureRestoresEveryPreviousMemo() {
        final InputDef<String, Boolean> flag = InputDef.of("flag");
        final Value oldA = new Value(1);
        final Value oldB = new Value(1);
        final IllegalStateException cause = new IllegalStateException("equivalence failed");
        final AtomicBoolean failEquivalence = new AtomicBoolean();
        final AtomicReference<QueryDef<String, Value>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Value>> bRef = new AtomicReference<>();
        final QueryDef<String, Value> a = QueryDef
                .<String, Value>builder("a", (context, key) -> context.input(flag, key)
                        ? context.get(bRef.get(), key)
                        : oldA)
                .equivalence((previous, next) -> {
                    if (failEquivalence.get() && previous == oldA) {
                        throw cause;
                    }
                    return previous.equals(next);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> new Value(0), (assumed, computed) -> computed))
                .build();
        final QueryDef<String, Value> b = QueryDef
                .<String, Value>builder("b", (context, key) -> {
                    if (!context.input(flag, key)) {
                        return oldB;
                    }
                    context.get(aRef.get(), key);
                    return new Value(1);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> new Value(0), (assumed, computed) -> computed))
                .build();
        aRef.set(a);
        bRef.set(b);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(flag, "k", false, Durability.LOW));
            try (Snapshot initial = engine.snapshot()) {
                assertAll(
                        () -> assertThat(initial.get(a, "k")).isSameAs(oldA),
                        () -> assertThat(initial.get(b, "k")).isSameAs(oldB));
            }
            engine.update(writer -> writer.set(flag, "k", true, Durability.LOW));
            failEquivalence.set(true);
            try (Snapshot current = engine.snapshot()) {
                assertThatThrownBy(() -> current.get(a, "k"))
                        .isInstanceOf(QueryFailedException.class)
                        .hasCause(cause);
            }

            assertAll(
                    () -> assertThat(engine.inspect(a, "k").state()).isEqualTo("MEMO"),
                    () -> assertThat(engine.inspect(b, "k").state()).isEqualTo("MEMO"),
                    () -> assertThat(engine.inspect(a, "k").changedAt()).isEqualTo(2L),
                    () -> assertThat(engine.inspect(b, "k").changedAt()).isEqualTo(2L),
                    () -> assertThat(engine.inspect(a, "k").verifiedAt()).isEqualTo(2L),
                    () -> assertThat(engine.inspect(b, "k").verifiedAt()).isEqualTo(2L));
        }
    }

    @Test
    @DisplayName("fallback recovery prepares every backdate before publishing any member")
    void fallbackFailureRestoresEveryPreviousMemo() {
        final InputDef<String, Boolean> flag = InputDef.of("flag");
        final Value oldA = new Value(1);
        final Value oldB = new Value(1);
        final IllegalStateException cause = new IllegalStateException("equivalence failed");
        final AtomicBoolean failEquivalence = new AtomicBoolean();
        final AtomicReference<QueryDef<String, Value>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Value>> bRef = new AtomicReference<>();
        final QueryDef<String, Value> a = QueryDef
                .<String, Value>builder("a", (context, key) -> context.input(flag, key)
                        ? context.get(bRef.get(), key)
                        : oldA)
                .equivalence((previous, next) -> {
                    if (failEquivalence.get() && previous == oldA) {
                        throw cause;
                    }
                    return previous.equals(next);
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> new Value(1)))
                .build();
        final QueryDef<String, Value> b = QueryDef
                .<String, Value>builder("b", (context, key) -> context.input(flag, key)
                        ? context.get(aRef.get(), key)
                        : oldB)
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> new Value(1)))
                .build();
        aRef.set(a);
        bRef.set(b);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(flag, "k", false, Durability.LOW));
            try (Snapshot initial = engine.snapshot()) {
                assertAll(
                        () -> assertThat(initial.get(a, "k")).isSameAs(oldA),
                        () -> assertThat(initial.get(b, "k")).isSameAs(oldB));
            }
            engine.update(writer -> writer.set(flag, "k", true, Durability.LOW));
            failEquivalence.set(true);
            try (Snapshot current = engine.snapshot()) {
                assertThatThrownBy(() -> current.get(a, "k"))
                        .isInstanceOf(QueryFailedException.class)
                        .hasCause(cause);
            }

            assertAll(
                    () -> assertThat(engine.inspect(a, "k").state()).isEqualTo("MEMO"),
                    () -> assertThat(engine.inspect(b, "k").state()).isEqualTo("MEMO"),
                    () -> assertThat(engine.inspect(a, "k").changedAt()).isEqualTo(2L),
                    () -> assertThat(engine.inspect(b, "k").changedAt()).isEqualTo(2L),
                    () -> assertThat(engine.inspect(a, "k").verifiedAt()).isEqualTo(2L),
                    () -> assertThat(engine.inspect(b, "k").verifiedAt()).isEqualTo(2L));
        }
    }

    @Test
    @DisplayName("accumulator replay exposes only converged fixpoint values")
    void accumulatedRootNeverSeesProvisionalValues() {
        final Accumulator<String> values = Accumulator.of("values");
        final AtomicReference<QueryDef<String, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> bRef = new AtomicReference<>();
        final QueryDef<String, Integer> a = fixpoint("a", (context, key) -> {
            final int value = context.get(bRef.get(), key);
            context.accumulate(values, "a=" + value);
            return Math.min(2, value);
        });
        final QueryDef<String, Integer> b = fixpoint("b", (context, key) -> {
            final int value = context.get(aRef.get(), key);
            context.accumulate(values, "b=" + value);
            return Math.min(2, value + 1);
        });
        aRef.set(a);
        bRef.set(b);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertThat(snapshot.accumulated(a, "k", values)).containsExactly("b=2", "a=2");
        }
    }

    @Test
    @DisplayName("outsider parked on a provisional hold receives the converged value")
    void outsiderWaitsForHoldFinalization() throws Exception {
        final CountDownLatch provisionalPublished = new CountDownLatch(1);
        final CountDownLatch outsiderParking = new CountDownLatch(1);
        final AtomicBoolean firstCRelease = new AtomicBoolean(true);
        final AtomicReference<QueryDef<String, Set<String>>> reference = new AtomicReference<>();
        final QueryDef<String, Set<String>> query = QueryDef
                .<String, Set<String>>builder("reach", (context, node) -> {
                    final TreeSet<String> result = new TreeSet<>();
                    result.add(node);
                    final List<String> successors = switch (node) {
                        case "a" -> List.of("b");
                        case "b" -> List.of("c");
                        case "c" -> List.of("a", "d");
                        default -> List.of();
                    };
                    for (final String successor : successors) {
                        result.addAll(context.get(reference.get(), successor));
                    }
                    return Collections.unmodifiableSortedSet(result);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), IncrementalCycleStrategyTest::union))
                .build();
        reference.set(query);
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.RELEASED
                            && "c".equals(key)
                            && firstCRelease.getAndSet(false)) {
                        provisionalPublished.countDown();
                        await(outsiderParking, "outsider did not park");
                    } else if (point == ScheduleHook.Point.WAIT_PARKING && "c".equals(key)) {
                        outsiderParking.countDown();
                    }
                })
                .build();

        try (engine; Snapshot ownerSnapshot = engine.snapshot(); Snapshot outsiderSnapshot = engine.snapshot();
             ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Set<String>> owner = roots.submit(() -> ownerSnapshot.get(query, "a"));
            await(provisionalPublished, "participant did not publish a hold");
            final Future<Set<String>> outsider = roots.submit(() -> outsiderSnapshot.get(query, "c"));

            assertAll(
                    () -> assertThat(owner.get(60L, TimeUnit.SECONDS))
                            .containsExactly("a", "b", "c", "d"),
                    () -> assertThat(outsider.get(60L, TimeUnit.SECONDS))
                            .containsExactly("a", "b", "c", "d"),
                    () -> assertThat(engine.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("outsider parked on a provisional hold receives the owner failure")
    void outsiderReceivesHoldAbort() throws Exception {
        final IllegalStateException cause = new IllegalStateException("participant failed");
        final AtomicInteger bCalls = new AtomicInteger();
        final CountDownLatch provisionalPublished = new CountDownLatch(1);
        final CountDownLatch outsiderParking = new CountDownLatch(1);
        final AtomicBoolean firstBRelease = new AtomicBoolean(true);
        final AtomicReference<QueryDef<String, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> bRef = new AtomicReference<>();
        final QueryDef<String, Integer> a = fixpoint(
                "a", (context, key) -> context.get(bRef.get(), "b"));
        final QueryDef<String, Integer> b = fixpoint("b", (context, key) -> {
            if (bCalls.incrementAndGet() > 1) {
                throw cause;
            }
            return context.get(aRef.get(), "a") + 1;
        });
        aRef.set(a);
        bRef.set(b);
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.RELEASED
                            && "b".equals(key)
                            && firstBRelease.getAndSet(false)) {
                        provisionalPublished.countDown();
                        await(outsiderParking, "outsider did not park");
                    } else if (point == ScheduleHook.Point.WAIT_PARKING && "b".equals(key)) {
                        outsiderParking.countDown();
                    }
                })
                .build();

        try (engine; Snapshot ownerSnapshot = engine.snapshot(); Snapshot outsiderSnapshot = engine.snapshot();
             ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> owner = roots.submit(() -> ownerSnapshot.get(a, "a"));
            await(provisionalPublished, "participant did not publish a hold");
            final Future<Integer> outsider = roots.submit(() -> outsiderSnapshot.get(b, "b"));
            final Throwable ownerFailure = futureFailure(owner);
            final Throwable outsiderFailure = futureFailure(outsider);

            assertAll(
                    () -> assertThat(ownerFailure).isInstanceOf(QueryFailedException.class).hasCause(cause),
                    () -> assertThat(outsiderFailure).isInstanceOf(QueryFailedException.class).hasCause(cause),
                    () -> assertThat(engine.statistics().liveMemos()).isZero(),
                    () -> assertThat(engine.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("verification restart unwinds an active loop and restores held memos")
    void restartUnwindsActiveLoopOwner() throws Exception {
        final InputDef<String, Boolean> flag = InputDef.of("flag");
        final AtomicReference<QueryDef<String, Integer>> rootRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> transitRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> ownerRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> heldRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> closingRef = new AtomicReference<>();
        final QueryDef<String, Integer> root = fixpoint(
                "root", (context, key) -> context.get(transitRef.get(), "transit"));
        final QueryDef<String, Integer> transit = QueryDef.of("transit", (context, key) ->
                context.input(flag, "flag") ? context.get(ownerRef.get(), "owner") : 1);
        final QueryDef<String, Integer> owner = fixpoint("owner", (context, key) -> Math.max(
                context.get(heldRef.get(), "held"), context.get(closingRef.get(), "closing")));
        final QueryDef<String, Integer> held = fixpoint("held", (context, key) -> {
            if (!context.input(flag, "flag")) {
                return 9;
            }
            return Math.min(1, context.get(ownerRef.get(), "owner") + 1);
        });
        final QueryDef<String, Integer> closing = QueryDef.of(
                "closing", (context, key) -> context.get(rootRef.get(), "root"));
        rootRef.set(root);
        transitRef.set(transit);
        ownerRef.set(owner);
        heldRef.set(held);
        closingRef.set(closing);

        final CountDownLatch provisionalPublished = new CountDownLatch(1);
        final CountDownLatch outsiderParking = new CountDownLatch(1);
        final AtomicBoolean armed = new AtomicBoolean();
        final AtomicInteger heldReleases = new AtomicInteger();
        final AtomicReference<MemoInfo> restored = new AtomicReference<>();
        final AtomicReference<IncrementalQueryEngine> engineRef = new AtomicReference<>();
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING && "held".equals(key)) {
                        outsiderParking.countDown();
                    } else if (point == ScheduleHook.Point.RELEASED
                            && "held".equals(key)
                            && armed.get()) {
                        final int release = heldReleases.incrementAndGet();
                        if (release == 1) {
                            provisionalPublished.countDown();
                            await(outsiderParking, "outsider did not park");
                        } else if (release == 2) {
                            restored.set(engineRef.get().inspect(held, "held"));
                        }
                    }
                })
                .build();
        engineRef.set(engine);

        try (engine) {
            engine.update(writer -> writer.set(flag, "flag", false, Durability.LOW));
            try (Snapshot initial = engine.snapshot()) {
                assertAll(
                        () -> assertThat(initial.get(root, "root")).isOne(),
                        () -> assertThat(initial.get(held, "held")).isEqualTo(9));
            }
            engine.update(writer -> writer.set(flag, "flag", true, Durability.LOW));
            armed.set(true);
            try (Snapshot ownerSnapshot = engine.snapshot(); Snapshot outsiderSnapshot = engine.snapshot();
                 ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
                final Future<Integer> ownerResult = roots.submit(() -> ownerSnapshot.get(root, "root"));
                await(provisionalPublished, "participant did not publish a hold");
                final Future<Integer> outsiderResult = roots.submit(() -> outsiderSnapshot.get(held, "held"));

                assertAll(
                        () -> assertThat(ownerResult.get(60L, TimeUnit.SECONDS)).isOne(),
                        () -> assertThat(outsiderResult.get(60L, TimeUnit.SECONDS)).isOne());
            }
            final MemoInfo restoredMemo = restored.get();
            assertAll(
                    () -> assertThat(restoredMemo).isNotNull(),
                    () -> assertThat(restoredMemo.state()).isEqualTo("MEMO"),
                    () -> assertThat(restoredMemo.changedAt()).isEqualTo(2L),
                    () -> assertThat(restoredMemo.verifiedAt()).isEqualTo(2L),
                    () -> assertThat(engine.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("provider cannot swallow a fallback cycle signal")
    void fallbackSignalSurvivesProviderCatch() {
        final AtomicReference<QueryDef<String, Integer>> reference = new AtomicReference<>();
        final QueryDef<String, Integer> query = QueryDef.<String, Integer>builder("fallback", (context, key) -> {
            try {
                return context.get(reference.get(), key);
            } catch (final RuntimeException ignored) {
                return 1;
            }
        }).cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> 0)).build();
        reference.set(query);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertThat(snapshot.get(query, "k")).isZero();
            assertThat(engine.inspect(query, "k").state()).isEqualTo("MEMO");
        }
    }

    /**
     * Returns the failure published by a bounded future.
     *
     * @param future the future expected to fail
     * @return the task failure
     * @throws Exception if waiting is interrupted or times out
     */
    @NotNull
    private static Throwable futureFailure(@NotNull final Future<?> future) throws Exception {
        try {
            final Object value = future.get(60L, TimeUnit.SECONDS);
            throw new AssertionError("future completed successfully: " + value);
        } catch (final ExecutionException failure) {
            final Throwable cause = failure.getCause();
            if (cause == null) {
                throw new AssertionError("execution failure had no cause", failure);
            }
            return cause;
        }
    }

    /**
     * Awaits a test latch with a bounded assertion.
     *
     * @param latch the latch to await
     * @param message the assertion message
     */
    private static void await(@NotNull final CountDownLatch latch, @NotNull final String message) {
        try {
            assertThat(latch.await(60L, TimeUnit.SECONDS)).as(message).isTrue();
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    /**
     * Adds one member to an immutable sorted set.
     *
     * @param member the member to add
     * @param values the source values
     * @return the immutable sorted result
     */
    @NotNull
    private static Set<String> add(@NotNull final String member, @NotNull final Set<String> values) {
        final TreeSet<String> result = new TreeSet<>(values);
        result.add(member);
        return Collections.unmodifiableSortedSet(result);
    }

    /**
     * Unions one fixpoint assumption and computed set.
     *
     * @param assumed the previous assumption
     * @param computed the newly computed value
     * @return an immutable sorted union
     */
    @NotNull
    private static Set<String> union(@NotNull final Set<String> assumed,
                                     @NotNull final Set<String> computed) {
        final TreeSet<String> result = new TreeSet<>(assumed);
        result.addAll(computed);
        return Collections.unmodifiableSortedSet(result);
    }

    /**
     * Builds one integer fixpoint definition with zero initial values and replacement iteration.
     *
     * @param name the query name
     * @param provider the provider callback
     * @return the fixpoint query definition
     */
    @NotNull
    private static QueryDef<String, Integer> fixpoint(@NotNull final String name,
            @NotNull final de.splatgames.aether.nodes.pipeline.query.QueryFunction<String, Integer> provider) {
        return QueryDef.<String, Integer>builder(name, provider)
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
    }

    /**
     * Builds one integer fallback definition whose recovered value is negative one.
     *
     * @param name the query name
     * @param provider the provider callback
     * @return the fallback query definition
     */
    @NotNull
    private static QueryDef<String, Integer> fallback(@NotNull final String name,
            @NotNull final de.splatgames.aether.nodes.pipeline.query.QueryFunction<String, Integer> provider) {
        return QueryDef.<String, Integer>builder(name, provider)
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> -1))
                .build();
    }

    /**
     * Supplies a structurally comparable fixpoint value with explicit object identity.
     *
     * @param number the represented number
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Value(int number) {
    }
}
