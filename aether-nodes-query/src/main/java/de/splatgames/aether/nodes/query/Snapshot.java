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

import de.splatgames.aether.nodes.pipeline.query.QueryEngine;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Nullable;

/**
 * Provides a consistent read view of one incremental engine revision.
 *
 * <h2>Reads</h2>
 * Query reads compute or validate values against exactly {@link #revision()}. Input reads made directly through the
 * snapshot are untracked. Accumulator reads validate the root and replay reachable current memos in execution order.
 * The owning engine never changes stored inputs while a snapshot retains its writer-gate hold.
 *
 * <p>Every root read first rejects a closed snapshot, validates its arguments, acquires an independent read hold and
 * then polls cancellation. Concurrent roots may run on this snapshot and share in-progress slot executions. Reads throw
 * {@link QueryCancelledException} with the first observed {@link CancelReason}; shared core query failures retain their
 * normal exception types. A provider cannot start another root read on the same engine and thread.
 *
 * <p>An unset input that declares a
 * {@link de.splatgames.aether.nodes.pipeline.query.InputLoader} is loaded on its first read in the snapshot revision
 * and shared with concurrent readers. The loaded value or absence remains memoized until
 * an update removes or reloads the pair. Loader failures propagate unchanged from {@link #inputOrNull}. Query cycles
 * apply the strategy of their loop head: fail cycles throw a cycle exception, fallback cycles publish low-durability
 * values, and fixpoint cycles iterate to convergence or their iteration limit.
 *
 * <h2>Cancellation</h2>
 * The snapshot token combines the engine revision token with the request token supplied at snapshot creation. A
 * revision reason is observed before request cancellation while no reason is latched. Once observed, the reason never
 * changes. A plain core cancellation leaving a root is replaced with a reason-carrying exception only when this
 * snapshot is cancelled; otherwise it propagates unchanged. A reader parked on another task's claim polls cancellation
 * while it waits.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=incrementalCancellation :
 * final CancellationSource request = CancellationSource.create();
 * try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
 *     engine.update(writer -> writer.set(TEXT, "a.cfg", "abc"));
 *     try (Snapshot snapshot = engine.snapshot(request.token())) {
 *         snapshot.get(LENGTH, "a.cfg");
 *         return "none";
 *     } catch (final QueryCancelledException cancelled) {
 *         return switch (cancelled.reason()) {
 *             case NEW_REVISION -> "content modified";
 *             case REQUESTED -> "request cancelled";
 *             case CLOSED -> "server shutting down";
 *         };
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle</h2>
 * {@link #close()} is idempotent, non-blocking and never throws. Every later read throws
 * {@link IllegalStateException}; revision, cancellation state, token and statistics remain available. If another thread
 * is inside a root read, closing defers writer-gate release until all accepted reads finish. Closing does not itself
 * cancel those reads.
 *
 * <h2>Thread safety</h2>
 * Snapshots are thread-safe, may be shared and accept concurrent root reads. Contending reads park on the producing
 * task's claim and receive its terminal value, cancellation or failure. Calling a blocking update or
 * {@link IncrementalQueryEngine#close()} on the same thread while holding a snapshot deadlocks; use
 * {@link IncrementalQueryEngine#tryUpdate(java.util.function.Consumer, java.time.Duration)} for an update and close the
 * snapshot before closing its engine. Opening another snapshot while a writer waits for this snapshot can also deadlock
 * because the gate gives writers preference.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IncrementalQueryEngine#snapshot()
 */
@ApiStatus.Experimental
@ApiStatus.NonExtendable
public interface Snapshot extends QueryEngine, AutoCloseable {

    /**
     * Returns the immutable positive revision captured when the snapshot opened.
     *
     * @return the snapshot revision
     */
    @Contract(pure = true)
    long revision();

    /**
     * Reports whether a cancellation reason has become observable.
     *
     * <p>The method remains usable after close and is equivalent to {@code cancelReason() != null}.
     *
     * @return {@code true} after revision, request or engine-close cancellation is observed
     */
    boolean isCancelled();

    /**
     * Returns and permanently latches the first observable cancellation reason.
     *
     * <p>Revision cancellation is checked before request cancellation when no reason is latched.
     *
     * @return the first reason, or {@code null} while neither token is cancelled
     */
    @Nullable
    CancelReason cancelReason();

    /**
     * Closes the read surface and releases its writer-gate hold after any in-flight root read finishes.
     *
     * <p>The operation is idempotent, non-blocking and never throws.
     */
    @Override
    void close();
}
