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

package de.splatgames.aether.nodes.pipeline.fork;

import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Runs a fixed number of indexed tasks and joins every task before returning.
 *
 * <p>With no executor, bodies run on the calling thread in index order. With an executor, each task is offered once,
 * while the joining thread claims and runs tasks that have not started. Helping makes progress on bounded executors,
 * rejected submissions and executors that silently drop commands. Results and failures remain indexed, and failure
 * selection is deterministic after all children complete.
 *
 * <h2>Failure selection</h2>
 * A {@link VirtualMachineError} at the lowest index outranks every other failure. Parent cancellation next selects the
 * lowest-index cancellation failure. Otherwise the lowest-index non-cancellation failure wins, followed by the first
 * cancellation failure. Captured failures are never mutated or attached as suppressed exceptions.
 *
 * <h2>Thread safety</h2>
 * One thread creates, runs and joins a group. Child bodies may execute concurrently on that thread and executor
 * threads. Array publication is established by executor submission; completion is published through a lock and
 * condition. Result inspection is meaningful after {@link #run(TaskBody)} returns.
 *
 * <h2>Copies</h2>
 * The IR module's pass fan-out, {@code de.splatgames.aether.nodes.ir.pass.UnitFanOutPass}, carries its own copy of
 * this claiming and joining design. A defect found in either copy is a defect in both, so change them together.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ForkCancellation
 * @see LinkedCancellation
 */
@ApiStatus.Internal
public final class TaskGroup {

    /**
     * State value for a child not yet claimed.
     */
    private static final int NEW = 0;

    /**
     * State value for a child currently executing.
     */
    private static final int RUNNING = 1;

    /**
     * State value for a child whose arrays have been published.
     */
    private static final int DONE = 2;

    /**
     * Fixed child count.
     */
    private final int size;

    /**
     * Token cancelled after a non-cancellation child failure.
     */
    @NotNull
    private final LinkedCancellation cancellation;

    /**
     * Optional caller-owned executor; null selects index-ordered inline execution.
     */
    @Nullable
    private final Executor executor;

    /**
     * Results indexed by child number.
     */
    @NotNull
    private final Object[] results;

    /**
     * Failures indexed by child number.
     */
    @NotNull
    private final Throwable[] failures;

    /**
     * Atomic claim states used only for executor-backed execution.
     */
    @Nullable
    private final AtomicIntegerArray states;

    /**
     * Completion lock that publishes worker array writes to the joining thread.
     */
    @NotNull
    private final ReentrantLock lock = new ReentrantLock();

    /**
     * Condition signalled after each executor-backed child completes.
     */
    @NotNull
    private final Condition done = this.lock.newCondition();

    /**
     * Number of completed children, guarded by {@link #lock} in executor-backed execution.
     */
    private int completed;

    /**
     * Whether the single permitted run call has started.
     */
    private boolean used;

    /**
     * Whether executor submission stopped with a non-rejection throwable.
     */
    private volatile boolean submissionFailed;

    /**
     * Computes one indexed child result.
     *
     * <p>A body may return {@code null}. Any throwable is captured for deterministic selection after every child
     * completes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    @ApiStatus.Internal
    public interface TaskBody {

        /**
         * Runs one child.
         *
         * @param index the zero-based child index
         * @return the child result, or {@code null}
         */
        @Nullable
        Object run(@Range(from = 0, to = Integer.MAX_VALUE) final int index);
    }

    /**
     * Creates a fixed-size single-use group.
     *
     * @param size the non-negative number of children
     * @param cancellation the group token shared by child bodies
     * @param executor the caller-owned executor, or {@code null} for inline execution
     * @throws IllegalArgumentException if {@code size} is negative
     * @throws NullPointerException if {@code cancellation} is {@code null}
     */
    public TaskGroup(@Range(from = 0, to = Integer.MAX_VALUE) final int size,
                     @NotNull final LinkedCancellation cancellation,
                     @Nullable final Executor executor) {
        if (size < 0) {
            throw new IllegalArgumentException("size must not be negative: " + size);
        }
        this.size = size;
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.executor = executor;
        this.results = new Object[size];
        this.failures = new Throwable[size];
        this.states = executor == null ? null : new AtomicIntegerArray(size);
    }

    /**
     * Returns the token shared with child bodies.
     *
     * @return the group cancellation token
     */
    @NotNull
    @Contract(pure = true)
    public LinkedCancellation cancellation() {
        return this.cancellation;
    }

    /**
     * Reports whether executor submission stopped with a non-rejection throwable.
     *
     * <p>The flag is published before the group requests local cancellation, allowing index-directed child tokens to
     * distinguish a submission failure from cancellation caused by an already recorded child failure.
     *
     * @return {@code true} after a failed executor submission
     */
    boolean submissionFailed() {
        return this.submissionFailed;
    }

    /**
     * Returns the fixed child count.
     *
     * @return the non-negative size supplied at construction
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.size;
    }

    /**
     * Executes and joins every indexed child exactly once.
     *
     * <p>A {@link RuntimeException} from executor submission is treated as rejection and the joining thread runs that
     * child. Any other submission throwable cancels the group, every child is still joined, and that throwable is
     * rethrown unchanged when it is an {@link Error}.
     *
     * @param body the body invoked once for each index
     * @throws NullPointerException if {@code body} is {@code null}
     * @throws IllegalStateException if the group has already run or an executor throws a checked throwable through an
     *         undeclared path
     * @throws Error if executor submission raises an error, after every child has completed
     */
    public void run(@NotNull final TaskBody body) {
        Objects.requireNonNull(body, "body");
        if (this.used) {
            throw new IllegalStateException("this task group has already run");
        }
        this.used = true;
        if (this.size == 0) {
            return;
        }
        if (this.executor == null) {
            for (int index = 0; index < this.size; index++) {
                this.runInlineChild(index, body);
            }
            return;
        }
        final Throwable dispatchFailure = this.dispatch(body);
        this.helpAndJoin(body);
        if (dispatchFailure instanceof Error error) {
            throw error;
        }
        if (dispatchFailure != null) {
            throw new IllegalStateException("the executor threw a checked failure", dispatchFailure);
        }
    }

    /**
     * Returns one indexed result after execution.
     *
     * @param index the child index
     * @return the body result, or {@code null} when the body returned null or failed
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size)}
     */
    @Nullable
    @Contract(pure = true)
    public Object result(final int index) {
        return this.results[Objects.checkIndex(index, this.size)];
    }

    /**
     * Returns one indexed failure after execution.
     *
     * @param index the child index
     * @return the captured throwable, or {@code null} after normal completion
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size)}
     */
    @Nullable
    @Contract(pure = true)
    public Throwable failure(final int index) {
        return this.failures[Objects.checkIndex(index, this.size)];
    }

    /**
     * Counts captured child failures.
     *
     * @return the number of non-null indexed failures
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int failureCount() {
        int count = 0;
        for (final Throwable failure : this.failures) {
            if (failure != null) {
                count++;
            }
        }
        return count;
    }

    /**
     * Selects the deterministic terminal failure after execution.
     *
     * @return the selected failure, or {@code null} when every child returned normally
     */
    @Nullable
    @Contract(pure = true)
    public Throwable selectFailure() {
        for (final Throwable failure : this.failures) {
            if (failure instanceof VirtualMachineError) {
                return failure;
            }
        }
        if (this.cancellation.parent().isCancelled()) {
            for (final Throwable failure : this.failures) {
                if (failure instanceof CancelledException) {
                    return failure;
                }
            }
        }
        for (final Throwable failure : this.failures) {
            if (failure != null && !(failure instanceof CancelledException)) {
                return failure;
            }
        }
        for (final Throwable failure : this.failures) {
            if (failure != null) {
                return failure;
            }
        }
        return null;
    }

    /**
     * Returns a bounded summary of group size and completed state.
     *
     * @return size, completed count and captured failure count
     */
    @NotNull
    @Override
    public String toString() {
        return "TaskGroup[size=" + this.size + ", completed=" + this.completed
                + ", failures=" + this.failureCount() + "]";
    }

    /**
     * Offers every child to the executor until submission raises an error.
     *
     * @param body the shared indexed body
     * @return the first non-runtime submission throwable, or {@code null}
     */
    @Nullable
    private Throwable dispatch(@NotNull final TaskBody body) {
        Throwable dispatchFailure = null;
        final AtomicIntegerArray childStates = Objects.requireNonNull(this.states, "states");
        final Executor taskExecutor = Objects.requireNonNull(this.executor, "executor");
        for (int index = 0; index < this.size; index++) {
            final int childIndex = index;
            try {
                taskExecutor.execute(() -> {
                    if (childStates.compareAndSet(childIndex, NEW, RUNNING)) {
                        this.runParallelChild(childIndex, body);
                    }
                });
            } catch (final RuntimeException ignored) {
                // Rejection leaves the child NEW for the helping join.
            } catch (final Throwable thrown) {
                this.submissionFailed = true;
                this.cancellation.cancel();
                dispatchFailure = thrown;
                break;
            }
        }
        return dispatchFailure;
    }

    /**
     * Claims every unstarted child monotonically and waits only when workers own all remaining children.
     *
     * @param body the shared indexed body
     */
    private void helpAndJoin(@NotNull final TaskBody body) {
        final AtomicIntegerArray childStates = Objects.requireNonNull(this.states, "states");
        int cursor = 0;
        while (true) {
            int claimed = -1;
            while (cursor < this.size) {
                final int candidate = cursor;
                cursor++;
                if (childStates.compareAndSet(candidate, NEW, RUNNING)) {
                    claimed = candidate;
                    break;
                }
            }
            if (claimed >= 0) {
                this.runParallelChild(claimed, body);
                continue;
            }
            this.lock.lock();
            try {
                if (this.completed == this.size) {
                    return;
                }
                this.done.awaitUninterruptibly();
            } finally {
                this.lock.unlock();
            }
        }
    }

    /**
     * Captures one inline child without lock traffic.
     *
     * @param index the claimed child index
     * @param body the shared indexed body
     */
    private void runInlineChild(final int index, @NotNull final TaskBody body) {
        this.capture(index, body);
        this.completed++;
    }

    /**
     * Captures one executor-backed child and publishes completion through the lock.
     *
     * @param index the exclusively claimed child index
     * @param body the shared indexed body
     */
    private void runParallelChild(final int index, @NotNull final TaskBody body) {
        this.capture(index, body);
        final AtomicIntegerArray childStates = Objects.requireNonNull(this.states, "states");
        childStates.set(index, DONE);
        this.lock.lock();
        try {
            this.completed++;
            this.done.signalAll();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Stores one result or failure and requests sibling cancellation for non-cancellation failures.
     *
     * @param index the exclusively claimed child index
     * @param body the shared indexed body
     */
    private void capture(final int index, @NotNull final TaskBody body) {
        Object value = null;
        Throwable thrown = null;
        try {
            value = body.run(index);
        } catch (final Throwable failure) {
            thrown = failure;
        }
        this.results[index] = value;
        this.failures[index] = thrown;
        if (thrown != null && !(thrown instanceof CancelledException)) {
            this.cancellation.cancel();
        }
    }
}
