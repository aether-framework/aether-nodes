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

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Exposes query values, fixed inputs, transitive side channels and engine state.
 *
 * <p>The surface is shared by the batch evaluator and incremental snapshots. Root query reads compute on demand.
 * Root input reads are untracked because no provider execution owns them. Accumulator walks compute the root if needed,
 * then traverse successful memos without re-executing providers.
 *
 * <h2>Accumulated values</h2>
 * Each reachable memo contributes at most once. Values follow execution order, including values emitted before and
 * after a dependency read; a shared diamond leaf contributes at its first reachable position only.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=queryAccumulated :
 * final QueryEvaluator evaluator = QueryEvaluator.create();
 * final List<Diagnostic> diagnostics =
 *         evaluator.accumulated(CHECK_FILE, "main.cfg", Accumulator.DIAGNOSTICS);
 * return diagnostics.size();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Implementations state their concurrency model. Returned values and statistics snapshots are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryEvaluator
 */
@ApiStatus.NonExtendable
public interface QueryEngine {

    /**
     * Returns a memoized or freshly computed root query value.
     *
     * @param <K> the query key type
     * @param <V> the query result type
     * @param query the identity-addressed query definition
     * @param key the non-array structural key
     * @return the non-null query result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if the engine cannot accept another root fetch
     * @throws de.splatgames.aether.nodes.control.CancelledException if the engine token is cancelled
     * @throws QueryException if the query cycles, exceeds depth or a provider fails
     */
    @NotNull
    @Blocking
    <K, V> V get(@NotNull final QueryDef<K, V> query, @NotNull final K key);

    /**
     * Reads an optional input without recording a dependency.
     *
     * @param <K> the input key type
     * @param <V> the input value type
     * @param input the identity-addressed input definition
     * @param key the non-array structural key
     * @return the fixed or loaded value, or {@code null} when absent
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if the engine cannot accept another root fetch
     * @throws de.splatgames.aether.nodes.control.CancelledException if the engine token is cancelled
     */
    @Nullable
    <K, V> V inputOrNull(@NotNull final InputDef<K, V> input, @NotNull final K key);

    /**
     * Collects one side-channel family from every memo transitively reachable from a query root.
     *
     * @param <K> the query key type
     * @param <V> the query result type
     * @param <T> the side-channel value type
     * @param query the identity-addressed root query
     * @param key the non-array structural root key
     * @param accumulator the side-channel family to collect
     * @return an unmodifiable execution-ordered list, possibly empty
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if the engine cannot accept another root fetch or the computed root lacks a memo
     * @throws de.splatgames.aether.nodes.control.CancelledException if the engine token is cancelled during the
     *         root read or walk
     * @throws QueryException if computing the root cycles, exceeds depth or a provider fails
     */
    @NotNull
    @Blocking
    <K, V, T> @Unmodifiable List<T> accumulated(@NotNull final QueryDef<K, V> query,
                                                @NotNull final K key,
                                                @NotNull final Accumulator<T> accumulator);

    /**
     * Returns the engine-wide cancellation token.
     *
     * @return the token checked by root tasks and accumulator walks
     */
    @NotNull
    Cancellation cancellation();

    /**
     * Returns an immutable snapshot of current engine counters.
     *
     * @return a new statistics snapshot independent of later work
     */
    @NotNull
    QueryStatistics statistics();
}
