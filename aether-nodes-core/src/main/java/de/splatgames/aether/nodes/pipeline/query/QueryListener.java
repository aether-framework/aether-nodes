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

import org.jetbrains.annotations.NotNull;

/**
 * Observes optional query execution, cycle and failure tracing events.
 *
 * <p>Callbacks run in registration order for one event, but different query executions may invoke the same listener
 * concurrently. Implementations must therefore be cheap, non-blocking and thread-safe. The first callback throwable
 * other than {@link VirtualMachineError} atomically disables that listener on the evaluator and is otherwise ignored;
 * callbacks already in progress may finish and other listeners continue. A virtual-machine error propagates unchanged.
 *
 * <p>An evaluator with no listeners performs no timing call and allocates no {@link QueryFrame} solely for tracing.
 * Additional callbacks may be introduced as default methods without breaking implementations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryEvaluator.Builder#listener(QueryListener)
 */
public interface QueryListener {

    /**
     * Observes a query after its successful provider result has been published as a memo.
     *
     * <p>A fixpoint participant is reported only when its converged provisional memo is finalized, and a loop owner is
     * reported once after convergence. Recovered fallback values produce no execution event.
     *
     * @param frame the completed query invocation
     * @param nanos the non-negative elapsed time measured by the evaluator
     */
    default void executed(@NotNull final QueryFrame frame, final long nanos) {
    }

    /**
     * Observes a detected cycle before its head strategy acts.
     *
     * <p>Failing and fallback cycles are reported once per detection. A fixpoint cycle is reported when its loop is
     * created and when a head first becomes a secondary through re-entry, never once per iteration. Merging an already
     * reported loop into another loop does not report a second event.
     *
     * @param cycle the immutable detected cycle
     * @param headStrategy the strategy declared by the cycle head
     */
    default void cycle(@NotNull final QueryCycle cycle, @NotNull final CycleStrategy<?, ?> headStrategy) {
    }

    /**
     * Observes a provider execution that fails or is discarded by a non-recovery failure.
     *
     * <p>Executions unwound and resolved by fallback or fixpoint cycle recovery produce no failure event.
     *
     * @param frame the failed query invocation
     * @param failure the throwable that leaves or invalidates the execution
     */
    default void failed(@NotNull final QueryFrame frame, @NotNull final Throwable failure) {
    }
}
