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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryStatistics;
import de.splatgames.aether.nodes.pipeline.query.engine.ScheduleHook;
import de.splatgames.aether.nodes.pipeline.query.engine.WaitGraph;
import de.splatgames.aether.nodes.pipeline.query.engine.YieldSignal;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Implements one thread-safe snapshot with a non-blocking close and deferred writer-gate release.
 *
 * <p>The hold count begins with one open hold and gains one for each accepted root read. Closing removes the open hold;
 * the thread that removes the final hold releases the gate exactly once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EngineSnapshot implements Snapshot {

    /**
     * Owning public facade used for shared statistics.
     */
    @NotNull
    private final IncrementalQueryEngine engine;

    /**
     * Query tables and evaluation algorithms.
     */
    @NotNull
    private final QueryRuntime runtime;

    /**
     * Writer gate released after the final hold.
     */
    @NotNull
    private final RevisionGate gate;

    /**
     * Immutable snapshot revision.
     */
    private final long revision;

    /**
     * Copy-on-write durability versions captured at opening.
     */
    @NotNull
    private final long[] versions;

    /**
     * Combined revision and request cancellation token.
     */
    @NotNull
    private final SnapshotToken token;

    /**
     * Open hold plus active root-read holds; zero means permanently closed.
     */
    @NotNull
    private final AtomicInteger holds = new AtomicInteger(1);

    /**
     * Idempotent close state used for validation and display.
     */
    @NotNull
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Creates one open snapshot after the gate has counted it.
     *
     * @param engine the owning facade
     * @param runtime the owning runtime
     * @param gate the writer gate
     * @param revision the captured revision
     * @param versions the captured durability vector
     * @param token the snapshot cancellation token
     * @throws NullPointerException if a reference argument is {@code null}
     */
    EngineSnapshot(@NotNull final IncrementalQueryEngine engine, @NotNull final QueryRuntime runtime,
                   @NotNull final RevisionGate gate, final long revision, @NotNull final long[] versions,
                   @NotNull final SnapshotToken token) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.gate = Objects.requireNonNull(gate, "gate");
        this.revision = revision;
        this.versions = Objects.requireNonNull(versions, "versions");
        this.token = Objects.requireNonNull(token, "token");
    }

    /**
     * Fetches one root through a fresh task.
     *
     * @param <K> the key type
     * @param <V> the result type
     * @param query the query definition
     * @param key the structural key
     * @return the current non-null value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if the snapshot is closed or a provider re-enters this engine on the same thread
     * @throws QueryCancelledException if the snapshot is cancelled
     */
    @NotNull
    @Override
    public <K, V> V get(@NotNull final QueryDef<K, V> query, @NotNull final K key) {
        this.requireOpen();
        final QueryDef<K, V> checkedQuery = Objects.requireNonNull(query, "query");
        final K checkedKey = Objects.requireNonNull(key, "key");
        QueryRuntime.requireNonArrayKey(checkedKey, "query");
        return Objects.requireNonNull(
                this.runRoot(task -> this.runtime.fetch(task, checkedQuery, checkedKey)), "value");
    }

    /**
     * Reads one untracked root input through a fresh task.
     *
     * @param <K> the key type
     * @param <V> the value type
     * @param input the input definition
     * @param key the structural key
     * @return the stored value, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if the snapshot is closed or a provider or loader re-enters this engine on the same
     *         thread
     * @throws QueryCancelledException if the snapshot is cancelled
     */
    @Nullable
    @Override
    public <K, V> V inputOrNull(@NotNull final InputDef<K, V> input, @NotNull final K key) {
        this.requireOpen();
        final InputDef<K, V> checkedInput = Objects.requireNonNull(input, "input");
        final K checkedKey = Objects.requireNonNull(key, "key");
        QueryRuntime.requireNonArrayKey(checkedKey, "input");
        return this.runRoot(task -> this.runtime.readInput(task, checkedInput, checkedKey, false));
    }

    /**
     * Fetches a root and iteratively replays one accumulator family.
     *
     * @param <K> the key type
     * @param <V> the root result type
     * @param <T> the side-channel value type
     * @param query the root query definition
     * @param key the structural root key
     * @param accumulator the selected side-channel family
     * @return immutable values in execution order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if the snapshot is closed or a provider re-enters this engine on the same thread
     * @throws QueryCancelledException if the snapshot is cancelled
     */
    @NotNull
    @Override
    public <K, V, T> List<T> accumulated(@NotNull final QueryDef<K, V> query,
                                         @NotNull final K key,
                                         @NotNull final Accumulator<T> accumulator) {
        this.requireOpen();
        final QueryDef<K, V> checkedQuery = Objects.requireNonNull(query, "query");
        final K checkedKey = Objects.requireNonNull(key, "key");
        QueryRuntime.requireNonArrayKey(checkedKey, "query");
        final Accumulator<T> checkedAccumulator = Objects.requireNonNull(accumulator, "accumulator");
        return Objects.requireNonNull(this.runRoot(task -> {
            this.runtime.fetch(task, checkedQuery, checkedKey);
            final QuerySlot root = this.runtime.querySlot(checkedQuery, checkedKey);
            return IncrementalAccumulatorWalk.walk(this.runtime, task, root, checkedAccumulator);
        }), "values");
    }

    /**
     * Returns the same snapshot token throughout the lifecycle.
     *
     * @return the combined reason-carrying token
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        return this.token;
    }

    /**
     * Returns engine-wide counter values independent of snapshot closure.
     *
     * @return a new immutable statistics snapshot
     */
    @NotNull
    @Override
    public QueryStatistics statistics() {
        return this.engine.statistics();
    }

    /**
     * Returns the captured revision.
     *
     * @return the positive immutable revision
     */
    @Override
    public long revision() {
        return this.revision;
    }

    /**
     * Reports and latches observable cancellation.
     *
     * @return {@code true} when a reason is observable
     */
    @Override
    public boolean isCancelled() {
        return this.token.isCancelled();
    }

    /**
     * Returns and latches the first observable reason.
     *
     * @return the reason, or {@code null}
     */
    @Nullable
    @Override
    public CancelReason cancelReason() {
        return this.token.reason();
    }

    /**
     * Removes the open hold exactly once and defers release until active reads finish.
     */
    @Override
    public void close() {
        if (this.closed.compareAndSet(false, true) && this.holds.decrementAndGet() == 0) {
            this.gate.release();
        }
    }

    /**
     * Returns a bounded lifecycle summary.
     *
     * @return the literal revision, cancellation and close state
     */
    @NotNull
    @Override
    public String toString() {
        final CancelReason reason = this.cancelReason();
        return "Snapshot[revision=" + this.revision
                + ", cancelled=" + (reason == null ? "no" : reason)
                + ", closed=" + this.closed.get() + "]";
    }

    /**
     * Runs one validated root operation with residual-claim cleanup.
     *
     * <p>From {@link WaitGraph#INLINE_AFTER_YIELDS} yields on, the attempts run their fan-outs inline, so siblings of
     * this root cannot meet in the same collision until the yield limit is reached.
     *
     * @param <T> the nullable root result type
     * @param operation the task operation
     * @return the operation result, possibly {@code null}
     * @throws IllegalStateException if close won the hold race or a provider re-enters this engine on the same thread
     */
    @Nullable
    private <T> T runRoot(@NotNull final RootOperation<T> operation) {
        if (!this.acquireReadHold()) {
            throw new IllegalStateException("the snapshot is closed");
        }
        try {
            if (this.runtime.providerOnThread.get() != null) {
                throw new IllegalStateException(QueryRuntime.REENTRANT_MESSAGE);
            }
            try {
                int retries = 0;
                while (true) {
                    final QueryTask task = new QueryTask(null, this.token, this.revision, this.versions, 0, 0,
                            retries >= WaitGraph.INLINE_AFTER_YIELDS);
                    try {
                        try {
                            this.token.checkCancelled();
                            return operation.run(task);
                        } finally {
                            this.runtime.revertResidualClaims(task);
                        }
                    } catch (final YieldSignal signal) {
                        this.runtime.recordYield();
                        if (retries == this.runtime.maxYields()) {
                            throw this.runtime.yieldLimit(signal);
                        }
                        retries++;
                        this.runtime.reached(ScheduleHook.Point.ROOT_RETRY, signal.slot.key());
                        this.runtime.waitGraph().awaitRelease(this.token, signal.slot, signal.running);
                    }
                }
            } catch (final CancelledException failure) {
                if (!(failure instanceof QueryCancelledException)) {
                    final CancelReason reason = this.token.reason();
                    if (reason != null) {
                        throw QueryCancelledException.of(reason);
                    }
                }
                throw failure;
            }
        } finally {
            if (this.holds.decrementAndGet() == 0) {
                this.gate.release();
            }
        }
    }

    /**
     * Adds a read hold only while the open or another read hold remains positive.
     *
     * @return {@code true} when the hold was acquired
     */
    private boolean acquireReadHold() {
        int current = this.holds.get();
        while (current > 0) {
            if (this.holds.compareAndSet(current, current + 1)) {
                return true;
            }
            current = this.holds.get();
        }
        return false;
    }

    /**
     * Rejects reads after close before validating arguments.
     *
     * @throws IllegalStateException if the snapshot is closed
     */
    private void requireOpen() {
        if (this.closed.get()) {
            throw new IllegalStateException("the snapshot is closed");
        }
    }

    /**
     * Supplies one root operation over a freshly claimed task.
     *
     * @param <T> the nullable result type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface RootOperation<T> {

        /**
         * Runs the root work.
         *
         * @param task the fresh root task
         * @return the result, possibly {@code null}
         */
        @Nullable
        T run(@NotNull final QueryTask task);
    }
}
