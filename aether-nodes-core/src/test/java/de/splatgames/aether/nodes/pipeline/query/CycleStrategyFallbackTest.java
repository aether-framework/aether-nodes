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

package de.splatgames.aether.nodes.pipeline.query;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.PipelineCodes;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fallback recovery ordering, participant publication and all-or-nothing failure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CycleStrategyFallbackTest {

    @Test
    @DisplayName("every fallback participant is memoized in cycle order for either entry member")
    void recoversEveryFallbackParticipantForEitherEntry() {
        verifyFallbackPair(true);
        verifyFallbackPair(false);
    }

    @Test
    @DisplayName("a non-fallback participant re-executes after a fallback head recovers")
    void reexecutesParticipantWithoutFallback() {
        final AtomicInteger aCalls = new AtomicInteger();
        final AtomicInteger bCalls = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> bRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> a = QueryDef
                .<Integer, Integer>builder("A", (context, key) -> {
                    aCalls.incrementAndGet();
                    return context.get(bRef.get(), key) + 1;
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> -1))
                .build();
        final QueryDef<Integer, Integer> b = QueryDef.of("B", (context, key) -> {
            bCalls.incrementAndGet();
            return context.get(aRef.get(), key) + 1;
        });
        aRef.set(a);
        bRef.set(b);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThat(evaluator.get(a, 1)).isEqualTo(-1),
                () -> assertThat(evaluator.get(b, 1)).isZero(),
                () -> assertThat(aCalls).hasValue(1),
                () -> assertThat(bCalls).hasValue(2),
                () -> assertThat(evaluator.statistics().liveMemos()).isEqualTo(2));
    }

    @Test
    @DisplayName("entry through a failing head preserves ordinary cycle failure")
    void failingEntryHeadDoesNotUseParticipantFallback() {
        final AtomicReference<QueryDef<Integer, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> bRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> a = QueryDef
                .<Integer, Integer>builder("A", (context, key) -> context.get(bRef.get(), key) + 1)
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> -1))
                .build();
        final QueryDef<Integer, Integer> b = QueryDef.of(
                "B", (context, key) -> context.get(aRef.get(), key) + 1);
        aRef.set(a);
        bRef.set(b);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertThatThrownBy(() -> evaluator.get(b, 1))
                .isInstanceOf(QueryCycleException.class)
                .hasMessage("""
                        cycle detected while B(1)
                          which requires A(1)
                          which again requires B(1)""");
        assertThat(evaluator.statistics().liveMemos()).isZero();
    }

    @Test
    @DisplayName("a participant or head cannot swallow its selected fallback signal")
    void swallowedSignalStillUsesFallbacks() {
        final AtomicReference<QueryDef<Integer, Integer>> participantARef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> participantBRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> participantA = fallbackQuery(
                "participantA",
                (context, key) -> context.get(participantBRef.get(), key),
                -1);
        final QueryDef<Integer, Integer> participantB = fallbackQuery("participantB", (context, key) -> {
            try {
                return context.get(participantARef.get(), key);
            } catch (final RuntimeException ignored) {
                return 5;
            }
        }, -2);
        participantARef.set(participantA);
        participantBRef.set(participantB);

        final AtomicReference<QueryDef<Integer, Integer>> headARef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> headBRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> headA = fallbackQuery("headA", (context, key) -> {
            try {
                return context.get(headBRef.get(), key);
            } catch (final RuntimeException ignored) {
                return 5;
            }
        }, -3);
        final QueryDef<Integer, Integer> headB = fallbackQuery(
                "headB",
                (context, key) -> context.get(headARef.get(), key),
                -4);
        headARef.set(headA);
        headBRef.set(headB);

        assertAll(
                () -> assertThat(QueryEvaluator.create().get(participantA, 1)).isEqualTo(-1),
                () -> assertThat(QueryEvaluator.create().get(headA, 1)).isEqualTo(-3));
    }

    @Test
    @DisplayName("a throwing fallback publishes no participant and retries the cycle later")
    void fallbackFailureIsAllOrNothing() {
        final IllegalStateException cause = new IllegalStateException("fallback failed");
        final AtomicInteger providerCalls = new AtomicInteger();
        final AtomicInteger fallbackCalls = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> bRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> a = QueryDef
                .<Integer, Integer>builder("A", (context, key) -> {
                    providerCalls.incrementAndGet();
                    return context.get(bRef.get(), key);
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> {
                    fallbackCalls.incrementAndGet();
                    throw cause;
                }))
                .build();
        final QueryDef<Integer, Integer> b = fallbackQuery("B", (context, key) -> {
            providerCalls.incrementAndGet();
            return context.get(aRef.get(), key);
        }, 7);
        aRef.set(a);
        bRef.set(b);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThatThrownBy(() -> evaluator.get(a, 1))
                        .isInstanceOf(QueryFailedException.class)
                        .hasCause(cause),
                () -> assertThat(evaluator.statistics().liveMemos()).isZero(),
                () -> assertThatThrownBy(() -> evaluator.get(a, 1))
                        .isInstanceOf(QueryFailedException.class)
                        .hasCause(cause),
                () -> assertThat(providerCalls).hasValue(4),
                () -> assertThat(fallbackCalls).hasValue(2),
                () -> assertThat(evaluator.statistics().liveMemos()).isZero());
    }

    @Test
    @DisplayName("a null fallback becomes a query failure with an actionable cause")
    void rejectsNullFallbackValue() {
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("q", (context, key) -> context.get(reference.get(), key))
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> null))
                .build();
        reference.set(query);

        assertThatThrownBy(() -> QueryEvaluator.create().get(query, 0))
                .isInstanceOf(QueryFailedException.class)
                .cause()
                .isInstanceOf(NullPointerException.class)
                .hasMessage("fallback of query \"q\" returned null for key 0");
    }

    /**
     * Verifies the two-member fallback cycle entered through one selected head.
     *
     * @param enterA whether the root enters A rather than B
     */
    private static void verifyFallbackPair(final boolean enterA) {
        final AtomicInteger aProviderCalls = new AtomicInteger();
        final AtomicInteger bProviderCalls = new AtomicInteger();
        final AtomicInteger aFallbackCalls = new AtomicInteger();
        final AtomicInteger bFallbackCalls = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> bRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> a = QueryDef
                .<Integer, Integer>builder("A", (context, key) -> {
                    aProviderCalls.incrementAndGet();
                    return context.get(bRef.get(), key) + 1;
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> {
                    aFallbackCalls.incrementAndGet();
                    if (cycle.isCanonicalMember(aRef.get(), key)) {
                        diagnostics.emit(cycle.toDiagnostic(Span.of(0, 0, 0)));
                    }
                    return -1;
                }))
                .build();
        final QueryDef<Integer, Integer> b = QueryDef
                .<Integer, Integer>builder("B", (context, key) -> {
                    bProviderCalls.incrementAndGet();
                    return context.get(aRef.get(), key) + 1;
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> {
                    bFallbackCalls.incrementAndGet();
                    if (cycle.isCanonicalMember(bRef.get(), key)) {
                        diagnostics.emit(cycle.toDiagnostic(Span.of(0, 0, 0)));
                    }
                    return -2;
                }))
                .build();
        aRef.set(a);
        bRef.set(b);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        final int entered = evaluator.get(enterA ? a : b, 1);
        final List<Diagnostic> fromA = evaluator.accumulated(a, 1, Accumulator.DIAGNOSTICS);
        final List<Diagnostic> fromB = evaluator.accumulated(b, 1, Accumulator.DIAGNOSTICS);
        final String headName = enterA ? "A" : "B";
        assertAll(
                () -> assertThat(entered).isEqualTo(enterA ? -1 : -2),
                () -> assertThat(evaluator.get(a, 1)).isEqualTo(-1),
                () -> assertThat(evaluator.get(b, 1)).isEqualTo(-2),
                () -> assertThat(aProviderCalls).hasValue(1),
                () -> assertThat(bProviderCalls).hasValue(1),
                () -> assertThat(aFallbackCalls).hasValue(1),
                () -> assertThat(bFallbackCalls).hasValue(1),
                () -> assertThat(fromA).singleElement()
                        .extracting(Diagnostic::code)
                        .isEqualTo(PipelineCodes.QUERY_CYCLE),
                () -> assertThat(fromB).singleElement()
                        .extracting(Diagnostic::code)
                        .isEqualTo(PipelineCodes.QUERY_CYCLE),
                () -> assertThat(fromA.getFirst().message().toPlainString())
                        .isEqualTo("cycle detected while " + headName + "(1)"),
                () -> assertThat(fromB.getFirst().message().toPlainString())
                        .isEqualTo("cycle detected while " + headName + "(1)"));
    }

    /**
     * Builds one fallback definition with a constant recovery value.
     *
     * @param name the query name
     * @param function the provider
     * @param fallback the fallback value
     * @return the new definition
     */
    @NotNull
    private static QueryDef<Integer, Integer> fallbackQuery(@NotNull final String name,
            @NotNull final QueryFunction<Integer, Integer> function,
            final int fallback) {
        return QueryDef
                .<Integer, Integer>builder(name, function)
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> fallback))
                .build();
    }
}
