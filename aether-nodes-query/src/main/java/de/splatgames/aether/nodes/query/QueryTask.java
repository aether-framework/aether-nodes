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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.QueryCycleException;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.engine.EngineTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Owns one root or fan-out child's active stack and unreleased slot claims.
 *
 * <p>Provider depth counts only execution frames, while chain positions and public frame snapshots include verification
 * entries. The active stack and claims are confined to the thread running the task. The shared wait graph calls
 * {@link #size()} and {@link #entry(int)} under its lock only while the task is blocked on a wait or join edge, calls
 * {@link #entries()} on the task's own thread, and may poll {@link #cancellation()} from any thread.
 *
 * <p>Cycle replay state is task-local. A child reads through to the nearest ancestor map that was non-empty when the
 * child was created, and a joining parent merges completed child maps in deterministic index order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QueryTask extends EngineTask {

    /**
     * Shared storage until the first active entry is pushed.
     */
    @NotNull
    private static final ActiveEntry[] NO_ENTRIES = new ActiveEntry[0];

    /**
     * Parent blocked in fan-out, or {@code null} for a root.
     */
    @Nullable
    final QueryTask parent;

    /**
     * Revision, request and optional sibling cancellation token.
     */
    @NotNull
    final Cancellation token;

    /**
     * Snapshot revision.
     */
    final long revision;

    /**
     * Copy-on-write durability versions captured by the snapshot.
     */
    @NotNull
    final long[] versions;

    /**
     * Provider depth consumed by ancestor tasks.
     */
    final int baseDepth;

    /**
     * Number of active entries in ancestor tasks.
     */
    final int basePosition;

    /**
     * Whether fan-outs below this task run inline although the engine has an executor.
     *
     * @since 0.2.0
     */
    private final boolean inlineForks;

    /**
     * Growable task-local stack.
     */
    @NotNull
    private ActiveEntry[] stack = NO_ENTRIES;

    /**
     * Number of active task-local entries.
     */
    private int size;

    /**
     * Number of execution frames in the local stack.
     */
    private int executing;

    /**
     * Entries whose exact running claims have not left their slots.
     */
    @NotNull
    private final ArrayList<ActiveEntry> claims = new ArrayList<>();

    /**
     * Task-local exact-slot cycle failures, allocated on first record.
     */
    @Nullable
    private IdentityHashMap<QuerySlot, QueryCycleException> cycleFailures;

    /**
     * Nearest ancestor whose replay map was non-empty when the task was created.
     */
    @Nullable
    private final QueryTask replayParent;

    /**
     * Exact cycle signal selected from this task after a fan-out join.
     */
    @Nullable
    Throwable cycleSignal;

    /**
     * Task that owns the head claim of {@link #cycleSignal}.
     */
    @Nullable
    QueryTask cycleOwner;

    /**
     * Owner-local head index of {@link #cycleSignal}.
     */
    int cycleHeadIndex;

    /**
     * Lowest fixpoint head observed through provisional reads in this task.
     */
    @Nullable
    ExecutionFrame observedHead;

    /**
     * Creates one empty task over immutable snapshot state that treats fan-outs as its parent does.
     *
     * @param parent the parent task, or {@code null} for a root that may use a configured executor
     * @param token the revision, request and optional sibling token
     * @param revision the captured revision
     * @param versions the captured durability versions
     * @param baseDepth provider depth consumed by ancestors
     * @param basePosition active entries consumed by ancestors
     * @throws NullPointerException if {@code token} or {@code versions} is {@code null}
     * @throws IllegalArgumentException if {@code baseDepth} or {@code basePosition} is negative
     */
    QueryTask(@Nullable final QueryTask parent, @NotNull final Cancellation token, final long revision,
              @NotNull final long[] versions, final int baseDepth, final int basePosition) {
        this(parent, token, revision, versions, baseDepth, basePosition, parent != null && parent.inlineForks);
    }

    /**
     * Creates one empty task over immutable snapshot state.
     *
     * @param parent the parent task, or {@code null}
     * @param token the revision, request and optional sibling token
     * @param revision the captured revision
     * @param versions the captured durability versions
     * @param baseDepth provider depth consumed by ancestors
     * @param basePosition active entries consumed by ancestors
     * @param inlineForks whether fan-outs of the task run inline although an executor is configured
     * @throws NullPointerException if {@code token} or {@code versions} is {@code null}
     * @throws IllegalArgumentException if {@code baseDepth} or {@code basePosition} is negative
     * @since 0.2.0
     */
    QueryTask(@Nullable final QueryTask parent, @NotNull final Cancellation token, final long revision,
              @NotNull final long[] versions, final int baseDepth, final int basePosition,
              final boolean inlineForks) {
        if (baseDepth < 0) {
            throw new IllegalArgumentException("baseDepth must not be negative: " + baseDepth);
        }
        if (basePosition < 0) {
            throw new IllegalArgumentException("basePosition must not be negative: " + basePosition);
        }
        this.parent = parent;
        this.token = Objects.requireNonNull(token, "token");
        this.revision = revision;
        this.versions = Objects.requireNonNull(versions, "versions");
        this.baseDepth = baseDepth;
        this.basePosition = basePosition;
        this.inlineForks = inlineForks;
        this.replayParent = nearestReplayParent(parent);
    }

    /**
     * Returns the stable cancellation token for waits and searches.
     *
     * @return the task token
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
     * Returns the provider depth at which another execution would start.
     *
     * @return inherited and local execution-frame count
     */
    int depth() {
        return this.baseDepth + this.executing;
    }

    /**
     * Returns the number of local active entries while the task stack is stable.
     *
     * @return the task-local stack size
     */
    @Override
    protected @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.size;
    }

    /**
     * Returns one local active entry while the task stack is stable.
     *
     * @param index the zero-based local stack index
     * @return the active entry
     * @throws IndexOutOfBoundsException if {@code index} is outside the stack
     */
    @NotNull
    @Override
    protected ActiveEntry entry(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        return Objects.requireNonNull(this.stack[Objects.checkIndex(index, this.size)], "entry");
    }

    /**
     * Captures all active entries in root-to-current task order.
     *
     * @return a new chain-wide array whose length is {@code basePosition + size()}
     */
    @NotNull
    @Override
    protected ActiveEntry[] entries() {
        final ActiveEntry[] result = new ActiveEntry[this.basePosition + this.size];
        QueryTask cursor = this;
        while (cursor != null) {
            System.arraycopy(cursor.stack, 0, result, cursor.basePosition, cursor.size);
            cursor = cursor.parent;
        }
        return result;
    }

    /**
     * Returns the innermost active entry.
     *
     * @return the top entry, or {@code null} for an empty stack
     */
    @Nullable
    ActiveEntry top() {
        return this.size == 0 ? null : this.stack[this.size - 1];
    }

    /**
     * Returns the innermost entry only when it is executing a provider.
     *
     * @return the active execution frame, or {@code null}
     */
    @Nullable
    ExecutionFrame topExecutionFrame() {
        return this.top() instanceof ExecutionFrame frame ? frame : null;
    }

    /**
     * Pushes an entry whose index equals the old local size.
     *
     * @param entry the entry becoming active
     * @throws NullPointerException if {@code entry} is {@code null}
     * @throws IllegalStateException if its index does not match the stack
     */
    void push(@NotNull final ActiveEntry entry) {
        Objects.requireNonNull(entry, "entry");
        if (entry.index != this.size) {
            throw new IllegalStateException("query entry index " + entry.index
                    + " does not match stack size " + this.size);
        }
        if (this.stack.length == 0) {
            this.stack = new ActiveEntry[8];
        } else if (this.size == this.stack.length) {
            this.stack = Arrays.copyOf(this.stack, this.stack.length * 2);
        }
        this.stack[this.size] = entry;
        this.size++;
        if (entry instanceof ExecutionFrame) {
            this.executing++;
        }
    }

    /**
     * Pops the expected innermost entry.
     *
     * @param entry the entry completing or being replaced
     * @throws NullPointerException if {@code entry} is {@code null}
     * @throws IllegalStateException if it is not innermost
     */
    void pop(@NotNull final ActiveEntry entry) {
        Objects.requireNonNull(entry, "entry");
        if (this.size == 0 || this.stack[this.size - 1] != entry) {
            throw new IllegalStateException("query entries must unwind in stack order");
        }
        this.size--;
        this.stack[this.size] = null;
        if (entry instanceof ExecutionFrame) {
            this.executing--;
        }
    }

    /**
     * Registers an entry immediately after its running claim is bound.
     *
     * @param entry the active claim entry
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    void registerClaim(@NotNull final ActiveEntry entry) {
        this.claims.add(Objects.requireNonNull(entry, "entry"));
    }

    /**
     * Replaces a verification entry by an execution frame under the same running identity.
     *
     * @param previous the dirty verification entry
     * @param replacement the execution frame taking its stack position
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the previous entry was not registered
     */
    void replaceClaim(@NotNull final ActiveEntry previous, @NotNull final ActiveEntry replacement) {
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(replacement, "replacement");
        for (int index = this.claims.size() - 1; index >= 0; index--) {
            if (this.claims.get(index) == previous) {
                this.claims.set(index, replacement);
                return;
            }
        }
        throw new IllegalStateException("an active verification claim was not registered");
    }

    /**
     * Removes an entry after its exact running identity leaves the slot.
     *
     * @param entry the released entry
     * @throws NullPointerException if {@code entry} is {@code null}
     * @throws IllegalStateException if the entry was not registered
     */
    void unregisterClaim(@NotNull final ActiveEntry entry) {
        Objects.requireNonNull(entry, "entry");
        for (int index = this.claims.size() - 1; index >= 0; index--) {
            if (this.claims.get(index) == entry) {
                this.claims.remove(index);
                return;
            }
        }
        throw new IllegalStateException("an active query claim was not registered");
    }

    /**
     * Returns an outer-to-inner snapshot of claims that may need residual cleanup.
     *
     * @return an immutable entry snapshot
     */
    @NotNull
    List<ActiveEntry> claims() {
        return List.copyOf(this.claims);
    }

    /**
     * Records the exact cycle signal and its ancestor-owned head for propagation after a join.
     *
     * @param signal the cycle failure or recovery signal
     * @param owner the task owning the head claim
     * @param headIndex the non-negative owner-local head index
     * @throws NullPointerException if {@code signal} or {@code owner} is {@code null}
     * @throws IllegalArgumentException if {@code headIndex} is negative
     */
    void recordCycle(@NotNull final Throwable signal, @NotNull final QueryTask owner, final int headIndex) {
        if (headIndex < 0) {
            throw new IllegalArgumentException("headIndex must not be negative: " + headIndex);
        }
        this.cycleSignal = Objects.requireNonNull(signal, "signal");
        this.cycleOwner = Objects.requireNonNull(owner, "owner");
        this.cycleHeadIndex = headIndex;
    }

    /**
     * Returns the detected cycle failure for one slot through task-local and ancestor replay maps.
     *
     * @param slot the exact query slot
     * @return the failure to replay, or {@code null}
     * @throws NullPointerException if {@code slot} is {@code null}
     */
    @Nullable
    QueryCycleException cycleFailure(@NotNull final QuerySlot slot) {
        Objects.requireNonNull(slot, "slot");
        QueryTask cursor = this;
        while (cursor != null) {
            final IdentityHashMap<QuerySlot, QueryCycleException> failures = cursor.cycleFailures;
            if (failures != null) {
                final QueryCycleException failure = failures.get(slot);
                if (failure != null) {
                    return failure;
                }
            }
            cursor = cursor.replayParent;
        }
        return null;
    }

    /**
     * Records a cycle failure for every participating query slot in this task's map.
     *
     * @param entries the active entries participating in the detected cycle
     * @param failure the exact failure replayed by later reads
     * @throws NullPointerException if an argument is {@code null}
     */
    void recordCycleFailure(@NotNull final List<ActiveEntry> entries, @NotNull final QueryCycleException failure) {
        Objects.requireNonNull(entries, "entries");
        for (final ActiveEntry entry : entries) {
            this.recordCycleFailure(entry.slot, failure);
        }
    }

    /**
     * Records one exact-slot cycle failure in this task's private map.
     *
     * @param slot the participating slot
     * @param failure the exact failure replayed by later reads
     * @throws NullPointerException if an argument is {@code null}
     */
    void recordCycleFailure(@NotNull final QuerySlot slot, @NotNull final QueryCycleException failure) {
        if (this.cycleFailures == null) {
            this.cycleFailures = new IdentityHashMap<>();
        }
        this.cycleFailures.put(Objects.requireNonNull(slot, "slot"), Objects.requireNonNull(failure, "failure"));
    }

    /**
     * Reports whether one slot resolves to the exact cycle signal now being unwound.
     *
     * @param slot the slot to inspect
     * @param failure the signal being unwound
     * @return {@code true} if a visible replay map retains that exact signal
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("ReferenceEquality") // Replay maps preserve the exact stackless signal instance.
    boolean hasCycleFailure(@NotNull final QuerySlot slot, @NotNull final QueryCycleException failure) {
        return this.cycleFailure(Objects.requireNonNull(slot, "slot")) == Objects.requireNonNull(failure, "failure");
    }

    /**
     * Merges a completed child's task-local replay map without replacing earlier parent entries.
     *
     * @param child the completed child task
     * @throws NullPointerException if {@code child} is {@code null}
     */
    void mergeCycleFailures(@NotNull final QueryTask child) {
        Objects.requireNonNull(child, "child");
        final IdentityHashMap<QuerySlot, QueryCycleException> childFailures = child.cycleFailures;
        if (childFailures == null || childFailures.isEmpty()) {
            return;
        }
        if (this.cycleFailures == null) {
            this.cycleFailures = new IdentityHashMap<>();
        }
        for (final Map.Entry<QuerySlot, QueryCycleException> entry : childFailures.entrySet()) {
            this.cycleFailures.putIfAbsent(entry.getKey(), entry.getValue());
        }
    }

    /**
     * Captures every active entry as an immutable public frame list.
     *
     * @return an outermost-first public frame list
     */
    @NotNull
    List<QueryFrame> frames() {
        final ActiveEntry[] snapshot = this.entries();
        final ArrayList<QueryFrame> result = new ArrayList<>(snapshot.length);
        for (final ActiveEntry entry : snapshot) {
            result.add(entry.description());
        }
        return List.copyOf(result);
    }

    /**
     * Finds the nearest ancestor map visible to a newly created child.
     *
     * @param parent the direct parent, or {@code null}
     * @return the nearest ancestor with a non-empty map, or {@code null}
     */
    @Nullable
    private static QueryTask nearestReplayParent(@Nullable final QueryTask parent) {
        if (parent == null) {
            return null;
        }
        if (parent.cycleFailures != null && !parent.cycleFailures.isEmpty()) {
            return parent;
        }
        return parent.replayParent;
    }
}
