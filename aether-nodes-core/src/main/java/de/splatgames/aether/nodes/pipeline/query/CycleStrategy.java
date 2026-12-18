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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;
import java.util.function.BinaryOperator;
import java.util.function.Function;

/**
 * Selects how a query definition resolves a dependency cycle that it heads.
 *
 * <p>The first re-entered running query is the cycle head. Entry order therefore selects the strategy: a recursive
 * group is independent of entry only when every potential head declares compatible recovery. The permitted strategy
 * set is complete and permanently closed.
 *
 * <h2>Fail</h2>
 * {@link Fail} aborts every participant with a {@link QueryCycleException}. No participant result is memoized, and a
 * later root read executes the group again. {@link #fail()} is the default strategy.
 *
 * <h2>Fallback</h2>
 * {@link Fallback} unwinds the detected cycle to its head. The head invokes the fallback of every participant that
 * declares one, first for the head and then in cycle order, and memoizes all returned values together. A participant
 * without fallback is reverted and executes normally on its next read. The callback receives a fresh diagnostic
 * collector; its reports are the fallback memo's accumulated diagnostics.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=queryFallback :
 * final QueryEvaluator evaluator = QueryEvaluator.create();
 * final int size = evaluator.get(SIZE_OF, "Node");               // 0: Node contains itself
 * final List<Diagnostic> reported = evaluator.accumulated(SIZE_OF, "Node", Accumulator.DIAGNOSTICS);
 * assert reported.size() == 1 && reported.getFirst().code() == PipelineCodes.QUERY_CYCLE;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Fixpoint</h2>
 * {@link Fixpoint} starts with {@link Fixpoint#initial()} and may invoke every participant provider repeatedly. For an
 * assumption {@code a} and provider result {@code v}, {@link Fixpoint#iterate()} produces the next assumption
 * {@code n}. The iteration converges when the definition's configured equivalence relates {@code a} and {@code n};
 * this relation applies even after {@link QueryDef.Builder#noBackdate()}. The memoized head value is the provider
 * result {@code v} from the converging iteration, not necessarily {@code n}.
 *
 * <p>The iteration limit counts owner-provider executions, including the first. A non-converging loop executes its
 * owner exactly {@link Fixpoint#maxIterations()} times and then raises a {@link QueryCycleException} whose
 * {@link QueryCycleException#iterationLimitExceeded()} is {@code true}; conversion to a diagnostic reports
 * {@code AN0511}. A self-cycle whose first next assumption is equivalent to its initial assumption executes once.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=queryFixpoint :
 * final QueryEvaluator evaluator = QueryEvaluator.builder()
 *         .input(EDGES, "a", List.of("b"))
 *         .input(EDGES, "b", List.of("a", "c"))
 *         .input(EDGES, "c", List.of())
 *         .build();
 * final Set<String> reachable = evaluator.get(REACHABLE, "a");   // [a, b, c]
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Nested cycles</h2>
 * Connected fixpoint cycles share one iteration loop owned by the outermost active head. Inner heads become secondary
 * heads whose assumptions converge with that outer loop; the outer owner's limit bounds the complete connected
 * structure. Different limits on potential outer heads can therefore make limit failure entry-dependent. Failing and
 * fallback heads nested inside a fixpoint retain their own strategies.
 *
 * <h2>Concurrency</h2>
 * Strategy records are immutable. Initial, iteration and fallback callbacks must be pure with respect to query results,
 * must be thread-safe, and may run concurrently or more than once. A provisional fixpoint value is visible only inside
 * its owning task chain; another root waits for convergence and never receives an intermediate value. A root operation
 * never returns a provisional value.
 *
 * <p>Monotone providers, a bottom initial value and a join-like iteration operator produce the least fixpoint
 * independently of entry and fan-out scheduling. Other operators can make the result depend on the selected head or on
 * which parallel child first establishes an inner cycle.
 *
 * <h2>Performance</h2>
 * For at most {@code m} owner executions and {@code p} participants, fixpoint recovery invokes each reached participant
 * at most once per iteration and uses {@code O(m * p)} provider invocations plus provider work. Fallback recovery
 * invokes one callback per fallback-capable participant and retains one memo per recovered participant.
 *
 * @param <K> the cycle-head key type
 * @param <V> the cycle-head value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryCycle
 */
