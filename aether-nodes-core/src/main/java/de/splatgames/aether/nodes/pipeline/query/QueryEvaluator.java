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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.ControlException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.FatalDiagnosticException;
import de.splatgames.aether.nodes.pipeline.fork.ForkCancellation;
import de.splatgames.aether.nodes.pipeline.fork.LinkedCancellation;
import de.splatgames.aether.nodes.pipeline.fork.TaskGroup;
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
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Evaluates memoized queries on demand for one fixed batch of inputs.
 *
 * <h2>Usage</h2>
 * Definitions are constants initialized with method references. Providers read dependencies only through their
 * context, normally allowing one execution per distinct definition-and-key pair; fixpoint recovery may re-invoke cycle
 * participants before publication:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=queryMemoization :
 * final QueryEvaluator evaluator = QueryEvaluator.create();
 * final int value = evaluator.get(FIB, 10);
 * return value;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle and defaults</h2>
 * A builder creates an independent evaluator. Any number of root reads may run from any threads, concurrently or
 * serially, after which the evaluator is simply discarded. There is no close operation, eviction or revision.
 * Successful memos remain for the evaluator's entire lifetime; a long-lived host uses an incremental engine when
 * bounded retention is required. Provider failures and cancellations are never memoized; cycles are memoized only as
 * fallback values or a converged fixpoint.
 *
 * <ul>
 *     <li>Cancellation defaults to {@link Cancellation#NONE}.</li>
 *     <li>Diagnostic policy defaults to {@link DiagnosticPolicy#DEFAULT}.</li>
 *     <li>Maximum query depth defaults to 128; see {@link Builder#maxDepth(int)}.</li>
 *     <li>No listener and no executor are configured by default.</li>
 * </ul>
 *
 * <h2>Inputs</h2>
 * Fixed values are copied from the reusable builder. Optional loaders memoize present values and absence.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=queryInputs :
 * final InputDef<String, String> source = InputDef.of("source");
 * final QueryEvaluator evaluator = QueryEvaluator.builder()
 *         .input(source, "main.cfg", "answer = 42")
 *         .build();
 * return evaluator.inputOrNull(source, "main.cfg");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * An evaluator is fully thread-safe once safely published. Any number of threads may call its root operations at once.
 * For each definition-and-key slot, at most one provider or loader executes at a time and at most one successful memo
 * is published during the evaluator's lifetime. Cycle-recovery holds remain exclusive running claims while retaining
 * provisional or pending fallback values, so repeated fixpoint executions do not weaken this guarantee. Other readers
 * park until that execution publishes or releases the slot; they do not spin or execute the same callback concurrently.
 *
 * <p>A waiter receives the published value or absence. Provider failure is handed over as a fresh
 * {@link QueryFailedException} with the waiting read's frames and the same cause instance. An input-loader throwable,
 * virtual-machine error or computation-wide failure is handed over unchanged. After owner cancellation or a
 * stack-dependent cycle or depth failure, an uncancelled waiter retries the slot under its own task.
 *
 * <p>Cycles spanning tasks are detected across query waits and fan-out joins. One side yields, waits for the contested
 * claim to release and retries from a fresh root task. Children of one fan-out can collide in this way as well, so a
 * root that has yielded eight times runs its fan-outs inline, in key order, from then on: its own children can no
 * longer wait for each other. A root accepts 64 yields, which only competing roots can use up; the next yield reports
 * the last observed cycle as {@link QueryCycleException}.
 *
 * <p>Same-thread calls from a provider or loader back into this evaluator are rejected with
 * {@link IllegalStateException}; providers read dependencies through {@link QueryContext} instead.
 * A callback must not hand work to another thread that calls a root operation on this evaluator and then wait for it:
 * the same-thread guard cannot detect that misuse, which can deadlock on a slot claimed by the blocked callback.
 * Providers, loaders, query-description functions and listeners may run concurrently and must safely access any state
 * they capture.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=queryConcurrent :
 * try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
 *     final QueryEvaluator evaluator = QueryEvaluator.builder().executor(executor).build();
 *     final Future<Integer> other = executor.submit(() -> evaluator.get(PARSE_FILE, "b.cfg"));
 *     final int own = evaluator.get(PARSE_FILE, "a.cfg");
 *     return own + other.get();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Performance</h2>
 * A memo hit performs one expected-constant-time map lookup and volatile read without taking the wait lock. A miss adds
 * one atomic slot claim plus provider cost. A contending reader takes the wait lock once to register and search the
 * waits-for graph, then parks. The evaluator retains one slot per distinct key and definition, so memory grows with all
 * keys reached. A fixpoint with at most {@code m} owner executions invokes each of its {@code p} reached participants
 * at most once per iteration, for {@code O(m * p)} provider invocations plus provider and dependency-read work.
 *
 * <p>The incremental engine's {@code de.splatgames.aether.nodes.query.QueryRuntime} mirrors this evaluator's fetch,
 * execution, fixpoint iteration, fallback recovery and cycle handling on its own slot state machine; both share the
 * scheduling and recovery types of {@code de.splatgames.aether.nodes.pipeline.query.engine}. A defect found in either
 * engine's logic is a defect in both, so change them together.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryDef
 * @see QueryContext
 */
public final class QueryEvaluator implements QueryEngine {

    /**
     * Default maximum active query depth.
     *
     * <p>Each active level nests one provider and about a dozen engine frames on the evaluating thread. With trivial
     * providers a chain overflows at roughly 400 to 500 levels on a platform thread with the default one-megabyte stack
     * and at about 200 on a virtual thread. 128 leaves room for provider code on a default platform stack, so a
     * {@link QueryDepthException} stops deep recursion before the stack does.
     */
    private static final int DEFAULT_MAX_DEPTH = 128;

    /**
     * Largest accepted maximum active query depth.
     */
    private static final int MAX_DEPTH = 100_000;

    /**
     * Private memo value representing a loaded or fixed absent input.
     */
    @NotNull
    private static final Object ABSENT = new Object();

    /**
     * Default interval between cancellation polls while a task is parked.
     */
    private static final long DEFAULT_WAIT_POLL_NANOS = 10_000_000L;

    /**
     * Default number of cross-task cycle yields accepted before the next yield fails.
     */
    private static final int DEFAULT_MAX_YIELDS = 64;

    /**
     * Largest package-private retry limit accepted by the deterministic test seam.
     */
    private static final int MAX_YIELDS = 1_000_000;

    /**
     * Message used for deterministic same-thread root re-entrancy rejection.
     */
    @NotNull
    private static final String REENTRANT_MESSAGE = "a query provider or input loader of this evaluator is running on "
            + "this thread; providers read through QueryContext.get and loaders must not call the evaluator";

    /**
     * Engine-wide cancellation token.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Policy copied into each lazily created provider collector.
     */
    @NotNull
    private final DiagnosticPolicy diagnosticPolicy;

    /**
     * Maximum active depth across a root and descendant task chain.
     */
    private final int maxDepth;

    /**
     * Caller-owned executor used for child fan-out, or {@code null} for inline execution.
     */
    @Nullable
    private final Executor executor;

    /**
     * Evaluator-local lock, waits-for graph and per-claim conditions.
     */
    @NotNull
    private final WaitGraph waitGraph;

    /**
     * Same-thread provider or loader marker used only to reject re-entrant root calls.
     */
    @NotNull
    @SuppressWarnings("ThreadLocalUsage") // The marker detects same-thread API misuse; query semantics use QueryTask.
    private final ThreadLocal<Object> providerOnThread = new ThreadLocal<>();

    /**
     * Maximum accepted yields before a root reports the next cross-task cycle.
     */
    private final int maxYields;

    /**
     * Optional package-local scheduling seam.
     */
    @Nullable
    private final ScheduleHook hook;

    /**
     * Registered listeners in deterministic callback order.
     */
    @NotNull
    private final QueryListener[] listeners;

    /**
     * Atomic listener enablement flags; one means enabled.
     */
    @NotNull
    private final AtomicIntegerArray listenerEnabled;

    /**
     * Serializes copy-on-write table-array growth.
     */
    @NotNull
    private final Object tableLock = new Object();

    /**
     * Per-query-definition tables indexed by {@link QueryDef#index()}.
     */
    @NotNull
    private volatile ConcurrentHashMap<Object, Slot>[] queryTables;

    /**
     * Per-input-definition tables indexed by {@link InputDef#index()}.
     */
    @NotNull
    private volatile ConcurrentHashMap<Object, Slot>[] inputTables;

    /**
     * Cross-task cycle yields observed by root calls.
     */
    @NotNull
    private final AtomicLong yields = new AtomicLong();

    /**
     * Started provider invocations.
     */
    @NotNull
    private final AtomicLong executions = new AtomicLong();

    /**
     * Reads served from published query memos.
     */
    @NotNull
    private final AtomicLong memoHits = new AtomicLong();

    /**
     * Detected cycles.
     */
    @NotNull
    private final AtomicLong cycles = new AtomicLong();

    /**
     * Provider results discarded after cancellation.
     */
    @NotNull
    private final AtomicLong cancellations = new AtomicLong();

    /**
     * Published query memos retained by this evaluator.
     */
    @NotNull
    private final AtomicLong liveMemos = new AtomicLong();

    /**
     * Copies one reusable builder and publishes all seeded input memos.
     *
     * @param builder the builder to snapshot
     * @throws NullPointerException if {@code builder} is {@code null}
     * @throws IllegalStateException if validated input seeds contain a duplicate
     */
    @SuppressWarnings("unchecked") // Runtime arrays hold only maps with Object keys and Slot values.
    private QueryEvaluator(@NotNull final Builder builder) {
        this.cancellation = builder.cancellation;
        this.diagnosticPolicy = builder.diagnosticPolicy;
        this.maxDepth = builder.maxDepth;
        this.executor = builder.executor;
        this.maxYields = builder.maxYields;
        this.hook = builder.hook;
        this.waitGraph = new WaitGraph(builder.waitPollNanos, this.hook);
        this.listeners = builder.listeners.toArray(QueryListener[]::new);
        this.listenerEnabled = new AtomicIntegerArray(this.listeners.length);
        for (int index = 0; index < this.listeners.length; index++) {
            this.listenerEnabled.set(index, 1);
        }
        this.queryTables = (ConcurrentHashMap<Object, Slot>[]) new ConcurrentHashMap<?, ?>[0];
        this.inputTables = (ConcurrentHashMap<Object, Slot>[]) new ConcurrentHashMap<?, ?>[0];
        for (final Seed seed : builder.seeds) {
            final ConcurrentHashMap<Object, Slot> table = this.inputTable(seed.input.index());
            final Slot slot = new Slot(seed.input, seed.key);
            slot.state(new Memo(seed.value, Memo.EMPTY_DEPS, null, null));
            final Slot previous = table.putIfAbsent(seed.key, slot);
            if (previous != null) {
                throw new IllegalStateException("a validated input seed was duplicated while building");
            }
        }
    }

    /**
     * Creates an evaluator with the documented defaults and no fixed inputs.
     *
     * @return a new independent evaluator
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static QueryEvaluator create() {
        return builder().build();
    }

    /**
     * Starts a reusable evaluator builder with the documented defaults.
     *
     * @return a new reusable builder
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Computes or reads one root query, sharing an in-progress slot with concurrent readers.
     *
     * @param <K> the key type
     * @param <V> the result type
     * @param query the identity-addressed query definition
     * @param key the non-array structural key
     * @return the non-null query result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if called from a provider or input loader of this evaluator on the same thread
     * @throws de.splatgames.aether.nodes.control.CancelledException if the engine token is cancelled
     * @throws QueryException if a cycle cannot recover, a fixpoint exceeds its limit, depth is exceeded or a provider
     *         fails
     */
    @NotNull
    @Override
    public <K, V> V get(@NotNull final QueryDef<K, V> query, @NotNull final K key) {
        Objects.requireNonNull(query, "query");
        requireNonArrayKey(Objects.requireNonNull(key, "key"), "query");
        return this.runRoot(task -> this.fetch(task, query, key));
    }

    /**
     * Reads one optional root input, sharing an in-progress loader call with concurrent readers.
     *
     * @param <K> the key type
     * @param <V> the value type
     * @param input the identity-addressed input definition
     * @param key the non-array structural key
     * @return the fixed or loaded value, or {@code null} when absent
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if called from a provider or input loader of this evaluator on the same thread
     * @throws de.splatgames.aether.nodes.control.CancelledException if the engine token is cancelled
     */
    @Nullable
    @Override
    public <K, V> V inputOrNull(@NotNull final InputDef<K, V> input, @NotNull final K key) {
        Objects.requireNonNull(input, "input");
        requireNonArrayKey(Objects.requireNonNull(key, "key"), "input");
        return this.runRoot(task -> this.readInput(task, input, key));
    }

    /**
     * Computes a root if necessary and walks its transitive memo graph for one accumulator family.
     *
     * @param <K> the query key type
     * @param <V> the query result type
     * @param <T> the side-channel value type
     * @param query the root query definition
     * @param key the non-array root key
     * @param accumulator the selected side-channel family
     * @return an unmodifiable execution-ordered list
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if called from a provider or input loader of this evaluator on the same thread, or
     *         if the computed root lacks a memo
     * @throws de.splatgames.aether.nodes.control.CancelledException if the engine token is cancelled during the
     *         root read or walk
     * @throws QueryException if the root exceeds depth, its provider fails or its cycle cannot recover
     */
    @NotNull
    @Override
    public <K, V, T> List<T> accumulated(@NotNull final QueryDef<K, V> query,
                                         @NotNull final K key,
                                         @NotNull final Accumulator<T> accumulator) {
        Objects.requireNonNull(query, "query");
        requireNonArrayKey(Objects.requireNonNull(key, "key"), "query");
        Objects.requireNonNull(accumulator, "accumulator");
        return this.runRoot(task -> {
            this.fetch(task, query, key);
            final Slot slot = this.queryTable(query.index()).get(key);
            final Object state = slot == null ? null : slot.state();
            if (!(state instanceof Memo memo)) {
                throw new IllegalStateException("a completed query root has no published memo");
            }
            return AccumulatorWalk.walk(memo, accumulator, this.cancellation);
        });
    }

    /**
     * Returns the token shared by root tasks and accumulator walks.
     *
     * @return the configured token, or {@link Cancellation#NONE} by default
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public Cancellation cancellation() {
        return this.cancellation;
    }

    /**
     * Returns an immutable snapshot assembled from atomic counter reads.
     *
     * <p>During concurrent evaluation, individual counters may have been observed at different instants.
     *
     * @return a new statistics value independent of later work
     */
    @NotNull
    @Override
    public QueryStatistics statistics() {
        return QueryStatistics.builder()
                .executions(this.executions.get())
                .memoHits(this.memoHits.get())
                .shallowVerifications(0L)
                .deepVerifications(0L)
                .backdates(0L)
                .cycles(this.cycles.get())
                .cancellations(this.cancellations.get())
                .liveMemos(this.liveMemos.get())
                .evictions(0L)
                .build();
    }

    /**
     * Returns the number of used query-definition tables and published query memos.
     *
     * @return a bounded evaluator summary
     */
    @NotNull
    @Override
    public String toString() {
        int definitions = 0;
        for (final ConcurrentHashMap<Object, Slot> table : this.queryTables) {
            if (table != null) {
                definitions++;
            }
        }
        return "QueryEvaluator[definitions=" + definitions + ", memos=" + this.liveMemos.get() + "]";
    }

    /**
     * Returns the policy used to create a provider collector.
     *
     * @return the immutable configured diagnostic policy
     */
    @NotNull
    DiagnosticPolicy diagnosticPolicy() {
        return this.diagnosticPolicy;
    }

    /**
     * Returns the number of cross-task cycle yields observed by root calls.
     *
     * @return the monotonic yield count
     */
    long yields() {
        return this.yields.get();
    }

    /**
     * Returns the number of tasks currently registered as claim waiters.
     *
     * @return the point-in-time waiter count
     */
    int waitingTasks() {
        return this.waitGraph.waitingTasks();
    }

    /**
     * Fetches one query inside an already claimed root or child task.
     *
     * @param <K> the key type
     * @param <V> the result type
     * @param task the active task
     * @param query the query definition
     * @param key the structural key
     * @return the memoized or freshly computed value
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @SuppressWarnings("unchecked") // Each per-definition table is reachable only through its typed QueryDef.
    <K, V> V fetch(@NotNull final QueryTask task, @NotNull final QueryDef<K, V> query,
                   @NotNull final K key) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(query, "query");
        requireNonArrayKey(Objects.requireNonNull(key, "key"), "query");
        task.token.checkCancelled();
        final ConcurrentHashMap<Object, Slot> table = this.queryTable(query.index());
        Slot slot = table.get(key);
        if (slot == null) {
            final Slot candidate = new Slot(query, key);
            final Slot previous = table.putIfAbsent(key, candidate);
            slot = previous == null ? candidate : previous;
        }
        final ExecutionFrame parent = task.top();
        if (parent != null) {
            parent.addDependency(slot);
        }
        while (true) {
            final Object state = slot.state();
            if (state instanceof Memo memo) {
                this.memoHits.incrementAndGet();
                return (V) memo.value;
            }
            if (state == null) {
                final Object computed = this.claimAndExecute(task, slot, query, key, null, null);
                if (computed != null) {
                    return (V) computed;
                }
                continue;
            }
            final Running running = (Running) state;
            final boolean insider = running.owner() == task || isAncestor(running.owner(), task);
            final Hold hold = running.hold();
            if (hold != null && insider) {
                if (hold instanceof ProvisionalHold provisional && provisional.current()) {
                    this.markDependent(task, (ExecutionFrame) provisional.loop.owner);
                    return (V) ((Memo) provisional.memo).value;
                }
                final FixpointLoop takenOverFrom = hold instanceof ProvisionalHold provisional
                        ? provisional.loop
                        : null;
                final Object computed = this.claimAndExecute(task, slot, query, key, running, takenOverFrom);
                if (computed != null) {
                    return (V) computed;
                }
                continue;
            }
            if (hold == null && insider) {
                return (V) this.handleCycle(task, running);
            }
            this.waitGraph.await(task, slot, running);
            this.afterWait(task, slot, running);
        }
    }

    /**
     * Claims an empty or held slot and executes its provider, sharing one path for misses and stale take-overs.
     *
     * <p>A failed compare-and-set returns {@code null} so the caller re-reads the slot. Replacing a hold wakes waiters
     * of the superseded claim after the volatile transition, without assigning it a terminal failure.
     *
     * @param task the task executing the provider
     * @param slot the query slot to claim
     * @param query the erased query definition
     * @param key the erased structural key
     * @param expected the empty marker {@code null} or exact hold claim being replaced
     * @param takenOverFrom the loop whose stale provisional value was replaced, or {@code null}
     * @return the non-null provider result, or {@code null} when another task won the claim
     */
    @Nullable
    private Object claimAndExecute(@NotNull final QueryTask task,
                                   @NotNull final Slot slot,
                                   @NotNull final QueryDef<?, ?> query,
                                   @NotNull final Object key,
                                   @Nullable final Running expected,
                                   @Nullable final FixpointLoop takenOverFrom) {
        if (task.depth() == this.maxDepth) {
            throw QueryDepthException.of(task.frames(), this.maxDepth);
        }
        final ExecutionFrame frame = new ExecutionFrame(
                this, task, slot, query, key, task.size());
        frame.takenOverFrom = takenOverFrom;
        if (takenOverFrom != null) {
            frame.replacedProvisionalClaim = expected;
        }
        final Running claim = new Running(task, frame);
        if (!slot.compareAndSet(expected, claim)) {
            return null;
        }
        frame.claim = claim;
        task.registerClaim(frame);
        if (expected != null) {
            this.reached(ScheduleHook.Point.RELEASED, slot.key);
            this.waitGraph.released(expected);
        }
        try {
            return this.execute(frame, claim);
        } catch (final Throwable failure) {
            if (failure instanceof Error) {
                this.revertResidualTaskClaims(task, failure);
            } else if (slot.state() == claim) {
                try {
                    this.release(slot, claim, null, failure);
                } finally {
                    frame.invalidate();
                }
            }
            rethrow(failure);
            throw new AssertionError("unreachable");
        }
    }

    /**
     * Reverts every active claim of a task after an {@link Error} escapes normal frame cleanup.
     *
     * <p>Normal query failures unwind one frame at a time. An error can arrive when a deeply nested execution has too
     * little remaining stack to complete that cleanup, leaving a {@link Running} claim owned by an unreachable task.
     * This iterative recovery releases the still-current claims before propagation continues, so later roots never park
     * on the abandoned task.
     *
     * @param task the task retaining potentially unreleased frames
     * @param failure the terminal error published to waiters of released claims
     */
    private void revertResidualTaskClaims(@NotNull final QueryTask task, @NotNull final Throwable failure) {
        final List<ExecutionFrame> claims = task.claimedFrames();
        for (int index = claims.size() - 1; index >= 0; index--) {
            final ExecutionFrame frame = claims.get(index);
            final Running claim = frame.claim;
            if (claim != null && frame.slot.state() == claim) {
                this.release(frame.slot, claim, null, failure);
            } else if (claim != null) {
                task.unregisterClaim(frame, claim);
            }
        }
        while (task.top() != null) {
            final ExecutionFrame frame = Objects.requireNonNull(task.top(), "task frame");
            frame.invalidate();
            task.pop(frame);
        }
    }

    /**
     * Reads a required input inside an active task.
     *
     * @param <K> the key type
     * @param <V> the value type
     * @param task the active root or child task
     * @param input the input definition
     * @param key the structural key
     * @return the non-null input value
     * @throws NoSuchElementException if the input is absent
     */
    @NotNull
    <K, V> V readRequiredInput(@NotNull final QueryTask task, @NotNull final InputDef<K, V> input,
                               @NotNull final K key) {
        final V value = this.readInput(task, input, key);
        if (value == null) {
            throw new NoSuchElementException(
                    "no value for input \"" + input.name() + "\" and key " + key);
        }
        return value;
    }

    /**
     * Reads one optional input inside an active task and records it on an active provider frame.
     *
     * @param <K> the key type
     * @param <V> the value type
     * @param task the active root or child task
     * @param input the input definition
     * @param key the structural key
     * @return the fixed or loaded value, or {@code null} when absent
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if an input-loader slot is re-entered by its owning task or a descendant
     */
    @Nullable
    @SuppressWarnings({"unchecked", "ReferenceEquality"}) // Tables are typed; ABSENT is an identity sentinel.
    <K, V> V readInput(@NotNull final QueryTask task, @NotNull final InputDef<K, V> input,
                       @NotNull final K key) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(input, "input");
        requireNonArrayKey(Objects.requireNonNull(key, "key"), "input");
        task.token.checkCancelled();
        final ConcurrentHashMap<Object, Slot> table = this.inputTable(input.index());
        Slot slot = table.get(key);
        if (slot == null) {
            final Slot candidate = new Slot(input, key);
            final Slot previous = table.putIfAbsent(key, candidate);
            slot = previous == null ? candidate : previous;
        }
        final ExecutionFrame frame = task.top();
        if (frame != null) {
            frame.addDependency(slot);
        }
        while (true) {
            final Object state = slot.state();
            if (state instanceof Memo memo) {
                return memo.value == ABSENT ? null : (V) memo.value;
            }
            if (state == null) {
                final InputLoader<K, V> loader = input.loader();
                if (loader == null) {
                    final Memo absent = new Memo(ABSENT, Memo.EMPTY_DEPS, null, null);
                    if (slot.compareAndSet(null, absent)) {
                        return null;
                    }
                    continue;
                }
                final Running claim = new Running(task, null);
                if (!slot.compareAndSet(null, claim)) {
                    continue;
                }
                try {
                    final V loaded = this.invokeLoader(loader, key, claim);
                    this.release(slot, claim,
                            new Memo(loaded == null ? ABSENT : loaded, Memo.EMPTY_DEPS, null, null), null);
                    return loaded;
                } catch (final Throwable failure) {
                    if (slot.state() == claim) {
                        this.release(slot, claim, null, failure);
                    }
                    rethrow(failure);
                    throw new AssertionError("unreachable");
                }
            }
            final Running running = (Running) state;
            if (running.owner() == task || isAncestor(running.owner(), task)) {
                throw new IllegalStateException("an input loader called back into the query evaluator");
            }
            this.waitGraph.await(task, slot, running);
            this.afterWait(task, slot, running);
        }
    }

    /**
     * Runs child tasks through a fixed-size helping group and appends dependencies afterwards.
     *
     * @param <K> the key type
     * @param <V> the result type
     * @param parent the active calling provider frame
     * @param query the child query definition
     * @param keys the ordered child keys
     * @return an unmodifiable result list in key order
     * @throws NullPointerException if an argument or key element is {@code null}
     * @throws IllegalArgumentException if a key element is an array
     */
    @NotNull
    <K, V> List<V> forkAll(@NotNull final ExecutionFrame parent,
                           @NotNull final QueryDef<K, V> query,
                           @NotNull final List<? extends K> keys) {
        Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(keys, "keys");
        final Object[] snapshot = keys.toArray();
        for (int index = 0; index < snapshot.length; index++) {
            if (snapshot[index] == null) {
                throw new NullPointerException("key " + index + " of forkAll is null");
            }
            requireNonArrayKey(snapshot[index], "query");
        }
        if (snapshot.length == 0) {
            return List.of();
        }
        parent.task.token.checkCancelled();
        final AtomicInteger failedIndex = new AtomicInteger(Integer.MAX_VALUE);
        final int depth = parent.task.depth();
        final QueryTask[] children = new QueryTask[snapshot.length];
        for (int index = 0; index < children.length; index++) {
            children[index] = new QueryTask(
                    parent.task, new ForkCancellation(parent.task.token, failedIndex, index), depth);
        }
        final LinkedCancellation group = new LinkedCancellation(parent.task.token);
        final TaskGroup tasks = new TaskGroup(
                snapshot.length, group, parent.task.inlineForks() ? null : this.executor);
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
        if (failure != null) {
            this.propagateCycleMark(parent.task, children, tasks, failure);
            rethrow(failure);
        }
        for (final QueryTask child : children) {
            if (child.observedHead != null) {
                this.markDependent(parent.task, child.observedHead);
            }
        }
        final ConcurrentHashMap<Object, Slot> table = this.queryTable(query.index());
        final ArrayList<V> results = new ArrayList<>(snapshot.length);
        for (int index = 0; index < snapshot.length; index++) {
            final Slot dependency = Objects.requireNonNull(table.get(snapshot[index]), "child slot");
            parent.addDependency(dependency);
            @SuppressWarnings("unchecked")
            final V value = (V) Objects.requireNonNull(tasks.result(index), "child result");
            results.add(value);
        }
        return List.copyOf(results);
    }

    /**
     * Selects the fan-out failure in key order after all children have completed.
     *
     * <p>{@link TaskGroup} gives virtual-machine errors priority for its general-purpose callers. Query fan-out instead
     * preserves the outcome of an inline key-order run: a lower indexed ordinary failure prevents a higher child from
     * running and therefore also outranks a higher indexed virtual-machine error. Parent cancellation retains the
     * group's cancellation selection because it governs every child independently of sibling order. This intentionally
     * mirrors {@code de.splatgames.aether.nodes.pipeline.UnitFanOut.selectFanOutFailure}.
     *
     * @param parent the active joining frame
     * @param tasks the completed indexed child group
     * @return the selected terminal failure, or {@code null} if every child completed normally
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
     * Applies one released owner's terminal outcome to a waiting task.
     *
     * <p>The slot's volatile state is read before the claim's plain terminal field. Provider failures receive the
     * waiter's active frame prefix and the owner's failing suffix while preserving cause identity. Cancellation and
     * stack-dependent query signals and internal fallback signals are retried under the waiter's own task. Unrelated
     * terminal exceptions are rethrown unchanged.
     *
     * @param task the task that waited
     * @param slot the contested slot
     * @param running the exact released claim
     */
    private void afterWait(@NotNull final QueryTask task, @NotNull final Slot slot,
                           @NotNull final Running running) {
        if (slot.state() == running) {
            return;
        }
        final Throwable terminal = running.terminal();
        if (terminal == null) {
            return;
        }
        if (terminal instanceof QueryFailedException failed && running.frame() != null) {
            final List<QueryFrame> ownerFrames = failed.frames();
            final ExecutionFrame ownerFrame = Objects.requireNonNull(running.frame(), "running frame");
            final int start = running.owner().baseDepth + ownerFrame.index;
            final List<QueryFrame> suffix = start >= 0 && start < ownerFrames.size()
                    ? ownerFrames.subList(start, ownerFrames.size())
                    : ownerFrames;
            final List<QueryFrame> waiterFrames = task.frames();
            final ArrayList<QueryFrame> combined = new ArrayList<>(waiterFrames.size() + suffix.size());
            combined.addAll(waiterFrames);
            combined.addAll(suffix);
            throw QueryFailedException.of(combined, failed.getCause());
        }
        if (terminal instanceof CancelledException) {
            task.token.checkCancelled();
            return;
        }
        if (terminal instanceof YieldSignal
                || terminal instanceof CycleSignal
                || terminal instanceof QueryCycleException
                || terminal instanceof QueryDepthException) {
            return;
        }
        rethrow(terminal);
    }

    /**
     * Runs one eagerly created child and publishes non-cancellation failure order to sibling tokens.
     *
     * @param <K> the child key type
     * @param <V> the child value type
     * @param child the task assigned to the child index
     * @param query the child query
     * @param key the child key
     * @param failedIndex the group's lowest failed index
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
        }
    }

    /**
     * Marks only the joining parent's frames for the deterministically selected child cycle.
     *
     * <p>A selected child can receive a cycle-strategy signal handed over by a sibling. The scan therefore finds the
     * child that recorded the exact signal rather than assuming that the selected child produced it directly.
     *
     * @param parent the parent task resuming after the join
     * @param children the completed child tasks in key order
     * @param tasks the completed task group
     * @param failure the deterministically selected failure
     * @throws IllegalStateException if {@code failure} has no matching child or its cycle record is incomplete
     */
    @SuppressWarnings("ReferenceEquality") // TaskGroup and cycle records retain exact throwable instances.
    private void propagateCycleMark(@NotNull final QueryTask parent, @NotNull final QueryTask[] children,
                                    @NotNull final TaskGroup tasks, @NotNull final Throwable failure) {
        int selected = -1;
        for (int index = 0; index < children.length; index++) {
            if (tasks.failure(index) == failure) {
                selected = index;
                break;
            }
        }
        if (selected < 0) {
            throw new IllegalStateException("the selected task-group failure has no child index");
        }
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
        final int first = owner == parent ? signalChild.cycleHeadIndex : 0;
        for (int index = first; index < parent.size(); index++) {
            parent.frame(index).unwind(failure);
        }
        if (owner != parent) {
            parent.recordCycle(failure, owner, signalChild.cycleHeadIndex);
        }
    }

    /**
     * Executes one claimed provider, iterating an owned fixpoint loop without recursive Java calls.
     *
     * @param frame the claimed inactive frame
     * @param claim the identity-addressed claim installed for {@code frame}
     * @return the non-null provider or recovered fallback result
     * @throws NullPointerException if a provider or recovery callback returns {@code null}
     * @throws IllegalStateException if an owned fixpoint loop retains a dependency on another head
     */
    @NotNull
    private Object execute(@NotNull final ExecutionFrame frame, @NotNull final Running claim) {
        try {
            frame.task.push(frame);
            frame.activate();
            this.prepareTakenOverFrame(frame);
            final boolean tracing = this.hasActiveListeners();
            final long started = tracing ? System.nanoTime() : 0L;
            while (true) {
                this.executions.incrementAndGet();
                final long invocationStarted = tracing ? System.nanoTime() : 0L;
                final Object value = this.invoke(frame);
                if (frame.unwinding()) {
                    final Throwable signal = frame.pendingSignal();
                    if (signal instanceof CancelledException) {
                        this.cancellations.incrementAndGet();
                    }
                    rethrow(signal);
                }
                if (frame.task.token.isCancelled()) {
                    this.cancellations.incrementAndGet();
                    frame.task.token.checkCancelled();
                    throw CancelledException.shared();
                }
                if (value == null) {
                    throw new NullPointerException("query \"" + frame.definition.name()
                            + "\" returned null for key " + frame.key);
                }
                this.finishDiagnostics(frame);
                final Memo memo = new Memo(
                        value, frame.dependencies(), frame.tags(), frame.accumulatedValues());
                final FixpointLoop root = cycleRoot(frame);
                if (root == null) {
                    this.resolveFallbackSlots(frame, null);
                    this.publishMemo(frame.slot, claim, memo);
                    this.finishFrame(frame);
                    if (tracing) {
                        this.notifyExecuted(frame, System.nanoTime() - started);
                    }
                    return value;
                }
                if (root.owner != frame) {
                    if (root.hasSecondary(frame.slot)) {
                        root.recordComputed(frame.slot, value);
                    }
                    this.resolveFallbackSlots(frame, null);
                    final long nanos = tracing ? System.nanoTime() - invocationStarted : 0L;
                    final QueryFrame description = tracing ? frame.description() : null;
                    this.publishProvisional(frame.slot, claim, root, memo, description, nanos);
                    this.finishFrame(frame);
                    return value;
                }
                if (frame.dependsOn != null) {
                    throw new IllegalStateException("a fixpoint loop owner must not depend on another head");
                }
                final Object assumption = root.assumption();
                final Object next = this.invokeIterate(frame, root.strategy, assumption, value);
                final boolean ownerConverged = this.fixpointEquivalent(
                        frame, frame.definition, assumption, next);
                final boolean secondariesConverged = this.advanceSecondaries(frame, root);
                if (ownerConverged && secondariesConverged) {
                    this.resolveFallbackSlots(frame, null);
                    this.finalizeLoop(frame, claim, root, memo);
                    this.finishFrame(frame);
                    if (tracing) {
                        this.notifyExecuted(frame, System.nanoTime() - started);
                    }
                    return value;
                }
                if (root.iteration() + 1 == root.strategy.maxIterations()) {
                    throw QueryCycleException.ofIterationLimit(
                            root.cycle, frame.task.frames(), root.strategy.maxIterations());
                }
                root.advance(next);
                frame.resetForIteration();
                frame.task.token.checkCancelled();
            }
        } catch (final Throwable failure) {
            return this.handleExecutionFailure(frame, claim, failure);
        }
    }

    /**
     * Reattaches a frame that replaced a stale provisional claim to the owning root loop.
     *
     * @param frame the newly pushed take-over frame
     */
    @SuppressWarnings("unchecked") // A secondary entry can exist only for a Fixpoint definition.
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
                    (CycleStrategy.Fixpoint<Object, Object>) frame.definition.cycleStrategy();
            final Object initial = this.invokeInitial(frame, strategy);
            root.enterSecondary(frame, null, initial);
        }
        frame.loop(root);
    }

    /**
     * Finishes a lazily allocated provider collector before its accumulated arrays are copied.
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
     * @throws NullPointerException if the initial-value callback returns {@code null}
     */
    @NotNull
    private Object invokeInitial(@NotNull final ExecutionFrame frame,
                                 @NotNull final CycleStrategy.Fixpoint<Object, Object> strategy) {
        try {
            final Object initial = strategy.initial().apply(frame.key);
            if (initial == null) {
                throw new NullPointerException("fixpoint initial value of query \"" + frame.definition.name()
                        + "\" is null for key " + frame.key);
            }
            return initial;
        } catch (final VirtualMachineError | ControlException | FatalDiagnosticException failure) {
            throw failure;
        } catch (final Throwable failure) {
            throw QueryFailedException.of(framesThrough(frame), failure);
        }
    }

    /**
     * Describes the active root-to-frame prefix without including providers above a re-entered head.
     *
     * @param frame the innermost frame retained in the prefix
     * @return an immutable non-empty public frame list ending at {@code frame}
     * @throws IllegalStateException if the frame is absent from its task chain
     */
    @NotNull
    private static List<QueryFrame> framesThrough(@NotNull final ExecutionFrame frame) {
        final ExecutionFrame[] executions = frame.task.executionFrames();
        final ArrayList<QueryFrame> result = new ArrayList<>(executions.length);
        for (final ExecutionFrame execution : executions) {
            result.add(execution.description());
            if (execution == frame) {
                return List.copyOf(result);
            }
        }
        throw new IllegalStateException("an active fixpoint head is absent from its task chain");
    }

    /**
     * Applies one fixpoint operator and converts callback failure or a null result to a provider failure.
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
                                 @NotNull final Object assumed,
                                 @NotNull final Object computed) {
        try {
            final Object next = strategy.iterate().apply(assumed, computed);
            if (next == null) {
                throw new NullPointerException("fixpoint iterate of query \"" + frame.definition.name()
                        + "\" returned null for key " + frame.key);
            }
            return next;
        } catch (final VirtualMachineError | ControlException | FatalDiagnosticException failure) {
            throw failure;
        } catch (final Throwable failure) {
            throw QueryFailedException.of(frame.task.frames(), failure);
        }
    }

    /**
     * Applies one definition's configured relation and converts callback failure to a provider failure.
     *
     * @param frame the active loop owner used for the failure frame list
     * @param definition the erased definition whose relation is invoked
     * @param assumed the current assumption
     * @param next the proposed next assumption
     * @return the configured relation result
     */
    @SuppressWarnings("unchecked") // The evaluator preserves each definition's erased value pairing.
    private boolean fixpointEquivalent(@NotNull final ExecutionFrame frame,
                                       @NotNull final QueryDef<?, ?> definition,
                                       @NotNull final Object assumed,
                                       @NotNull final Object next) {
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
     * <p>User operators and equivalence predicates run outside the loop monitor. An entered but incomplete secondary
     * retains its assumption as the next seed and prevents convergence.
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
     * Publishes one ordinary memo and accounts for it even when a release hook throws after publication.
     *
     * @param slot the claimed slot
     * @param claim the exact active claim
     * @param memo the immutable completed result
     */
    private void publishMemo(@NotNull final Slot slot, @NotNull final Running claim, @NotNull final Memo memo) {
        try {
            this.release(slot, claim, memo, null);
        } catch (final Throwable failure) {
            if (slot.state() == memo) {
                this.liveMemos.incrementAndGet();
            }
            rethrow(failure);
        }
        this.liveMemos.incrementAndGet();
    }

    /**
     * Replaces an active or fallback-held claim with a provisional value owned by the root loop.
     *
     * @param slot the participant slot
     * @param claim the exact claim being replaced
     * @param root the unmerged root loop
     * @param memo the immutable iteration result
     * @param description the captured listener description, or {@code null}
     * @param nanos the measured provider duration, or zero
     */
    private void publishProvisional(@NotNull final Slot slot,
                                    @NotNull final Running claim,
                                    @NotNull final FixpointLoop root,
                                    @NotNull final Memo memo,
                                    @Nullable final QueryFrame description,
                                    final long nanos) {
        final ProvisionalHold hold = new ProvisionalHold(
                root, root.iteration(), memo, description, nanos);
        final ExecutionFrame owner = (ExecutionFrame) root.owner;
        final Running replacement = new Running(owner.task, owner, hold);
        root.hold(slot);
        this.release(slot, claim, replacement, null);
    }

    /**
     * Finalizes current provisional holds, discards stale holds and publishes the owner memo last.
     *
     * @param frame the converged owner frame
     * @param claim the owner's active claim
     * @param root the converged root loop
     * @param ownerMemo the owner result from the converging iteration
     */
    private void finalizeLoop(@NotNull final ExecutionFrame frame,
                              @NotNull final Running claim,
                              @NotNull final FixpointLoop root,
                              @NotNull final Memo ownerMemo) {
        for (final ClaimSlot held : root.heldSlots()) {
            final Slot slot = (Slot) held;
            final Object state = slot.state();
            if (!(state instanceof Running running)
                    || !(running.hold() instanceof ProvisionalHold hold)
                    || hold.loop != root) {
                continue;
            }
            if (hold.current()) {
                this.release(slot, running, hold.memo, null);
                this.liveMemos.incrementAndGet();
                if (hold.description != null) {
                    this.notifyExecuted(hold.description, hold.nanos);
                }
            } else {
                this.release(slot, running, null, null);
            }
        }
        this.publishMemo(frame.slot, claim, ownerMemo);
    }

    /**
     * Pops and invalidates one successfully completed execution frame.
     *
     * @param frame the innermost active frame
     */
    private void finishFrame(@NotNull final ExecutionFrame frame) {
        frame.task.pop(frame);
        frame.invalidate();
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
            if (frame.definition.cycleStrategy() instanceof CycleStrategy.Fallback<?, ?>) {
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
     * Converts and publishes one terminal execution failure before rethrowing it.
     *
     * @param frame the active failing frame
     * @param claim the frame's exact claim
     * @param failure the throwable to convert
     * @param reported the throwable supplied to listeners
     * @return no value; every path throws
     */
    @NotNull
    private Object failExecution(@NotNull final ExecutionFrame frame,
                                 @NotNull final Running claim,
                                 @NotNull final Throwable failure,
                                 @NotNull final Throwable reported) {
        final Throwable terminal = this.convertDirect(frame, failure);
        try {
            this.resolveOwnedCycles(frame, terminal);
        } finally {
            this.revert(frame, claim, terminal);
        }
        if (!(reported instanceof YieldSignal) && !(reported instanceof CycleSignal)) {
            this.notifyFailed(frame, reported);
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
    private void handoverFallback(@NotNull final ExecutionFrame frame,
                                  @NotNull final Running claim,
                                  @NotNull final CycleSignal signal) {
        final FallbackHold hold = new FallbackHold(signal, frame.dependencies(), frame.position());
        final ExecutionFrame head = (ExecutionFrame) signal.head;
        final Running replacement = new Running(head.task, head, hold);
        head.fallbackSlots().add(frame.slot);
        this.transfer(frame.slot, claim, replacement);
    }

    /**
     * Computes every fallback hold still delegated to the selected head and publishes atomically with callbacks.
     *
     * <p>A participant re-executed after a hold takeover can detect the same head through a fresh signal. The slot
     * remains in the selected head's registry. Recovery uses its current hold instead of discarding the participant
     * because the transient signal identity changed.
     *
     * @param frame the selected fallback head
     * @param claim the head's exact active claim
     * @param signal the selected cycle signal
     * @return the head fallback value
     */
    @NotNull
    private Object recoverFallback(@NotNull final ExecutionFrame frame,
                                   @NotNull final Running claim,
                                   @NotNull final CycleSignal signal) {
        final ArrayList<FallbackClaim> participants = new ArrayList<>();
        final IdentityHashMap<Slot, Boolean> seen = new IdentityHashMap<>();
        final java.util.concurrent.ConcurrentLinkedQueue<Slot> registered = frame.existingFallbackSlots();
        if (registered != null) {
            for (final Slot slot : registered) {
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
            headMemo = this.fallbackMemo(frame.definition, frame.key, signal, frame.dependencies());
            for (final FallbackClaim participant : participants) {
                participantMemos.add(this.fallbackMemo(
                        participant.slot().definition,
                        participant.slot().key,
                        signal,
                        (Slot[]) participant.hold().deps));
            }
        } catch (final Throwable failure) {
            final Throwable terminal = this.convertDirect(frame, failure);
            for (final FallbackClaim participant : participants) {
                if (participant.slot().state() == participant.running()) {
                    this.release(participant.slot(), participant.running(), null, terminal);
                }
            }
            rethrow(terminal);
            throw new AssertionError("unreachable");
        }

        final FixpointLoop root = cycleRoot(frame);
        for (int index = 0; index < participants.size(); index++) {
            final FallbackClaim participant = participants.get(index);
            final Memo memo = participantMemos.get(index);
            if (root == null) {
                this.publishMemo(participant.slot(), participant.running(), memo);
            } else {
                if (root.hasSecondary(participant.slot())) {
                    root.recordComputed(participant.slot(), memo.value);
                }
                this.publishProvisional(
                        participant.slot(), participant.running(), root, memo, null, 0L);
            }
        }
        if (root == null) {
            this.publishMemo(frame.slot, claim, headMemo);
        } else {
            if (root.hasSecondary(frame.slot)) {
                root.recordComputed(frame.slot, headMemo.value);
            }
            this.publishProvisional(frame.slot, claim, root, headMemo, null, 0L);
        }
        this.finishFrame(frame);
        return headMemo.value;
    }

    /**
     * Invokes one participant fallback with a fresh collector and builds its memo.
     *
     * @param definition the erased participant definition
     * @param key the erased participant key
     * @param signal the selected cycle signal
     * @param dependencies the participant dependencies recorded before unwinding
     * @return the immutable fallback memo
     * @throws NullPointerException if the fallback callback returns {@code null}
     */
    @NotNull
    @SuppressWarnings("unchecked") // Slot definition and key types were paired by typed fetch.
    private Memo fallbackMemo(@NotNull final Object definition,
                              @NotNull final Object key,
                              @NotNull final CycleSignal signal,
                              @NotNull final Slot[] dependencies) {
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
        if (reported.isEmpty()) {
            return new Memo(value, dependencies, null, null);
        }
        final long[] tags = new long[reported.size()];
        final long tag = ((long) Accumulator.DIAGNOSTICS.index() << 32)
                | (dependencies.length & 0xffff_ffffL);
        Arrays.fill(tags, tag);
        return new Memo(value, dependencies, tags, reported.toArray());
    }

    /**
     * Aborts a loop owned by the frame and releases fallback registries owned by the frame.
     *
     * @param frame the failing execution frame
     * @param terminal the failure handed to every released waiter
     */
    private void resolveOwnedCycles(@NotNull final ExecutionFrame frame, @NotNull final Throwable terminal) {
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
     * @param terminal the failure handed to waiters
     */
    private void abortLoop(@NotNull final FixpointLoop root, @NotNull final Throwable terminal) {
        for (final ClaimSlot held : root.heldSlots()) {
            final Slot slot = (Slot) held;
            final Object state = slot.state();
            if (state instanceof Running running
                    && running.hold() instanceof ProvisionalHold hold
                    && hold.loop == root) {
                this.release(slot, running, null, terminal);
            }
        }
    }

    /**
     * Releases unresolved fallback holds registered under one head.
     *
     * @param frame the head whose registry is resolved
     * @param terminal the failure handed to waiters, or {@code null} after a different successful path
     */
    private void resolveFallbackSlots(@NotNull final ExecutionFrame frame, @Nullable final Throwable terminal) {
        final java.util.concurrent.ConcurrentLinkedQueue<Slot> registered = frame.existingFallbackSlots();
        if (registered == null) {
            return;
        }
        for (final Slot slot : registered) {
            final Object state = slot.state();
            if (state instanceof Running running
                    && running.hold() instanceof FallbackHold hold
                    && hold.signal.head == frame) {
                this.release(slot, running, null, terminal);
            }
        }
    }

    /**
     * Invokes one erased provider whose key pairing was established by the typed fetch method.
     *
     * @param frame the active provider frame
     * @return the provider result, including {@code null} for contract validation
     */
    @Nullable
    @SuppressWarnings("unchecked") // QueryEvaluator.fetch binds the erased definition and key types.
    private Object invoke(@NotNull final ExecutionFrame frame) {
        final Object previous = this.providerOnThread.get();
        this.providerOnThread.set(frame);
        try {
            final QueryDef<Object, Object> definition = (QueryDef<Object, Object>) frame.definition;
            return definition.function().compute(frame, frame.key);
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
                                  @NotNull final Running claim) {
        final Object previous = this.providerOnThread.get();
        this.providerOnThread.set(claim);
        try {
            return loader.load(key);
        } finally {
            this.restoreProviderMarker(previous);
        }
    }

    /**
     * Restores a nested provider marker without retaining an empty thread-local entry.
     *
     * @param previous the marker visible before the nested callback, or {@code null}
     */
    private void restoreProviderMarker(@Nullable final Object previous) {
        if (previous == null) {
            this.providerOnThread.remove();
        } else {
            this.providerOnThread.set(previous);
        }
    }

    /**
     * Converts an unexpected callback throwable while all active frames are still available.
     *
     * @param frame the failing active frame
     * @param failure the provider or post-provider failure
     * @return the throwable that leaves the execution
     */
    @NotNull
    private Throwable convertDirect(@NotNull final ExecutionFrame frame, @NotNull final Throwable failure) {
        if (failure instanceof Error
                || failure instanceof YieldSignal
                || failure instanceof CycleSignal
                || failure instanceof ControlException
                || failure instanceof FatalDiagnosticException
                || failure instanceof QueryException) {
            return failure;
        }
        return QueryFailedException.of(frame.task.frames(), failure);
    }

    /**
     * Reverts one still-claimed slot and invalidates its context before a failure leaves.
     *
     * <p>A failure can occur after a slot is claimed but before its frame is pushed. In that case the stack is left
     * unchanged while the slot and context are still reverted. A failed stale-provisional take-over restores the
     * replaced hold, preserving its live loop association for a later retry. A release-side failure can instead occur
     * after the state changed; that published state is retained while the frame is cleaned up.
     *
     * @param frame the claimed failing frame
     * @param claim the exact claim installed for the frame
     * @param terminal the throwable handed to waiters
     */
    private void revert(@NotNull final ExecutionFrame frame, @NotNull final Running claim,
                        @NotNull final Throwable terminal) {
        try {
            if (frame.slot.state() == claim) {
                this.release(frame.slot, claim, frame.replacedProvisionalClaim, terminal);
            }
        } finally {
            if (frame.task.top() == frame) {
                frame.task.pop(frame);
            }
            frame.invalidate();
        }
    }

    /**
     * Publishes one terminal claim transition and signals only waiters of that claim.
     *
     * <p>The plain terminal write happens before the volatile slot write. A waiter reads the terminal only after
     * observing that volatile transition. Only the claim owner performs claim release.
     *
     * @param slot the claimed slot
     * @param running the exact owner claim
     * @param newState the published memo, or {@code null} to revert to empty
     * @param terminal the terminal failure, or {@code null} after successful publication
     */
    private void release(@NotNull final Slot slot, @NotNull final Running running,
                         @Nullable final Object newState, @Nullable final Throwable terminal) {
        running.terminal(terminal);
        slot.state(newState);
        this.unregisterClaim(running);
        this.reached(ScheduleHook.Point.RELEASED, slot.key);
        this.waitGraph.released(running);
    }

    /**
     * Atomically transfers one held claim and wakes waiters registered on the replaced identity.
     *
     * @param slot the held slot being transferred
     * @param expected the exact current hold claim
     * @param replacement the new hold claim
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the expected hold is no longer current
     */
    void transfer(@NotNull final Slot slot, @NotNull final Running expected,
                  @NotNull final Running replacement) {
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(replacement, "replacement");
        if (!slot.compareAndSet(expected, replacement)) {
            throw new IllegalStateException("a cycle hold changed during transfer");
        }
        this.unregisterClaim(expected);
        this.reached(ScheduleHook.Point.RELEASED, slot.key);
        this.waitGraph.released(expected);
    }

    /**
     * Implements the fixpoint-loop merge transfer for this evaluator's slots and claims.
     *
     * <p>A batch loop holds only {@code Slot}, {@code Running} and {@code ExecutionFrame} instances, so the engine seam
     * casts cannot fail.
     *
     * @param slot the held slot being transferred
     * @param expected the exact current hold claim
     * @param transferred the restamped hold owned by the target loop
     * @throws IllegalStateException if the expected hold is no longer current
     */
    void transferHold(@NotNull final ClaimSlot slot,
                      @NotNull final Claim<?> expected,
                      @NotNull final ProvisionalHold transferred) {
        final ExecutionFrame owner = (ExecutionFrame) transferred.loop.owner;
        this.transfer((Slot) slot, (Running) expected, new Running(owner.task, owner, transferred));
    }

    /**
     * Unregisters a provider claim when its slot state has changed.
     *
     * <p>A hold references its head frame but is not that frame's provider claim. The task identity and exact-running
     * check in {@link QueryTask#unregisterClaim(ExecutionFrame, Running)} retain the genuine head claim in that case.
     *
     * @param running the claim that left its slot
     */
    private static void unregisterClaim(@NotNull final Running running) {
        final ExecutionFrame frame = running.frame();
        if (frame != null) {
            running.owner().unregisterClaim(frame, running);
        }
    }

    /**
     * Builds, traces and resolves a cycle through the current task or an ancestor task.
     *
     * @param task the task whose read observed the running slot
     * @param running the running slot owner and head frame
     * @return a fixpoint assumption when recovery continues; failing and fallback strategies throw
     * @throws IllegalStateException if the running state is not on the task's ancestor chain
     */
    @NotNull
    private Object handleCycle(@NotNull final QueryTask task, @NotNull final Running running) {
        final ExecutionFrame head = running.frame();
        if (head == null) {
            throw new IllegalStateException("an input loader slot cannot participate in a query cycle");
        }
        final CycleStrategy<?, ?> strategy = head.definition.cycleStrategy();
        if (strategy instanceof CycleStrategy.Fixpoint<?, ?> fixpoint) {
            return this.enterFixpoint(task, running, head, fixpoint);
        }

        final QueryCycle cycle = this.buildCycle(task, running, head);
        this.cycles.incrementAndGet();
        this.notifyCycle(cycle, strategy);
        final Throwable signal = strategy instanceof CycleStrategy.Fallback<?, ?>
                ? new CycleSignal(head, cycle)
                : QueryCycleException.ofCycle(cycle, task.frames());
        markCycleUnwinding(task, running, head, signal);
        rethrow(signal);
        throw new AssertionError("unreachable");
    }

    /**
     * Enters or re-enters the root loop that owns a fixpoint head.
     *
     * <p>Initial-value callbacks and cycle descriptions are evaluated outside loop monitors. A descendant race can
     * prepare more than one root candidate, but only the loop installed on the head is counted and reported.
     *
     * @param task the task re-entering the head slot
     * @param running the head's active claim
     * @param head the active fixpoint head frame
     * @param strategy the head's erased fixpoint strategy
     * @return the owner or secondary assumption for the active iteration
     * @throws IllegalStateException if concurrent entries install unrelated loop roots
     */
    @NotNull
    @SuppressWarnings("unchecked") // The head definition and strategy retain their typed key and value pairing.
    private Object enterFixpoint(@NotNull final QueryTask task,
                                 @NotNull final Running running,
                                 @NotNull final ExecutionFrame head,
                                 @NotNull final CycleStrategy.Fixpoint<?, ?> strategy) {
        FixpointLoop installed = head.loop();
        if (installed == null) {
            final FixpointLoop dependencyRoot = lowestCycleRoot(head);
            if (dependencyRoot == null) {
                final CycleStrategy.Fixpoint<Object, Object> erased =
                        (CycleStrategy.Fixpoint<Object, Object>) strategy;
                final Object initial = this.invokeInitial(head, erased);
                final QueryCycle cycle = this.buildCycle(task, running, head);
                final FixpointLoop candidate = new FixpointLoop(head, erased, cycle, initial);
                installed = head.installLoop(candidate);
                if (installed == candidate) {
                    this.cycles.incrementAndGet();
                    this.notifyCycle(cycle, strategy);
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
                            : this.buildCycle(task, running, head);
                    final boolean created = root.enterSecondary(head, cycle, initial);
                    if (created) {
                        final QueryCycle createdCycle = Objects.requireNonNull(cycle, "cycle");
                        this.cycles.incrementAndGet();
                        this.notifyCycle(createdCycle, strategy);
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
     * Marks task-local frames whose results depend on one active fixpoint head.
     *
     * <p>Marks move only toward lower positions. Encountering an equal or lower existing mark stops the scan because
     * that earlier mark already covered the remaining outer frames. A marked loop owner is merged into the head's root.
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
            final ExecutionFrame frame = task.frame(index);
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
     * Builds the immutable detected cycle in head-first execution order.
     *
     * @param task the task whose read closed the cycle
     * @param running the exact head claim
     * @param head the claim's active query frame
     * @return the immutable public cycle
     * @throws IllegalStateException if the claim owner is outside the task's ancestor chain
     */
    @NotNull
    private QueryCycle buildCycle(@NotNull final QueryTask task,
                                  @NotNull final Running running,
                                  @NotNull final ExecutionFrame head) {
        final ArrayList<QueryTask> reverseTasks = new ArrayList<>();
        QueryTask cursor = task;
        while (cursor != null && cursor != running.owner()) {
            reverseTasks.add(cursor);
            cursor = cursor.parent;
        }
        if (cursor == null) {
            throw new IllegalStateException(
                    "a running query slot is owned by a task outside the reading task's ancestor chain");
        }
        final ArrayList<QueryFrame> publicFrames = new ArrayList<>();
        for (int index = head.index; index < running.owner().size(); index++) {
            publicFrames.add(running.owner().frame(index).description());
        }
        for (int taskIndex = reverseTasks.size() - 1; taskIndex >= 0; taskIndex--) {
            final QueryTask participantTask = reverseTasks.get(taskIndex);
            for (int frameIndex = 0; frameIndex < participantTask.size(); frameIndex++) {
                publicFrames.add(participantTask.frame(frameIndex).description());
            }
        }
        return new QueryCycle(publicFrames);
    }

    /**
     * Preserves one failing or fallback cycle signal on every participating frame.
     *
     * @param task the task whose read closed the cycle
     * @param running the exact head claim
     * @param head the cycle head
     * @param signal the public failure or internal fallback signal
     */
    private static void markCycleUnwinding(@NotNull final QueryTask task,
                                          @NotNull final Running running,
                                          @NotNull final ExecutionFrame head,
                                          @NotNull final Throwable signal) {
        final int first = running.owner() == task ? head.index : 0;
        for (int index = first; index < task.size(); index++) {
            task.frame(index).unwind(signal);
        }
        if (running.owner() != task) {
            task.recordCycle(signal, running.owner(), head.index);
        }
    }

    /**
     * Reports whether an owner task appears on the current task's parent chain.
     *
     * @param owner the running-slot owner
     * @param current the task performing the read
     * @return {@code true} when {@code owner} is an ancestor of {@code current}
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
     * Runs one root call with a fresh task for every accepted cross-task cycle yield.
     *
     * <p>From {@link WaitGraph#INLINE_AFTER_YIELDS} yields on, the attempts run their fan-outs inline, so siblings of
     * this root cannot meet in the same collision until the yield limit is reached.
     *
     * @param <T> the nullable root result type
     * @param call the validated root operation
     * @return the completed result, possibly {@code null} for an absent input
     * @throws NullPointerException if {@code call} is {@code null}
     * @throws IllegalStateException if a provider or input loader of this evaluator is active on the same thread
     */
    @Nullable
    private <T> T runRoot(@NotNull final RootCall<T> call) {
        Objects.requireNonNull(call, "call");
        if (this.providerOnThread.get() != null) {
            throw new IllegalStateException(REENTRANT_MESSAGE);
        }
        int retries = 0;
        while (true) {
            final QueryTask task = new QueryTask(
                    null, this.cancellation, 0, retries >= WaitGraph.INLINE_AFTER_YIELDS);
            try {
                return call.run(task);
            } catch (final YieldSignal signal) {
                this.yields.incrementAndGet();
                if (retries == this.maxYields) {
                    throw this.yieldLimit(signal);
                }
                retries++;
                this.reached(ScheduleHook.Point.ROOT_RETRY, signal.slot.key());
                this.waitGraph.awaitRelease(this.cancellation, signal.slot, signal.running);
            }
        }
    }

    /**
     * Converts retry-limit exhaustion to the public cycle failure of the last observed chain.
     *
     * @param signal the yield that exceeded the configured retry count
     * @return the public stackless cycle exception
     */
    @NotNull
    private QueryCycleException yieldLimit(@NotNull final YieldSignal signal) {
        final QueryCycle cycle = new QueryCycle(describe(signal.chain));
        this.cycles.incrementAndGet();
        this.notifyCycle(cycle, signal.chain[0].definition().cycleStrategy());
        return QueryCycleException.ofCycle(cycle, describe(signal.detector));
    }

    /**
     * Describes an internal frame snapshot outside the wait-graph lock.
     *
     * @param frames the ordered internal frames
     * @return an immutable public frame list
     */
    @NotNull
    private static List<QueryFrame> describe(@NotNull final CycleFrame[] frames) {
        final ArrayList<QueryFrame> descriptions = new ArrayList<>(frames.length);
        for (final CycleFrame frame : frames) {
            descriptions.add(frame.description());
        }
        return List.copyOf(descriptions);
    }

    /**
     * Returns or installs the table for one query-definition index.
     *
     * @param index the dense non-negative query index
     * @return the per-definition structural-key table
     */
    @NotNull
    private ConcurrentHashMap<Object, Slot> queryTable(final int index) {
        final ConcurrentHashMap<Object, Slot>[] snapshot = this.queryTables;
        if (index < snapshot.length && snapshot[index] != null) {
            return snapshot[index];
        }
        synchronized (this.tableLock) {
            final ConcurrentHashMap<Object, Slot>[] current = this.queryTables;
            if (index < current.length && current[index] != null) {
                return current[index];
            }
            final ConcurrentHashMap<Object, Slot>[] copy =
                    Arrays.copyOf(current, Math.max(current.length, index + 1));
            copy[index] = new ConcurrentHashMap<>();
            this.queryTables = copy;
            return copy[index];
        }
    }

    /**
     * Returns or installs the table for one input-definition index.
     *
     * @param index the dense non-negative input index
     * @return the per-definition structural-key table
     */
    @NotNull
    private ConcurrentHashMap<Object, Slot> inputTable(final int index) {
        final ConcurrentHashMap<Object, Slot>[] snapshot = this.inputTables;
        if (index < snapshot.length && snapshot[index] != null) {
            return snapshot[index];
        }
        synchronized (this.tableLock) {
            final ConcurrentHashMap<Object, Slot>[] current = this.inputTables;
            if (index < current.length && current[index] != null) {
                return current[index];
            }
            final ConcurrentHashMap<Object, Slot>[] copy =
                    Arrays.copyOf(current, Math.max(current.length, index + 1));
            copy[index] = new ConcurrentHashMap<>();
            this.inputTables = copy;
            return copy[index];
        }
    }

    /**
     * Rejects arrays as top-level structural keys while permitting records that contain arrays.
     *
     * @param key the non-null candidate key
     * @param kind {@code "query"} or {@code "input"} for the message
     * @throws IllegalArgumentException if {@code key} is an array
     */
    private static void requireNonArrayKey(@NotNull final Object key, @NotNull final String kind) {
        if (key.getClass().isArray()) {
            final String article = "input".equals(kind) ? "an" : "a";
            throw new IllegalArgumentException(article + " " + kind + " key must not be an array: "
                    + key.getClass().getTypeName());
        }
    }

    /**
     * Invokes the optional scheduling seam outside user-visible API.
     *
     * @param point the reached scheduling point
     * @param key the associated structural slot key
     */
    private void reached(@NotNull final ScheduleHook.Point point, @NotNull final Object key) {
        if (this.hook != null) {
            this.hook.reached(point, key);
        }
    }

    /**
     * Reports whether at least one registered listener remains enabled.
     *
     * @return {@code true} when a tracing callback can still run
     */
    private boolean hasActiveListeners() {
        for (int index = 0; index < this.listenerEnabled.length(); index++) {
            if (this.listenerEnabled.get(index) == 1) {
                return true;
            }
        }
        return false;
    }

    /**
     * Invokes successful-execution callbacks and disables ordinary failures.
     *
     * @param frame the published frame
     * @param nanos the measured duration
     */
    private void notifyExecuted(@NotNull final ExecutionFrame frame, final long nanos) {
        if (this.hasActiveListeners()) {
            this.notifyExecuted(frame.description(), nanos);
        }
    }

    /**
     * Invokes successful-execution callbacks for a captured provisional description.
     *
     * @param description the immutable frame description captured while its provider was active
     * @param nanos the measured duration
     */
    private void notifyExecuted(@NotNull final QueryFrame description, final long nanos) {
        for (int index = 0; index < this.listeners.length; index++) {
            if (this.listenerEnabled.get(index) == 0) {
                continue;
            }
            try {
                this.listeners[index].executed(description, nanos);
            } catch (final VirtualMachineError error) {
                throw error;
            } catch (final Throwable ignored) {
                this.listenerEnabled.compareAndSet(index, 1, 0);
            }
        }
    }

    /**
     * Invokes failed-execution callbacks and disables ordinary failures.
     *
     * @param frame the reverted frame
     * @param failure the original terminal failure
     */
    private void notifyFailed(@NotNull final ExecutionFrame frame, @NotNull final Throwable failure) {
        if (!this.hasActiveListeners()) {
            return;
        }
        QueryFrame description = null;
        for (int index = 0; index < this.listeners.length; index++) {
            if (this.listenerEnabled.get(index) == 0) {
                continue;
            }
            if (description == null) {
                description = frame.description();
            }
            try {
                this.listeners[index].failed(description, failure);
            } catch (final VirtualMachineError error) {
                throw error;
            } catch (final Throwable ignored) {
                this.listenerEnabled.compareAndSet(index, 1, 0);
            }
        }
    }

    /**
     * Invokes cycle callbacks and disables ordinary failures.
     *
     * @param cycle the detected immutable cycle
     * @param strategy the head definition's strategy
     */
    private void notifyCycle(@NotNull final QueryCycle cycle, @NotNull final CycleStrategy<?, ?> strategy) {
        for (int index = 0; index < this.listeners.length; index++) {
            if (this.listenerEnabled.get(index) == 0) {
                continue;
            }
            try {
                this.listeners[index].cycle(cycle, strategy);
            } catch (final VirtualMachineError error) {
                throw error;
            } catch (final Throwable ignored) {
                this.listenerEnabled.compareAndSet(index, 1, 0);
            }
        }
    }

    /**
     * Rethrows unchecked failures unchanged and wraps an impossible checked throwable.
     *
     * @param failure the selected terminal failure
     * @throws RuntimeException when {@code failure} is a runtime exception
     * @throws Error when {@code failure} is an error
     * @throws IllegalStateException when {@code failure} is a checked throwable
     */
    private static void rethrow(@NotNull final Throwable failure) {
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        throw new IllegalStateException("a query callback threw a checked failure", failure);
    }

    /**
     * Associates a selected fallback participant payload with the exact claim that retains it.
     *
     * @param slot the held participant slot
     * @param running the exact hold claim
     * @param hold the selected fallback payload
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FallbackClaim(@NotNull Slot slot, @NotNull Running running, @NotNull FallbackHold hold) {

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
     * Runs one validated root operation against a fresh root task.
     *
     * @param <T> the nullable root result type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface RootCall<T> {

        /**
         * Runs the operation in one root attempt.
         *
         * @param task the fresh root task
         * @return the result, possibly {@code null} for an absent input
         */
        @Nullable
        T run(@NotNull final QueryTask task);
    }

    /**
     * Configures fixed inputs, cancellation, diagnostics, depth and tracing for independent evaluators.
     *
     * <p>A builder is mutable and confined to one thread. It is reusable: each {@link #build()} copies all seeds and
     * listeners. The caller owns a configured executor; the batch evaluator never shuts it down. When one is
     * configured, each {@link QueryContext#forkAll(QueryDef, List)} may submit one command per child and uses a
     * helping join, so progress does not depend on spare executor threads.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see QueryEvaluator#builder()
     */
    public static final class Builder {

        /**
         * Mutable fixed input seeds in insertion order.
         */
        @NotNull
        private final ArrayList<Seed> seeds = new ArrayList<>();

        /**
         * Membership index for identity-addressed input and structural-key seed pairs.
         */
        @NotNull
        private final Set<SeedKey> seedKeys = new HashSet<>();

        /**
         * Mutable listener list in callback order.
         */
        @NotNull
        private final ArrayList<QueryListener> listeners = new ArrayList<>();

        /**
         * Mutable engine token setting.
         */
        @NotNull
        private Cancellation cancellation = Cancellation.NONE;

        /**
         * Mutable diagnostic-policy setting.
         */
        @NotNull
        private DiagnosticPolicy diagnosticPolicy = DiagnosticPolicy.DEFAULT;

        /**
         * Mutable depth setting.
         */
        private int maxDepth = DEFAULT_MAX_DEPTH;

        /**
         * Mutable parked-wait cancellation poll interval.
         */
        private long waitPollNanos = DEFAULT_WAIT_POLL_NANOS;

        /**
         * Mutable cross-task cycle retry limit.
         */
        private int maxYields = DEFAULT_MAX_YIELDS;

        /**
         * Mutable package-private scheduling seam.
         */
        @Nullable
        private ScheduleHook hook;

        /**
         * Mutable optional executor setting retained for child fan-out.
         */
        @Nullable
        private Executor executor;

        /**
         * Creates an empty builder with documented defaults.
         */
        public Builder() {
        }

        /**
         * Seeds one non-null fixed input value.
         *
         * @param <K> the key type
         * @param <V> the value type
         * @param input the identity-addressed input definition
         * @param key the non-array structural key
         * @param value the fixed non-null value
         * @return this reusable builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code key} is an array or the pair was already seeded
         */
        @NotNull
        @Contract("_, _, _ -> this")
        public <K, V> Builder input(@NotNull final InputDef<K, V> input, @NotNull final K key,
                                    @NotNull final V value) {
            Objects.requireNonNull(input, "input");
            requireNonArrayKey(Objects.requireNonNull(key, "key"), "input");
            Objects.requireNonNull(value, "value");
            if (!this.seedKeys.add(new SeedKey(input, key))) {
                throw new IllegalArgumentException(
                        "input \"" + input.name() + "\" already has a value for key " + key);
            }
            this.seeds.add(new Seed(input, key, value));
            return this;
        }

        /**
         * Selects the engine-wide cancellation token.
         *
         * @param cancellation the non-null token
         * @return this reusable builder
         * @throws NullPointerException if {@code cancellation} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder cancellation(@NotNull final Cancellation cancellation) {
            this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
            return this;
        }

        /**
         * Selects the policy copied into lazily created provider collectors.
         *
         * @param policy the immutable diagnostic policy
         * @return this reusable builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder diagnosticPolicy(@NotNull final DiagnosticPolicy policy) {
            this.diagnosticPolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Retains a caller-owned executor for concurrent child fan-out without taking lifecycle ownership.
         *
         * <p>Fan-out submits one command per child. The joining thread also runs pending commands, so rejected or
         * dropped commands execute there rather than preventing progress. Consequently
         * {@link Executor#execute(Runnable)} must return promptly, and the executor must honour the {@link Executor}
         * memory-consistency contract. The evaluator never shuts it down. Without this setting, child tasks execute
         * inline while retaining the same result, dependency, accumulation and deterministic failure order. A root
         * that has yielded eight times to a cycle across tasks no longer uses the executor.
         *
         * @param executor the caller-owned executor
         * @return this reusable builder
         * @throws NullPointerException if {@code executor} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder executor(@NotNull final Executor executor) {
            this.executor = Objects.requireNonNull(executor, "executor");
            return this;
        }

        /**
         * Selects the positive parked-wait cancellation poll interval for package-local tests.
         *
         * @param nanos the interval from one through {@link Long#MAX_VALUE} nanoseconds
         * @return this reusable builder
         * @throws IllegalArgumentException if {@code nanos} is less than one
         */
        @NotNull
        @Contract("_ -> this")
        Builder waitPollNanos(final long nanos) {
            if (nanos < 1L) {
                throw new IllegalArgumentException("waitPollNanos must be positive: " + nanos);
            }
            this.waitPollNanos = nanos;
            return this;
        }

        /**
         * Selects the accepted cross-task cycle yield count for package-local tests.
         *
         * @param limit the limit from zero through 1,000,000 inclusive
         * @return this reusable builder
         * @throws IllegalArgumentException if {@code limit} is outside {@code [0, 1000000]}
         */
        @NotNull
        @Contract("_ -> this")
        Builder maxYields(final int limit) {
            if (limit < 0 || limit > MAX_YIELDS) {
                throw new IllegalArgumentException("maxYields must be between 0 and 1000000: " + limit);
            }
            this.maxYields = limit;
            return this;
        }

        /**
         * Installs the package-local deterministic scheduling seam.
         *
         * @param scheduleHook the non-null scheduling hook
         * @return this reusable builder
         * @throws NullPointerException if {@code scheduleHook} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        Builder scheduleHook(@NotNull final ScheduleHook scheduleHook) {
            this.hook = Objects.requireNonNull(scheduleHook, "hook");
            return this;
        }

        /**
         * Selects the maximum active depth across a root and its child task tree.
         *
         * <p>A provider's reads execute on the calling thread's Java stack, and so do fan-out children that a helping
         * join runs itself. A join helps only its own children, which are one level deeper, so one thread nests at
         * most one provider per active level: the stack a thread needs grows with this depth and never with fan-out
         * width or scheduling.
         *
         * <p>The default of 128 leaves room for provider code on a platform thread with the default stack. With trivial
         * providers a chain overflows at roughly 400 to 500 levels on a one-megabyte platform stack and at about 200
         * on a virtual thread: a virtual thread uses its carrier's stack, and parking it while deep needs further
         * stack in proportion to its frames. Deeper chains need this limit raised and evaluation on a thread with a
         * larger stack, for example one created by {@code Thread.ofPlatform().stackSize(...)}, including the threads
         * of a configured executor. A {@link StackOverflowError} is not a recoverable query failure: it can strike
         * inside the evaluator's own locking, after which other reads of the same evaluator may block indefinitely.
         * The limit must therefore stop recursion first.
         *
         * @param maxDepth the limit from 1 through 100,000 inclusive
         * @return this reusable builder
         * @throws IllegalArgumentException if {@code maxDepth} is outside {@code [1, 100000]}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder maxDepth(@Range(from = 1, to = MAX_DEPTH) final int maxDepth) {
            if (maxDepth < 1 || maxDepth > MAX_DEPTH) {
                throw new IllegalArgumentException("maxDepth must be between 1 and 100000: " + maxDepth);
            }
            this.maxDepth = maxDepth;
            return this;
        }

        /**
         * Appends one tracing listener in deterministic callback order.
         *
         * @param listener the non-null listener
         * @return this reusable builder
         * @throws NullPointerException if {@code listener} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder listener(@NotNull final QueryListener listener) {
            this.listeners.add(Objects.requireNonNull(listener, "listener"));
            return this;
        }

        /**
         * Creates an independent evaluator from the current settings.
         *
         * @return a new evaluator with copied seeds and listeners
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public QueryEvaluator build() {
            return new QueryEvaluator(this);
        }
    }

    /**
     * Identifies one builder seed by input identity and structural key equality.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SeedKey {

        /**
         * Identity-addressed input definition.
         */
        @NotNull
        private final InputDef<?, ?> input;

        /**
         * Structural non-array key.
         */
        @NotNull
        private final Object key;

        /**
         * Captures the two components used for duplicate detection.
         *
         * @param input the input definition
         * @param key the structural key
         * @throws NullPointerException if an argument is {@code null}
         */
        private SeedKey(@NotNull final InputDef<?, ?> input, @NotNull final Object key) {
            this.input = Objects.requireNonNull(input, "input");
            this.key = Objects.requireNonNull(key, "key");
        }

        /**
         * Compares the input by identity and the key structurally.
         *
         * @param object the possible matching seed key
         * @return {@code true} when both duplicate-detection components match
         */
        @Override
        public boolean equals(@Nullable final Object object) {
            return object instanceof SeedKey other && this.input == other.input && this.key.equals(other.key);
        }

        /**
         * Returns a hash consistent with identity-addressed input and structural key equality.
         *
         * @return the duplicate-detection hash
         */
        @Override
        public int hashCode() {
            return 31 * System.identityHashCode(this.input) + this.key.hashCode();
        }
    }

    /**
     * Retains one validated builder input tuple without relying on definition hashing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Seed {

        /**
         * Identity-addressed input definition.
         */
        @NotNull
        private final InputDef<?, ?> input;

        /**
         * Structural non-array key.
         */
        @NotNull
        private final Object key;

        /**
         * Fixed non-null value.
         */
        @NotNull
        private final Object value;

        /**
         * Captures one validated seed.
         *
         * @param input the input definition
         * @param key the structural key
         * @param value the fixed value
         * @throws NullPointerException if an argument is {@code null}
         */
        private Seed(@NotNull final InputDef<?, ?> input, @NotNull final Object key,
                     @NotNull final Object value) {
            this.input = Objects.requireNonNull(input, "input");
            this.key = Objects.requireNonNull(key, "key");
            this.value = Objects.requireNonNull(value, "value");
        }
    }
}
