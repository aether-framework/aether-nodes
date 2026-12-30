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

package de.splatgames.aether.nodes.pipeline.query.engine;

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Coordinates slot waiters and detects cycles in one query engine's waits-for graph.
 *
 * <p>The non-fair lock guards every wait edge, join edge, search field, condition reference and waiter count. A task
 * contributes at most one outgoing wait edge or one outgoing edge per joined child. A wait edge is followed only while
 * its slot still contains the exact registered claim, so a released claim never turns into an edge to a later owner.
 * Frame references are collected under the lock, but user description functions and listeners never run there.
 * The graph works with any engine's tasks, claims and slots through {@link EngineTask}, {@link Claim} and
 * {@link ClaimSlot}.
 *
 * <h2>Cycle completeness</h2>
 * Wait registration searches before adding its edge. Join registration points only to fresh children that have no
 * outgoing edges. Claiming a slot adds no graph edge. The lock-protected graph therefore stays acyclic, and the task
 * whose wait edge would close a cycle discovers a path from the claim owner back to itself. A stale-looking live edge
 * can only cause a safe extra root yield; it cannot publish an incorrect memo.
 *
 * <h2>Memory ordering</h2>
 * A waiter performs a volatile waiter-flag write before its volatile slot re-read. An owner replaces the slot before
 * its volatile waiter-flag read. The total order of volatile accesses ensures either that the waiter observes release
 * before parking or that the owner observes the waiter and signals while the waiter atomically releases the lock.
 * The finite poll interval remains a cancellation and exceptional-signal safety net, not the signalling mechanism.
 *
 * <p>Cycle search visits each reachable task once and each reachable edge once. Its explicit stack grows with live
 * tasks rather than the Java call stack, and requester cancellation is checked every 1,024 visited tasks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class WaitGraph {

    /**
     * Number of cross-task cycle yields after which a root runs its remaining fan-outs inline.
     *
     * <p>Two siblings of one fan-out can each hold a claim that the other one needs. The root then yields and starts
     * again, and a parallel attempt can meet in the same way every time. Inline siblings run one after the other, so
     * they never wait for each other. The value is smaller than the default yield limit of the engines, which makes
     * that limit unreachable for a root that no other root competes with, and leaves parallel attempts for the
     * collisions that do not repeat.
     *
     * @since 0.2.0
     */
    public static final int INLINE_AFTER_YIELDS = 8;

    /**
     * Internal sentinel returned when a search observes requester cancellation.
     */
    @NotNull
    private static final CycleFrame[] CANCELLED = new CycleFrame[0];

    /**
     * Single lock guarding graph edges, search state, conditions and waiter count.
     */
    @NotNull
    private final ReentrantLock lock = new ReentrantLock();

    /**
     * Positive cancellation-poll interval passed to condition waits.
     */
    private final long pollNanos;

    /**
     * Optional package-local scheduling seam.
     */
    @Nullable
    private final ScheduleHook hook;

    /**
     * Monotonic visit epoch guarded by {@link #lock}.
     */
    private long epoch;

    /**
     * Number of registered claim waiters guarded by {@link #lock}.
     */
    private int waiting;

    /**
     * Number of unique tasks visited by the last cycle search, guarded by {@link #lock}.
     */
    private int lastSearchVisits;

    /**
     * Reusable iterative search stack guarded by {@link #lock}.
     */
    @NotNull
    private EngineTask[] dfsStack = new EngineTask[16];

    /**
     * Per-stack-entry next-edge cursors guarded by {@link #lock}.
     */
    @NotNull
    private int[] dfsEdges = new int[16];

    /**
     * Creates one evaluator-local graph and parking policy.
     *
     * @param pollNanos the positive cancellation-poll interval
     * @param hook the scheduling seam, or {@code null} in production
     * @throws IllegalArgumentException if {@code pollNanos} is less than one
     */
    public WaitGraph(final long pollNanos, @Nullable final ScheduleHook hook) {
        if (pollNanos < 1L) {
            throw new IllegalArgumentException("pollNanos must be positive: " + pollNanos);
        }
        this.pollNanos = pollNanos;
        this.hook = hook;
    }

    /**
     * Waits for another task's exact slot claim or yields when registration would close a cycle.
     *
     * <p>The task's wait edge exists only while it is parked. Interrupts do not cancel query work: the method clears
     * and remembers the flag while waiting, then restores it on every exit.
     *
     * @param task the task requesting the claimed slot
     * @param slot the slot whose state was observed
     * @param running the exact observed claim
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if the task token is cancelled
     * @throws YieldSignal if the new wait edge would close a cross-task cycle
     */
    @SuppressWarnings("ReferenceEquality") // CANCELLED is an identity sentinel distinct from every discovered chain.
    public void await(@NotNull final EngineTask task, @NotNull final ClaimSlot slot, @NotNull final Claim<?> running) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(running, "running");
        this.reached(ScheduleHook.Point.WAIT_OBSERVED, slot.key());
        task.cancellation().checkCancelled();
        boolean interrupted = Thread.interrupted();
        CycleFrame[] chain = null;
        boolean cancellationObserved = false;
        try {
            this.lock.lock();
            try {
                running.markWaiters();
                if (slot.state() == running) {
                    chain = this.findCycle(running, task);
                    if (chain == CANCELLED) {
                        cancellationObserved = true;
                    } else if (chain == null) {
                        task.waitingSlot = slot;
                        task.waitingClaim = running;
                        this.waiting++;
                        try {
                            final Condition condition = running.condition(this.lock);
                            while (true) {
                                this.reached(ScheduleHook.Point.WAIT_PARKING, slot.key());
                                try {
                                    condition.awaitNanos(this.pollNanos);
                                } catch (final InterruptedException ignored) {
                                    interrupted = true;
                                }
                                this.reached(ScheduleHook.Point.WAIT_WOKEN, slot.key());
                                final boolean cancelled = task.cancellation().isCancelled();
                                if (cancelled) {
                                    cancellationObserved = true;
                                }
                                if (slot.state() != running || cancelled) {
                                    break;
                                }
                            }
                        } finally {
                            task.waitingSlot = null;
                            task.waitingClaim = null;
                            this.waiting--;
                        }
                    }
                }
            } finally {
                this.lock.unlock();
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        if (chain != null && chain != CANCELLED) {
            this.reached(ScheduleHook.Point.YIELDING, slot.key());
            throw new YieldSignal(slot, running, chain, task.entries());
        }
        if (cancellationObserved) {
            task.cancellation().checkCancelled();
        }
        if (slot.state() == running) {
            task.cancellation().checkCancelled();
        }
    }

    /**
     * Waits at root level for the exact claim that caused a yield to leave the slot.
     *
     * <p>No graph edge is registered because the yielding root has already unwound every claim. Interrupt handling and
     * cancellation polling match {@link #await(EngineTask, ClaimSlot, Claim)}.
     *
     * @param token the root cancellation token
     * @param slot the yielded root's contested slot
     * @param running the exact claim observed during cycle detection
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if {@code token} is cancelled
     */
    public void awaitRelease(@NotNull final Cancellation token, @NotNull final ClaimSlot slot,
                             @NotNull final Claim<?> running) {
        Objects.requireNonNull(token, "token");
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(running, "running");
        token.checkCancelled();
        boolean interrupted = Thread.interrupted();
        boolean cancellationObserved = false;
        try {
            this.lock.lock();
            try {
                running.markWaiters();
                if (slot.state() == running) {
                    this.waiting++;
                    try {
                        final Condition condition = running.condition(this.lock);
                        while (true) {
                            this.reached(ScheduleHook.Point.WAIT_PARKING, slot.key());
                            try {
                                condition.awaitNanos(this.pollNanos);
                            } catch (final InterruptedException ignored) {
                                interrupted = true;
                            }
                            this.reached(ScheduleHook.Point.WAIT_WOKEN, slot.key());
                            final boolean cancelled = token.isCancelled();
                            if (cancelled) {
                                cancellationObserved = true;
                            }
                            if (slot.state() != running || cancelled) {
                                break;
                            }
                        }
                    } finally {
                        this.waiting--;
                    }
                }
            } finally {
                this.lock.unlock();
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        if (cancellationObserved) {
            token.checkCancelled();
        }
        if (slot.state() == running) {
            token.checkCancelled();
        }
    }

    /**
     * Signals waiters after an owner has replaced its claim with a volatile slot write.
     *
     * <p>The uncontended path takes no lock. A set waiter flag with no condition means a waiter observed release before
     * registration and therefore needs no signal.
     *
     * @param running the released claim
     * @throws NullPointerException if {@code running} is {@code null}
     */
    public void released(@NotNull final Claim<?> running) {
        Objects.requireNonNull(running, "running");
        if (!running.hasWaiters()) {
            return;
        }
        this.lock.lock();
        try {
            final Condition condition = running.existingCondition();
            if (condition != null) {
                condition.signalAll();
            }
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Registers a parent's outgoing join edges before any child can execute.
     *
     * @param parent the task blocked in the join
     * @param children the freshly created child tasks in key order
     * @throws NullPointerException if an argument is {@code null}
     */
    public void beginJoin(@NotNull final EngineTask parent, @NotNull final EngineTask[] children) {
        Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(children, "children");
        this.lock.lock();
        try {
            parent.joining = children;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Removes a parent's join edges before it can resume and mutate its frame stack.
     *
     * @param parent the task whose children all completed
     * @throws NullPointerException if {@code parent} is {@code null}
     */
    public void endJoin(@NotNull final EngineTask parent) {
        Objects.requireNonNull(parent, "parent");
        this.lock.lock();
        try {
            parent.joining = null;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Returns the current number of registered waiters.
     *
     * @return the point-in-time waiter count
     */
    public int waitingTasks() {
        this.lock.lock();
        try {
            return this.waiting;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Returns the number of unique tasks visited by the last cycle search.
     *
     * @return the point-in-time visit count, or zero before any query-claim search
     */
    int lastSearchVisits() {
        this.lock.lock();
        try {
            return this.lastSearchVisits;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Returns a bounded point-in-time waiter summary.
     *
     * @return the current waiter count
     */
    @NotNull
    @Override
    public String toString() {
        return "WaitGraph[waiting=" + this.waitingTasks() + "]";
    }

    /**
     * Searches iteratively from one claim owner for the requesting task.
     *
     * @param running the claim the requester proposes to wait for
     * @param requester the task whose new edge would close a cycle
     * @return cycle frames, {@link #CANCELLED}, or {@code null} when no path reaches the requester
     */
    @Nullable
    private CycleFrame[] findCycle(@NotNull final Claim<?> running, @NotNull final EngineTask requester) {
        this.lastSearchVisits = 0;
        final int headIndex = running.entryIndex();
        if (headIndex < 0) {
            return null;
        }
        this.epoch++;
        final long searchEpoch = this.epoch;
        final EngineTask start = running.owner();
        start.visitEpoch = searchEpoch;
        start.pathParent = null;
        start.pathEntry = headIndex;
        int depth = this.push(start, 0);
        int visits = 0;
        try {
            while (depth > 0) {
                final int top = depth - 1;
                final EngineTask task = Objects.requireNonNull(this.dfsStack[top], "search task");
                final int edge = this.dfsEdges[top];
                if (edge == -1) {
                    this.dfsEdges[top] = 0;
                    visits++;
                    this.lastSearchVisits = visits;
                    if ((visits & 1_023) == 0 && requester.cancellation().isCancelled()) {
                        return CANCELLED;
                    }
                    final Claim<?> waited = task.waitingClaim;
                    final ClaimSlot waitedClaimSlot = task.waitingSlot;
                    if (waited != null && waitedClaimSlot != null && waitedClaimSlot.state() == waited) {
                        final EngineTask target = waited.owner();
                        final int entry = waited.entryIndex();
                        if (target == requester) {
                            requester.pathParent = task;
                            requester.pathEntry = entry;
                            return this.buildChain(start, requester);
                        }
                        if (target.visitEpoch != searchEpoch) {
                            target.visitEpoch = searchEpoch;
                            target.pathParent = task;
                            target.pathEntry = entry;
                            depth = this.push(target, depth);
                            continue;
                        }
                    }
                }
                final EngineTask[] children = task.joining;
                final int childIndex = this.dfsEdges[top];
                if (children != null && childIndex < children.length) {
                    this.dfsEdges[top] = childIndex + 1;
                    final EngineTask target = Objects.requireNonNull(children[childIndex], "child");
                    if (target == requester) {
                        requester.pathParent = task;
                        requester.pathEntry = 0;
                        return this.buildChain(start, requester);
                    }
                    if (target.visitEpoch != searchEpoch) {
                        target.visitEpoch = searchEpoch;
                        target.pathParent = task;
                        target.pathEntry = 0;
                        depth = this.push(target, depth);
                    }
                } else {
                    depth--;
                    this.dfsStack[depth] = null;
                    this.dfsEdges[depth] = 0;
                }
            }
            return null;
        } finally {
            this.clearStack(depth);
        }
    }

    /**
     * Pushes one newly visited task and initializes its edge cursor.
     *
     * @param task the newly visited task
     * @param depth the old stack depth
     * @return the incremented stack depth
     */
    private int push(@NotNull final EngineTask task, final int depth) {
        if (depth == this.dfsStack.length) {
            this.dfsStack = Arrays.copyOf(this.dfsStack, this.dfsStack.length * 2);
            this.dfsEdges = Arrays.copyOf(this.dfsEdges, this.dfsEdges.length * 2);
        }
        this.dfsStack[depth] = task;
        this.dfsEdges[depth] = -1;
        return depth + 1;
    }

    /**
     * Builds the head-first frame chain from search predecessor links.
     *
     * @param start the contested claim owner
     * @param requester the task reached by the search
     * @return the non-empty cycle frame chain
     * @throws IllegalStateException if a path has no query-frame entry or enters beyond a task's active frames
     */
    @NotNull
    private CycleFrame[] buildChain(@NotNull final EngineTask start, @NotNull final EngineTask requester) {
        final ArrayList<EngineTask> reverse = new ArrayList<>();
        EngineTask cursor = requester;
        while (cursor != null) {
            reverse.add(cursor);
            if (cursor == start) {
                break;
            }
            cursor = cursor.pathParent;
        }
        if (reverse.getLast() != start) {
            throw new IllegalStateException("a waits-for cycle path did not reach its starting task");
        }
        final ArrayList<CycleFrame> frames = new ArrayList<>();
        for (int taskIndex = reverse.size() - 1; taskIndex >= 0; taskIndex--) {
            final EngineTask task = reverse.get(taskIndex);
            if (task.pathEntry < 0 || task.pathEntry > task.size()) {
                throw new IllegalStateException("a waits-for cycle has an invalid query-frame entry");
            }
            for (int frameIndex = task.pathEntry; frameIndex < task.size(); frameIndex++) {
                frames.add(task.entry(frameIndex));
            }
        }
        return frames.toArray(CycleFrame[]::new);
    }

    /**
     * Clears reusable search entries after every terminal search path.
     *
     * @param depth the number of entries that may still be populated
     */
    private void clearStack(final int depth) {
        for (int index = 0; index < depth; index++) {
            this.dfsStack[index] = null;
            this.dfsEdges[index] = 0;
        }
    }

    /**
     * Invokes the optional scheduling seam.
     *
     * @param point the reached point
     * @param key the associated slot key
     */
    private void reached(@NotNull final ScheduleHook.Point point, @NotNull final Object key) {
        if (this.hook != null) {
            this.hook.reached(point, key);
        }
    }
}