public sealed interface CycleStrategy<K, V>
        permits CycleStrategy.Fail, CycleStrategy.Fallback, CycleStrategy.Fixpoint {

    /**
     * Default iteration limit used by {@link #fixpoint(Function, BinaryOperator)}.
     */
    int DEFAULT_MAX_ITERATIONS = 200;

    /**
     * Returns the shared strategy that reports a cycle and aborts every participant.
     *
     * @param <K> the cycle-head key type
     * @param <V> the cycle-head value type
     * @return the shared failing strategy
     */
    @NotNull
    @Contract(pure = true)
    @SuppressWarnings("unchecked") // The stateless Fail record contains no value of either type parameter.
    static <K, V> CycleStrategy<K, V> fail() {
        return (CycleStrategy<K, V>) Fail.INSTANCE;
    }

    /**
     * Creates a callback-backed strategy that memoizes fallback values for cycle participants.
     *
     * <p>The selected head invokes the callback once for each participant declaring fallback. The callback receives
     * that participant's key and must return a non-null value.
     *
     * @param <K> the cycle-head key type
     * @param <V> the cycle-head value type
     * @param fallback the non-null participant fallback callback
     * @return a new validated fallback strategy
     * @throws NullPointerException if {@code fallback} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static <K, V> CycleStrategy<K, V> fallback(@NotNull final CycleFallback<K, V> fallback) {
        return new Fallback<>(fallback);
    }

    /**
     * Creates a fixpoint strategy using at most {@value #DEFAULT_MAX_ITERATIONS} owner executions.
     *
     * <p>The operator receives the previous assumption first and the provider result second. It returns the next
     * assumption used for both convergence comparison and a later execution.
     *
     * @param <K> the cycle-head key type
     * @param <V> the cycle-head value type
     * @param initial the non-null initial-value function
     * @param iterate the non-null value-combination operator
     * @return a new validated fixpoint strategy
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static <K, V> CycleStrategy<K, V> fixpoint(@NotNull final Function<? super K, ? extends V> initial,
                                               @NotNull final BinaryOperator<V> iterate) {
        return new Fixpoint<>(initial, iterate, DEFAULT_MAX_ITERATIONS);
    }

    /**
     * Aborts all cycle participants and exposes the cycle through {@link QueryCycleException}.
     *
     * <p>All instances are interchangeable; {@link CycleStrategy#fail()} returns one shared instance.
     *
     * @param <K> the cycle-head key type
     * @param <V> the cycle-head value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Fail<K, V>() implements CycleStrategy<K, V> {

        /**
         * Shared stateless instance returned by the factory.
         */
        @NotNull
        private static final CycleStrategy<?, ?> INSTANCE = new Fail<>();
    }

    /**
     * Carries the callback used to memoize values for fallback-capable cycle participants.
     *
     * <p>The selected head invokes callbacks after cycle unwinding, first for itself and then in cycle order. All
     * callback results are validated before any fallback memo is published.
     *
     * @param <K> the cycle-head key type
     * @param <V> the cycle-head value type
     * @param fallback the non-null participant fallback callback
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Fallback<K, V>(@NotNull CycleFallback<K, V> fallback) implements CycleStrategy<K, V> {

        /**
         * Validates the callback component.
         *
         * @throws NullPointerException if {@code fallback} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Fallback {
            Objects.requireNonNull(fallback, "fallback");
        }
    }

    /**
     * Carries the functions and owner-execution limit used to iterate a cycle to a fixpoint.
     *
     * <p>For each completed owner execution, {@code iterate} receives the previous assumption and the provider result.
     * The configured definition equivalence compares the previous and next assumptions. On convergence, the provider
     * result is memoized; otherwise the next assumption starts another execution.
     *
     * @param <K> the cycle-head key type
     * @param <V> the cycle-head value type
     * @param initial the non-null initial-assumption function
     * @param iterate the non-null operator from previous assumption and provider result to next assumption
     * @param maxIterations the positive owner-execution limit, at most 100,000
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Fixpoint<K, V>(@NotNull Function<? super K, ? extends V> initial,
                          @NotNull BinaryOperator<V> iterate,
                          @Range(from = 1, to = 100_000) int maxIterations) implements CycleStrategy<K, V> {

        /**
         * Validates function components and the supported iteration range.
         *
         * @throws NullPointerException if a function is {@code null}
         * @throws IllegalArgumentException if {@code maxIterations} is outside {@code [1, 100000]}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Fixpoint {
            Objects.requireNonNull(initial, "initial");
            Objects.requireNonNull(iterate, "iterate");
            if (maxIterations < 1 || maxIterations > 100_000) {
                throw new IllegalArgumentException(
                        "maxIterations must be between 1 and 100000: " + maxIterations);
            }
        }
    }
}
