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
import de.splatgames.aether.nodes.pipeline.query.engine.EngineTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Owns the frame stack, cancellation token and wait-graph state of one query task.
 *
 * <p>A child keeps its parent link for ancestor-cycle detection and inherits the parent's current depth as its base.
 * Its frame array is allocated lazily because a large fan-out eagerly creates every child before dispatch, while memo
 * hits never push a child frame. Mutable stack and cycle-record fields are confined to the thread executing the task.
 * Wait-edge, join-edge and search fields live in {@link EngineTask} and are read and written only while the evaluator's
 * wait-graph lock is held.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QueryTask extends EngineTask {

    /**
     * Shared storage used until the task pushes its first frame.
     */
    @NotNull
    private static final ExecutionFrame[] NO_FRAMES = new ExecutionFrame[0];

    /**
     * Parent task blocked in a fan-out, or {@code null} for a root.
     */
    @Nullable
    final QueryTask parent;

    /**
     * Token checked by every operation in the task.
     */
    @NotNull
    final Cancellation token;

    /**
     * Depth already consumed by ancestor tasks.
     */
    final int baseDepth;

    /**
     * Whether fan-outs below this task run inline although the evaluator has an executor.
     *
     * @since 0.2.0
     */
    private final boolean inlineForks;

    /**
     * Lazily allocated growable task-local frame stack.
     */
    @NotNull
    private ExecutionFrame[] stack = NO_FRAMES;

    /**
     * Number of live task-local frames.
     */
    private int size;

    /**
     * Frames whose slot claims remain active, including frames already popped during catastrophic unwinding.
     */
    @NotNull
    private final ArrayList<ExecutionFrame> claimedFrames = new ArrayList<>();

    /**
     * Selected cycle signal that must be propagated to an ancestor after a join.
     */
    @Nullable
    Throwable cycleSignal;

    /**
     * Ancestor task whose frame owns the selected cycle head.
     */
    @Nullable
    QueryTask cycleOwner;

    /**
     * Task-local frame index of the selected cycle head in {@link #cycleOwner}.
     */
    int cycleHeadIndex;

    /**
     * Lowest head outside this task on which a completed child value depends.
     */
    @Nullable
    ExecutionFrame observedHead;

    /**
     * Creates an empty task-local stack that treats fan-outs as its parent does.
     *
     * @param parent the parent task, or {@code null} for a root that may use a configured executor
     * @param token the task token
     * @param baseDepth the non-negative depth consumed by ancestors
     * @throws NullPointerException if {@code token} is {@code null}
     * @throws IllegalArgumentException if {@code baseDepth} is negative
     */
    QueryTask(@Nullable final QueryTask parent, @NotNull final Cancellation token, final int baseDepth) {
        this(parent, token, baseDepth, parent != null && parent.inlineForks);
    }

    /**
     * Creates an empty task-local stack.
     *
     * @param parent the parent task, or {@code null} for a root
     * @param token the task token
     * @param baseDepth the non-negative depth consumed by ancestors
     * @param inlineForks whether fan-outs of the task run inline although an executor is configured
     * @throws NullPointerException if {@code token} is {@code null}
     * @throws IllegalArgumentException if {@code baseDepth} is negative
     * @since 0.2.0
     */
    QueryTask(@Nullable final QueryTask parent, @NotNull final Cancellation token, final int baseDepth,
              final boolean inlineForks) {
        if (baseDepth < 0) {
            throw new IllegalArgumentException("baseDepth must not be negative: " + baseDepth);
        }
        this.parent = parent;
        this.token = Objects.requireNonNull(token, "token");
        this.baseDepth = baseDepth;
        this.inlineForks = inlineForks;
    }

    /**
     * Returns the cancellation token polled by shared wait machinery.
     *
     * @return the stable task token
     */
    @NotNull
    @Override
    protected Cancellation cancellation() {
        return this.token;
    }

    /**
     * Reports whether a fan-out of this task runs its children inline, in key order.
     *
     * <p>A root decides this for its whole task tree once its earlier attempts have yielded
     * {@link de.splatgames.aether.nodes.pipeline.query.engine.WaitGraph#INLINE_AFTER_YIELDS} times.
     *
     * @return {@code true} when the configured executor must not be used
     * @since 0.2.0
     */
    boolean inlineForks() {
        return this.inlineForks;
    }

    /**
     * Returns the whole task-tree depth at which the next frame would be pushed.
     *
     * @return inherited depth plus task-local frame count
     */
    int depth() {
        return this.baseDepth + this.size;
    }

    /**
     * Returns the number of task-local frames.
     *
     * @return the current stack size
     */
    @Override
    protected int size() {
        return this.size;
    }

    /**
     * Returns one task-local frame by zero-based index.
     *
     * @param index the task-local frame index
     * @return the active frame
     * @throws IndexOutOfBoundsException if {@code index} is outside the active stack
     */
    @NotNull
    ExecutionFrame frame(final int index) {
        return Objects.requireNonNull(this.stack[Objects.checkIndex(index, this.size)], "frame");
    }

    /**
     * Exposes one active frame to shared cycle search machinery.
     *
     * @param index the task-local frame index
     * @return the active frame
     * @throws IndexOutOfBoundsException if {@code index} is outside the active stack
     */
    @NotNull
    @Override
    protected ExecutionFrame entry(final int index) {
        return this.frame(index);
    }

    /**
     * Returns the innermost task-local frame.
     *
     * @return the top frame, or {@code null} for an empty task stack
     */
    @Nullable
    ExecutionFrame top() {
        return this.size == 0 ? null : this.stack[this.size - 1];
    }

    /**
     * Pushes a frame whose index equals the old size.
     *
     * @param frame the newly claimed execution frame
     * @throws NullPointerException if {@code frame} is {@code null}
     * @throws IllegalStateException if the frame index does not match the stack size
     */
    void push(@NotNull final ExecutionFrame frame) {
        Objects.requireNonNull(frame, "frame");
        if (frame.index != this.size) {
            throw new IllegalStateException("query frame index " + frame.index + " does not match stack size "
                    + this.size);
        }
        if (this.stack.length == 0) {
            this.stack = new ExecutionFrame[8];
        } else if (this.size == this.stack.length) {
            this.stack = Arrays.copyOf(this.stack, this.stack.length * 2);
        }
        this.stack[this.size] = frame;
        this.size++;
    }

    /**
     * Pops the expected innermost frame without allocation.
     *
     * @param frame the frame completing or reverting
     * @throws NullPointerException if {@code frame} is {@code null}
     * @throws IllegalStateException if {@code frame} is not the innermost frame
     */
    void pop(@NotNull final ExecutionFrame frame) {
        Objects.requireNonNull(frame, "frame");
        if (this.size == 0 || this.stack[this.size - 1] != frame) {
            throw new IllegalStateException("query frames must unwind in stack order");
        }
        this.size--;
        this.stack[this.size] = null;
    }

    /**
     * Records one successfully installed provider claim before executing its frame.
     *
     * <p>The list retains the frame until the claim's volatile slot transition completes. It therefore remains able to
     * release a claim even when catastrophic unwinding has already popped the frame from {@link #stack}.
     *
     * @param frame the frame whose claim became the slot state
     * @throws NullPointerException if {@code frame} is {@code null}
     */
    void registerClaim(@NotNull final ExecutionFrame frame) {
        this.claimedFrames.add(Objects.requireNonNull(frame, "frame"));
    }

    /**
     * Removes a frame after its exact provider claim left the slot.
     *
     * <p>Hold claims deliberately retain the head frame but are not provider claims of that frame, so identity prevents
     * their transition from unregistering the head's still-active provider claim.
     *
     * @param frame the frame associated with the released claim
     * @param claim the exact claim transitioned out of the slot
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the exact registered claim has no frame entry
     */
    void unregisterClaim(@NotNull final ExecutionFrame frame, @NotNull final Running claim) {
        final ExecutionFrame checkedFrame = Objects.requireNonNull(frame, "frame");
        final Running checkedClaim = Objects.requireNonNull(claim, "claim");
        if (checkedFrame.claim != checkedClaim) {
            return;
        }
        checkedFrame.claim = null;
        for (int index = this.claimedFrames.size() - 1; index >= 0; index--) {
            if (this.claimedFrames.get(index) == checkedFrame) {
                this.claimedFrames.remove(index);
                return;
            }
        }
        throw new IllegalStateException("an active query claim was not registered");
    }

    /**
     * Returns an outer-to-inner snapshot of frames retaining active provider claims.
     *
     * @return an unmodifiable snapshot independent of later claim transitions
     */
    @NotNull
    List<ExecutionFrame> claimedFrames() {
        return List.copyOf(this.claimedFrames);
    }

    /**
     * Records the first selected child cycle that continues into an ancestor task.
     *
     * <p>The task's first unwinding signal is terminal for its active frames. Later caught cycles cannot replace that
     * signal because a joining ancestor must mark against the same outcome that the task ultimately reports. The parent
     * reads the fields only after the task group publishes child completion.
     *
     * @param signal the exact selected cycle signal
     * @param owner the ancestor task that owns the cycle head
     * @param headIndex the task-local cycle-head index in {@code owner}
     * @throws NullPointerException if {@code signal} or {@code owner} is {@code null}
     */
    void recordCycle(@NotNull final Throwable signal, @NotNull final QueryTask owner, final int headIndex) {
        final Throwable selectedSignal = Objects.requireNonNull(signal, "signal");
        final QueryTask selectedOwner = Objects.requireNonNull(owner, "owner");
        if (this.cycleSignal == null) {
            this.cycleOwner = selectedOwner;
            this.cycleHeadIndex = headIndex;
            this.cycleSignal = selectedSignal;
        }
    }

    /**
     * Captures every active internal frame in the root-to-current task chain.
     *
     * <p>Ancestor stacks are stable while a child executes because each ancestor is blocked in its registered join.
     *
     * @return an outermost-first array owned by the caller
     */
    @NotNull
    ExecutionFrame[] executionFrames() {
        final ArrayList<QueryTask> tasks = new ArrayList<>();
        int frameCount = 0;
        QueryTask cursor = this;
        while (cursor != null) {
            tasks.add(cursor);
            frameCount += cursor.size;
            cursor = cursor.parent;
        }
        final ExecutionFrame[] result = new ExecutionFrame[frameCount];
        int target = 0;
        for (int taskIndex = tasks.size() - 1; taskIndex >= 0; taskIndex--) {
            final QueryTask task = tasks.get(taskIndex);
            for (int frameIndex = 0; frameIndex < task.size; frameIndex++) {
                result[target] = task.frame(frameIndex);
                target++;
            }
        }
        return result;
    }

    /**
     * Exposes an owned active-frame snapshot to shared yield machinery.
     *
     * @return a new outermost-first frame array
     */
    @NotNull
    @Override
    protected ExecutionFrame[] entries() {
        return this.executionFrames();
    }

    /**
     * Captures every active frame in the root-to-current task chain.
     *
     * @return an immutable outermost-first public frame list
     */
    @NotNull
    List<QueryFrame> frames() {
        final ExecutionFrame[] executions = this.executionFrames();
        final ArrayList<QueryFrame> result = new ArrayList<>(executions.length);
        for (final ExecutionFrame execution : executions) {
            result.add(execution.description());
        }
        return List.copyOf(result);
    }
}
