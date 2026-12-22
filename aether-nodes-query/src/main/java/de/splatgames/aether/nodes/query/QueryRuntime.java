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
import de.splatgames.aether.nodes.control.ControlException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.FatalDiagnosticException;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.CycleStrategy;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.InputLoader;
import de.splatgames.aether.nodes.pipeline.query.QueryCycle;
import de.splatgames.aether.nodes.pipeline.query.QueryCycleException;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDepthException;
import de.splatgames.aether.nodes.pipeline.query.QueryException;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.fork.ForkCancellation;
import de.splatgames.aether.nodes.pipeline.fork.LinkedCancellation;
import de.splatgames.aether.nodes.pipeline.fork.TaskGroup;
import de.splatgames.aether.nodes.pipeline.query.QueryStatistics;
import de.splatgames.aether.nodes.pipeline.query.engine.Claim;
import de.splatgames.aether.nodes.pipeline.query.engine.ClaimSlot;
import de.splatgames.aether.nodes.pipeline.query.engine.CycleFrame;
import de.splatgames.aether.nodes.pipeline.query.engine.CycleSignal;
import de.splatgames.aether.nodes.pipeline.query.engine.FallbackHold;
import de.splatgames.aether.nodes.pipeline.query.engine.FixpointLoop;
import de.splatgames.aether.nodes.pipeline.query.engine.Hold;
import de.splatgames.aether.nodes.pipeline.query.engine.ProvisionalHold;
import de.splatgames.aether.nodes.pipeline.query.engine.ScheduleHook;
import de.splatgames.aether.nodes.pipeline.query.engine.WaitGraph;
import de.splatgames.aether.nodes.pipeline.query.engine.YieldSignal;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Owns incremental slot tables, counters, tracing and all fetch, verification, execution and walk support.
 *
 * <p>Mirrors the fetch, execution, fixpoint iteration, fallback recovery and cycle handling of
 * {@code de.splatgames.aether.nodes.pipeline.query.QueryEvaluator} on the incremental slot state machine. A defect in
 * either engine's logic is a defect in both. Both engines share scheduling and recovery machinery from
 * {@code de.splatgames.aether.nodes.pipeline.query.engine}. Query and input tables grow by copy-on-write arrays and use
 * {@link ConcurrentHashMap#putIfAbsent} so recursive provider reads never enter map callbacks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("EnumOrdinal") // Durability declaration order is the persisted vector-index contract.
final class QueryRuntime {

    /**
     * Cancellation polling interval for iterative verification.
     */
    private static final int CANCELLATION_INTERVAL_MASK = 1_023;

    /**
     * Message used for deterministic same-thread provider re-entrancy rejection.
     */
    @NotNull
    static final String REENTRANT_MESSAGE = "a query provider or input loader of this incremental engine is running "
            + "on this thread; providers read through QueryContext.get and loaders must not call the engine";

    /**
     * Lock protecting copy-on-write table-array growth.
     */
    @NotNull
    private final Object tableLock = new Object();

    /**
     * Per-definition query tables indexed by {@link QueryDef#index()}.
     */
    @NotNull
    private volatile ConcurrentHashMap<Object, QuerySlot>[] queryTables = emptyTables();

    /**
     * Per-definition input tables indexed by {@link InputDef#index()}.
     */
    @NotNull
    private volatile ConcurrentHashMap<Object, InputSlot>[] inputTables = emptyTables();

    /**
     * Optional caller-owned executor used by helping fan-out groups.
     */
    @Nullable
    private final Executor executor;

    /**
     * Shared waits-for graph and claim parking protocol.
     */
    @NotNull
    private final WaitGraph waitGraph;

    /**
     * Same-thread marker preventing root re-entry from an active provider.
     */
    @NotNull
    @SuppressWarnings("ThreadLocalUsage") // Engine-local identity permits provider reads of a different engine.
    final ThreadLocal<Object> providerOnThread = new ThreadLocal<>();

    /**
     * Maximum accepted cross-task cycle yields per root read.
     */
    private final int maxYields;

    /**
     * Optional deterministic scheduling seam.
     */
    @Nullable
    private final ScheduleHook hook;

    /**
     * Provider diagnostic policy.
     */
    @NotNull
    private final DiagnosticPolicy diagnosticPolicy;

    /**
     * Maximum simultaneously executing provider depth.
     */
    private final int maxDepth;

    /**
     * Registration-ordered tracing listeners.
     */
    @NotNull
    private final ListenerSet listeners;

    /**
     * Started provider invocations.
     */
    @NotNull
    private final AtomicLong executions = new AtomicLong();

    /**
     * Fetches served without provider execution.
     */
    @NotNull
    private final AtomicLong memoHits = new AtomicLong();

    /**
     * Durability-only memo verifications.
     */
    @NotNull
    private final AtomicLong shallowVerifications = new AtomicLong();

    /**
     * Explicit verification entries pushed.
     */
    @NotNull
    private final AtomicLong deepVerifications = new AtomicLong();

    /**
     * Re-executions retaining their earlier changed revision.
     */
    @NotNull
    private final AtomicLong backdates = new AtomicLong();

    /**
     * Detected same-task or exhausted cross-task cycles.
     */
    @NotNull
    private final AtomicLong cycles = new AtomicLong();

    /**
     * Cross-task cycles whose detecting task yielded.
     */
    @NotNull
    private final AtomicLong yields = new AtomicLong();

    /**
     * Provider executions discarded by cancellation.
     */
    @NotNull
    private final AtomicLong cancellations = new AtomicLong();

    /**
     * Query slots containing their first or later published value.
     */
    @NotNull
    private final AtomicLong liveMemos = new AtomicLong();

    /**
     * Query values dropped by LRU or sweep maintenance.
     */
    @NotNull
    private final AtomicLong evictions = new AtomicLong();

    /**
     * Monotonic source of deterministic query-slot creation order.
     */
    @NotNull
    private final AtomicLong slotSequence = new AtomicLong();

    /**
     * Registration-ordered definitions with an LRU value bound.
     */
    @NotNull
    private final QueryDef<?, ?>[] lruQueries;

    /**
     * Capacities parallel to {@link #lruQueries}.
     */
    @NotNull
    private final int[] lruCapacities;

    /**
     * Revision age after which stale query slots are swept, or zero when disabled.
     */
    private final int sweepAfter;

    /**
     * Per-definition durability of lazily loaded input values.
     */
    @NotNull
    private final IdentityHashMap<InputDef<?, ?>, Durability> loaderDurabilities;

    /**
     * Creates an empty runtime from immutable builder settings.
     *
     * @param diagnosticPolicy the provider diagnostic policy
     * @param maxDepth the provider-depth limit
     * @param listeners copied listener registrations
     * @param executor the caller-owned fan-out executor, or {@code null} for inline execution
     * @param waitPollNanos the positive parked-wait cancellation interval
     * @param maxYields the non-negative cross-task retry limit
     * @param hook the deterministic scheduling seam, or {@code null}
     * @param lruQueries registration-ordered bounded query definitions
     * @param lruCapacities positive capacities parallel to {@code lruQueries}
     * @param sweepAfter positive revision age for sweeping, or zero when disabled
     * @param loaderDurabilities copied loader-durability overrides
     * @throws NullPointerException if a required reference argument is {@code null}
     * @throws IllegalArgumentException if {@code waitPollNanos} is not positive or configuration arrays differ in
     *         length
     */
    QueryRuntime(@NotNull final DiagnosticPolicy diagnosticPolicy, final int maxDepth,
                 @NotNull final List<IncrementalQueryListener> listeners, @Nullable final Executor executor,
                 final long waitPollNanos, final int maxYields, @Nullable final ScheduleHook hook,
                 @NotNull final QueryDef<?, ?>[] lruQueries, @NotNull final int[] lruCapacities,
                 final int sweepAfter,
                 @NotNull final IdentityHashMap<InputDef<?, ?>, Durability> loaderDurabilities) {
        this.diagnosticPolicy = Objects.requireNonNull(diagnosticPolicy, "diagnosticPolicy");
        this.maxDepth = maxDepth;
        this.listeners = new ListenerSet(Objects.requireNonNull(listeners, "listeners"));
        this.executor = executor;
        this.waitGraph = new WaitGraph(waitPollNanos, hook);
        this.maxYields = maxYields;
        this.hook = hook;
        final QueryDef<?, ?>[] checkedQueries = Objects.requireNonNull(lruQueries, "lruQueries");
        final int[] checkedCapacities = Objects.requireNonNull(lruCapacities, "lruCapacities");
        if (checkedQueries.length != checkedCapacities.length) {
            throw new IllegalArgumentException("LRU query and capacity arrays must have equal length");
        }
        this.lruQueries = Arrays.copyOf(checkedQueries, checkedQueries.length);
        this.lruCapacities = Arrays.copyOf(checkedCapacities, checkedCapacities.length);
        this.sweepAfter = sweepAfter;
        this.loaderDurabilities = new IdentityHashMap<>(
                Objects.requireNonNull(loaderDurabilities, "loaderDurabilities"));
    }

    /**
     * Returns the configured provider diagnostic policy.
     *
     * @return the immutable policy
     */
    @NotNull
    DiagnosticPolicy diagnosticPolicy() {
        return this.diagnosticPolicy;
    }

    /**
     * Returns the shared listener dispatcher.
     *
     * @return the engine listener set
     */
    @NotNull
    ListenerSet listeners() {
        return this.listeners;
    }

    /**
     * Returns the shared waits-for graph used by root retry handling.
     *
     * @return the engine-local graph
     */
    @NotNull
    WaitGraph waitGraph() {
        return this.waitGraph;
    }

    /**
     * Returns the accepted cross-task yield count per root call.
     *
     * @return the configured non-negative retry limit
     */
    int maxYields() {
        return this.maxYields;
    }

    /**
     * Records one root yield in the atomic statistics seam.
     */
    void recordYield() {
        this.yields.incrementAndGet();
    }

    /**
     * Returns the number of cross-task cycle yields observed by the runtime.
     *
     * @return the non-negative count
     */
    long yields() {
        return this.yields.get();
    }

    /**
     * Returns the point-in-time number of tasks parked in the wait graph.
     *
     * @return the non-negative waiter count
     */
    int waitingTasks() {
        return this.waitGraph.waitingTasks();
    }

    /**
     * Reports one optional deterministic scheduling point.
     *
     * @param point the reached scheduling point
     * @param key the associated structural key
     */
    void reached(@NotNull final ScheduleHook.Point point, @NotNull final Object key) {
        if (this.hook != null) {
            this.hook.reached(point, key);
        }
    }

    /**
     * Marks one stale memo current through the durability vector and reports the reuse.
     *
     * @param slot the shallow-verified slot
     * @param memo the stale published memo
     * @param revision the snapshot revision
     */
    void markShallowVerified(@NotNull final QuerySlot slot, @NotNull final Memo memo, final long revision) {
        memo.markVerified(revision);
        this.shallowVerifications.incrementAndGet();
        this.notifyReused(slot, false);
    }

    /**
     * Fetches one query in an active root or child task.
     *
     * @param <K> the key type
     * @param <V> the result type
     * @param task the active task
     * @param query the query definition
     * @param key the structural key
     * @return the current non-null result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if an internal slot state is invalid
     */
    @NotNull
    @SuppressWarnings("unchecked") // Each dense-index table is reachable only through its typed definition.
    <K, V> V fetch(@NotNull final QueryTask task, @NotNull final QueryDef<K, V> query,
                   @NotNull final K key) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(query, "query");
        requireNonArrayKey(Objects.requireNonNull(key, "key"), "query");
        task.token.checkCancelled();
        final QuerySlot slot = this.querySlot(query, key);
        final ExecutionFrame parent = task.topExecutionFrame();
        if (parent != null) {
            parent.addDependency(slot);
        }
        final QueryCycleException priorCycle = task.cycleFailure(slot);
        if (priorCycle != null) {
            throw priorCycle;
        }
        while (true) {
            final Object state = slot.state();
            if (state instanceof Memo memo) {
                final boolean current = memo.verifiedAt() == task.revision;
                final boolean shallow = !current && task.versions[memo.durability] <= memo.verifiedAt();
                if ((current || shallow) && memo.evicted()) {
                    final Running claim = new Running(task, memo, task.size());
                    if (!slot.compareAndSet(memo, claim)) {
                        continue;
                    }
                    if (shallow) {
                        this.shallowVerifications.incrementAndGet();
                    }
                    final Object value = this.execute(task, slot, claim, memo, null, null, null, true);
                    this.lowerAfterFetch(parent, slot);
                    return (V) value;
                }
                if (current) {
                    this.memoHits.incrementAndGet();
                    if (parent != null) {
                        parent.lowerDurability(memo.durability);
                    }
                    return (V) memo.requireValue();
                }
                if (shallow) {
                    this.markShallowVerified(slot, memo, task.revision);
                    this.memoHits.incrementAndGet();
                    if (parent != null) {
                        parent.lowerDurability(memo.durability);
                    }
                    return (V) memo.requireValue();
                }
                final Running claim = new Running(task, memo, task.size());
                if (!slot.compareAndSet(memo, claim)) {
                    continue;
                }
                final Object value = this.deepVerify(task, slot, memo, claim);
                this.lowerAfterFetch(parent, slot);
                return (V) value;
            }
            if (state == null) {
                final Running claim = new Running(task, null, task.size());
                if (!slot.compareAndSet(null, claim)) {
                    continue;
                }
                final Object value = this.execute(task, slot, claim, null, null, null, null, false);
                this.lowerAfterFetch(parent, slot);
                return (V) value;
            }
            final Running running = (Running) state;
            final boolean insider = running.owner() == task || isAncestor(running.owner(), task);
            final Hold hold = running.hold();
            if (hold != null && insider) {
                if (hold instanceof ProvisionalHold provisional && provisional.current()) {
                    final ExecutionFrame owner = (ExecutionFrame) provisional.loop.owner;
                    this.markDependent(task, owner);
                    return (V) ((Memo) provisional.memo).requireValue();
                }
                final FixpointLoop takenOverFrom = hold instanceof ProvisionalHold provisional
                        ? provisional.loop
                        : null;
                final Object value = this.takeOver(task, slot, running, takenOverFrom);
                if (value == null) {
                    continue;
                }
                this.lowerAfterFetch(parent, slot);
                return (V) value;
            }
            if (hold == null && insider) {
                return (V) this.cycle(task, running);
            }
            this.waitGraph.await(task, slot, running);
            this.afterWait(task, slot, running);
        }
    }

    /**
     * Atomically takes over a stale recovery hold and executes the slot under the reading task.
     *
     * @param task the insider task taking ownership
     * @param slot the held slot
     * @param expected the exact observed hold claim
     * @param takenOverFrom the provisional loop being resumed, or {@code null} for fallback
     * @return the computed value, or {@code null} when the compare-and-set lost
     */
    @Nullable
    private Object takeOver(@NotNull final QueryTask task, @NotNull final QuerySlot slot,
                            @NotNull final Running expected, @Nullable final FixpointLoop takenOverFrom) {
        final Running claim = new Running(task, expected.previous, task.size());
        if (!slot.compareAndSet(expected, claim)) {
            return null;
        }
        this.reached(ScheduleHook.Point.RELEASED, slot.key);
        this.waitGraph.released(expected);
        final Running replaced = takenOverFrom == null ? null : expected;
        return this.execute(task, slot, claim, expected.previous, null, takenOverFrom, replaced, false);
    }

    /**
     * Lowers the calling frame by a final memo and ignores provisional region values.
     *
     * @param parent the calling execution frame, or {@code null} for a root
     * @param slot the completed query slot
     * @throws IllegalStateException if the completed slot contains neither a memo nor a hold
     */
    private void lowerAfterFetch(@Nullable final ExecutionFrame parent, @NotNull final QuerySlot slot) {
        if (parent == null) {
            return;
        }
        final Object state = slot.state();
        if (state instanceof Memo memo) {
            parent.lowerDurability(memo.durability);
            return;
        }
        if (state instanceof Running running && running.hold() != null) {
            return;
        }
        throw new IllegalStateException("a completed query slot has no published memo");
    }

    /**
     * Reads one stored or lazily loaded input and optionally records it on the active provider frame.
     *
     * <p>The claim, wait and failure-handover protocol mirrors
     * {@code de.splatgames.aether.nodes.pipeline.query.QueryEvaluator.readInput}. The two engines deliberately retain
     * equivalent loader behavior while using different memo metadata.
     *
     * @param <K> the input key type
     * @param <V> the input value type
     * @param task the active task
     * @param input the input definition
     * @param key the structural key
     * @param tracked whether the active execution records the slot
     * @return the stored or loaded value, or {@code null} when absent
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if the loader calls back into this engine on its task chain
     */
    @Nullable
    @SuppressWarnings("unchecked") // Each dense-index table is reachable only through its typed definition.
    <K, V> V readInput(@NotNull final QueryTask task, @NotNull final InputDef<K, V> input,
                       @NotNull final K key, final boolean tracked) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(input, "input");
        requireNonArrayKey(Objects.requireNonNull(key, "key"), "input");
        task.token.checkCancelled();
        final InputSlot slot = this.inputSlot(input, key);
        final ExecutionFrame frame = task.topExecutionFrame();
        if (tracked && frame != null) {
            frame.addDependency(slot);
        }
        while (true) {
            final Object state = slot.state();
            if (state instanceof InputState inputState) {
                final InputLoader<K, V> loader = input.loader();
                if (inputState.value() != null || inputState.loaded() || loader == null) {
                    if (tracked && frame != null) {
                        final int durability = inputState.value() == null && !inputState.loaded()
                                ? Durability.LOW.ordinal()
                                : inputState.durability();
                        frame.lowerDurability(durability);
                    }
                    return (V) inputState.value();
                }
                final LoadClaim claim = new LoadClaim(task, inputState);
                if (!slot.compareAndSet(inputState, claim)) {
                    continue;
                }
                try {
                    final V loaded = this.invokeLoader(loader, key, claim);
                    final InputState next = new InputState(
                            loaded, task.revision, this.loaderDurability(input).ordinal(), true, false);
                    this.release(slot, claim, next, null);
                    if (tracked && frame != null) {
                        frame.lowerDurability(next.durability());
                    }
                    return loaded;
                } catch (final Throwable failure) {
                    if (slot.state() == claim) {
                        final InputState failed = new InputState(
                                inputState.value(), inputState.changedAt(), inputState.durability(),
                                inputState.loaded(), true);
                        this.release(slot, claim, failed, failure);
                    }
                    if (tracked && frame != null) {
                        frame.markLoadFailed();
                    }
                    rethrow(failure);
                    throw new AssertionError("unreachable");
                }
            }
            final LoadClaim claim = (LoadClaim) state;
            if (claim.owner() == task || isAncestor(claim.owner(), task)) {
                throw new IllegalStateException("an input loader called back into the query engine");
            }
            this.waitGraph.await(task, slot, claim);
            if (slot.state() == claim) {
                continue;
            }
            final Throwable terminal = claim.terminal();
            if (terminal == null) {
                continue;
            }
            if (terminal instanceof CancelledException) {
                task.token.checkCancelled();
                continue;
            }
            if (tracked && frame != null) {
                frame.markLoadFailed();
            }
            rethrow(terminal);
            throw new AssertionError("unreachable");
        }
    }

    /**
     * Runs fan-out through a helping group after recording every child slot in key order.
     *
     * @param <K> the child key type
     * @param <V> the child result type
     * @param parent the calling execution frame
     * @param query the child query
     * @param keys the ordered keys
     * @return immutable results in key order
     * @throws NullPointerException if an argument or key element is {@code null}
     * @throws IllegalArgumentException if a key element is an array
     * @throws IllegalStateException if a completed child has no published result
     */
    @NotNull
    <K, V> List<V> forkAll(@NotNull final ExecutionFrame parent,
                           @NotNull final QueryDef<K, V> query,
                           @NotNull final List<? extends K> keys) {
        Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(keys, "keys");
        final Object[] snapshot = keys.toArray();
        final QuerySlot[] slots = new QuerySlot[snapshot.length];
        for (int index = 0; index < snapshot.length; index++) {
            final Object key = snapshot[index];
            if (key == null) {
                throw new NullPointerException("key " + index + " of forkAll is null");
            }
            requireNonArrayKey(key, "query");
            slots[index] = this.querySlot(query, key);
        }
        for (final QuerySlot slot : slots) {
            parent.addDependency(slot);
        }
        if (snapshot.length == 0) {
            return List.of();
        }
        parent.task.token.checkCancelled();
        final AtomicInteger failedIndex = new AtomicInteger(Integer.MAX_VALUE);
        final QueryTask[] children = new QueryTask[snapshot.length];
        final int baseDepth = parent.task.depth();
        final int basePosition = parent.task.basePosition + parent.task.size();
        for (int index = 0; index < children.length; index++) {
            children[index] = new QueryTask(parent.task,
                    new ForkCancellation(parent.task.token, failedIndex, index), parent.task.revision,
                    parent.task.versions, baseDepth, basePosition);
        }
        final TaskGroup tasks = new TaskGroup(
                snapshot.length, new LinkedCancellation(parent.task.token),
                parent.task.inlineForks() ? null : this.executor);
        this.waitGraph.beginJoin(parent.task, children);
        try {
            tasks.run(index -> {
                @SuppressWarnings("unchecked")
                final K childKey = (K) snapshot[index];
                return this.runChild(children[index], query, childKey, failedIndex, index);
            });
        } finally {
            this.waitGraph.endJoin(parent.task);
        }
        final Throwable failure = this.selectForkFailure(parent, tasks);
        final int last = failure == null ? children.length - 1 : failureIndex(tasks, failure);
        for (int index = 0; index <= last; index++) {
            parent.task.mergeCycleFailures(children[index]);
        }
        if (failure != null) {
            this.propagateCycleMark(parent.task, children, tasks, failure);
            rethrow(failure);
        }
        for (final QueryTask child : children) {
            if (child.observedHead != null) {
                this.markDependent(parent.task, child.observedHead);
            }
        }
        final ArrayList<V> results = new ArrayList<>(snapshot.length);
        for (int index = 0; index < snapshot.length; index++) {
            final Object state = slots[index].state();
            if (state instanceof Memo memo) {
                parent.lowerDurability(memo.durability);
            } else if (!(state instanceof Running running && running.hold() != null)) {
                throw new IllegalStateException("a completed fan-out child has no published result");
            }
            @SuppressWarnings("unchecked")
            final V value = (V) Objects.requireNonNull(tasks.result(index), "child result");
            results.add(value);
        }
        return List.copyOf(results);
    }

    /**
     * Selects the deterministic fan-out failure in key order after every child completed.
     *
     * @param parent the active joining frame
     * @param tasks the completed task group
     * @return the selected failure, or {@code null}
     */
    @Nullable
    private Throwable selectForkFailure(@NotNull final ExecutionFrame parent, @NotNull final TaskGroup tasks) {
        if (parent.task.token.isCancelled()) {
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
     * Finds the first child retaining the exact selected failure.
     *
     * @param tasks the completed task group
     * @param failure the selected exact failure
     * @return the non-negative child index
     * @throws IllegalStateException if no child retains {@code failure}
     */
    @SuppressWarnings("ReferenceEquality") // TaskGroup returns the exact captured throwable.
    private static int failureIndex(@NotNull final TaskGroup tasks, @NotNull final Throwable failure) {
        for (int index = 0; index < tasks.size(); index++) {
            if (tasks.failure(index) == failure) {
                return index;
            }
        }
        throw new IllegalStateException("the selected task-group failure has no child index");
    }

    /**
     * Runs one eagerly created child and publishes non-cancellation failure order to sibling tokens.
     *
     * @param <K> the child key type
     * @param <V> the child value type
     * @param child the task assigned to the child index
     * @param query the child query
     * @param key the child key
     * @param failedIndex the shared lowest failed index
     * @param index the child index
     * @return the child result
     */
    @NotNull
    private <K, V> V runChild(@NotNull final QueryTask child, @NotNull final QueryDef<K, V> query,
                              @NotNull final K key, @NotNull final AtomicInteger failedIndex, final int index) {
        try {
            child.token.checkCancelled();
            return this.fetch(child, query, key);
        } catch (final Throwable failure) {
            if (!(failure instanceof CancelledException)) {
                failedIndex.accumulateAndGet(index, Math::min);
            }
            rethrow(failure);
            throw new AssertionError("unreachable");
        } finally {
            this.revertResidualClaims(child);
        }
    }

    /**
     * Marks only the joining parent's execution frames for the selected child cycle signal.
     *
     * @param parent the joining parent task
     * @param children the completed children in key order
     * @param tasks the completed task group
     * @param failure the deterministically selected failure
     * @throws IllegalStateException if a recorded cycle lacks its owner
     */
    @SuppressWarnings("ReferenceEquality") // TaskGroup and task records retain exact signal instances.
    private void propagateCycleMark(@NotNull final QueryTask parent, @NotNull final QueryTask[] children,
                                    @NotNull final TaskGroup tasks, @NotNull final Throwable failure) {
        final int selected = failureIndex(tasks, failure);
        QueryTask signalChild = children[selected];
        if (signalChild.cycleSignal != failure) {
            for (final QueryTask child : children) {
                if (child.cycleSignal == failure) {
                    signalChild = child;
                    break;
                }
            }
        }
        if (signalChild.cycleSignal != failure) {
            return;
        }
        final QueryTask owner = Objects.requireNonNull(signalChild.cycleOwner, "cycleOwner");
        if (owner == parent) {
            this.reportSelectedCycle(failure, owner, signalChild.cycleHeadIndex);
        }
        final int first = owner == parent ? signalChild.cycleHeadIndex : 0;
        for (int index = first; index < parent.size(); index++) {
            final ActiveEntry entry = parent.entry(index);
            if (entry instanceof ExecutionFrame frame) {
                frame.unwind(failure);
            }
        }
        if (owner != parent) {
            parent.recordCycle(failure, owner, signalChild.cycleHeadIndex);
        }
    }

    /**
     * Reports the cycle carried by the fan-out failure selected in key order.
     *
     * @param failure the selected cycle failure or fallback signal
     * @param owner the task that owns the active cycle head
     * @param headIndex the owner-local position of the active head
     * @throws IllegalStateException if the selected signal is not a cycle outcome
     */
    private void reportSelectedCycle(@NotNull final Throwable failure, @NotNull final QueryTask owner,
                                     final int headIndex) {
        final ActiveEntry head = owner.entry(headIndex);
        final QueryCycle cycle;
        if (failure instanceof QueryCycleException exception) {
            cycle = exception.cycle();
        } else if (failure instanceof CycleSignal signal) {
            cycle = signal.cycle;
        } else {
            throw new IllegalStateException("a selected fan-out cycle has an unexpected signal", failure);
        }
        this.reportCycle(cycle, head.definition().cycleStrategy());
    }

    /**
     * Increments the cycle statistic and notifies active listeners for one selected logical cycle.
     *
     * @param cycle the detected cycle
     * @param strategy the strategy declared by its head
     */
    private void reportCycle(@NotNull final QueryCycle cycle, @NotNull final CycleStrategy<?, ?> strategy) {
        this.cycles.incrementAndGet();
        if (this.listeners.active()) {
            this.listeners.cycle(cycle, strategy);
        }
    }

    /**
     * Iteratively proves a claimed stale memo clean or re-executes its first dirty ancestor.
     *
     * <p>A cycle from a re-executed dependency is retained for the root read. Its nearest still-verifying,
     * non-participating parent then runs as a provider invocation. A provider outside the cycle may catch its signal
     * without detecting the same cycle again.
     *
     * @param task the fetching task
     * @param rootSlot the claimed root slot
     * @param rootMemo the stale root memo
     * @param rootClaim the installed root claim
     * @return the root's current value
     * @throws IllegalStateException if an encountered slot or verification entry has an invalid state
     */
    @NotNull
    private Object deepVerify(@NotNull final QueryTask task, @NotNull final QuerySlot rootSlot,
                              @NotNull final Memo rootMemo, @NotNull final Running rootClaim) {
        final int rootIndex = task.size();
        this.pushVerification(task, rootSlot, rootMemo, rootClaim);
        int steps = 0;
        VerifyEntry retryAfterCycle = null;
        VerifyEntry retryAfterDirty = null;
        try {
            while (true) {
                try {
                    if (retryAfterDirty != null) {
                        final VerifyEntry entry = retryAfterDirty;
                        retryAfterDirty = null;
                        final Object value = this.executeDirty(task, entry);
                        if (entry.index == rootIndex) {
                            return value;
                        }
                        continue;
                    }
                    if (retryAfterCycle != null) {
                        final VerifyEntry entry = retryAfterCycle;
                        retryAfterCycle = null;
                        final Object value = this.executeDirty(task, entry);
                        if (entry.index == rootIndex) {
                            return value;
                        }
                        continue;
                    }
                final ActiveEntry active = Objects.requireNonNull(task.top(), "verification entry");
                if (!(active instanceof VerifyEntry entry)) {
                    throw new IllegalStateException("deep verification expected a verification entry");
                }
                steps++;
                if ((steps & CANCELLATION_INTERVAL_MASK) == 0) {
                    task.token.checkCancelled();
                }
                if (entry.memo.untracked) {
                    final Object value = this.executeDirty(task, entry);
                    if (entry.index == rootIndex) {
                        return value;
                    }
                    continue;
                }
                if (entry.depIndex == entry.memo.deps.length) {
                    if (entry.index == rootIndex && entry.memo.evicted()) {
                        task.pop(entry);
                        return this.execute(
                                task, entry.slot, entry.claim, entry.memo, entry, null, null, true);
                    }
                    entry.memo.markVerified(task.revision);
                    this.release(entry.slot, entry.claim, entry.memo, null);
                    task.unregisterClaim(entry);
                    task.pop(entry);
                    this.notifyReused(entry.slot, true);
                    if (entry.index == rootIndex) {
                        this.memoHits.incrementAndGet();
                        return entry.memo.requireValue();
                    }
                    continue;
                }
                final EngineSlot dependency = entry.memo.deps[entry.depIndex];
                final boolean changed;
                if (dependency instanceof InputSlot inputSlot) {
                    final Object inputState = inputSlot.state();
                    changed = !(inputState instanceof InputState state)
                            || state.changedAt() > entry.verifiedBefore
                            || (state.value() == null && !state.loaded() && inputSlot.input().loader() != null);
                } else {
                    final QuerySlot querySlot = (QuerySlot) dependency;
                    final Object state = querySlot.state();
                    if (state instanceof Memo dependencyMemo) {
                        if (dependencyMemo.verifiedAt() == task.revision) {
                            changed = dependencyMemo.changedAt > entry.verifiedBefore;
                        } else if (task.versions[dependencyMemo.durability] <= dependencyMemo.verifiedAt()) {
                            this.markShallowVerified(querySlot, dependencyMemo, task.revision);
                            changed = dependencyMemo.changedAt > entry.verifiedBefore;
                        } else {
                            final Running dependencyClaim = new Running(task, dependencyMemo, task.size());
                            if (!querySlot.compareAndSet(dependencyMemo, dependencyClaim)) {
                                continue;
                            }
                            this.pushVerification(task, querySlot, dependencyMemo, dependencyClaim);
                            continue;
                        }
                    } else if (state == null) {
                        changed = true;
                    } else {
                        final Running running = (Running) state;
                        final boolean insider = running.owner() == task || isAncestor(running.owner(), task);
                        if (insider && running.hold() != null) {
                            changed = true;
                        } else if (insider) {
                            this.cycle(task, running);
                            throw new IllegalStateException("verification received a fixpoint assumption");
                        } else {
                            this.waitGraph.await(task, querySlot, running);
                            this.afterWait(task, querySlot, running);
                            continue;
                        }
                    }
                }
                if (changed) {
                    final Object value = this.executeDirty(task, entry);
                    if (entry.index == rootIndex) {
                        return value;
                    }
                } else {
                    entry.depIndex++;
                }
                } catch (final DirtySignal dirty) {
                    while (task.top() != null && task.top() != dirty.target) {
                        final ActiveEntry active = Objects.requireNonNull(task.top(), "verification entry");
                        if (!(active instanceof VerifyEntry entry)) {
                            throw dirty;
                        }
                        if (entry.slot.state() == entry.claim) {
                            this.release(entry.slot, entry.claim, entry.memo, dirty);
                        }
                        task.unregisterClaim(entry);
                        task.pop(entry);
                    }
                    if (dirty.target.task == task && task.top() == dirty.target && dirty.target.index >= rootIndex) {
                        retryAfterDirty = dirty.target;
                        continue;
                    }
                    throw dirty;
                } catch (final QueryCycleException cycle) {
                    final ActiveEntry active = task.top();
                    if (!(active instanceof VerifyEntry entry)) {
                        throw cycle;
                    }
                    if (task.hasCycleFailure(entry.slot, cycle)) {
                        throw cycle;
                    }
                    task.recordCycleFailure(entry.slot, cycle);
                    retryAfterCycle = entry;
                }
            }
        } catch (final Throwable failure) {
            this.revertVerificationEntries(task, rootIndex, failure);
            rethrow(failure);
            throw new AssertionError("unreachable");
        }
    }

    /**
     * Pushes and registers one claimed verification entry.
     *
     * @param task the owning task
     * @param slot the claimed slot
     * @param memo the memo being verified
     * @param claim the exact installed claim
     * @throws IllegalStateException if the claim and verification entry disagree on their stack position
     */
    private void pushVerification(@NotNull final QueryTask task, @NotNull final QuerySlot slot,
                                  @NotNull final Memo memo, @NotNull final Running claim) {
        final VerifyEntry entry = new VerifyEntry(slot, task, task.size(), claim, memo);
        if (entry.index != claim.index) {
            throw new IllegalStateException("a query claim and its entry disagree on the stack position");
        }
        claim.entry = entry;
        task.push(entry);
        task.registerClaim(entry);
        this.deepVerifications.incrementAndGet();
    }

    /**
     * Replaces a dirty verification cursor by an execution frame at the same stack position.
     *
     * @param task the owning task
     * @param entry the dirty verification entry
     * @return the newly computed value
     */
    @NotNull
    private Object executeDirty(@NotNull final QueryTask task, @NotNull final VerifyEntry entry) {
        task.pop(entry);
        return this.execute(task, entry.slot, entry.claim, entry.memo, entry, null, null, false);
    }

    /**
     * Executes one claimed provider and iterates an owned fixpoint loop without recursive Java calls.
     *
     * @param task the owning task
     * @param slot the claimed slot
     * @param claim the exact installed claim
     * @param previous the prior memo, or {@code null}
     * @param priorVerification the dirty verification entry being replaced, or {@code null}
     * @param takenOverFrom the loop whose stale provisional claim was replaced, or {@code null}
     * @param replacedProvisionalClaim the stale claim restored after failed take-over, or {@code null}
     * @param restoresEvicted whether a clean fetched memo is being recomputed only to restore its value
     * @return the non-null provider or recovered fallback result
     * @throws NullPointerException if a provider or recovery callback returns {@code null}
     * @throws IllegalStateException if the claim and execution frame disagree on their stack position
     */
    @NotNull
    private Object execute(@NotNull final QueryTask task, @NotNull final QuerySlot slot,
                           @NotNull final Running claim, @Nullable final Memo previous,
                           @Nullable final VerifyEntry priorVerification,
                           @Nullable final FixpointLoop takenOverFrom,
                           @Nullable final Running replacedProvisionalClaim,
                           final boolean restoresEvicted) {
        if (task.depth() == this.maxDepth) {
            final QueryDepthException failure = QueryDepthException.of(task.frames(), this.maxDepth);
            final Object restore = replacedProvisionalClaim == null ? previous : replacedProvisionalClaim;
            this.release(slot, claim, restore, failure);
            if (priorVerification != null) {
                task.unregisterClaim(priorVerification);
            }
            throw failure;
        }
        final ExecutionFrame frame = new ExecutionFrame(
                this, slot, task, task.size(), claim, previous, restoresEvicted);
        if (frame.index != claim.index) {
            throw new IllegalStateException("a query claim and its entry disagree on the stack position");
        }
        frame.takenOverFrom = takenOverFrom;
        frame.replacedProvisionalClaim = replacedProvisionalClaim;
        claim.entry = frame;
        if (priorVerification == null) {
            task.registerClaim(frame);
        } else {
            task.replaceClaim(priorVerification, frame);
        }
        task.push(frame);
        frame.activate();
        final boolean tracing = this.listeners.active();
        final long started = tracing ? System.nanoTime() : 0L;
        try {
            this.prepareTakenOverFrame(frame);
            while (true) {
                this.executions.incrementAndGet();
                final long invocationStarted = tracing ? System.nanoTime() : 0L;
                final Object value = this.invoke(frame);
                if (frame.unwinding()) {
                    rethrow(frame.pendingSignal());
                }
                task.token.checkCancelled();
                if (value == null) {
                    throw new NullPointerException("query \"" + slot.query().name()
                            + "\" returned null for key " + slot.key);
                }
                this.finishDiagnostics(frame);
                final int ownDurability = frame.untracked ? Durability.LOW.ordinal() : frame.minDurability;
                final Memo pending = new Memo(value, 0L, ownDurability, frame.untracked,
                        frame.dependencies(), frame.tags(), frame.accumulatedValues());
                final FixpointLoop root = cycleRoot(frame);
                if (root == null) {
                    this.resolveFallbackSlots(frame, null);
                    final boolean backdated = this.publishFinalMemo(
                            slot, claim, pending, task.revision, frame.restoresEvicted);
                    task.unregisterClaim(frame);
                    this.finishFrame(frame);
                    if (tracing) {
                        final QueryFrame description = frame.description();
                        this.listeners.executed(description, System.nanoTime() - started);
                        if (backdated) {
                            this.listeners.backdated(description);
                        }
                    }
                    return value;
                }
                if (root.owner != frame) {
                    if (root.hasSecondary(slot)) {
                        root.recordComputed(slot, value);
                    }
                    this.resolveFallbackSlots(frame, null);
                    final long nanos = tracing ? System.nanoTime() - invocationStarted : 0L;
                    final QueryFrame description = tracing ? frame.description() : null;
                    this.publishProvisional(slot, claim, root, pending, description, nanos);
                    this.finishFrame(frame);
                    return value;
                }
                if (frame.dependsOn != null) {
                    throw new IllegalStateException("a fixpoint loop owner must not depend on another head");
                }
                final Object assumption = root.assumption();
                final Object next = this.invokeIterate(frame, root.strategy, assumption, value);
                final boolean ownerConverged = this.fixpointEquivalent(
                        frame, frame.definition(), assumption, next);
                final boolean secondariesConverged = this.advanceSecondaries(frame, root);
                if (ownerConverged && secondariesConverged) {
                    this.resolveFallbackSlots(frame, null);
                    final boolean backdated = this.finalizeLoop(frame, claim, root, pending);
                    this.finishFrame(frame);
                    if (tracing) {
                        final QueryFrame description = frame.description();
                        this.listeners.executed(description, System.nanoTime() - started);
                        if (backdated) {
                            this.listeners.backdated(description);
                        }
                    }
                    return value;
                }
                if (root.iteration() + 1 == root.strategy.maxIterations()) {
                    throw QueryCycleException.ofIterationLimit(
                            root.cycle, task.frames(), root.strategy.maxIterations());
                }
                root.advance(next);
                frame.resetForIteration();
                task.token.checkCancelled();
            }
        } catch (final Throwable failure) {
            if (task.top() != frame) {
                rethrow(failure);
                throw new AssertionError("unreachable");
            }
            return this.handleExecutionFailure(frame, claim, failure);
        }
    }

    /**
     * Reattaches a frame that replaced a stale provisional claim to the governing loop.
     *
     * @param frame the newly pushed take-over frame
     */
    @SuppressWarnings("unchecked") // A secondary entry exists only for a fixpoint definition.
    private void prepareTakenOverFrame(@NotNull final ExecutionFrame frame) {
        if (frame.takenOverFrom == null) {
            return;
        }
        final FixpointLoop root = frame.takenOverFrom.find();
        if (!root.hasSecondary(frame.slot)) {
            frame.dependsOn = (ExecutionFrame) root.owner;
            return;
        }
        final Object current = root.tryEnterSecondary(frame.slot);
        if (current == null) {
            final CycleStrategy.Fixpoint<Object, Object> strategy =
                    (CycleStrategy.Fixpoint<Object, Object>) frame.definition().cycleStrategy();
            final Object initial = this.invokeInitial(frame, strategy);
            root.enterSecondary(frame, null, initial);
        }
        frame.loop(root);
    }

    /**
     * Finishes a lazily allocated provider diagnostic collector before publication.
     *
     * @param frame the completed provider frame
     */
    private void finishDiagnostics(@NotNull final ExecutionFrame frame) {
        final Diagnostics diagnostics = frame.allocatedDiagnostics();
        if (diagnostics != null) {
            diagnostics.finish();
        }
    }

    /**
     * Computes one fixpoint head's initial assumption and attributes callback failure to that head.
     *
     * @param frame the active head frame
     * @param strategy the head's erased fixpoint strategy
     * @return the non-null initial assumption
     * @throws NullPointerException if the initial callback returns {@code null}
     */
    @NotNull
    private Object invokeInitial(@NotNull final ExecutionFrame frame,
                                 @NotNull final CycleStrategy.Fixpoint<Object, Object> strategy) {
        try {
            final Object initial = strategy.initial().apply(frame.key());
            if (initial == null) {
                throw new NullPointerException("fixpoint initial value of query \"" + frame.definition().name()
                        + "\" is null for key " + frame.key());
            }
            return initial;
        } catch (final VirtualMachineError | ControlException | FatalDiagnosticException failure) {
            throw failure;
        } catch (final Throwable failure) {
            throw QueryFailedException.of(framesThrough(frame), failure);
        }
    }

    /**
     * Describes the active root-to-frame prefix, including verification entries.
     *
     * @param frame the innermost frame retained in the prefix
     * @return an immutable non-empty public frame list ending at {@code frame}
     * @throws IllegalStateException if the frame is absent from its task chain
     */
    @NotNull
    private static List<QueryFrame> framesThrough(@NotNull final ExecutionFrame frame) {
        final ActiveEntry[] entries = frame.task.entries();
        final ArrayList<QueryFrame> result = new ArrayList<>(entries.length);
        for (final ActiveEntry entry : entries) {
            result.add(entry.description());
            if (entry == frame) {
                return List.copyOf(result);
            }
        }
        throw new IllegalStateException("an active fixpoint head is absent from its task chain");
    }

    /**
     * Applies one fixpoint operator and converts callback failure to a provider failure.
     *
     * @param frame the active loop owner
     * @param strategy the strategy whose operator is invoked
     * @param assumed the assumption used by the completed execution
     * @param computed the provider result
     * @return the non-null next assumption
     * @throws NullPointerException if the iteration callback returns {@code null}
     */
    @NotNull
    private Object invokeIterate(@NotNull final ExecutionFrame frame,
                                 @NotNull final CycleStrategy.Fixpoint<Object, Object> strategy,
                                 @NotNull final Object assumed, @NotNull final Object computed) {
        try {
            final Object next = strategy.iterate().apply(assumed, computed);
            if (next == null) {
                throw new NullPointerException("fixpoint iterate of query \"" + frame.definition().name()
                        + "\" returned null for key " + frame.key());
            }
            return next;
        } catch (final VirtualMachineError | ControlException | FatalDiagnosticException failure) {
            throw failure;
        } catch (final Throwable failure) {
            throw QueryFailedException.of(frame.task.frames(), failure);
        }
    }

    /**
     * Applies one definition's configured fixpoint relation with provider failure conversion.
     *
     * @param frame the active loop owner used for failure frames
     * @param definition the erased definition whose relation is invoked
     * @param assumed the current assumption
     * @param next the proposed next assumption
     * @return the configured relation result
     */
    @SuppressWarnings("unchecked") // Runtime tables preserve each definition's erased value pairing.
    private boolean fixpointEquivalent(@NotNull final ExecutionFrame frame,
                                       @NotNull final QueryDef<?, ?> definition,
                                       @NotNull final Object assumed, @NotNull final Object next) {
        try {
            return ((QueryDef<Object, Object>) definition).fixpointEquivalent(assumed, next);
        } catch (final VirtualMachineError | ControlException | FatalDiagnosticException failure) {
            throw failure;
        } catch (final Throwable failure) {
            throw QueryFailedException.of(frame.task.frames(), failure);
        }
    }

    /**
     * Evaluates every secondary entered in the active iteration and stores its next seed.
     *
     * @param frame the active loop owner used for failure frames
     * @param root the unmerged root being completed
     * @return {@code true} only when every entered secondary completed and converged
     */
    private boolean advanceSecondaries(@NotNull final ExecutionFrame frame, @NotNull final FixpointLoop root) {
        boolean converged = true;
        final int iteration = root.iteration();
        for (final FixpointLoop.Secondary secondary : root.secondaries()) {
            final FixpointLoop.SecondaryState state = root.secondaryState(secondary);
            if (state.assumedAt() != iteration) {
                continue;
            }
            if (state.computedAt() != iteration || state.computed() == null) {
                root.seedSecondary(secondary, iteration, state.assumed());
                converged = false;
                continue;
            }
            final Object next = this.invokeIterate(
                    frame, secondary.strategy, state.assumed(), state.computed());
            final boolean secondaryConverged = this.fixpointEquivalent(
                    frame, secondary.definition, state.assumed(), next);
            root.seedSecondary(secondary, iteration, next);
            if (!secondaryConverged) {
                converged = false;
            }
        }
        return converged;
    }

    /**
     * Publishes a completed incremental memo with per-slot backdating and accounting.
     *
     * @param slot the claimed slot
     * @param claim the exact active or held claim
     * @param pending the unpublished memo pieces
     * @param revision the current snapshot revision
     * @param restoresEvicted whether execution followed a clean proof of an evicted memo
     * @return whether the published memo was backdated
     */
    private boolean publishFinalMemo(@NotNull final QuerySlot slot, @NotNull final Running claim,
                                     @NotNull final Memo pending, final long revision,
                                     final boolean restoresEvicted) {
        final Memo previous = claim.previous;
        if (previous != null && previous.evicted()) {
            final boolean retained = restoresEvicted
                    && !previous.untracked && !pending.untracked && pending.durability >= previous.durability;
            final long changedAt = retained ? previous.changedAt : revision;
            final Memo memo = new Memo(
                    pending.requireValue(), changedAt, pending.durability, pending.untracked,
                    pending.deps, pending.tags, pending.values);
            memo.markVerified(revision);
            this.publishPreparedMemo(slot, claim, memo, false);
            return false;
        }
        final boolean backdated = canBackdate(slot, claim, pending);
        final Memo memo = completeMemo(pending, previous, revision, backdated);
        this.publishPreparedMemo(slot, claim, memo, backdated);
        return backdated;
    }

    /**
     * Applies one slot's equivalence and durability rule before publication.
     *
     * @param slot the slot whose definition supplies equivalence
     * @param claim the exact claim retaining the previous memo
     * @param pending the unpublished memo pieces
     * @return whether publication may retain the previous changed revision
     */
    private static boolean canBackdate(@NotNull final QuerySlot slot, @NotNull final Running claim,
                                       @NotNull final Memo pending) {
        final Memo previous = claim.previous;
        return previous != null
                && !previous.evicted()
                && equivalent(slot.query(), previous.requireValue(), pending.requireValue())
                && pending.durability >= previous.durability;
    }

    /**
     * Completes immutable revision metadata after every fallible equivalence check has run.
     *
     * @param pending the unpublished memo pieces
     * @param previous the previous memo, or {@code null}
     * @param revision the verification revision
     * @param backdated whether the previous changed revision is retained
     * @return the completed and verified memo
     * @throws NullPointerException if {@code backdated} is true without a previous memo
     */
    @NotNull
    private static Memo completeMemo(@NotNull final Memo pending, @Nullable final Memo previous,
                                     final long revision, final boolean backdated) {
        final long changedAt = backdated
                ? Objects.requireNonNull(previous, "previous").changedAt
                : revision;
        final Memo memo = new Memo(pending.requireValue(), changedAt, pending.durability, pending.untracked,
                pending.deps, pending.tags, pending.values);
        memo.markVerified(revision);
        return memo;
    }

    /**
     * Publishes one completed memo and updates slot-local statistics without invoking user callbacks.
     *
     * @param slot the claimed slot
     * @param claim the exact claim
     * @param memo the completed memo
     * @param backdated whether the memo retained its previous changed revision
     */
    private void publishPreparedMemo(@NotNull final QuerySlot slot, @NotNull final Running claim,
                                     @NotNull final Memo memo, final boolean backdated) {
        this.release(slot, claim, memo, null);
        if (claim.previous == null || claim.previous.evicted()) {
            this.liveMemos.incrementAndGet();
        }
        if (backdated) {
            this.backdates.incrementAndGet();
        }
    }

    /**
     * Replaces an active or fallback-held claim with an unpublished provisional memo.
     *
     * @param slot the participant slot
     * @param claim the exact claim being replaced
     * @param root the unmerged root loop
     * @param pending the unpublished iteration result
     * @param description the captured listener description, or {@code null}
     * @param nanos the measured provider duration, or zero
     */
    private void publishProvisional(@NotNull final QuerySlot slot, @NotNull final Running claim,
                                    @NotNull final FixpointLoop root, @NotNull final Memo pending,
                                    @Nullable final QueryFrame description, final long nanos) {
        final ProvisionalHold hold = new ProvisionalHold(
                root, root.iteration(), pending, description, nanos);
        final ExecutionFrame owner = (ExecutionFrame) root.owner;
        final Running replacement = new Running(
                owner.task, claim.previous, owner.index, owner, hold);
        root.hold(slot);
        this.release(slot, claim, replacement, null);
        if (claim.hold() == null) {
            claim.owner().unregisterClaim(Objects.requireNonNull(claim.entry, "claim entry"));
        }
    }

    /**
     * Finalizes current provisional holds at the region minimum durability and publishes the owner last.
     *
     * @param frame the converged owner frame
     * @param claim the owner's active claim
     * @param root the converged root loop
     * @param ownerPending the owner's unpublished converging result
     * @return whether the owner memo was backdated
     */
    private boolean finalizeLoop(@NotNull final ExecutionFrame frame, @NotNull final Running claim,
                                 @NotNull final FixpointLoop root, @NotNull final Memo ownerPending) {
        final List<ClaimSlot> heldSlots = root.heldSlots();
        int regionDurability = ownerPending.durability;
        for (final ClaimSlot held : heldSlots) {
            final QuerySlot slot = (QuerySlot) held;
            final Object state = slot.state();
            if (state instanceof Running running
                    && running.hold() instanceof ProvisionalHold hold
                    && hold.loop == root && hold.current()) {
                regionDurability = Math.min(regionDurability, ((Memo) hold.memo).durability);
            }
        }

        final Running[] claims = new Running[heldSlots.size()];
        final ProvisionalHold[] holds = new ProvisionalHold[heldSlots.size()];
        final Memo[] memos = new Memo[heldSlots.size()];
        final boolean[] backdated = new boolean[heldSlots.size()];
        for (int index = 0; index < heldSlots.size(); index++) {
            final QuerySlot slot = (QuerySlot) heldSlots.get(index);
            final Object state = slot.state();
            if (!(state instanceof Running running)
                    || !(running.hold() instanceof ProvisionalHold hold)
                    || hold.loop != root) {
                continue;
            }
            claims[index] = running;
            holds[index] = hold;
            if (hold.current()) {
                final Memo pending = (Memo) hold.memo;
                final Memo regionPending = new Memo(
                        pending.requireValue(), 0L, regionDurability, pending.untracked,
                        pending.deps, pending.tags, pending.values);
                backdated[index] = canBackdate(slot, running, regionPending);
                memos[index] = completeMemo(
                        regionPending, running.previous, frame.task.revision, backdated[index]);
            }
        }
        final Memo ownerRegion = new Memo(
                ownerPending.requireValue(), 0L, regionDurability, ownerPending.untracked,
                ownerPending.deps, ownerPending.tags, ownerPending.values);
        final boolean ownerBackdated = canBackdate(frame.slot, claim, ownerRegion);
        final Memo ownerMemo = completeMemo(
                ownerRegion, claim.previous, frame.task.revision, ownerBackdated);

        for (int index = 0; index < heldSlots.size(); index++) {
            final Running running = claims[index];
            if (running == null) {
                continue;
            }
            final QuerySlot slot = (QuerySlot) heldSlots.get(index);
            final Memo memo = memos[index];
            if (memo == null) {
                this.release(slot, running, running.previous, null);
            } else {
                this.publishPreparedMemo(slot, running, memo, backdated[index]);
            }
        }
        this.publishPreparedMemo(frame.slot, claim, ownerMemo, ownerBackdated);
        frame.task.unregisterClaim(frame);
        for (int index = 0; index < heldSlots.size(); index++) {
            final ProvisionalHold hold = holds[index];
            if (memos[index] != null && hold.description != null) {
                this.listeners.executed(hold.description, hold.nanos);
                if (backdated[index]) {
                    this.listeners.backdated(hold.description);
                }
            }
        }
        return ownerBackdated;
    }

    /**
     * Pops and deactivates one successfully completed execution frame.
     *
     * @param frame the innermost active frame
     */
    private void finishFrame(@NotNull final ExecutionFrame frame) {
        frame.deactivate();
        frame.task.pop(frame);
    }

    /**
     * Detects a same-chain cycle and applies the head definition's strategy.
     *
     * <p>A recoverable cycle containing a verification entry restarts its lowest verifier before any cycle event is
     * counted. Once every participant executes, fixpoint entry may return an assumption; fallback and failure
     * strategies unwind through stackless signals.
     *
     * @param task the task whose read closed the cycle
     * @param headClaim the claim whose slot was re-entered
     * @return a fixpoint assumption when recovery continues
     */
    @NotNull
    private Object cycle(@NotNull final QueryTask task, @NotNull final Running headClaim) {
        final ActiveEntry head = Objects.requireNonNull(headClaim.entry, "cycle head entry");
        final List<ActiveEntry> participants = participants(task, headClaim.owner(), head.index);
        final CycleStrategy<?, ?> strategy = head.definition().cycleStrategy();
        if (strategy instanceof CycleStrategy.Fallback<?, ?> || strategy instanceof CycleStrategy.Fixpoint<?, ?>) {
            for (final ActiveEntry participant : participants) {
                if (participant instanceof VerifyEntry verify) {
                    throw new DirtySignal(verify);
                }
            }
        }
        if (strategy instanceof CycleStrategy.Fixpoint<?, ?> fixpoint) {
            return this.enterFixpoint(task, headClaim, (ExecutionFrame) head, fixpoint);
        }
        final QueryCycle cycle = buildCycle(participants);
        if (headClaim.owner() == task && headClaim.markCycleReported()) {
            this.reportCycle(cycle, strategy);
        }
        final Throwable signal;
        if (strategy instanceof CycleStrategy.Fallback<?, ?>) {
            signal = new CycleSignal((ExecutionFrame) head, cycle);
        } else {
            final QueryCycleException failure = QueryCycleException.ofCycle(cycle, task.frames());
            task.recordCycleFailure(participants, failure);
            signal = failure;
        }
        markCycleUnwinding(task, headClaim, head, signal);
        rethrow(signal);
        throw new AssertionError("unreachable");
    }

    /**
     * Enters or re-enters the root loop that owns a fixpoint head.
     *
     * @param task the task re-entering the head slot
     * @param running the head's active claim
     * @param head the active fixpoint head frame
     * @param strategy the head's erased fixpoint strategy
     * @return the owner or secondary assumption for the active iteration
     * @throws IllegalStateException if concurrent entries install unrelated loop roots
     */
    @NotNull
    @SuppressWarnings("unchecked") // The head definition and strategy retain their typed pairing.
    private Object enterFixpoint(@NotNull final QueryTask task, @NotNull final Running running,
                                 @NotNull final ExecutionFrame head,
                                 @NotNull final CycleStrategy.Fixpoint<?, ?> strategy) {
        FixpointLoop installed = head.loop();
        if (installed == null) {
            final FixpointLoop dependencyRoot = lowestCycleRoot(head);
            if (dependencyRoot == null) {
                final CycleStrategy.Fixpoint<Object, Object> erased =
                        (CycleStrategy.Fixpoint<Object, Object>) strategy;
                final Object initial = this.invokeInitial(head, erased);
                final QueryCycle cycle = buildCycle(participants(task, running.owner(), head.index));
                final FixpointLoop candidate = new FixpointLoop(head, erased, cycle, initial);
                installed = head.installLoop(candidate);
                if (installed == candidate) {
                    this.cycles.incrementAndGet();
                    if (this.listeners.active()) {
                        this.listeners.cycle(cycle, strategy);
                    }
                }
            } else {
                final FixpointLoop root = dependencyRoot.find();
                Object assumption = root.tryEnterSecondary(head.slot);
                if (assumption == null) {
                    final CycleStrategy.Fixpoint<Object, Object> erased =
                            (CycleStrategy.Fixpoint<Object, Object>) strategy;
                    final Object initial = this.invokeInitial(head, erased);
                    final QueryCycle cycle = root.hasSecondary(head.slot)
                            ? null
                            : buildCycle(participants(task, running.owner(), head.index));
                    final boolean created = root.enterSecondary(head, cycle, initial);
                    if (created) {
                        final QueryCycle createdCycle = Objects.requireNonNull(cycle, "cycle");
                        this.cycles.incrementAndGet();
                        if (this.listeners.active()) {
                            this.listeners.cycle(createdCycle, strategy);
                        }
                    }
                    assumption = root.secondaryAssumption(head.slot);
                }
                installed = head.installLoop(root);
                if (installed.find() != root) {
                    throw new IllegalStateException("a fixpoint head raced between unrelated loop roots");
                }
            }
        }
        final FixpointLoop root = installed.find();
        final Object assumption = root.owner == head
                ? root.assumption()
                : root.secondaryAssumption(head.slot);
        this.markDependent(task, head);
        return assumption;
    }

    /**
     * Returns the lower root already governing a frame through dependency or stale-hold take-over.
     *
     * @param frame the possible newly demoted head
     * @return the lowest governing root, or {@code null} when the frame starts a root loop
     */
    @Nullable
    private static FixpointLoop lowestCycleRoot(@NotNull final ExecutionFrame frame) {
        final FixpointLoop dependency = frame.dependsOn == null || frame.dependsOn.loop() == null
                ? null
                : Objects.requireNonNull(frame.dependsOn.loop(), "dependency loop").find();
        final FixpointLoop takenOver = frame.takenOverFrom == null ? null : frame.takenOverFrom.find();
        if (dependency == null) {
            return takenOver;
        }
        if (takenOver == null) {
            return dependency;
        }
        return dependency.owner.position() <= takenOver.owner.position() ? dependency : takenOver;
    }

    /**
     * Returns the root loop on which a completed frame depends.
     *
     * @param frame the completed execution frame
     * @return the unmerged root loop, or {@code null} for an ordinary value
     * @throws IllegalStateException if a recorded dependency has no installed loop
     */
    @Nullable
    private static FixpointLoop cycleRoot(@NotNull final ExecutionFrame frame) {
        final FixpointLoop own = frame.loop();
        if (own != null) {
            return own.find();
        }
        if (frame.dependsOn == null) {
            return null;
        }
        final FixpointLoop dependency = frame.dependsOn.loop();
        if (dependency == null) {
            throw new IllegalStateException("a fixpoint dependency head has no loop");
        }
        return dependency.find();
    }

    /**
     * Marks task-local execution frames whose results depend on one active fixpoint head.
     *
     * <p>Verification entries are skipped because they re-execute if they later encounter the resulting hold. A marked
     * loop owner is merged into the lower head's root.
     *
     * @param task the task whose frames are mutated by its executing thread
     * @param head the re-entered fixpoint head
     * @throws IllegalStateException if the dependency head has no installed loop
     */
    private void markDependent(@NotNull final QueryTask task, @NotNull final ExecutionFrame head) {
        final FixpointLoop headLoop = head.loop();
        if (headLoop == null) {
            throw new IllegalStateException("a fixpoint dependency head has no installed loop");
        }
        final FixpointLoop target = headLoop.find();
        if (head.task != task
                && (task.observedHead == null || head.position() < task.observedHead.position())) {
            task.observedHead = head;
        }
        final int first = head.task == task ? head.index + 1 : 0;
        for (int index = task.size() - 1; index >= first; index--) {
            final ActiveEntry entry = task.entry(index);
            if (!(entry instanceof ExecutionFrame frame)) {
                continue;
            }
            if (frame.dependsOn != null && frame.dependsOn.position() <= head.position()) {
                break;
            }
            frame.dependsOn = head;
            final FixpointLoop frameLoop = frame.loop();
            if (frameLoop == null) {
                continue;
            }
            final FixpointLoop source = frameLoop.find();
            if (source != target && source.owner == frame) {
                source.mergeInto(target, this::transferHold);
            }
        }
    }

    /**
     * Preserves one cycle signal only on frames owned by the detecting task.
     *
     * <p>An ancestor task remains blocked during child execution. Its frames are marked by the joining thread after the
     * child finishes, avoiding cross-thread writes to confined frame state.
     *
     * @param task the detecting task
     * @param running the exact head claim
     * @param head the first participant
     * @param signal the cycle failure or recovery signal
     */
    private static void markCycleUnwinding(@NotNull final QueryTask task,
                                          @NotNull final Running running,
                                          @NotNull final ActiveEntry head,
                                          @NotNull final Throwable signal) {
        final int first = running.owner() == task ? head.index : 0;
        for (int index = first; index < task.size(); index++) {
            final ActiveEntry entry = task.entry(index);
            if (entry instanceof ExecutionFrame frame) {
                frame.unwind(signal);
            }
        }
        if (running.owner() != task) {
            task.recordCycle(signal, running.owner(), head.index);
        }
    }

    /**
     * Resolves cycle-recovery failure, including fallback recovery and participant hand-over.
     *
     * @param frame the active failing frame
     * @param claim the frame's exact claim
     * @param failure the provider or post-provider throwable
     * @return a recovered fallback head value; every other path throws
     */
    @NotNull
    private Object handleExecutionFailure(@NotNull final ExecutionFrame frame,
                                          @NotNull final Running claim,
                                          @NotNull final Throwable failure) {
        final Throwable selected = frame.unwinding() ? frame.pendingSignal() : failure;
        if (selected instanceof CycleSignal signal) {
            if (signal.head == frame) {
                try {
                    return this.recoverFallback(frame, claim, signal);
                } catch (final Throwable recoveryFailure) {
                    return this.failExecution(frame, claim, recoveryFailure, recoveryFailure);
                }
            }
            if (frame.definition().cycleStrategy() instanceof CycleStrategy.Fallback<?, ?>) {
                this.handoverFallback(frame, claim, signal);
                this.resolveOwnedCycles(frame, signal);
                this.finishFrame(frame);
                rethrow(signal);
                throw new AssertionError("unreachable");
            }
        }
        return this.failExecution(frame, claim, selected, selected);
    }

    /**
     * Converts, publishes and reports one terminal execution failure before rethrowing it.
     *
     * @param frame the active failing frame
     * @param claim the frame's exact claim
     * @param failure the throwable to convert
     * @param reported the throwable considered for listener notification
     * @return no value; every path throws
     */
    @NotNull
    private Object failExecution(@NotNull final ExecutionFrame frame, @NotNull final Running claim,
                                 @NotNull final Throwable failure, @NotNull final Throwable reported) {
        final Throwable terminal = this.convert(frame, failure);
        if (terminal instanceof CancelledException) {
            this.cancellations.incrementAndGet();
        }
        try {
            this.resolveOwnedCycles(frame, terminal);
        } finally {
            if (frame.slot.state() == claim) {
                final Object restore = frame.replacedProvisionalClaim == null
                        ? claim.previous
                        : frame.replacedProvisionalClaim;
                this.release(frame.slot, claim, restore, terminal);
                frame.task.unregisterClaim(frame);
            }
            frame.deactivate();
            if (frame.task.top() == frame) {
                frame.task.pop(frame);
            }
        }
        if (!(reported instanceof Error)
                && !(reported instanceof YieldSignal)
                && !(reported instanceof CycleSignal)
                && !(reported instanceof DirtySignal)
                && this.listeners.active()) {
            this.listeners.failed(frame.description(), terminal);
        }
        rethrow(terminal);
        throw new AssertionError("unreachable");
    }

    /**
     * Replaces a fallback participant's active claim by a hold owned by the selected head.
     *
     * @param frame the unwinding fallback participant
     * @param claim the participant's exact active claim
     * @param signal the selected fallback signal
     */
    private void handoverFallback(@NotNull final ExecutionFrame frame, @NotNull final Running claim,
                                  @NotNull final CycleSignal signal) {
        final FallbackHold hold = new FallbackHold(signal, frame.dependencies(), frame.position());
        final ExecutionFrame head = (ExecutionFrame) signal.head;
        final Running replacement = new Running(
                head.task, claim.previous, head.index, head, hold);
        head.fallbackSlots().add(frame.slot);
        this.transfer(frame.slot, claim, replacement);
    }

    /**
     * Computes every fallback hold delegated to the selected head and publishes all recovered memos.
     *
     * <p>Outside an enclosing fixpoint, every fallible equivalence check completes before the first participant is
     * published, so callback failure restores the complete region.
     *
     * @param frame the selected fallback head
     * @param claim the head's exact active claim
     * @param signal the selected cycle signal
     * @return the head fallback value
     */
    @NotNull
    private Object recoverFallback(@NotNull final ExecutionFrame frame, @NotNull final Running claim,
                                   @NotNull final CycleSignal signal) {
        final ArrayList<FallbackClaim> participants = new ArrayList<>();
        final IdentityHashMap<QuerySlot, Boolean> seen = new IdentityHashMap<>();
        final java.util.concurrent.ConcurrentLinkedQueue<QuerySlot> registered = frame.existingFallbackSlots();
        if (registered != null) {
            for (final QuerySlot slot : registered) {
                if (seen.put(slot, Boolean.TRUE) != null) {
                    continue;
                }
                final Object state = slot.state();
                if (!(state instanceof Running running)
                        || !(running.hold() instanceof FallbackHold hold)
                        || hold.signal.head != frame) {
                    continue;
                }
                participants.add(new FallbackClaim(slot, running, hold));
            }
        }
        participants.sort((left, right) -> Integer.compare(left.hold().position, right.hold().position));

        final Memo headMemo;
        final ArrayList<Memo> participantMemos = new ArrayList<>(participants.size());
        try {
            headMemo = this.fallbackMemo(
                    frame.definition(), frame.key(), signal, frame.dependencies());
            for (final FallbackClaim participant : participants) {
                participantMemos.add(this.fallbackMemo(
                        participant.slot().query(), participant.slot().key, signal,
                        (EngineSlot[]) participant.hold().deps));
            }
        } catch (final Throwable failure) {
            final Throwable terminal = this.convert(frame, failure);
            this.releaseFallbackParticipants(participants, terminal);
            rethrow(terminal);
            throw new AssertionError("unreachable");
        }

        final FixpointLoop root = cycleRoot(frame);
        if (root == null) {
            final Memo[] prepared = new Memo[participants.size()];
            final boolean[] backdated = new boolean[participants.size()];
            final Memo preparedHead;
            final boolean headBackdated;
            try {
                for (int index = 0; index < participants.size(); index++) {
                    final FallbackClaim participant = participants.get(index);
                    final Memo memo = participantMemos.get(index);
                    backdated[index] = canBackdate(participant.slot(), participant.running(), memo);
                    prepared[index] = completeMemo(
                            memo, participant.running().previous, frame.task.revision, backdated[index]);
                }
                headBackdated = canBackdate(frame.slot, claim, headMemo);
                preparedHead = completeMemo(headMemo, claim.previous, frame.task.revision, headBackdated);
            } catch (final Throwable failure) {
                final Throwable terminal = this.convert(frame, failure);
                this.releaseFallbackParticipants(participants, terminal);
                rethrow(terminal);
                throw new AssertionError("unreachable");
            }
            for (int index = 0; index < participants.size(); index++) {
                final FallbackClaim participant = participants.get(index);
                this.publishPreparedMemo(
                        participant.slot(), participant.running(), prepared[index], backdated[index]);
            }
            this.publishPreparedMemo(frame.slot, claim, preparedHead, headBackdated);
            frame.task.unregisterClaim(frame);
        } else {
            for (int index = 0; index < participants.size(); index++) {
                final FallbackClaim participant = participants.get(index);
                final Memo memo = participantMemos.get(index);
                if (root.hasSecondary(participant.slot())) {
                    root.recordComputed(participant.slot(), memo.requireValue());
                }
                this.publishProvisional(
                        participant.slot(), participant.running(), root, memo, null, 0L);
            }
            if (root.hasSecondary(frame.slot)) {
                root.recordComputed(frame.slot, headMemo.requireValue());
            }
            this.publishProvisional(frame.slot, claim, root, headMemo, null, 0L);
        }
        this.finishFrame(frame);
        return headMemo.requireValue();
    }

    /**
     * Restores every collected fallback participant still held by its exact recovery claim.
     *
     * @param participants the position-ordered participant claims
     * @param terminal the converted terminal failure handed to waiters, or {@code null} when they must retry
     */
    private void releaseFallbackParticipants(@NotNull final List<FallbackClaim> participants,
                                             @Nullable final Throwable terminal) {
        for (final FallbackClaim participant : participants) {
            if (participant.slot().state() == participant.running()) {
                this.release(participant.slot(), participant.running(), participant.running().previous, terminal);
            }
        }
    }

    /**
     * Invokes one participant fallback and builds its low-durability incremental memo.
     *
     * @param definition the erased participant definition
     * @param key the erased participant key
     * @param signal the selected cycle signal
     * @param dependencies the dependencies recorded before unwinding
     * @return the unpublished low-durability fallback memo pieces
     * @throws NullPointerException if the fallback callback returns {@code null}
     */
    @NotNull
    @SuppressWarnings("unchecked") // Slot definition and key types were paired by typed fetch.
    private Memo fallbackMemo(@NotNull final QueryDef<?, ?> definition, @NotNull final Object key,
                              @NotNull final CycleSignal signal, @NotNull final EngineSlot[] dependencies) {
        final QueryDef<Object, Object> query = (QueryDef<Object, Object>) definition;
        final CycleStrategy.Fallback<Object, Object> strategy =
                (CycleStrategy.Fallback<Object, Object>) query.cycleStrategy();
        final ArrayList<Diagnostic> reported = new ArrayList<>();
        final Diagnostics diagnostics = Diagnostics.builder()
                .policy(this.diagnosticPolicy)
                .sink(reported::add)
                .retain(false)
                .build();
        final Object value = strategy.fallback().fallback(signal.cycle, key, diagnostics);
        if (value == null) {
            throw new NullPointerException("fallback of query \"" + query.name()
                    + "\" returned null for key " + key);
        }
        diagnostics.finish();
        final int durability = Durability.LOW.ordinal();
        if (reported.isEmpty()) {
            return new Memo(value, 0L, durability, false, dependencies, null, null);
        }
        final long[] tags = new long[reported.size()];
        final long tag = ((long) Accumulator.DIAGNOSTICS.index() << 32)
                | (dependencies.length & 0xffff_ffffL);
        Arrays.fill(tags, tag);
        return new Memo(value, 0L, durability, false, dependencies, tags, reported.toArray());
    }

    /**
     * Aborts a loop owned by the frame and releases fallback registries owned by the frame.
     *
     * @param frame the failing execution frame
     * @param terminal the failure handed to every released waiter, or {@code null} when residual cleanup retries them
     */
    private void resolveOwnedCycles(@NotNull final ExecutionFrame frame, @Nullable final Throwable terminal) {
        final FixpointLoop loop = frame.loop();
        if (loop != null) {
            final FixpointLoop root = loop.find();
            if (root.owner == frame) {
                this.abortLoop(root, terminal);
            }
        }
        this.resolveFallbackSlots(frame, terminal);
    }

    /**
     * Releases every provisional claim still owned by an aborted root loop.
     *
     * @param root the loop whose owner is leaving without convergence
     * @param terminal the failure handed to waiters, or {@code null} when residual cleanup retries them
     */
    private void abortLoop(@NotNull final FixpointLoop root, @Nullable final Throwable terminal) {
        for (final ClaimSlot held : root.heldSlots()) {
            final QuerySlot slot = (QuerySlot) held;
            final Object state = slot.state();
            if (state instanceof Running running
                    && running.hold() instanceof ProvisionalHold hold
                    && hold.loop == root) {
                this.release(slot, running, running.previous, terminal);
            }
        }
    }

    /**
     * Releases unresolved fallback holds registered under one head.
     *
     * @param frame the head whose registry is resolved
     * @param terminal the failure handed to waiters, or {@code null} after another successful path
     */
    private void resolveFallbackSlots(@NotNull final ExecutionFrame frame, @Nullable final Throwable terminal) {
        final java.util.concurrent.ConcurrentLinkedQueue<QuerySlot> registered = frame.existingFallbackSlots();
        if (registered == null) {
            return;
        }
        for (final QuerySlot slot : registered) {
            final Object state = slot.state();
            if (state instanceof Running running
                    && running.hold() instanceof FallbackHold hold
                    && hold.signal.head == frame) {
                this.release(slot, running, running.previous, terminal);
            }
        }
    }

    /**
     * Applies one released owner's terminal outcome to a waiting task.
     *
     * <p>Provider failures receive the waiter's current frames plus the owner's suffix beginning at the claimed entry's
     * chain position. Cancellation and stack-dependent retry signals cause an uncancelled waiter to re-read the slot;
     * unrelated terminal throwables retain identity.
     *
     * @param task the task that waited
     * @param slot the contested slot
     * @param running the exact released claim
     */
    private void afterWait(@NotNull final QueryTask task, @NotNull final QuerySlot slot,
                           @NotNull final Running running) {
        if (slot.state() == running) {
            return;
        }
        final Throwable terminal = running.terminal();
        if (terminal == null) {
            return;
        }
        if (terminal instanceof QueryFailedException failed) {
            final List<QueryFrame> ownerFrames = failed.frames();
            final int start = running.owner().basePosition + running.index;
            final List<QueryFrame> suffix = start >= 0 && start < ownerFrames.size()
                    ? ownerFrames.subList(start, ownerFrames.size())
                    : ownerFrames;
            final List<QueryFrame> waiterFrames = task.frames();
            final ArrayList<QueryFrame> combined = new ArrayList<>(waiterFrames.size() + suffix.size());
            combined.addAll(waiterFrames);
            combined.addAll(suffix);
            throw QueryFailedException.of(combined, Objects.requireNonNull(failed.getCause(), "failure cause"));
        }
        if (terminal instanceof CancelledException) {
            task.token.checkCancelled();
            return;
        }
        if (terminal instanceof YieldSignal
                || terminal instanceof CycleSignal
                || terminal instanceof DirtySignal
                || terminal instanceof QueryCycleException
                || terminal instanceof QueryDepthException) {
            return;
        }
        rethrow(terminal);
    }

    /**
     * Converts cross-task retry exhaustion to the public cycle failure of the observed chain.
     *
     * @param signal the yield that exceeded the configured retry count
     * @return the public stackless cycle exception
     */
    @NotNull
    QueryCycleException yieldLimit(@NotNull final YieldSignal signal) {
        final QueryCycle cycle = QueryCycle.of(describe(signal.chain));
        this.cycles.incrementAndGet();
        if (this.listeners.active()) {
            this.listeners.cycle(cycle, signal.chain[0].definition().cycleStrategy());
        }
        return QueryCycleException.ofCycle(cycle, describe(signal.detector));
    }

    /**
     * Describes shared cycle frames outside the wait-graph lock.
     *
     * @param frames the ordered engine frames
     * @return an immutable public frame list
     */
    @NotNull
    private static List<QueryFrame> describe(@NotNull final CycleFrame[] frames) {
        final ArrayList<QueryFrame> result = new ArrayList<>(frames.length);
        for (final CycleFrame frame : frames) {
            result.add(frame.description());
        }
        return List.copyOf(result);
    }

    /**
     * Publishes one terminal claim transition and signals only waiters of that claim.
     *
     * <p>The terminal outcome is written before the volatile slot transition. The owner then reports the release point
     * before the wait graph reads the volatile waiter flag and signals a condition when needed.
     *
     * @param slot the claimed query slot
     * @param running the exact owner claim
     * @param newState the published memo or hold claim, or {@code null} for empty
     * @param terminal the terminal failure handed to waiters, or {@code null}
     */
    private void release(@NotNull final QuerySlot slot, @NotNull final Running running,
                         @Nullable final Object newState, @Nullable final Throwable terminal) {
        running.terminal(terminal);
        slot.setVolatile(newState);
        this.reached(ScheduleHook.Point.RELEASED, slot.key);
        this.waitGraph.released(running);
    }

    /**
     * Publishes one terminal loader transition and signals only waiters of that claim.
     *
     * @param slot the claimed input slot
     * @param claim the exact loader claim
     * @param newState the loaded or restored input state
     * @param terminal the loader failure handed to waiters, or {@code null}
     */
    private void release(@NotNull final InputSlot slot, @NotNull final LoadClaim claim,
                         @NotNull final InputState newState, @Nullable final Throwable terminal) {
        claim.terminal(terminal);
        slot.setVolatile(newState);
        this.reached(ScheduleHook.Point.RELEASED, slot.key);
        this.waitGraph.released(claim);
    }

    /**
     * Atomically transfers one held claim and wakes waiters of the replaced identity.
     *
     * @param slot the held slot
     * @param expected the exact current hold claim
     * @param replacement the new hold claim
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the exact expected hold is no longer current
     */
    void transfer(@NotNull final QuerySlot slot, @NotNull final Running expected,
                  @NotNull final Running replacement) {
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(replacement, "replacement");
        if (!slot.compareAndSet(expected, replacement)) {
            throw new IllegalStateException("a cycle hold changed during transfer");
        }
        if (expected.hold() == null) {
            expected.owner().unregisterClaim(Objects.requireNonNull(expected.entry, "claim entry"));
        }
        this.reached(ScheduleHook.Point.RELEASED, slot.key);
        this.waitGraph.released(expected);
    }

    /**
     * Implements shared fixpoint-loop merge transfer for incremental slots and claims.
     *
     * @param slot the held slot being transferred
     * @param expected the exact current hold claim
     * @param transferred the restamped hold owned by the target loop
     * @throws IllegalStateException if {@code expected} is no longer the slot state
     */
    private void transferHold(@NotNull final ClaimSlot slot, @NotNull final Claim<?> expected,
                              @NotNull final ProvisionalHold transferred) {
        final ExecutionFrame owner = (ExecutionFrame) transferred.loop.owner;
        final Running old = (Running) expected;
        final Running replacement = new Running(
                owner.task, old.previous, owner.index, owner, transferred);
        this.transfer((QuerySlot) slot, old, replacement);
    }

    /**
     * Converts an unexpected provider throwable while its active frame list is intact.
     *
     * @param frame the failing provider frame
     * @param failure the callback or completion failure
     * @return the shared failure signal or a new provider-failure wrapper
     */
    @NotNull
    private Throwable convert(@NotNull final ExecutionFrame frame, @NotNull final Throwable failure) {
        if (failure instanceof Error
                || failure instanceof YieldSignal
                || failure instanceof CycleSignal
                || failure instanceof DirtySignal
                || failure instanceof ControlException
                || failure instanceof FatalDiagnosticException
                || failure instanceof QueryException) {
            return failure;
        }
        return QueryFailedException.of(failureFrames(frame.task), failure);
    }

    /**
     * Captures failure frames without allowing an optional description callback to mask the provider failure.
     *
     * <p>A description remains observable through {@link QueryDef#describe(Object)}. Failure conversion instead uses a
     * bounded name-only frame when that callback throws, so it can always release every active claim.
     *
     * @param task the task whose active entries form the failure chain
     * @return an immutable outermost-first failure-frame list
     */
    @NotNull
    private static List<QueryFrame> failureFrames(@NotNull final QueryTask task) {
        final ActiveEntry[] entries = task.entries();
        final ArrayList<QueryFrame> frames = new ArrayList<>(entries.length);
        for (final ActiveEntry entry : entries) {
            try {
                frames.add(entry.description());
            } catch (final RuntimeException ignored) {
                frames.add(new QueryFrame(entry.definition(), entry.key(), entry.definition().name() + "(?)"));
            }
        }
        return List.copyOf(frames);
    }

    /**
     * Reverts verification entries still active at or below one root index.
     *
     * @param task the task being unwound
     * @param rootIndex the local index of the deep-verification root
     * @param terminal the signal handed to waiters of reverted entries
     */
    private void revertVerificationEntries(@NotNull final QueryTask task, final int rootIndex,
                                           @NotNull final Throwable terminal) {
        while (task.size() > rootIndex) {
            final ActiveEntry active = Objects.requireNonNull(task.top(), "active entry");
            if (!(active instanceof VerifyEntry entry)) {
                break;
            }
            if (entry.slot.state() == entry.claim) {
                this.release(entry.slot, entry.claim, entry.memo, terminal);
            }
            task.unregisterClaim(entry);
            task.pop(entry);
        }
    }

    /**
     * Releases every claim a task retained after an error or incomplete unwinding.
     *
     * @param task the task whose claims are swept innermost first
     */
    void revertResidualClaims(@NotNull final QueryTask task) {
        for (int index = task.size() - 1; index >= 0; index--) {
            final ActiveEntry entry = task.entry(index);
            if (entry instanceof ExecutionFrame frame) {
                this.resolveOwnedCycles(frame, null);
            }
        }
        final List<ActiveEntry> claims = task.claims();
        for (int index = claims.size() - 1; index >= 0; index--) {
            final ActiveEntry entry = claims.get(index);
            if (entry.slot.state() == entry.claim) {
                this.release(entry.slot, entry.claim, entry.claim.previous, null);
            }
            task.unregisterClaim(entry);
        }
        while (task.top() != null) {
            final ActiveEntry entry = Objects.requireNonNull(task.top(), "active entry");
            if (entry instanceof ExecutionFrame frame) {
                frame.deactivate();
            }
            task.pop(entry);
        }
    }

    /**
     * Applies configured LRU and age maintenance while writer exclusivity excludes readers.
     *
     * <p>LRU bounds retained values after every successful update callback. Sweeping runs only when the revision
     * advanced and removes query-slot metadata older than the configured threshold. Input slots are retained until
     * explicit input operations replace their state.
     *
     * @param revision the installed current revision
     * @param advanced whether input changes advanced the revision
     * @return positive per-definition value-drop counts in ascending definition order
     */
    @NotNull
    List<MaintenanceEviction> maintain(final long revision, final boolean advanced) {
        final IdentityHashMap<QueryDef<?, ?>, Integer> counts = new IdentityHashMap<>();
        long dropped = 0L;
        for (int registration = 0; registration < this.lruQueries.length; registration++) {
            final QueryDef<?, ?> query = this.lruQueries[registration];
            final int capacity = this.lruCapacities[registration];
            final ConcurrentHashMap<Object, QuerySlot>[] tables = this.queryTables;
            if (query.index() >= tables.length) {
                continue;
            }
            final ConcurrentHashMap<Object, QuerySlot> table = tables[query.index()];
            if (table == null || table.mappingCount() <= capacity) {
                continue;
            }
            final ArrayList<MemoCandidate> candidates = new ArrayList<>();
            for (final QuerySlot slot : table.values()) {
                final Object state = slot.state();
                if (state instanceof Memo memo && !memo.evicted()) {
                    candidates.add(new MemoCandidate(slot, memo));
                }
            }
            if (candidates.size() <= capacity) {
                continue;
            }
            candidates.sort((left, right) -> {
                final int revisionOrder = Long.compare(left.memo().verifiedAt(), right.memo().verifiedAt());
                return revisionOrder != 0
                        ? revisionOrder
                        : Long.compare(left.slot().sequence, right.slot().sequence);
            });
            final int toEvict = candidates.size() - capacity;
            for (int index = 0; index < toEvict; index++) {
                final MemoCandidate candidate = candidates.get(index);
                if (candidate.slot().state() == candidate.memo()) {
                    candidate.slot().setVolatile(candidate.memo().evict());
                    dropped++;
                    addEviction(counts, query);
                }
            }
        }

        if (this.sweepAfter > 0 && advanced) {
            final long threshold = revision - this.sweepAfter;
            final ConcurrentHashMap<Object, QuerySlot>[] tables = this.queryTables;
            for (final ConcurrentHashMap<Object, QuerySlot> table : tables) {
                if (table == null) {
                    continue;
                }
                for (final QuerySlot slot : table.values()) {
                    final Object state = slot.state();
                    if (state == null) {
                        table.remove(slot.key, slot);
                    } else if (state instanceof Memo memo && memo.verifiedAt() < threshold) {
                        if (!memo.evicted()) {
                            dropped++;
                            addEviction(counts, slot.query());
                        }
                        slot.setVolatile(null);
                        table.remove(slot.key, slot);
                    }
                }
            }
        }

        if (dropped > 0L) {
            this.liveMemos.addAndGet(-dropped);
            this.evictions.addAndGet(dropped);
        }
        final ArrayList<MaintenanceEviction> result = new ArrayList<>(counts.size());
        for (final Map.Entry<QueryDef<?, ?>, Integer> entry : counts.entrySet()) {
            result.add(new MaintenanceEviction(entry.getKey(), entry.getValue()));
        }
        result.sort((left, right) -> Integer.compare(left.query().index(), right.query().index()));
        return List.copyOf(result);
    }

    /**
     * Adds one dropped value to an identity-addressed per-definition count.
     *
     * @param counts the mutable maintenance count table
     * @param query the definition whose value was dropped
     */
    private static void addEviction(@NotNull final IdentityHashMap<QueryDef<?, ?>, Integer> counts,
                                    @NotNull final QueryDef<?, ?> query) {
        counts.put(query, counts.getOrDefault(query, 0) + 1);
    }

    /**
     * Applies a sealed deterministic input buffer and returns packed change metadata.
     *
     * <p>The high half is the changed-pair count and the low half is the maximum old durability whose version must be
     * bumped. Callers hold the writer gate with no snapshots open. Table lookup and value equivalence complete before
     * any slot state changes, so a user-supplied key or equivalence failure leaves every input value unchanged.
     *
     * @param writer the sealed input buffer
     * @param revision the revision assigned to changed cells
     * @return packed changed count and maximum old durability
     * @throws IllegalStateException if a loader claim survives snapshot closure
     */
    long applyInputs(@NotNull final BufferedInputWriter writer, final long revision) {
        final List<Map.Entry<InputKey, PendingInput>> pending = List.copyOf(writer.pending().entrySet());
        final InputSlot[] slots = new InputSlot[pending.size()];
        for (int index = 0; index < pending.size(); index++) {
            final InputKey key = pending.get(index).getKey();
            slots[index] = this.inputSlot(key.input(), key.key());
        }

        final InputState[] nextStates = new InputState[pending.size()];
        int changed = 0;
        int maxOld = Durability.LOW.ordinal();
        for (int index = 0; index < pending.size(); index++) {
            final Map.Entry<InputKey, PendingInput> entry = pending.get(index);
            final InputKey key = entry.getKey();
            final PendingInput pendingInput = entry.getValue();
            final Object state = slots[index].state();
            if (!(state instanceof InputState old)) {
                throw new IllegalStateException("an input loader remained active after all snapshots closed");
            }
            if (pendingInput.value() == null) {
                if (key.input().loader() != null) {
                    if (old.value() != null || old.loaded() || old.failedLoad()) {
                        nextStates[index] = new InputState(
                                null, revision, Durability.LOW.ordinal(), false, false);
                        changed++;
                        maxOld = Math.max(maxOld, old.durability());
                    }
                } else if (old.value() != null) {
                    nextStates[index] = new InputState(
                            null, revision, Durability.LOW.ordinal(), false, false);
                    changed++;
                    maxOld = Math.max(maxOld, old.durability());
                }
            } else if (old.value() == null
                    || !equivalent(key.input(), old.value(), pendingInput.value())
                    || old.durability() != pendingInput.durability()) {
                nextStates[index] = new InputState(
                        pendingInput.value(), revision, pendingInput.durability(), false, false);
                changed++;
                maxOld = Math.max(maxOld,
                        old.value() == null && !old.loaded() ? Durability.LOW.ordinal() : old.durability());
            }
        }
        for (int index = 0; index < nextStates.length; index++) {
            final InputState next = nextStates[index];
            if (next != null) {
                slots[index].setVolatile(next);
            }
        }
        return (long) changed << 32 | (maxOld & 0xffff_ffffL);
    }

    /**
     * Writes a point-in-time graph view through the isolated deterministic renderer.
     *
     * @param out the destination
     * @param revision the revision observed before rendering began
     * @throws NullPointerException if {@code out} is {@code null}
     * @throws IOException if {@code out} throws
     */
    void dumpGraph(@NotNull final Appendable out, final long revision) throws IOException {
        GraphDump.write(Objects.requireNonNull(out, "out"), revision, this.queryTables);
    }

    /**
     * Returns an immutable snapshot of every atomic counter.
     *
     * @return the current engine statistics
     */
    @NotNull
    QueryStatistics statistics() {
        return QueryStatistics.builder()
                .executions(this.executions.get())
                .memoHits(this.memoHits.get())
                .shallowVerifications(this.shallowVerifications.get())
                .deepVerifications(this.deepVerifications.get())
                .backdates(this.backdates.get())
                .cycles(this.cycles.get())
                .cancellations(this.cancellations.get())
                .liveMemos(this.liveMemos.get())
                .evictions(this.evictions.get())
                .build();
    }

    /**
     * Returns the current live-memo count for bounded engine summaries.
     *
     * @return the non-negative retained memo count
     */
    long liveMemos() {
        return this.liveMemos.get();
    }

    /**
     * Drops all query and input tables after the writer gate reaches terminal closure.
     */
    void clear() {
        synchronized (this.tableLock) {
            this.queryTables = emptyTables();
            this.inputTables = emptyTables();
            this.liveMemos.set(0L);
        }
    }

    /**
     * Inspects one query slot without creating it.
     *
     * @param query the query definition
     * @param key the structural key
     * @return literal slot and memo metadata
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    MemoInfo inspect(@NotNull final QueryDef<?, ?> query, @NotNull final Object key) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(key, "key");
        final ConcurrentHashMap<Object, QuerySlot>[] tables = this.queryTables;
        if (query.index() >= tables.length || tables[query.index()] == null) {
            return new MemoInfo("EMPTY", 0L, 0L, 0, 0);
        }
        final QuerySlot slot = tables[query.index()].get(key);
        if (slot == null || slot.state() == null) {
            return new MemoInfo("EMPTY", 0L, 0L, 0, 0);
        }
        final Object state = slot.state();
        if (state instanceof Memo memo) {
            final String status = memo.evicted() ? "EVICTED" : "MEMO";
            return new MemoInfo(status, memo.changedAt, memo.verifiedAt(), memo.durability, memo.deps.length);
        }
        final Memo previous = ((Running) state).previous;
        return previous == null
                ? new MemoInfo("RUNNING", 0L, 0L, 0, 0)
                : new MemoInfo("RUNNING", previous.changedAt, previous.verifiedAt(), previous.durability,
                        previous.deps.length);
    }

    /**
     * Returns the retained slot count for one query definition without creating a table.
     *
     * @param query the query definition
     * @return the non-negative approximate table size, exact while no reads or updates run
     */
    long querySlotCount(@NotNull final QueryDef<?, ?> query) {
        final ConcurrentHashMap<Object, QuerySlot>[] tables = this.queryTables;
        if (query.index() >= tables.length || tables[query.index()] == null) {
            return 0L;
        }
        return tables[query.index()].mappingCount();
    }

    /**
     * Inspects one input slot without creating it.
     *
     * @param input the input definition
     * @param key the structural key
     * @return literal input state metadata
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    InputInfo inspectInput(@NotNull final InputDef<?, ?> input, @NotNull final Object key) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(key, "key");
        final ConcurrentHashMap<Object, InputSlot>[] tables = this.inputTables;
        if (input.index() >= tables.length || tables[input.index()] == null) {
            final String status = input.loader() == null ? "ABSENT" : "UNLOADED";
            return new InputInfo(status, 0L, 0);
        }
        final InputSlot slot = tables[input.index()].get(key);
        if (slot == null) {
            final String status = input.loader() == null ? "ABSENT" : "UNLOADED";
            return new InputInfo(status, 0L, 0);
        }
        return inputInfo(slot, slot.state());
    }

    /**
     * Converts one observed input-slot state to literal metadata.
     *
     * @param slot the owning input slot
     * @param state the exact observed state
     * @return literal input state metadata
     */
    @NotNull
    static InputInfo inputInfo(@NotNull final InputSlot slot, @NotNull final Object state) {
        if (state instanceof LoadClaim) {
            return new InputInfo("LOADING", 0L, 0);
        }
        final InputState inputState = (InputState) state;
        final String status;
        if (inputState.value() != null && !inputState.loaded()) {
            status = "SET";
        } else if (inputState.value() != null) {
            status = "LOADED";
        } else if (inputState.loaded()) {
            status = "LOADED_ABSENT";
        } else if (slot.input().loader() != null) {
            status = "UNLOADED";
        } else {
            status = "ABSENT";
        }
        return new InputInfo(status, inputState.changedAt(), inputState.durability());
    }

    /**
     * Returns or creates one query slot through a dense-index table.
     *
     * @param query the owning query definition
     * @param key the validated structural key
     * @return the stable per-pair slot
     */
    @NotNull
    QuerySlot querySlot(@NotNull final QueryDef<?, ?> query, @NotNull final Object key) {
        final ConcurrentHashMap<Object, QuerySlot> table = this.queryTable(query.index());
        QuerySlot slot = table.get(key);
        if (slot == null) {
            final QuerySlot candidate = new QuerySlot(query, key, this.slotSequence.getAndIncrement());
            final QuerySlot previous = table.putIfAbsent(key, candidate);
            slot = previous == null ? candidate : previous;
        }
        return slot;
    }

    /**
     * Returns or creates one input slot through a dense-index table.
     *
     * @param input the owning input definition
     * @param key the validated structural key
     * @return the stable per-pair slot
     */
    @NotNull
    private InputSlot inputSlot(@NotNull final InputDef<?, ?> input, @NotNull final Object key) {
        final ConcurrentHashMap<Object, InputSlot> table = this.inputTable(input.index());
        InputSlot slot = table.get(key);
        if (slot == null) {
            final InputSlot candidate = new InputSlot(input, key);
            final InputSlot previous = table.putIfAbsent(key, candidate);
            slot = previous == null ? candidate : previous;
        }
        return slot;
    }

    /**
     * Returns or installs a query table at one dense definition index.
     *
     * @param index the non-negative query index
     * @return the per-definition concurrent table
     */
    @NotNull
    private ConcurrentHashMap<Object, QuerySlot> queryTable(final int index) {
        final ConcurrentHashMap<Object, QuerySlot>[] snapshot = this.queryTables;
        if (index < snapshot.length && snapshot[index] != null) {
            return snapshot[index];
        }
        synchronized (this.tableLock) {
            final ConcurrentHashMap<Object, QuerySlot>[] current = this.queryTables;
            if (index < current.length && current[index] != null) {
                return current[index];
            }
            final ConcurrentHashMap<Object, QuerySlot>[] copy =
                    Arrays.copyOf(current, Math.max(current.length, index + 1));
            copy[index] = new ConcurrentHashMap<>();
            this.queryTables = copy;
            return copy[index];
        }
    }

    /**
     * Returns or installs an input table at one dense definition index.
     *
     * @param index the non-negative input index
     * @return the per-definition concurrent table
     */
    @NotNull
    private ConcurrentHashMap<Object, InputSlot> inputTable(final int index) {
        final ConcurrentHashMap<Object, InputSlot>[] snapshot = this.inputTables;
        if (index < snapshot.length && snapshot[index] != null) {
            return snapshot[index];
        }
        synchronized (this.tableLock) {
            final ConcurrentHashMap<Object, InputSlot>[] current = this.inputTables;
            if (index < current.length && current[index] != null) {
                return current[index];
            }
            final ConcurrentHashMap<Object, InputSlot>[] copy =
                    Arrays.copyOf(current, Math.max(current.length, index + 1));
            copy[index] = new ConcurrentHashMap<>();
            this.inputTables = copy;
            return copy[index];
        }
    }

    /**
     * Notifies listeners of memo reuse without allocating a frame when none remain enabled.
     *
     * @param slot the reused query slot
     * @param deep whether dependency traversal proved reuse
     */
    private void notifyReused(@NotNull final QuerySlot slot, final boolean deep) {
        if (this.listeners.active()) {
            final QueryDef<Object, ?> query = castQuery(slot.query());
            this.listeners.reused(new QueryFrame(query, slot.key, query.describe(slot.key)), deep);
        }
    }

    /**
     * Builds an immutable public cycle from ordered internal participants.
     *
     * @param participants the non-empty head-first participant list
     * @return the immutable cycle description
     */
    @NotNull
    private static QueryCycle buildCycle(@NotNull final List<ActiveEntry> participants) {
        final ArrayList<QueryFrame> descriptions = new ArrayList<>(participants.size());
        for (final ActiveEntry participant : participants) {
            descriptions.add(participant.description());
        }
        return QueryCycle.of(descriptions);
    }

    /**
     * Builds the head-to-current active entry sequence across a task ancestor chain.
     *
     * @param current the task whose read closed the cycle
     * @param owner the task owning the re-entered claim
     * @param headIndex the owner's first participating entry
     * @return immutable participant entries in cycle order
     * @throws IllegalStateException if {@code owner} is not an ancestor or the current task
     */
    @NotNull
    private static List<ActiveEntry> participants(@NotNull final QueryTask current,
                                                  @NotNull final QueryTask owner,
                                                  final int headIndex) {
        final ArrayList<QueryTask> reverse = new ArrayList<>();
        QueryTask cursor = current;
        while (cursor != owner) {
            reverse.add(cursor);
            cursor = cursor.parent;
            if (cursor == null) {
                throw new IllegalStateException(
                        "a running query slot is owned outside the reading task's ancestor chain");
            }
        }
        final ArrayList<ActiveEntry> result = new ArrayList<>();
        for (int index = headIndex; index < owner.size(); index++) {
            result.add(owner.entry(index));
        }
        for (int taskIndex = reverse.size() - 1; taskIndex >= 0; taskIndex--) {
            final QueryTask task = reverse.get(taskIndex);
            for (int index = 0; index < task.size(); index++) {
                result.add(task.entry(index));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Reports whether one task is on another task's parent chain.
     *
     * @param owner the candidate ancestor
     * @param current the current task
     * @return {@code true} when {@code owner} is a strict ancestor
     */
    private static boolean isAncestor(@NotNull final QueryTask owner, @NotNull final QueryTask current) {
        QueryTask cursor = current.parent;
        while (cursor != null) {
            if (cursor == owner) {
                return true;
            }
            cursor = cursor.parent;
        }
        return false;
    }

    /**
     * Invokes an erased query provider whose key pairing was established by its slot table.
     *
     * @param frame the active provider frame
     * @return the provider result, possibly {@code null} for contract validation
     */
    @Nullable
    private Object invoke(@NotNull final ExecutionFrame frame) {
        final Object previous = this.providerOnThread.get();
        this.providerOnThread.set(frame);
        try {
            final QueryDef<Object, Object> query = castQuery(frame.slot.query());
            return query.function().compute(frame, frame.slot.key);
        } finally {
            this.restoreProviderMarker(previous);
        }
    }

    /**
     * Invokes an input loader under the same-thread root re-entrancy marker.
     *
     * @param <K> the input key type
     * @param <V> the input value type
     * @param loader the loader paired with the input definition
     * @param key the structural input key
     * @param claim the input slot claim used as the marker
     * @return the loaded value, or {@code null} for absence
     */
    @Nullable
    private <K, V> V invokeLoader(@NotNull final InputLoader<K, V> loader, @NotNull final K key,
                                  @NotNull final LoadClaim claim) {
        final Object previous = this.providerOnThread.get();
        this.providerOnThread.set(claim);
        try {
            return loader.load(key);
        } finally {
            this.restoreProviderMarker(previous);
        }
    }

    /**
     * Returns the configured durability for one loader-backed definition.
     *
     * @param input the identity-addressed definition
     * @return its override or {@link Durability#LOW}
     */
    @NotNull
    private Durability loaderDurability(@NotNull final InputDef<?, ?> input) {
        return this.loaderDurabilities.getOrDefault(input, Durability.LOW);
    }

    /**
     * Restores a nested provider marker without retaining an empty thread-local entry.
     *
     * @param previous the marker visible before the callback, or {@code null}
     */
    private void restoreProviderMarker(@Nullable final Object previous) {
        if (previous == null) {
            this.providerOnThread.remove();
        } else {
            this.providerOnThread.set(previous);
        }
    }

    /**
     * Applies one query's configured incremental equivalence relation after type-erased table lookup.
     *
     * @param query the erased definition
     * @param previous the prior value
     * @param next the new value
     * @return whether early cutoff is permitted by the definition
     */
    private static boolean equivalent(@NotNull final QueryDef<?, ?> query,
                                      @NotNull final Object previous,
                                      @NotNull final Object next) {
        final QueryDef<Object, Object> typed = castQuery(query);
        return typed.equivalent(previous, next);
    }

    /**
     * Applies one input's configured equivalence relation after type-erased table lookup.
     *
     * @param input the erased definition
     * @param previous the prior value
     * @param next the new value
     * @return whether both values are equivalent
     */
    private static boolean equivalent(@NotNull final InputDef<?, ?> input,
                                      @NotNull final Object previous,
                                      @NotNull final Object next) {
        final InputDef<Object, Object> typed = castInput(input);
        return typed.equivalent(previous, next);
    }

    /**
     * Casts a definition whose table maintains the key/value pairing.
     *
     * @param <K> the erased key type
     * @param <V> the erased value type
     * @param query the definition to cast
     * @return the same definition with table-proven types
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <K, V> QueryDef<K, V> castQuery(@NotNull final QueryDef<?, ?> query) {
        return (QueryDef<K, V>) query;
    }

    /**
     * Casts an input definition whose table maintains the key/value pairing.
     *
     * @param <K> the erased key type
     * @param <V> the erased value type
     * @param input the definition to cast
     * @return the same definition with table-proven types
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <K, V> InputDef<K, V> castInput(@NotNull final InputDef<?, ?> input) {
        return (InputDef<K, V>) input;
    }

    /**
     * Rejects arrays as top-level structural keys.
     *
     * @param key the non-null key
     * @param kind {@code "query"} or {@code "input"}
     * @throws IllegalArgumentException if {@code key} is an array
     */
    static void requireNonArrayKey(@NotNull final Object key, @NotNull final String kind) {
        if (key.getClass().isArray()) {
            final String article = "input".equals(kind) ? "an" : "a";
            throw new IllegalArgumentException(article + " " + kind + " key must not be an array: "
                    + key.getClass().getTypeName());
        }
    }

    /**
     * Creates an empty generic table array without exposing an unchecked cast to callers.
     *
     * @param <S> the slot value type
     * @return a shared-shape empty array
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <S> ConcurrentHashMap<Object, S>[] emptyTables() {
        return (ConcurrentHashMap<Object, S>[]) new ConcurrentHashMap<?, ?>[0];
    }

    /**
     * Carries one positive maintenance count to listener dispatch.
     *
     * @param query the definition whose values were dropped
     * @param count the positive value count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record MaintenanceEviction(@NotNull QueryDef<?, ?> query, int count) {

        /**
         * Validates the listener payload.
         *
         * @throws NullPointerException if {@code query} is {@code null}
         * @throws IllegalArgumentException if {@code count} is not positive
         */
        @SuppressWarnings("RequireJavadocComplete")
        MaintenanceEviction {
            Objects.requireNonNull(query, "query");
            if (count < 1) {
                throw new IllegalArgumentException("maintenance eviction count must be positive: " + count);
            }
        }
    }

    /**
     * Associates one live memo with its slot while LRU victims are ordered.
     *
     * @param slot the retained query slot
     * @param memo the exact observed live memo
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MemoCandidate(@NotNull QuerySlot slot, @NotNull Memo memo) {

        /**
         * Validates non-null candidate components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private MemoCandidate {
            Objects.requireNonNull(slot, "slot");
            Objects.requireNonNull(memo, "memo");
        }
    }

    /**
     * Associates one fallback participant payload with the exact claim that retains it.
     *
     * @param slot the held participant slot
     * @param running the exact hold claim
     * @param hold the selected fallback payload
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FallbackClaim(@NotNull QuerySlot slot, @NotNull Running running,
                                 @NotNull FallbackHold hold) {

        /**
         * Validates non-null claim components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private FallbackClaim {
            Objects.requireNonNull(slot, "slot");
            Objects.requireNonNull(running, "running");
            Objects.requireNonNull(hold, "hold");
        }
    }

    /**
     * Rethrows an unchecked failure unchanged.
     *
     * @param failure the terminal failure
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
        throw new AssertionError("query callbacks cannot throw checked exceptions", failure);
    }
}
