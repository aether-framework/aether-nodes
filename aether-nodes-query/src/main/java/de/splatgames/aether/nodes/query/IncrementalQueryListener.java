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
import de.splatgames.aether.nodes.pipeline.query.QueryCycle;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.QueryListener;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Observes incremental reuse, revision, cancellation and writer-wait events in addition to query execution events.
 *
 * <p>Callbacks for one event run in registration order. Callbacks may overlap between concurrent root or fan-out tasks
 * and an updating or closing thread, so implementations must be thread-safe, cheap and non-blocking. A waiter that
 * receives another task's terminal memo does not repeat that task's execution event. A listener must not call
 * {@link IncrementalQueryEngine#snapshot()}, {@link IncrementalQueryEngine#update(java.util.function.Consumer)},
 * {@link IncrementalQueryEngine#tryUpdate(java.util.function.Consumer, java.time.Duration)} or
 * {@link IncrementalQueryEngine#close()} on the same engine. Such re-entry can wait for the callback's own read or
 * writer operation to finish; calls from a writer callback instead fail immediately with
 * {@link IllegalStateException}.
 *
 * <p>The first callback throwable other than {@link VirtualMachineError} atomically disables that registration for the
 * engine lifetime and is otherwise ignored. Other listeners continue. A virtual-machine error propagates unchanged.
 * Registering the same instance twice creates two independent registrations.
 *
 * <h2>Thread safety</h2>
 * Implementations must be thread-safe and non-blocking.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IncrementalQueryEngine.Builder#listener(IncrementalQueryListener)
 */
@ApiStatus.Experimental
@ApiStatus.OverrideOnly
public interface IncrementalQueryListener extends QueryListener {

    /**
     * Observes a same-task cycle or a cross-task cycle that exhausted its retry limit.
     *
     * <p>A cross-task report occurs after the yielding root has exhausted its retry limit. The supplied strategy is the
     * strategy declared by the observed cycle head; recovery does not run for a cross-task cycle.
     *
     * @param cycle the immutable detected cycle
     * @param headStrategy the strategy declared by the cycle head
     */
    @Override
    default void cycle(@NotNull final QueryCycle cycle, @NotNull final CycleStrategy<?, ?> headStrategy) {
    }

    /**
     * Observes a stale memo proved current without provider execution.
     *
     * <p>The event occurs once per memo and revision when verification advances its revision. A memo already current in
     * the revision produces no event.
     *
     * @param frame the reused query slot
     * @param deepVerified {@code false} for a durability comparison; {@code true} after checking dependencies
     */
    default void reused(@NotNull final QueryFrame frame, final boolean deepVerified) {
    }

    /**
     * Observes a re-execution whose equivalent result retained the previous changed revision.
     *
     * <p>The inherited execution callback runs immediately before this callback.
     *
     * @param frame the backdated query invocation
     */
    default void backdated(@NotNull final QueryFrame frame) {
    }

    /**
     * Observes a revision created by at least one distinct changed input pair.
     *
     * <p>The callback runs on the updating thread after the writer gate reopens.
     *
     * @param revision the new positive revision
     * @param changedInputs the positive number of changed definition-and-key pairs
     */
    default void revisionStarted(final long revision, final int changedInputs) {
    }

    /**
     * Observes query values dropped by an update to bound memory.
     *
     * <p>The callback runs on the updating thread after the writer gate reopens and after
     * {@link #revisionStarted(long, int)} when the update advanced the revision. One event is emitted per affected
     * definition, in ascending definition-creation order. The count includes values dropped by LRU and sweeping, but
     * not metadata-only removal of an already evicted or empty slot.
     *
     * @param query the definition whose values were dropped
     * @param count the positive number of values dropped from that definition by this update
     */
    default void evicted(@NotNull final QueryDef<?, ?> query, final int count) {
    }

    /**
     * Observes an update taking ownership of the current revision or the engine beginning to close.
     *
     * <p>One event is emitted for each update or timed update that becomes the writer and for the first close. Request
     * token cancellation emits no event.
     *
     * @param revision the revision whose token was cancelled
     * @param reason {@link CancelReason#NEW_REVISION} or {@link CancelReason#CLOSED}
     */
    default void cancelled(final long revision, @NotNull final CancelReason reason) {
    }

    /**
     * Observes another complete notification interval spent waiting for snapshots to release the writer gate.
     *
     * @param revision the revision the writer is preparing to leave
     * @param openSnapshots the non-negative point-in-time open-snapshot count
     * @param waitedNanos the positive elapsed wait duration
     */
    default void writerWaiting(final long revision, final int openSnapshots, final long waitedNanos) {
    }
}
