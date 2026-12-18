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

package de.splatgames.aether.nodes.ir.pass;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Applies an inner pipeline to a deterministic list of uniquely identified units.
 *
 * <p>Concurrent execution pre-creates one diagnostics fork per unit and joins them in index order. Every task can be
 * claimed by either the executor or the submitting thread, preventing deadlock with a saturated executor and providing
 * a correct fallback after rejection.
 *
 * <p>This follows the same design as the core pipeline's per-unit fan-out, which forks and joins diagnostics in
 * {@code de.splatgames.aether.nodes.pipeline.UnitFanOut}, claims tasks in
 * {@code de.splatgames.aether.nodes.pipeline.fork.TaskGroup}, and directs sibling cancellation through
 * {@link de.splatgames.aether.nodes.pipeline.fork.ForkCancellation}. This module keeps its own copy of their task-slot
 * design and cancellation token in {@link ForkCancellation}. A defect found in either copy is a defect in both, so
 * change them together.
 *
 * @param <M> outer unit type
 * @param <U> inner unit type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitFanOutPass<M, U> implements Pass<M> {

    /**
     * Captured fan-out pass name.
     */
    @NotNull
    private final String name;

    /**
     * Deterministic outer-to-inner unit mapping.
     */
    @NotNull
    private final Function<? super M, ? extends List<U>> units;

    /**
     * Immutable inner pipeline.
     */
    @NotNull
    private final PassPipeline<U> inner;

    /**
     * Cache dedicated to inner units.
     */
    @NotNull
    private final AnalysisCache<U> innerAnalyses;

    /**
     * Creates one fan-out adaptor after public factory validation.
     *
     * @param name captured non-blank name
     * @param units deterministic unit mapping
     * @param inner inner pipeline
     * @param innerAnalyses inner cache
     */
    UnitFanOutPass(@NotNull final String name,
            @NotNull final Function<? super M, ? extends List<U>> units,
            @NotNull final PassPipeline<U> inner,
            @NotNull final AnalysisCache<U> innerAnalyses) {
        this.name = name;
        this.units = units;
        this.inner = inner;
        this.innerAnalyses = innerAnalyses;
    }

    /**
     * Returns the captured fan-out name.
     *
     * @return the stable non-blank name
     */
    @NotNull
    @Override
    public String name() {
        return this.name;
    }

    /**
     * Runs the inner pipeline over every unique returned unit.
     *
     * @param context active outer pass context
     * @param unit outer unit
     * @return {@link PreservedAnalyses#none()} for the outer unit
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the inner and outer analysis caches are the same object
     * @throws IllegalStateException if the unit list is null, contains null or repeats a stable id
     */
    @NotNull
    @Override
    public PreservedAnalyses run(@NotNull final PassContext<M> context, @NotNull final M unit) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(unit, "unit");
        if (context.analyses() == this.innerAnalyses) {
            throw new IllegalArgumentException("the inner and outer analysis caches of pass "
                    + this.name + " must be different objects");
        }
        final List<U> returned = this.units.apply(unit);
        if (returned == null) {
            throw new IllegalStateException("the unit function of pass " + this.name + " returned null");
        }
        final ArrayList<U> copied = new ArrayList<>(returned.size());
        int index = 0;
        for (final U innerUnit : returned) {
            if (innerUnit == null) {
                throw new IllegalStateException("the unit function of pass " + this.name
                        + " returned null at index " + index);
            }
            copied.add(innerUnit);
            index++;
        }
        this.requireUniqueIds(copied);
        if (copied.isEmpty()) {
            return PreservedAnalyses.none();
        }
        final Executor executor = context.executor();
        if (executor == null) {
            return this.runSequential(copied, context, unit);
        }
        return this.runConcurrent(copied, context, unit, executor);
    }

    /**
     * Rejects duplicate stable ids before any inner run starts.
     *
     * @param units copied non-null inner units
     * @throws IllegalStateException if two units have the same stable id
     */
    private void requireUniqueIds(@NotNull final List<U> units) {
        final Map<Object, Integer> firstIndexes = new HashMap<>();
        for (int index = 0; index < units.size(); index++) {
            final Object key = this.innerAnalyses.keyOf(units.get(index));
            final Integer first = firstIndexes.putIfAbsent(key, index);
            if (first != null) {
                throw new IllegalStateException("pass " + this.name + " received two units with the id \""
                        + key + "\" at indexes " + first + " and " + index);
            }
        }
    }

    /**
     * Runs inner units in list order on the calling thread.
     *
     * @param units copied inner units
     * @param context active outer context
     * @param outerUnit outer unit exposed to inner contexts
     * @return the conservative outer claim
     */
    @NotNull
    private PreservedAnalyses runSequential(@NotNull final List<U> units,
            @NotNull final PassContext<M> context,
            @NotNull final M outerUnit) {
        for (final U innerUnit : units) {
            context.cancellation().checkCancelled();
            final PassRunResult result = this.inner.runNested(
                    innerUnit,
                    this.innerAnalyses,
                    context.diagnostics(),
                    context.cancellation(),
                    context.analyses(),
                    outerUnit);
            if (!result.completed()) {
                if (result.failure() != null) {
                    throw asUnchecked(result.failure());
                }
                return PreservedAnalyses.none();
            }
        }
        return PreservedAnalyses.none();
    }

    /**
     * Runs inner units through claimable tasks and deterministically joins diagnostics.
     *
     * @param units copied inner units
     * @param context active outer context
     * @param outerUnit outer unit exposed to inner contexts
     * @param executor configured outer-pipeline executor
     * @return the conservative outer claim
     * @throws IllegalStateException if the calling thread is interrupted while workers finish and no higher-precedence
     *                               task or diagnostic-join failure occurred, or if a child diagnostic collector cannot
     *                               be joined
     */
    @NotNull
    private PreservedAnalyses runConcurrent(@NotNull final List<U> units,
            @NotNull final PassContext<M> context,
            @NotNull final M outerUnit,
            @NotNull final Executor executor) {
        final Diagnostics[] forks = this.createForks(units.size(), context.diagnostics());
        final CountDownLatch completed = new CountDownLatch(units.size());
        final AtomicInteger failedIndex = new AtomicInteger(Integer.MAX_VALUE);
        final AtomicBoolean submissionFailed = new AtomicBoolean();
        final ArrayList<FanOutTask<M, U>> tasks = new ArrayList<>(units.size());
        for (int index = 0; index < units.size(); index++) {
            tasks.add(new FanOutTask<>(
                    this.inner,
                    this.innerAnalyses,
                    units.get(index),
                    forks[index],
                    new ForkCancellation(context.cancellation(), submissionFailed, failedIndex, index),
                    failedIndex,
                    index,
                    context.analyses(),
                    outerUnit,
                    completed));
        }

        Throwable submissionFailure = null;
        for (final FanOutTask<M, U> task : tasks) {
            try {
                executor.execute(task);
            } catch (final RejectedExecutionException ignored) {
                break;
            } catch (final Throwable thrown) {
                submissionFailed.set(true);
                submissionFailure = thrown;
                break;
            }
        }
        for (final FanOutTask<M, U> task : tasks) {
            task.run();
        }
        final InterruptedException interrupted = awaitAll(completed);
        if (interrupted != null) {
            Thread.currentThread().interrupt();
        }
        final Throwable joinFailure = joinAll(forks, context.diagnostics());

        if (joinFailure != null) {
            throw asUnchecked(joinFailure);
        }
        if (submissionFailure != null) {
            throw asUnchecked(submissionFailure);
        }
        final Outcome selected = selectOutcome(tasks);
        if (selected.failure != null) {
            throw asUnchecked(selected.failure);
        }
        if (interrupted != null) {
            throw new IllegalStateException("interrupted while waiting for pass " + this.name, interrupted);
        }
        return PreservedAnalyses.none();
    }

    /**
     * Creates all child collectors on the outer thread and joins a partial prefix on failure.
     *
     * @param size number of inner units
     * @param parent outer collector
     * @return the complete fork array
     */
    @NotNull
    private Diagnostics[] createForks(final int size, @NotNull final Diagnostics parent) {
        final Diagnostics[] forks = new Diagnostics[size];
        int created = 0;
        try {
            for (int index = 0; index < size; index++) {
                forks[index] = parent.fork();
                created++;
            }
            return forks;
        } catch (final Throwable thrown) {
            for (int index = 0; index < created; index++) {
                parent.join(forks[index]);
            }
            throw asUnchecked(thrown);
        }
    }

    /**
     * Waits uninterruptibly for every claimed task while retaining the first interruption.
     *
     * @param latch shared completion latch
     * @return the first interruption, or {@code null}
     */
    @Nullable
    private static InterruptedException awaitAll(@NotNull final CountDownLatch latch) {
        InterruptedException first = null;
        while (latch.getCount() != 0L) {
            try {
                latch.await();
            } catch (final InterruptedException interrupted) {
                if (first == null) {
                    first = interrupted;
                }
            }
        }
        return first;
    }

    /**
     * Joins every child collector in index order and retains the first join failure.
     *
     * @param forks child collectors in unit order
     * @param parent direct parent collector
     * @return the first join failure, or {@code null}
     */
    @Nullable
    private static Throwable joinAll(@NotNull final Diagnostics[] forks,
            @NotNull final Diagnostics parent) {
        Throwable first = null;
        for (final Diagnostics fork : forks) {
            try {
                parent.join(fork);
            } catch (final Throwable thrown) {
                if (first == null) {
                    first = thrown;
                }
            }
        }
        return first;
    }


    /**
     * Selects a deterministic terminal outcome while ignoring sibling-induced cancellation when a real failure exists.
     *
     * @param tasks completed task slots in index order
     * @return the selected failure or verifier-stop marker
     */
    @NotNull
    private static Outcome selectOutcome(@NotNull final List<? extends FanOutTask<?, ?>> tasks) {
        for (final FanOutTask<?, ?> task : tasks) {
            if (task.failure != null && !(task.failure instanceof CancelledException)) {
                return new Outcome(task.failure, false);
            }
            if (task.result != null && !task.result.completed()
                    && task.result.failure() != null
                    && !(task.result.failure() instanceof CancelledException)) {
                return new Outcome(task.result.failure(), false);
            }
            if (task.result != null && !task.result.completed() && task.result.failure() == null) {
                return new Outcome(null, true);
            }
        }
        for (final FanOutTask<?, ?> task : tasks) {
            if (task.failure != null) {
                return new Outcome(task.failure, false);
            }
            if (task.result != null && !task.result.completed()) {
                return new Outcome(task.result.failure(), task.result.failure() == null);
            }
        }
        return new Outcome(null, false);
    }

    /**
     * Converts worker throwables to the unchecked pass surface.
     *
     * @param failure failure to propagate
     * @return the original runtime exception or a checked-failure wrapper
     * @throws Error when {@code failure} is an error
     */
    @NotNull
    private static RuntimeException asUnchecked(@NotNull final Throwable failure) {
        if (failure instanceof RuntimeException runtime) {
            return runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        return new IllegalStateException("an inner pass threw a checked failure", failure);
    }

    /**
     * Carries deterministic selection state after all workers finish.
     *
     * @param failure selected throwable, or {@code null}
     * @param stopped whether a verifier stopped without a throwable
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Outcome(@Nullable Throwable failure, boolean stopped) {
    }

    /**
     * Cancels one fan-out child after its parent or a lower-index sibling stops.
     *
     * <p>Every child shares an atomic lowest-failed-index counter. A terminal outcome at index {@code k} therefore
     * cancels only children with indices greater than {@code k}; a higher-index stop never prevents a lower-index child
     * from producing the deterministic selected outcome. A failed executor submission has no input index, so it stops
     * every child. Nested fan-outs may form token chains, so both polling methods walk those chains iteratively.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ForkCancellation implements Cancellation {

        /**
         * Parent task token, possibly another fan-out token.
         */
        @NotNull
        private final Cancellation parent;

        /**
         * Flag set before a non-rejection executor submission failure stops every child.
         */
        @NotNull
        private final AtomicBoolean submissionFailed;

        /**
         * Lowest index whose child stopped with a non-cancellation outcome.
         */
        @NotNull
        private final AtomicInteger failedIndex;

        /**
         * Index of the child governed by this token.
         */
        private final int index;

        /**
         * Creates one child token over shared submission and failure state.
         *
         * @param parent the parent task token
         * @param submissionFailed the flag set after a failed executor submission
         * @param failedIndex the shared lowest-failed-index counter
         * @param index the child index
         * @throws NullPointerException if {@code parent}, {@code submissionFailed} or {@code failedIndex} is
         *                              {@code null}
         */
        private ForkCancellation(@NotNull final Cancellation parent,
                                 @NotNull final AtomicBoolean submissionFailed,
                                 @NotNull final AtomicInteger failedIndex,
                                 final int index) {
            this.parent = Objects.requireNonNull(parent, "parent");
            this.submissionFailed = Objects.requireNonNull(submissionFailed, "submissionFailed");
            this.failedIndex = Objects.requireNonNull(failedIndex, "failedIndex");
            this.index = index;
        }

        /**
         * Reports parent cancellation, failed executor submission or a lower-index sibling stop at any nested fan-out
         * level.
         *
         * @return {@code true} when the child should stop
         */
        @Override
        public boolean isCancelled() {
            boolean siblingStopped = false;
            boolean failedSubmission = false;
            Cancellation cursor = this;
            while (cursor instanceof ForkCancellation fork) {
                siblingStopped |= fork.failedIndex.get() < fork.index;
                failedSubmission |= fork.submissionFailed.get();
                cursor = fork.parent;
            }
            return cursor.isCancelled() || failedSubmission || siblingStopped;
        }

        /**
         * Preserves the outer parent reason before applying submission or sibling cancellation.
         *
         * @throws CancelledException if the first non-fork parent is cancelled, an executor submission failed or a
         *                            lower-index sibling stopped
         */
        @Override
        public void checkCancelled() {
            boolean siblingStopped = false;
            boolean failedSubmission = false;
            Cancellation cursor = this;
            while (cursor instanceof ForkCancellation fork) {
                siblingStopped |= fork.failedIndex.get() < fork.index;
                failedSubmission |= fork.submissionFailed.get();
                cursor = fork.parent;
            }
            cursor.checkCancelled();
            if (failedSubmission || siblingStopped) {
                throw CancelledException.shared();
            }
        }

        /**
         * Returns the local child index and sibling-cancellation state without traversing the parent.
         *
         * @return a bounded token summary
         */
        @NotNull
        @Override
        public String toString() {
            return "ForkCancellation[index=" + this.index + ", siblingStopped="
                    + (this.failedIndex.get() < this.index) + "]";
        }
    }

    /**
     * Runs one inner pipeline at most once, claimed by an executor or the submitting thread.
     *
     * @param <M> outer unit type
     * @param <U> inner unit type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FanOutTask<M, U> implements Runnable {

        /**
         * Immutable inner pipeline.
         */
        @NotNull
        private final PassPipeline<U> inner;

        /**
         * Cache dedicated to inner units.
         */
        @NotNull
        private final AnalysisCache<U> innerAnalyses;

        /**
         * Inner unit assigned to this slot.
         */
        @NotNull
        private final U unit;

        /**
         * Per-index diagnostics fork.
         */
        @NotNull
        private final Diagnostics diagnostics;

        /**
         * Index-directed token assigned only to this child.
         */
        @NotNull
        private final ForkCancellation cancellation;

        /**
         * Lowest index whose child stopped with a non-cancellation outcome.
         */
        @NotNull
        private final AtomicInteger failedIndex;

        /**
         * Stable index of this child.
         */
        private final int index;

        /**
         * Outer cache exposed as a snapshot to inner passes.
         */
        @NotNull
        private final AnalysisCache<M> outerAnalyses;

        /**
         * Outer unit exposed as a snapshot to inner passes.
         */
        @NotNull
        private final M outerUnit;

        /**
         * Shared latch decremented by the sole claimant.
         */
        @NotNull
        private final CountDownLatch completed;

        /**
         * Atomic ownership between executor and submitting thread.
         */
        @NotNull
        private final AtomicBoolean claimed = new AtomicBoolean();

        /**
         * Inner terminal result, visible after the latch reaches zero.
         */
        @Nullable
        private PassRunResult result;

        /**
         * Abrupt inner throwable, visible after the latch reaches zero.
         */
        @Nullable
        private Throwable failure;

        /**
         * Creates one unclaimed indexed worker.
         *
         * @param inner inner pipeline
         * @param innerAnalyses inner cache
         * @param unit assigned inner unit
         * @param diagnostics assigned diagnostics fork
         * @param cancellation index-directed child token
         * @param failedIndex shared lowest-failed-index counter
         * @param index stable child index
         * @param outerAnalyses outer cache snapshot
         * @param outerUnit outer unit snapshot
         * @param completed shared completion latch
         */
        private FanOutTask(@NotNull final PassPipeline<U> inner,
                @NotNull final AnalysisCache<U> innerAnalyses,
                @NotNull final U unit,
                @NotNull final Diagnostics diagnostics,
                @NotNull final ForkCancellation cancellation,
                @NotNull final AtomicInteger failedIndex,
                final int index,
                @NotNull final AnalysisCache<M> outerAnalyses,
                @NotNull final M outerUnit,
                @NotNull final CountDownLatch completed) {
            this.inner = inner;
            this.innerAnalyses = innerAnalyses;
            this.unit = unit;
            this.diagnostics = diagnostics;
            this.cancellation = cancellation;
            this.failedIndex = failedIndex;
            this.index = index;
            this.outerAnalyses = outerAnalyses;
            this.outerUnit = outerUnit;
            this.completed = completed;
        }

        /**
         * Claims and runs this slot once, recording rather than propagating its outcome.
         */
        @Override
        public void run() {
            if (!this.claimed.compareAndSet(false, true)) {
                return;
            }
            try {
                this.result = this.inner.runNested(
                        this.unit,
                        this.innerAnalyses,
                        this.diagnostics,
                        this.cancellation,
                        this.outerAnalyses,
                        this.outerUnit);
                if (!this.result.completed()) {
                    this.recordStop(this.result.failure());
                }
            } catch (final Throwable thrown) {
                this.failure = thrown;
                this.recordStop(thrown);
            } finally {
                this.completed.countDown();
            }
        }

        /**
         * Publishes a non-cancellation stop before later siblings next poll their tokens.
         *
         * @param cause the terminal failure, or {@code null} for a verifier stop
         */
        private void recordStop(@Nullable final Throwable cause) {
            if (!(cause instanceof CancelledException)) {
                this.failedIndex.accumulateAndGet(this.index, Math::min);
            }
        }
    }
}
