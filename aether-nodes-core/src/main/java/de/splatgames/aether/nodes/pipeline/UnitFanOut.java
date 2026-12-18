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

package de.splatgames.aether.nodes.pipeline;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.pipeline.fork.ForkCancellation;
import de.splatgames.aether.nodes.pipeline.fork.LinkedCancellation;
import de.splatgames.aether.nodes.pipeline.fork.TaskGroup;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Applies one element function with deterministic result and diagnostic joins.
 *
 * <p>The input list is snapshotted once. In parallel mode every diagnostics fork is created on the run thread and
 * joined in element order after all children complete. The task group guarantees that no child remains live when the
 * method returns or throws.
 *
 * <p>The implementation claims and joins work through {@link TaskGroup} and directs sibling cancellation through
 * {@link ForkCancellation}. The IR module's {@code de.splatgames.aether.nodes.ir.pass.UnitFanOutPass} carries its own
 * copy of both designs with its private task slots and {@code UnitFanOutPass.ForkCancellation}. A defect found in
 * either copy is a defect in both, so change them together.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitFanOut {

    /**
     * Prevents construction of the stateless fan-out engine.
     */
    private UnitFanOut() {
    }

    /**
     * Applies the function once per non-null input element.
     *
     * @param phaseName the active phase name
     * @param function the erased element function
     * @param input the expected list input
     * @param state the run's mutable owner-thread state
     * @param artifacts the immutable requirements-and-seeds view
     * @return an unmodifiable, null-free result list in element order
     * @throws NullPointerException if an argument, input element or unit result is {@code null}
     * @throws ClassCastException if raw API use supplies a non-list input
     * @throws RuntimeException if the selected unit failure is a runtime exception
     * @throws Error if the selected unit failure is an error
     */
    @NotNull
    static List<?> run(@NotNull final String phaseName,
                       @NotNull final PhaseFunction<?, ?> function,
                       @NotNull final Object input,
                       @NotNull final RunState state,
                       @NotNull final ArtifactView artifacts) {
        Objects.requireNonNull(phaseName, "phaseName");
        Objects.requireNonNull(function, "function");
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(artifacts, "artifacts");
        final List<?> list = (List<?>) input;
        final Object[] elements = list.toArray();
        for (int index = 0; index < elements.length; index++) {
            if (elements[index] == null) {
                throw new NullPointerException("element " + index + " of the input of phase \""
                        + phaseName + "\" is null");
            }
        }
        if (elements.length == 0) {
            return List.of();
        }
        for (int index = 0; index < elements.length; index++) {
            state.listeners.beforeUnit(phaseName, index);
        }

        final AtomicInteger failedIndex = new AtomicInteger(Integer.MAX_VALUE);
        final LinkedCancellation group = new LinkedCancellation(state.cancellation);
        final TaskGroup tasks = new TaskGroup(elements.length, group, state.options.executor());
        final ForkCancellation[] cancellations = new ForkCancellation[elements.length];
        for (int index = 0; index < cancellations.length; index++) {
            cancellations[index] = new ForkCancellation(state.cancellation, tasks, failedIndex, index);
        }
        final long[] nanos = new long[elements.length];
        if (state.options.executor() == null) {
            tasks.run(index -> runInlineUnit(
                    phaseName, function, elements[index], index, state, artifacts,
                    cancellations[index], failedIndex, nanos));
        } else {
            final Diagnostics[] forks = createForks(elements.length, state.diagnostics);
            Throwable runFailure = null;
            try {
                tasks.run(index -> runParallelUnit(
                        phaseName, function, elements[index], index, forks[index], artifacts,
                        cancellations[index], failedIndex, nanos));
            } catch (final Throwable thrown) {
                runFailure = thrown;
            }
            final Throwable joinFailure = joinAll(forks, state.diagnostics);
            final Throwable selected = selectFanOutFailure(state, tasks);
            if (selected instanceof VirtualMachineError) {
                rethrow(selected);
            }
            if (runFailure != null) {
                rethrow(runFailure);
            }
            if (joinFailure != null) {
                rethrow(joinFailure);
            }
        }

        final Throwable selected = selectFanOutFailure(state, tasks);
        if (selected != null) {
            rethrow(selected);
        }
        final Object[] results = new Object[elements.length];
        for (int index = 0; index < elements.length; index++) {
            results[index] = tasks.result(index);
            state.listeners.afterUnit(phaseName, index, nanos[index]);
        }
        return List.of(results);
    }

    /**
     * Creates every worker collector on the owning run thread and cleans up a partial prefix on failure.
     *
     * @param size the fixed unit count
     * @param diagnostics the open run collector
     * @return the complete fork array
     */
    @NotNull
    private static Diagnostics[] createForks(final int size, @NotNull final Diagnostics diagnostics) {
        final Diagnostics[] forks = new Diagnostics[size];
        int created = 0;
        try {
            for (int index = 0; index < size; index++) {
                forks[index] = diagnostics.fork();
                created++;
            }
        } catch (final Throwable thrown) {
            final Diagnostics[] prefix = new Diagnostics[created];
            System.arraycopy(forks, 0, prefix, 0, created);
            final Throwable joinFailure = joinAll(prefix, diagnostics);
            if (thrown instanceof VirtualMachineError) {
                rethrow(thrown);
            }
            if (joinFailure != null) {
                rethrow(joinFailure);
            }
            rethrow(thrown);
        }
        return forks;
    }

    /**
     * Runs one inline unit with a short-lived diagnostics fork.
     *
     * @param phaseName the active phase name
     * @param function the erased element function
     * @param element the non-null input element
     * @param index the unit index
     * @param state the owner-thread run state
     * @param artifacts the immutable artifact view
     * @param cancellation the index-directed child token
     * @param failedIndex the shared lowest-failed-index counter
     * @param nanos the indexed duration array
     * @return the non-null result
     */
    @NotNull
    private static Object runInlineUnit(@NotNull final String phaseName,
                                        @NotNull final PhaseFunction<?, ?> function,
                                        @NotNull final Object element,
                                        final int index,
                                        @NotNull final RunState state,
                                        @NotNull final ArtifactView artifacts,
                                        @NotNull final ForkCancellation cancellation,
                                        @NotNull final AtomicInteger failedIndex,
                                        @NotNull final long[] nanos) {
        try {
            cancellation.checkCancelled();
            final Diagnostics unit = state.diagnostics.fork();
            try {
                return invokeUnit(phaseName, function, element, index, unit, artifacts, cancellation, nanos);
            } finally {
                state.diagnostics.join(unit);
            }
        } catch (final Throwable failure) {
            recordFailure(failedIndex, index, failure);
            rethrow(failure);
            throw new AssertionError("unreachable");
        }
    }

    /**
     * Runs one parallel unit against its pre-created collector fork.
     *
     * @param phaseName the active phase name
     * @param function the erased element function
     * @param element the non-null input element
     * @param index the unit index
     * @param unit the pre-created diagnostics fork
     * @param artifacts the immutable artifact view
     * @param cancellation the index-directed child token
     * @param failedIndex the shared lowest-failed-index counter
     * @param nanos the indexed duration array
     * @return the non-null result
     */
    @NotNull
    private static Object runParallelUnit(@NotNull final String phaseName,
                                          @NotNull final PhaseFunction<?, ?> function,
                                          @NotNull final Object element,
                                          final int index,
                                          @NotNull final Diagnostics unit,
                                          @NotNull final ArtifactView artifacts,
                                          @NotNull final ForkCancellation cancellation,
                                          @NotNull final AtomicInteger failedIndex,
                                          @NotNull final long[] nanos) {
        try {
            cancellation.checkCancelled();
            return invokeUnit(phaseName, function, element, index, unit, artifacts, cancellation, nanos);
        } catch (final Throwable failure) {
            recordFailure(failedIndex, index, failure);
            rethrow(failure);
            throw new AssertionError("unreachable");
        }
    }

    /**
     * Measures and invokes one erased unit function while guaranteeing context invalidation.
     *
     * @param phaseName the active phase name
     * @param function the erased element function
     * @param element the non-null input element
     * @param index the unit index
     * @param diagnostics the unit diagnostics fork
     * @param artifacts the immutable artifact view
     * @param cancellation the index-directed child token
     * @param nanos the indexed duration array
     * @return the non-null unit result
     * @throws NullPointerException if the unit function returns {@code null}
     */
    @NotNull
    private static Object invokeUnit(@NotNull final String phaseName,
                                     @NotNull final PhaseFunction<?, ?> function,
                                     @NotNull final Object element,
                                     final int index,
                                     @NotNull final Diagnostics diagnostics,
                                     @NotNull final ArtifactView artifacts,
                                     @NotNull final ForkCancellation cancellation,
                                     @NotNull final long[] nanos) {
        final long started = System.nanoTime();
        final RunPhaseContext context = new RunPhaseContext(
                phaseName, index, diagnostics, cancellation, artifacts);
        try {
            final Object result = invoke(function, context, element);
            if (result == null) {
                throw new NullPointerException("the unit function of phase \"" + phaseName
                        + "\" returned null for element " + index);
            }
            nanos[index] = System.nanoTime() - started;
            return result;
        } finally {
            context.invalidate();
        }
    }

    /**
     * Invokes one erased function whose element types are preserved by the public factory.
     *
     * @param function the per-element function
     * @param context the active unit context
     * @param element the non-null element
     * @return the callback result, including {@code null} for contract checking
     */
    @Nullable
    @SuppressWarnings("unchecked") // Phase.forEach and GraphPhase.forEach bind the erased unit types.
    private static Object invoke(@NotNull final PhaseFunction<?, ?> function,
                                 @NotNull final PhaseContext context,
                                 @NotNull final Object element) {
        final PhaseFunction<Object, Object> typed = (PhaseFunction<Object, Object>) function;
        return typed.apply(context, element);
    }

    /**
     * Selects the terminal child failure in input order after every child has completed.
     *
     * <p>Without external cancellation this preserves the result of index-ordered inline execution: a lower-index
     * failure prevents a later unit, including one that would throw a {@link VirtualMachineError}, from running.
     * External cancellation retains the task group's cancellation selection because it governs every unit regardless
     * of input index, except that a captured {@link VirtualMachineError} has highest precedence. The corresponding
     * query selector is {@code de.splatgames.aether.nodes.pipeline.query.QueryEvaluator.selectForkFailure}.
     *
     * @param state the run's mutable owner-thread state
     * @param tasks the completed indexed task group
     * @return the selected terminal failure, or {@code null} when every child completed normally
     */
    @Nullable
    private static Throwable selectFanOutFailure(@NotNull final RunState state, @NotNull final TaskGroup tasks) {
        if (state.cancellation.isCancelled()) {
            return tasks.selectFailure();
        }
        for (int index = 0; index < tasks.size(); index++) {
            final Throwable failure = tasks.failure(index);
            if (failure != null && !(failure instanceof CancelledException)) {
                return failure;
            }
        }
        return tasks.selectFailure();
    }

    /**
     * Joins every supplied fork in array order and remembers the first join failure.
     *
     * @param forks the complete or partial fork array
     * @param diagnostics the direct parent collector
     * @return the first join throwable, or {@code null}
     */
    @Nullable
    private static Throwable joinAll(@NotNull final Diagnostics[] forks,
                                     @NotNull final Diagnostics diagnostics) {
        Throwable first = null;
        for (final Diagnostics fork : forks) {
            try {
                diagnostics.join(fork);
            } catch (final Throwable thrown) {
                if (first == null) {
                    first = thrown;
                }
            }
        }
        return first;
    }

    /**
     * Publishes a non-cancellation child failure before the task group requests broad local cancellation.
     *
     * @param failedIndex the shared lowest-failed-index counter
     * @param index the failing child index
     * @param failure the captured child failure
     */
    private static void recordFailure(@NotNull final AtomicInteger failedIndex,
                                      final int index,
                                      @NotNull final Throwable failure) {
        if (!(failure instanceof CancelledException)) {
            failedIndex.accumulateAndGet(index, Math::min);
        }
    }

    /**
     * Rethrows unchecked failures unchanged and wraps an unreachable checked failure.
     *
     * @param failure the selected failure
     * @throws IllegalStateException when {@code failure} is a checked throwable
     * @throws RuntimeException when {@code failure} is a runtime exception
     * @throws Error when {@code failure} is an error
     */
    private static void rethrow(@NotNull final Throwable failure) {
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        throw new IllegalStateException("a unit function threw a checked failure", failure);
    }
}
