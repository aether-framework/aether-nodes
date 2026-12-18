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
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.NoSuchElementException;

/**
 * Provides the only tracked read and side-channel operations available to a query provider.
 *
 * <h2>Contract</h2>
 * Every method is valid only while the provider invocation remains active. A retained context used after its provider
 * returns throws {@link IllegalStateException}. A context may be handed to another thread while its owning thread is
 * blocked, but concurrent use from two threads is a contract violation. A provider must not instead hand off a root
 * call on its evaluator and wait for that call: the same-thread misuse guard cannot detect the hand-off, which can
 * deadlock when the root reaches a slot claimed by the blocked provider. The engine records dependencies explicitly
 * through context calls and never relies on thread-local state.
 *
 * <p>Query and input reads check cancellation before work. When another task owns the requested slot, the caller parks
 * until publication or release. A successful reader observes the same published value instance. A provider failure is
 * rebuilt with this task's frame prefix and the original cause. Non-cancellation input-loader failures, fatal
 * diagnostics, resource-budget failures and errors propagate unchanged. Owner cancellation and stack-dependent cycle
 * or depth failures let an uncancelled waiter retry under its own stack. Providers report malformed program input
 * through {@link #diagnostics()} and return a poison value rather than throwing.
 *
 * <h2>Fan-out</h2>
 * {@link #forkAll(QueryDef, List)} snapshots keys, creates every child task before execution and returns only after the
 * group finishes. A configured executor may run children concurrently; otherwise they run inline. The joining thread
 * helps pending children, so nested fan-out does not require spare executor threads. Results, dependency edges and
 * accumulated values retain key order regardless of completion order.
 *
 * <p>A failure at index {@code k} requests cancellation only of children with an index greater than {@code k}; lower
 * indices remain eligible to produce the deterministic earliest failure. The selected failure equals the failure an
 * inline key-order execution would report.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=queryForkAll :
 * final List<Integer> values = context.forkAll(PARSE_FILE, List.of("a.cfg", "b.cfg"));
 * return values.get(0) + values.get(1);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Contexts are confined to one active execution and are not safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryFunction
 */
@ApiStatus.NonExtendable
public interface QueryContext {

    /**
     * Reads a memoized query value and records the slot as a dependency before consulting it.
     *
     * <p>Inside a fixpoint cycle, the read may return the loop's current provisional value. Providers reached from such
     * a read may be invoked several times for one key; each intermediate result is discarded unless the loop converges.
     * Root callers and tasks outside the loop never observe provisional values.
     *
     * @param <K> the query key type
     * @param <V> the query result type
     * @param query the identity-addressed query definition
     * @param key the non-array structural key
     * @return the memoized or freshly computed non-null value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if the context has finished
     * @throws de.splatgames.aether.nodes.control.CancelledException if the task token is cancelled
     * @throws QueryException if the dependency cycles, exceeds depth, fails or exceeds a fixpoint iteration limit
     */
    @NotNull
    <K, V> V get(@NotNull final QueryDef<K, V> query, @NotNull final K key);

    /**
     * Reads a required input value and records its slot as a dependency, including when absent.
     *
     * @param <K> the input key type
     * @param <V> the input value type
     * @param input the identity-addressed input definition
     * @param key the non-array structural key
     * @return the fixed or lazily loaded non-null value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if the context has finished
     * @throws de.splatgames.aether.nodes.control.CancelledException if the task token is cancelled
     * @throws NoSuchElementException if the input is absent
     */
    @NotNull
    <K, V> V input(@NotNull final InputDef<K, V> input, @NotNull final K key);

    /**
     * Reads an optional input value and records its slot as a dependency, including when absent.
     *
     * @param <K> the input key type
     * @param <V> the input value type
     * @param input the identity-addressed input definition
     * @param key the non-array structural key
     * @return the fixed or lazily loaded value, or {@code null} when absent
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if the context has finished
     * @throws de.splatgames.aether.nodes.control.CancelledException if the task token is cancelled
     */
    @Nullable
    <K, V> V inputOrNull(@NotNull final InputDef<K, V> input, @NotNull final K key);

    /**
     * Appends one side-channel value at the current dependency position.
     *
     * @param <T> the side-channel value type
     * @param accumulator the identity-addressed side-channel family
     * @param value the non-null immutable value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the context has finished or this execution exceeds 1,048,576 values
     */
    <T> void accumulate(@NotNull final Accumulator<T> accumulator, @NotNull final T value);

    /**
     * Returns the execution's lazily created diagnostic collector.
     *
     * <p>The collector uses the evaluator's policy, retains no list and forwards every accepted diagnostic into
     * {@link Accumulator#DIAGNOSTICS}. Repeated calls return the same instance. Normal completion finishes it so
     * deferred diagnostics are flushed; failed execution discards it.
     *
     * @return the active execution collector
     * @throws IllegalStateException if the context has finished
     */
    @NotNull
    Diagnostics diagnostics();

    /**
     * Computes one child query for every snapshotted key and records child slots in key order.
     *
     * <p>A child inside a fixpoint cycle may return a provisional value to the joining provider. The provider and
     * affected children may therefore be invoked repeatedly; their intermediate results are discarded unless the loop
     * converges.
     *
     * @param <K> the child key type
     * @param <V> the child result type
     * @param query the identity-addressed child query
     * @param keys the ordered, null-free list of non-array keys
     * @return an unmodifiable result list in key order
     * @throws NullPointerException if an argument or key element is {@code null}
     * @throws IllegalArgumentException if a key element is an array
     * @throws IllegalStateException if the context has finished
     * @throws de.splatgames.aether.nodes.control.CancelledException if the task token is cancelled
     * @throws QueryException if a child cycles, exceeds depth, fails or exceeds a fixpoint iteration limit
     */
    @NotNull
    @Blocking
    <K, V> @Unmodifiable List<V> forkAll(@NotNull final QueryDef<K, V> query,
                                         @NotNull final List<? extends K> keys);

    /**
     * Marks a read that cannot be represented as an input dependency.
     *
     * <p>The batch evaluator has no revisions, so the marker has no effect. Incremental engines use it to prevent
     * unsafe reuse.
     *
     * @throws IllegalStateException if the context has finished
     */
    void reportUntrackedRead();

    /**
     * Returns the token governing this root or forked task.
     *
     * @return the active task token
     * @throws IllegalStateException if the context has finished
     */
    @NotNull
    Cancellation cancellation();

    /**
     * Polls the task token and throws its cancellation signal when requested.
     *
     * @throws IllegalStateException if the context has finished
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    void checkCancelled();

    /**
     * Returns the engine revision visible to this execution.
     *
     * <p>A batch evaluator has no revisions and always returns zero.
     *
     * @return {@code 0} for the batch evaluator
     * @throws IllegalStateException if the context has finished
     */
    long revision();
}
