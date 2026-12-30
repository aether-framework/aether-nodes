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
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryStatistics;
import de.splatgames.aether.nodes.pipeline.query.engine.ScheduleHook;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Evaluates core query definitions incrementally across consistent, cancellable input revisions.
 *
 * <h2>Usage</h2>
 * Create one long-lived engine, publish external state through {@link #update(Consumer)}, and use a short-lived
 * {@link Snapshot} for each consistent read. Query providers continue to use the explicit
 * {@link de.splatgames.aether.nodes.pipeline.query.QueryContext} supplied by their definition.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=incrementalEngine :
 * try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
 *     engine.update(writer -> writer.set(TEXT, "a.cfg", "abc"));
 *     try (Snapshot snapshot = engine.snapshot()) {
 *         return snapshot.get(LENGTH, "a.cfg");
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Revisions and consistency</h2>
 * Revision numbering starts at {@code 1} and advances by exactly one when a completed update changes at least one
 * distinct input-definition and key pair. Updates are buffered and become visible atomically after all older snapshots
 * release the writer gate. A no-change or throwing callback leaves the revision and all input values unchanged.
 *
 * <p>Opening a snapshot captures the revision token and durability-version vector. An update that becomes the writer
 * cancels the current token with {@link CancelReason#NEW_REVISION} before waiting for open snapshots. The gate gives a
 * waiting writer preference over later snapshot openers. {@link #tryUpdate(Consumer, Duration)} bounds both waiting
 * for another writer and waiting for snapshots. A timeout after writer acquisition leaves old snapshots cancelled
 * but installs a fresh token for new snapshots of the unchanged revision.
 *
 * <h2>Incremental verification</h2>
 * Every stored input carries the revision at which it changed and a {@link Durability}. Successful query memos retain
 * ordered dependencies, their minimum durability, the revision in which their observable value changed and the latest
 * revision in which they were verified. A stale memo first attempts one durability-vector comparison. If that cannot
 * prove it current, dependency verification proceeds iteratively in recorded read order and stops at the first change.
 *
 * <p>A result-equivalent re-execution under {@link QueryDef#equivalent(Object, Object)} keeps its prior changed
 * revision only when its new durability is not lower. This early cutoff can keep callers current without re-executing
 * them. Values intended to backdate must be immutable and compare by stable structural content. Values
 * that retain revision-specific spans or source cursors use {@link QueryDef.Builder#noBackdate()}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=incrementalBackdating :
 * try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
 *     engine.update(writer -> writer.set(TEXT, "a.cfg", "abc"));
 *     try (Snapshot snapshot = engine.snapshot()) {
 *         snapshot.get(REPORT, "a.cfg");
 *     }
 *     engine.update(writer -> writer.set(TEXT, "a.cfg", "abc  "));
 *     try (Snapshot snapshot = engine.snapshot()) {
 *         snapshot.get(REPORT, "a.cfg");
 *         return snapshot.statistics().backdates();
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Provider contract</h2>
 * Providers obey these rules:
 * <ol>
 *     <li>Results are deterministic functions of the key and reads made through the supplied context.</li>
 *     <li>Providers have no externally visible side effects because verification may invoke them again.</li>
 *     <li>Providers do not swallow query failure, depth or cancellation signals. The engine detects protected shared
 *         query signals caught by a provider and rethrows them before publication.</li>
 *     <li>Loops controlled by input size poll {@code context.checkCancelled()} at least every 4,096 iterations.</li>
 *     <li>Published values and accumulated values are immutable. Span-bearing values disable backdating unless their
 *         equality deliberately represents cross-revision identity.</li>
 * </ol>
 * An untracked external read must call
 * {@link de.splatgames.aether.nodes.pipeline.query.QueryContext#reportUntrackedRead()}; its memo then re-executes in
 * each later revision. Failed computations are never memoized.
 *
 * <h2>Inputs and loaders</h2>
 * An input published through {@link InputWriter#set(InputDef, Object, Object)} overrides its loader. An unset
 * loader-backed pair loads on its first read, and concurrent readers share one in-progress load. The loaded value or
 * absence remains memoized until {@link InputWriter#reload(InputDef, Object)} or
 * {@link InputWriter#remove(InputDef, Object)} returns the pair to its loader. Loader failures are not memoized. A root
 * input read receives the loader throwable unchanged; an uncaught loader failure inside a provider becomes the cause of
 * the normal provider failure. The loader durability defaults to {@link Durability#LOW} and can be configured per
 * input.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=incrementalLoader :
 * final ConcurrentHashMap<String, String> disk = new ConcurrentHashMap<>();
 * disk.put("a.cfg", "abc");
 * final InputDef<String, String> file = InputDef.<String, String>builder("file")
 *         .loader(disk::get)
 *         .build();
 * final QueryDef<String, Integer> size = QueryDef.of(
 *         "size", (context, path) -> context.input(file, path).length());
 * try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
 *         .loaderDurability(file, Durability.MEDIUM)
 *         .build()) {
 *     try (Snapshot snapshot = engine.snapshot()) {
 *         snapshot.get(size, "a.cfg");
 *     }
 *     disk.put("a.cfg", "abcdef");
 *     engine.update(writer -> writer.reload(file, "a.cfg"));
 *     try (Snapshot snapshot = engine.snapshot()) {
 *         return snapshot.get(size, "a.cfg");
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Memory</h2>
 * By default, every successful query value remains retained. {@link Builder#lru(QueryDef, int)} bounds live values for
 * one definition at update boundaries. Eviction drops only the value; dependency and accumulation metadata remain so
 * verification can keep callers green. {@link Builder#sweepAfter(int)} removes query slots whose last verification is
 * older than the configured revision age whenever an update advances the revision. Sweep never removes input slots.
 * The existing {@link QueryStatistics#evictions()} counter includes values dropped by either policy, while
 * {@link QueryStatistics#liveMemos()} reports the retained values. LRU scans retained slots and sorts their live
 * values at an update boundary; sweeping scans retained query slots and bounds metadata only when revisions continue
 * advancing.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=incrementalMemory :
 * try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
 *         .lru(LENGTH, 1)
 *         .sweepAfter(64)
 *         .build()) {
 *     engine.update(writer -> {
 *         writer.set(TEXT, "a.cfg", "abc");
 *         writer.set(TEXT, "b.cfg", "de");
 *     });
 *     try (Snapshot snapshot = engine.snapshot()) {
 *         snapshot.get(LENGTH, "a.cfg");
 *         snapshot.get(LENGTH, "b.cfg");
 *     }
 *     engine.update(writer -> writer.set(TEXT, "c.cfg", "x"));
 *     return engine.statistics().evictions();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Cancellation and failures</h2>
 * Snapshot reads throw {@link QueryCancelledException}. A writer maps to {@link CancelReason#NEW_REVISION}, the request
 * token maps to {@link CancelReason#REQUESTED}, and engine shutdown maps to {@link CancelReason#CLOSED}. The normal
 * core cycle, depth and provider-failure exception family is shared with the batch evaluator.
 *
 * <h2>Cycles</h2>
 * The {@link de.splatgames.aether.nodes.pipeline.query.CycleStrategy} choices have the same semantics as in
 * {@code de.splatgames.aether.nodes.pipeline.query.QueryEvaluator}. A
 * {@link de.splatgames.aether.nodes.pipeline.query.CycleStrategy.Fallback} recovery memo has
 * {@link Durability#LOW} durability. Memos converged by one
 * {@link de.splatgames.aether.nodes.pipeline.query.CycleStrategy.Fixpoint} loop share the lowest durability of every
 * member. Each member keeps its previous changed revision when its value is equivalent and its durability did not
 * decrease. Exceeding a fixpoint iteration limit is reported by
 * {@link de.splatgames.aether.nodes.pipeline.query.QueryCycleException#iterationLimitExceeded()}.
 *
 * <p>In a later revision, a memo graph containing a recovered cycle runs recovery again once deep verification reaches
 * that cycle; a durability check may still prove the graph current first. A cycle crossing concurrently executing
 * tasks yields one root, waits for the contested claim and retries with a fresh task before applying a strategy. A root
 * that has yielded eight times runs its fan-outs inline, in key order, from then on, so its own children can no longer
 * wait for each other. A root that exhausts 64 such retries, which only competing roots can cause, throws a
 * {@link de.splatgames.aether.nodes.pipeline.query.QueryCycleException} regardless of the head's strategy.
 *
 * <h2>Thread safety and lifecycle</h2>
 * Engines, snapshots, update serialization and closure are thread-safe. Any number of root reads may run concurrently,
 * including through one snapshot. A reader of a claimed query parks and receives the published memo or terminal
 * outcome; provider failures are recreated with the waiter's frames and the same cause, while errors retain identity.
 * Providers, input loaders, description functions and listener callbacks may run concurrently and must be thread-safe.
 * A loader must not call the same engine, while it may use another engine. Providers, tasks and input writers are
 * confined to their active invocation or callback. The engine creates no threads; a configured executor is caller-owned
 * and is used only for {@code forkAll} children.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=incrementalConcurrent :
 * final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
 * try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().executor(executor).build()) {
 *     engine.update(writer -> {
 *         writer.set(TEXT, "a.cfg", "abc");
 *         writer.set(TEXT, "b.cfg", "de");
 *     });
 *     try (Snapshot snapshot = engine.snapshot()) {
 *         final Future<Integer> other = executor.submit(() -> snapshot.get(LENGTH, "b.cfg"));
 *         return snapshot.get(TOTAL_LENGTH, List.of("a.cfg", "b.cfg")) + other.get(2L, TimeUnit.SECONDS);
 *     }
 * } finally {
 *     executor.shutdown();
 *     try {
 *         if (!executor.awaitTermination(2L, TimeUnit.SECONDS)) {
 *             executor.shutdownNow();
 *             if (!executor.awaitTermination(2L, TimeUnit.SECONDS)) {
 *                 throw new IllegalStateException("the concurrent example executor did not stop");
 *             }
 *         }
 *     } catch (final InterruptedException failure) {
 *         executor.shutdownNow();
 *         Thread.currentThread().interrupt();
 *         throw failure;
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>Calling a blocking update or close while the same thread holds a snapshot deadlocks; use the timed update method
 * instead and close snapshots before closing the engine. A provider must likewise not close its own engine or start a
 * root read of that engine on the provider thread; dependencies use the supplied query context. A provider must not
 * hand a root read of this engine to another thread and wait for it because the engine cannot detect that deadlock. A
 * provider may read a snapshot of a different engine. Opening a nested snapshot while a writer waits for a snapshot
 * held by the same thread also deadlocks. Calls from an update callback or its guarded writer listener to snapshot,
 * update, timed update or close fail immediately.
 * Gate waits ignore interruption until their protocol completes and restore the interrupt flag before returning.
 *
 * <p>{@link #close()} is idempotent and waits for open snapshots and an already-running writer before dropping all memo
 * and input tables. Snapshot creation and updates then fail. Revision, open-snapshot count, statistics and the bounded
 * string form remain available after closure.
 *
 * <h2>Defaults</h2>
 * The diagnostic policy is {@link DiagnosticPolicy#DEFAULT}, maximum provider depth is {@code 128}, no listeners or
 * child executor are configured, no LRU bound is registered, sweeping is disabled, loader durability is
 * {@link Durability#LOW}, parked readers poll cancellation every ten milliseconds, at most 64 cross-task cycle yields
 * are accepted, and writer-wait notifications use a one-second interval.
 *
 * <h2>Performance</h2>
 * A current hit performs one table lookup and one volatile state read. Shallow verification adds one array read and one
 * comparison. Deep verification uses an explicit stack and performs work linear in the dependency edges it visits. A
 * contending read registers one waits-for edge and parks rather than spinning. Concurrent root reads of the same slot
 * share one execution; fan-out results and failure selection remain key ordered under parallel execution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Snapshot
 */
@ApiStatus.Experimental
public final class IncrementalQueryEngine implements AutoCloseable {

    /**
     * Default maximum provider execution depth.
     *
     * <p>Each active level nests one provider and its engine frames on the evaluating thread. With trivial providers a
     * chain overflows at roughly 400 to 500 levels on a platform thread with the default one-megabyte stack and at
     * about 200 on a virtual thread. 128 leaves room for provider code on a default platform stack, so a depth failure
     * stops deep recursion before the stack does.
     */
    private static final int DEFAULT_MAX_DEPTH = 128;

    /**
     * Largest accepted provider execution depth.
     */
    private static final int MAX_DEPTH = 100_000;

    /**
     * Default interval between writer-wait notifications.
     */
    private static final long DEFAULT_WAITING_INTERVAL_NANOS = 1_000_000_000L;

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
     * Evaluation tables, counters and tracing.
     */
    @NotNull
    private final QueryRuntime runtime;

    /**
     * Snapshot, writer and close protocol.
     */
    @NotNull
    private final RevisionGate gate;

    /**
     * Creates one engine from a builder snapshot.
     *
     * @param diagnosticPolicy the provider diagnostic policy
     * @param maxDepth the provider-depth bound
     * @param listeners copied listener registrations
     * @param waitingIntervalNanos the writer-wait notification interval
     * @param executor the caller-owned fan-out executor, or {@code null}
     * @param waitPollNanos the parked-wait cancellation interval
     * @param maxYields the cross-task cycle retry limit
     * @param hook the deterministic scheduling seam, or {@code null}
     * @param lruQueries registration-ordered bounded query definitions
     * @param lruCapacities capacities parallel to {@code lruQueries}
     * @param sweepAfter positive sweep age, or zero when disabled
     * @param loaderDurabilities loader-durability overrides
     */
    private IncrementalQueryEngine(@NotNull final DiagnosticPolicy diagnosticPolicy, final int maxDepth,
                                   @NotNull final List<IncrementalQueryListener> listeners,
                                   final long waitingIntervalNanos, @Nullable final Executor executor,
                                   final long waitPollNanos, final int maxYields, @Nullable final ScheduleHook hook,
                                   @NotNull final QueryDef<?, ?>[] lruQueries,
                                   @NotNull final int[] lruCapacities, final int sweepAfter,
                                   @NotNull final IdentityHashMap<InputDef<?, ?>, Durability> loaderDurabilities) {
        this.runtime = new QueryRuntime(
                diagnosticPolicy, maxDepth, listeners, executor, waitPollNanos, maxYields, hook,
                lruQueries, lruCapacities, sweepAfter, loaderDurabilities);
        this.gate = new RevisionGate(waitingIntervalNanos);
    }

    /**
     * Starts a reusable builder with the documented defaults.
     *
     * @return a new mutable builder
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Opens a blocking snapshot without caller-requested cancellation.
     *
     * @return a new open snapshot of the current revision
     * @throws IllegalStateException if close began or an update callback re-enters
     */
    @NotNull
    @Blocking
    public Snapshot snapshot() {
        return this.snapshot(Cancellation.NONE);
    }

    /**
     * Opens a blocking snapshot linked to one caller request token.
     *
     * <p>An already-cancelled request still produces an open, counted snapshot whose first read reports
     * {@link CancelReason#REQUESTED}. The call waits uninterruptibly behind a writer, then restores the caller's
     * interrupt status before returning.
     *
     * @param requestCancellation the caller request token
     * @return a new open snapshot of the current revision
     * @throws NullPointerException if {@code requestCancellation} is {@code null}
     * @throws IllegalStateException if close began or an update callback re-enters
     */
    @NotNull
    @Blocking
    public Snapshot snapshot(@NotNull final Cancellation requestCancellation) {
        return this.gate.open(this, this.runtime,
                Objects.requireNonNull(requestCancellation, "requestCancellation"));
    }

    /**
     * Applies one buffered input update after every older snapshot releases the writer gate.
     *
     * <p>The callback runs on the calling thread with the gate lock released. A throwing callback applies nothing,
     * installs a fresh token for the unchanged revision and rethrows the exact unchecked throwable.
     *
     * @param changes the callback that records final input states
     * @throws NullPointerException if {@code changes} is {@code null}
     * @throws IllegalStateException if close began or an update callback re-enters
     */
    @Blocking
    public void update(@NotNull final Consumer<? super InputWriter> changes) {
        this.gate.update(this.runtime, this.runtime.listeners(), Objects.requireNonNull(changes, "changes"),
                Long.MAX_VALUE, false);
    }

    /**
     * Attempts an update within one deadline shared by writer and snapshot waits.
     *
     * <p>{@link Duration#ZERO} performs no waiting but runs the callback when the gate is immediately available. A
     * duration too large for nanoseconds saturates to an effectively unbounded timeout. Returning {@code true} means
     * the callback
     * returned normally, even when it produced no change.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=incrementalTryUpdate :
     * try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
     *     return engine.tryUpdate(
     *             writer -> writer.set(TEXT, "a.cfg", "abc"), Duration.ofMillis(100));
     * }
     * }
     * <!-- @formatter:on -->
     *
     * @param changes the callback that records final input states
     * @param timeout the non-negative total wait duration
     * @return {@code true} when the callback ran and returned normally; {@code false} when the deadline expired first
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code timeout} is negative
     * @throws IllegalStateException if close began or an update callback re-enters
     */
    @Blocking
    public boolean tryUpdate(@NotNull final Consumer<? super InputWriter> changes,
                             @NotNull final Duration timeout) {
        final Consumer<? super InputWriter> checkedChanges = Objects.requireNonNull(changes, "changes");
        final Duration checkedTimeout = Objects.requireNonNull(timeout, "timeout");
        if (checkedTimeout.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative: " + checkedTimeout);
        }
        final long nanos;
        try {
            nanos = checkedTimeout.toNanos();
        } catch (final ArithmeticException ignored) {
            return this.gate.update(
                    this.runtime, this.runtime.listeners(), checkedChanges, Long.MAX_VALUE, true);
        }
        return this.gate.update(this.runtime, this.runtime.listeners(), checkedChanges, nanos, true);
    }

    /**
     * Returns the current revision through a volatile read, including after close.
     *
     * @return the positive current or final revision
     */
    @Contract(pure = true)
    public long revision() {
        return this.gate.revision();
    }

    /**
     * Returns the number of snapshots whose writer-gate hold has not been released.
     *
     * @return the non-negative point-in-time open count
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int openSnapshots() {
        return this.gate.openSnapshots();
    }

    /**
     * Writes a Graphviz DOT view of retained query slots and their recorded dependencies.
     *
     * <p>The revision is sampled before slot traversal. Each slot state is sampled once, so a dump concurrent with
     * reads or an update is deterministic for those samples but need not represent one atomic revision. Call the
     * method while no update runs for a consistent graph. Values are never rendered. The cost is linear in retained
     * slots and recorded dependencies plus sorting each query table by slot creation order. A query description or
     * input-key string conversion that throws {@link RuntimeException} renders as {@code ?}. After close the method
     * writes an empty graph at the final revision. If the destination throws, the exception propagates and partial
     * output may remain.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=incrementalDumpGraph :
     * try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
     *     engine.update(writer -> writer.set(TEXT, "a.cfg", "abc"));
     *     try (Snapshot snapshot = engine.snapshot()) {
     *         snapshot.get(LENGTH, "a.cfg");
     *     }
     *     final StringBuilder dot = new StringBuilder();
     *     engine.dumpGraph(dot);
     *     return dot.toString();
     * }
     * }
     * <!-- @formatter:on -->
     *
     * @param out the append destination
     * @throws NullPointerException if {@code out} is {@code null}
     * @throws IOException if {@code out} throws
     */
    @Blocking
    public void dumpGraph(@NotNull final Appendable out) throws IOException {
        this.runtime.dumpGraph(Objects.requireNonNull(out, "out"), this.revision());
    }

    /**
     * Returns an immutable snapshot of atomic runtime counters, including after close.
     *
     * @return a new statistics snapshot
     */
    @NotNull
    public QueryStatistics statistics() {
        return this.runtime.statistics();
    }

    /**
     * Starts terminal closure, cancels the current revision and waits for readers and a running writer.
     *
     * <p>Repeated and concurrent calls are idempotent. Waits are uninterruptible and restore the caller's interrupt
     * flag.
     *
     * @throws IllegalStateException if an update callback or guarded writer listener re-enters
     */
    @Override
    @Blocking
    public void close() {
        this.gate.close(this.runtime, this.runtime.listeners());
    }

    /**
     * Returns a bounded summary that remains available after close.
     *
     * @return the current revision, open count and live memo count
     */
    @NotNull
    @Override
    public String toString() {
        return "IncrementalQueryEngine[revision=" + this.revision()
                + ", openSnapshots=" + this.openSnapshots()
                + ", memos=" + this.runtime.liveMemos() + "]";
    }

    /**
     * Returns test-only metadata for one query pair without creating a slot.
     *
     * @param query the query definition
     * @param key the structural key
     * @return literal slot metadata
     */
    @NotNull
    MemoInfo inspect(@NotNull final QueryDef<?, ?> query, @NotNull final Object key) {
        return this.runtime.inspect(query, key);
    }

    /**
     * Returns the retained slot count for one definition in deterministic maintenance tests.
     *
     * @param query the query definition
     * @return the non-negative retained slot count
     */
    long querySlotCount(@NotNull final QueryDef<?, ?> query) {
        return this.runtime.querySlotCount(query);
    }

    /**
     * Returns test-only metadata for one input pair without creating a slot.
     *
     * @param input the input definition
     * @param key the structural key
     * @return literal input-state metadata
     */
    @NotNull
    InputInfo inspectInput(@NotNull final InputDef<?, ?> input, @NotNull final Object key) {
        return this.runtime.inspectInput(input, key);
    }

    /**
     * Returns the number of accepted cross-task cycle yields for deterministic tests.
     *
     * @return the non-negative yield count
     */
    long yields() {
        return this.runtime.yields();
    }

    /**
     * Returns the point-in-time number of tasks parked on query claims.
     *
     * @return the non-negative waiter count
     */
    int waitingTasks() {
        return this.runtime.waitingTasks();
    }

    /**
     * Returns the package-private writer-preference test seam.
     *
     * @return the current blocked opener count
     */
    int waitingOpeners() {
        return this.gate.waitingOpeners();
    }

    /**
     * Configures immutable incremental engines and may build independent instances repeatedly.
     *
     * <p>The mutable builder is confined to one thread. Each build copies listener registrations and snapshots every
     * setting; later builder changes do not affect an existing engine.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see IncrementalQueryEngine#builder()
     */
    @ApiStatus.Experimental
    public static final class Builder {

        /**
         * Mutable provider diagnostic policy.
         */
        @NotNull
        private DiagnosticPolicy diagnosticPolicy = DiagnosticPolicy.DEFAULT;

        /**
         * Mutable provider-depth limit.
         */
        private int maxDepth = DEFAULT_MAX_DEPTH;

        /**
         * Mutable registration-ordered listener list.
         */
        @NotNull
        private final ArrayList<IncrementalQueryListener> listeners = new ArrayList<>();

        /**
         * Mutable writer-wait notification interval.
         */
        private long waitingIntervalNanos = DEFAULT_WAITING_INTERVAL_NANOS;

        /**
         * Optional caller-owned executor retained by built engines.
         */
        @Nullable
        private Executor executor;

        /**
         * Mutable parked-wait cancellation interval.
         */
        private long waitPollNanos = DEFAULT_WAIT_POLL_NANOS;

        /**
         * Mutable cross-task cycle retry limit.
         */
        private int maxYields = DEFAULT_MAX_YIELDS;

        /**
         * Registration-ordered per-definition LRU capacities.
         */
        @NotNull
        private final LinkedHashMap<QueryDef<?, ?>, Integer> lruCapacities = new LinkedHashMap<>();

        /**
         * Revision age after which stale query slots are swept, or zero when disabled.
         */
        private int sweepAfter;

        /**
         * Identity-addressed loader-durability overrides.
         */
        @NotNull
        private final IdentityHashMap<InputDef<?, ?>, Durability> loaderDurabilities = new IdentityHashMap<>();

        /**
         * Optional deterministic scheduling seam used by concurrency tests.
         */
        @Nullable
        private ScheduleHook scheduleHook;

        /**
         * Creates a builder with the documented defaults.
         */
        private Builder() {
        }

        /**
         * Selects the policy used by provider diagnostic collectors.
         *
         * @param policy the non-null immutable policy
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
         * Selects the maximum number of simultaneously executing providers across a root and its children.
         *
         * <p>Nested provider reads, and fan-out children run inline, execute on the evaluating thread's Java stack, one
         * provider per active level. The default of 128 leaves room for provider code on a platform thread with the
         * default stack. With trivial providers a chain overflows at roughly 400 to 500 levels on a one-megabyte
         * platform stack and at about 200 on a virtual thread, whose carrier stack also has to absorb parking while
         * deep. Deeper chains need this limit raised and evaluation on a thread with a larger stack, for example one
         * created by {@code Thread.ofPlatform().stackSize(...)}. A {@link StackOverflowError} is not a recoverable
         * query failure: it can strike inside the engine's own locking and leave other callers blocked, so the limit
         * must stop recursion first.
         *
         * @param maxDepth the inclusive limit from {@code 1} through {@code 100000}
         * @return this reusable builder
         * @throws IllegalArgumentException if {@code maxDepth} is outside the accepted range
         */
        @NotNull
        @Contract("_ -> this")
        public Builder maxDepth(@Range(from = 1, to = MAX_DEPTH) final int maxDepth) {
            if (maxDepth < 1 || maxDepth > MAX_DEPTH) {
                throw new IllegalArgumentException(
                        "maxDepth must be between 1 and 100000: " + maxDepth);
            }
            this.maxDepth = maxDepth;
            return this;
        }

        /**
         * Retains a caller-owned executor for concurrent {@code forkAll} children.
         *
         * <p>The engine offers one command per child and uses a helping join, so rejected or silently dropped commands
         * run on the joining thread. {@link Executor#execute(Runnable)} must return promptly and obey the executor
         * memory-consistency contract. The engine never shuts the executor down, and closing the engine does not affect
         * it. Omitting the setting runs children inline in key order; results and failure selection are identical. A
         * root that has yielded eight times to a cycle across tasks no longer uses the executor.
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
         * Appends one independent listener registration.
         *
         * @param listener the thread-safe non-blocking listener
         * @return this reusable builder
         * @throws NullPointerException if {@code listener} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder listener(@NotNull final IncrementalQueryListener listener) {
            this.listeners.add(Objects.requireNonNull(listener, "listener"));
            return this;
        }

        /**
         * Bounds retained values of one query definition by least-recent verification order.
         *
         * <p>Maintenance runs after every update callback that returns normally, including a no-change update. Values
         * over the capacity are dropped oldest verification first, with slot creation order breaking ties.
         * Dependencies, accumulations and revision metadata remain until sweeping removes the slot. Repeating the call
         * replaces the capacity without changing the definition's maintenance order.
         *
         * @param query the identity-addressed query definition to bound
         * @param capacity the positive number of values to retain
         * @return this reusable builder
         * @throws NullPointerException if {@code query} is {@code null}
         * @throws IllegalArgumentException if {@code capacity} is not positive
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder lru(@NotNull final QueryDef<?, ?> query,
                           @Range(from = 1, to = Integer.MAX_VALUE) final int capacity) {
            final QueryDef<?, ?> checkedQuery = Objects.requireNonNull(query, "query");
            if (capacity < 1) {
                throw new IllegalArgumentException("capacity must be positive: " + capacity);
            }
            this.lruCapacities.put(checkedQuery, capacity);
            return this;
        }

        /**
         * Removes query slots not verified during a bounded number of revisions.
         *
         * <p>Sweeping runs only after an update advances the revision. A memo verified exactly at the age boundary
         * remains; older memos and every empty query slot are removed. Input slots are never swept. Omitting the
         * setting disables sweeping, and repeating the call replaces the previous age.
         *
         * @param revisions the positive number of revisions to retain unverified query slots
         * @return this reusable builder
         * @throws IllegalArgumentException if {@code revisions} is not positive
         */
        @NotNull
        @Contract("_ -> this")
        public Builder sweepAfter(@Range(from = 1, to = Integer.MAX_VALUE) final int revisions) {
            if (revisions < 1) {
                throw new IllegalArgumentException("sweepAfter must be positive: " + revisions);
            }
            this.sweepAfter = revisions;
            return this;
        }

        /**
         * Selects the durability recorded for values and absences produced by one input loader.
         *
         * <p>The default for every loader-backed definition is {@link Durability#LOW}. Repeating the call replaces the
         * durability. The setting does not apply to values explicitly published through {@link InputWriter#set}.
         *
         * @param input the loader-backed input definition
         * @param durability the durability of lazily loaded states
         * @return this reusable builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code input} has no loader
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder loaderDurability(@NotNull final InputDef<?, ?> input,
                                        @NotNull final Durability durability) {
            final InputDef<?, ?> checkedInput = Objects.requireNonNull(input, "input");
            final Durability checkedDurability = Objects.requireNonNull(durability, "durability");
            if (checkedInput.loader() == null) {
                throw new IllegalArgumentException("input \"" + checkedInput.name() + "\" has no loader");
            }
            this.loaderDurabilities.put(checkedInput, checkedDurability);
            return this;
        }

        /**
         * Selects a shorter positive listener interval for bounded concurrency tests.
         *
         * @param nanos the positive interval in nanoseconds
         * @return this reusable builder
         * @throws IllegalArgumentException if {@code nanos} is less than one
         */
        @NotNull
        @Contract("_ -> this")
        Builder writerWaitingInterval(final long nanos) {
            if (nanos < 1L) {
                throw new IllegalArgumentException("writerWaitingInterval must be positive: " + nanos);
            }
            this.waitingIntervalNanos = nanos;
            return this;
        }

        /**
         * Selects a shorter positive wait poll interval for deterministic cancellation tests.
         *
         * @param nanos the positive interval in nanoseconds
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
         * Selects the accepted number of cross-task cycle yields for deterministic tests.
         *
         * @param limit the inclusive limit from {@code 0} through {@code 1000000}
         * @return this reusable builder
         * @throws IllegalArgumentException if {@code limit} is outside the accepted range
         */
        @NotNull
        @Contract("_ -> this")
        Builder maxYields(@Range(from = 0, to = MAX_YIELDS) final int limit) {
            if (limit < 0 || limit > MAX_YIELDS) {
                throw new IllegalArgumentException("maxYields must be between 0 and 1000000: " + limit);
            }
            this.maxYields = limit;
            return this;
        }

        /**
         * Installs the non-blocking scheduling seam used by deterministic concurrency tests.
         *
         * @param hook the scheduling observer
         * @return this reusable builder
         * @throws NullPointerException if {@code hook} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        Builder scheduleHook(@NotNull final ScheduleHook hook) {
            this.scheduleHook = Objects.requireNonNull(hook, "hook");
            return this;
        }

        /**
         * Creates an independent engine from the current settings.
         *
         * @return a new open engine at revision one
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public IncrementalQueryEngine build() {
            final QueryDef<?, ?>[] queries = this.lruCapacities.keySet().toArray(QueryDef<?, ?>[]::new);
            final int[] capacities = new int[queries.length];
            int index = 0;
            for (final Map.Entry<QueryDef<?, ?>, Integer> entry : this.lruCapacities.entrySet()) {
                capacities[index] = entry.getValue();
                index++;
            }
            return new IncrementalQueryEngine(
                    this.diagnosticPolicy, this.maxDepth, List.copyOf(this.listeners), this.waitingIntervalNanos,
                    this.executor, this.waitPollNanos, this.maxYields, this.scheduleHook,
                    queries, capacities, this.sweepAfter, new IdentityHashMap<>(this.loaderDurabilities));
        }
    }
}
