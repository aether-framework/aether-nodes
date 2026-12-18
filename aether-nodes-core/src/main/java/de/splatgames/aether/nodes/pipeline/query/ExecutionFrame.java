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
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.pipeline.query.engine.FixpointLoop;
import de.splatgames.aether.nodes.pipeline.query.engine.LoopHead;
import de.splatgames.aether.nodes.pipeline.query.engine.YieldSignal;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Combines one mutable provider execution with the public context handed to that provider.
 *
 * <p>One allocation therefore owns the claimed slot, task-local frame position, dependency and accumulator buffers,
 * optional diagnostics and invalidation state. Buffers are trimmed only when the execution publishes a memo. Mutable
 * execution state is confined to the thread currently running the owning task. Immutable identity fields and the
 * volatile description, loop and fallback registry may also be accessed by descendant tasks while an ancestor is
 * blocked in a fan-out join. The registry itself accepts concurrent participant hand-overs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExecutionFrame implements QueryContext, LoopHead {

    /**
     * Maximum dependencies or accumulated values accepted from one provider execution.
     */
    private static final int MAX_ENTRIES = 1_048_576;

    /**
     * VarHandle publishing the first immutable description created by concurrent sibling tasks.
     */
    @NotNull
    private static final VarHandle DESCRIPTION;

    /**
     * VarHandle installing a fixpoint loop from the owning task or one of its descendants.
     */
    @NotNull
    private static final VarHandle LOOP;

    /**
     * VarHandle installing the concurrent fallback registry on first participant hand-over.
     */
    @NotNull
    private static final VarHandle FALLBACK_SLOTS;

    static {
        try {
            final MethodHandles.Lookup lookup = MethodHandles.lookup();
            DESCRIPTION = lookup.findVarHandle(ExecutionFrame.class, "description", QueryFrame.class);
            LOOP = lookup.findVarHandle(ExecutionFrame.class, "loop", FixpointLoop.class);
            FALLBACK_SLOTS = lookup.findVarHandle(
                    ExecutionFrame.class, "fallbackSlots", ConcurrentLinkedQueue.class);
        } catch (final ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    /**
     * Owning evaluator.
     */
    @NotNull
    final QueryEvaluator evaluator;

    /**
     * Task whose stack contains the frame while active.
     */
    @NotNull
    final QueryTask task;

    /**
     * Claimed query slot.
     */
    @NotNull
    final Slot slot;

    /**
     * Erased query definition invoked by the evaluator.
     */
    @NotNull
    final QueryDef<?, ?> definition;

    /**
     * Erased non-array structural key.
     */
    @NotNull
    final Object key;

    /**
     * Task-local stack index assigned before the push.
     */
    final int index;

    /**
     * Lowest fixpoint head on which this execution's value depends, confined to the task thread.
     */
    @Nullable
    ExecutionFrame dependsOn;

    /**
     * Loop whose stale provisional claim this execution replaced, confined to the task thread.
     */
    @Nullable
    FixpointLoop takenOverFrom;

    /**
     * Stale provisional claim restored if this take-over leaves before publishing, confined to the task thread.
     */
    @Nullable
    Running replacedProvisionalClaim;

    /**
     * Exact active claim retained by the owning task until its slot transition completes.
     */
    @Nullable
    Running claim;

    /**
     * Installed loop for a fixpoint head, published by the owning task or a descendant.
     */
    @Nullable
    private volatile FixpointLoop loop;

    /**
     * Slots handed to this fallback head, installed lazily and appended by participant threads.
     */
    @Nullable
    private volatile ConcurrentLinkedQueue<Slot> fallbackSlots;

    /**
     * Growable dependency buffer in read order.
     */
    @NotNull
    private Slot[] deps = new Slot[8];

    /**
     * Number of populated dependency entries.
     */
    private int depCount;

    /**
     * Growable packed side-channel tags, allocated on first accumulation.
     */
    @Nullable
    private long[] tags;

    /**
     * Growable side-channel values parallel to {@link #tags}.
     */
    @Nullable
    private Object[] values;

    /**
     * Number of populated side-channel entries.
     */
    private int accCount;

    /**
     * Lazily created provider collector.
     */
    @Nullable
    private Diagnostics diagnostics;

    /**
     * Whether context methods may still be used.
     */
    private boolean active;

    /**
     * Whether a pending query signal must survive provider catch code.
     */
    private boolean unwinding;

    /**
     * Original signal rethrown after a provider swallows it.
     */
    @Nullable
    private Throwable pendingSignal;

    /**
     * Lazily published public frame shared with concurrently describing sibling tasks.
     */
    @Nullable
    private volatile QueryFrame description;

    /**
     * Creates an inactive frame for one successfully claimed empty slot.
     *
     * @param evaluator the owning evaluator
     * @param task the owning task
     * @param slot the claimed query slot
     * @param definition the erased query definition
     * @param key the non-array structural key
     * @param index the next task-local stack index
     * @throws NullPointerException if a reference argument is {@code null}
     */
    ExecutionFrame(@NotNull final QueryEvaluator evaluator, @NotNull final QueryTask task,
                   @NotNull final Slot slot, @NotNull final QueryDef<?, ?> definition,
                   @NotNull final Object key, final int index) {
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
        this.task = Objects.requireNonNull(task, "task");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.definition = Objects.requireNonNull(definition, "definition");
        this.key = Objects.requireNonNull(key, "key");
        this.index = index;
    }

    /**
     * Returns the claimed slot represented by this execution.
     *
     * @return the batch evaluator slot
     */
    @NotNull
    @Override
    public Slot slot() {
        return this.slot;
    }

    /**
     * Returns the query definition associated with this execution.
     *
     * @return the erased query definition
     */
    @NotNull
    @Override
    public QueryDef<?, ?> definition() {
        return this.definition;
    }

    /**
     * Returns the structural key associated with this execution.
     *
     * @return the non-array slot key
     */
    @NotNull
    @Override
    public Object key() {
        return this.key;
    }

    /**
     * Returns the frame's strictly increasing position in its root-to-leaf task chain.
     *
     * @return inherited task depth plus the task-local frame index
     */
    @Override
    public int position() {
        return this.task.baseDepth + this.index;
    }

    /**
     * Returns the loop installed for this frame when it is a fixpoint head.
     *
     * @return the installed loop, possibly merged, or {@code null}
     */
    @Nullable
    FixpointLoop loop() {
        return this.loop;
    }

    /**
     * Atomically installs the first loop created for this fixpoint head.
     *
     * @param candidate the newly prepared loop or demotion root
     * @return the installed winner, which may differ from {@code candidate}
     * @throws NullPointerException if {@code candidate} is {@code null}
     */
    @NotNull
    FixpointLoop installLoop(@NotNull final FixpointLoop candidate) {
        final FixpointLoop checked = Objects.requireNonNull(candidate, "candidate");
        final FixpointLoop witness = (FixpointLoop) LOOP.compareAndExchange(this, null, checked);
        return witness == null ? checked : witness;
    }

    /**
     * Publishes the root that absorbed a loop owned by this frame.
     *
     * @param root the unmerged lower root
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @Override
    public void loop(@NotNull final FixpointLoop root) {
        LOOP.setVolatile(this, Objects.requireNonNull(root, "root"));
    }

    /**
     * Returns or atomically creates the queue of slots handed to this fallback head.
     *
     * @return the stable concurrent registry
     */
    @NotNull
    @SuppressWarnings("unchecked") // The VarHandle field type fixes the queue's Slot element convention.
    ConcurrentLinkedQueue<Slot> fallbackSlots() {
        final ConcurrentLinkedQueue<Slot> current = this.fallbackSlots;
        if (current != null) {
            return current;
        }
        final ConcurrentLinkedQueue<Slot> created = new ConcurrentLinkedQueue<>();
        final ConcurrentLinkedQueue<Slot> witness =
                (ConcurrentLinkedQueue<Slot>) FALLBACK_SLOTS.compareAndExchange(this, null, created);
        return witness == null ? created : witness;
    }

    /**
     * Returns the fallback registry without allocating one.
     *
     * @return the existing concurrent registry, or {@code null}
     */
    @Nullable
    ConcurrentLinkedQueue<Slot> existingFallbackSlots() {
        return this.fallbackSlots;
    }

    /**
     * Marks the frame active immediately after it is pushed.
     */
    void activate() {
        this.active = true;
    }

    /**
     * Invalidates every public context method after publication or reversion.
     */
    void invalidate() {
        this.active = false;
    }

    /**
     * Reports whether an original signal must be rethrown despite provider catch code.
     *
     * @return {@code true} after query failure, depth or cycle handling marks the frame
     */
    boolean unwinding() {
        return this.unwinding;
    }

    /**
     * Marks this frame as unwinding with the original terminal signal.
     *
     * @param signal the signal this frame must preserve
     * @throws NullPointerException if {@code signal} is {@code null}
     */
    void unwind(@NotNull final Throwable signal) {
        Objects.requireNonNull(signal, "signal");
        if (!this.unwinding) {
            this.unwinding = true;
            this.pendingSignal = signal;
        }
    }

    /**
     * Returns the non-null signal stored by {@link #unwind(Throwable)}.
     *
     * @return the original terminal signal
     */
    @NotNull
    Throwable pendingSignal() {
        return Objects.requireNonNull(this.pendingSignal, "pendingSignal");
    }

    /**
     * Appends one dependency before its slot state is consulted.
     *
     * @param dependency the slot being read
     * @throws NullPointerException if {@code dependency} is {@code null}
     * @throws IllegalStateException if the per-execution dependency cap is exceeded
     */
    void addDependency(@NotNull final Slot dependency) {
        Objects.requireNonNull(dependency, "dependency");
        if (this.depCount == MAX_ENTRIES) {
            throw new IllegalStateException("query \"" + this.definition.name()
                    + "\" recorded more than 1048576 dependencies");
        }
        if (this.depCount == this.deps.length) {
            this.deps = Arrays.copyOf(this.deps, Math.min(MAX_ENTRIES, this.deps.length * 2));
        }
        this.deps[this.depCount] = dependency;
        this.depCount++;
    }

    /**
     * Returns an exact immutable-by-convention copy for memo publication.
     *
     * @return the shared empty array or an exact dependency copy
     */
    @NotNull
    Slot[] dependencies() {
        return this.depCount == 0 ? Memo.EMPTY_DEPS : Arrays.copyOf(this.deps, this.depCount);
    }

    /**
     * Returns an exact packed-tag copy for memo publication.
     *
     * @return the exact tags, or {@code null} when nothing was accumulated
     */
    @Nullable
    long[] tags() {
        return this.accCount == 0 ? null : Arrays.copyOf(Objects.requireNonNull(this.tags, "tags"), this.accCount);
    }

    /**
     * Returns an exact side-channel-value copy for memo publication.
     *
     * @return the exact values, or {@code null} when nothing was accumulated
     */
    @Nullable
    Object[] accumulatedValues() {
        return this.accCount == 0
                ? null
                : Arrays.copyOf(Objects.requireNonNull(this.values, "values"), this.accCount);
    }

    /**
     * Returns the collector when one was allocated.
     *
     * @return the provider collector, or {@code null}
     */
    @Nullable
    Diagnostics allocatedDiagnostics() {
        return this.diagnostics;
    }

    /**
     * Drops iteration-local dependencies, side-channel values and the diagnostic collector before re-invocation.
     *
     * <p>Published loop identity and the immutable frame description remain intact. Cleared array cells do not retain
     * values from a non-converging iteration.
     */
    void resetForIteration() {
        Arrays.fill(this.deps, 0, this.depCount, null);
        this.depCount = 0;
        if (this.tags != null) {
            Arrays.fill(this.tags, 0, this.accCount, 0L);
        }
        if (this.values != null) {
            Arrays.fill(this.values, 0, this.accCount, null);
        }
        this.accCount = 0;
        this.diagnostics = null;
    }

    /**
     * Returns or creates the bounded public frame description.
     *
     * @return the cached immutable public frame
     */
    @NotNull
    @Override
    @SuppressWarnings("unchecked") // Definition and key types were paired by QueryEvaluator.fetch.
    public QueryFrame description() {
        final QueryFrame current = this.description;
        if (current != null) {
            return current;
        }
        final QueryDef<Object, ?> typed = (QueryDef<Object, ?>) this.definition;
        final QueryFrame created = new QueryFrame(this.definition, this.key, typed.describe(this.key));
        final QueryFrame witness = (QueryFrame) DESCRIPTION.compareAndExchange(this, null, created);
        return witness == null ? created : witness;
    }

    /**
     * Reads and records another query slot through the owning evaluator.
     *
     * <p>A failed-provider or depth signal that reaches this context remains pending even when provider catch code
     * returns normally. A cycle signal is handled by its cycle participants and may instead be recovered outside the
     * cycle after their slots revert. A fixpoint-cycle read may return a provisional value and mark this frame for
     * provisional publication rather than ordinary memoization.
     *
     * @param <K> the key type
     * @param <V> the result type
     * @param query the query definition
     * @param key the structural key
     * @return the non-null query value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if this context has finished
     * @throws de.splatgames.aether.nodes.control.CancelledException if the task token is cancelled
     * @throws QueryException if the dependency cycles, exceeds depth, fails or exceeds a fixpoint iteration limit
     */
    @NotNull
    @Override
    public <K, V> V get(@NotNull final QueryDef<K, V> query, @NotNull final K key) {
        this.requireActive();
        try {
            return this.evaluator.fetch(this.task, query, key);
        } catch (final QueryFailedException | QueryDepthException | YieldSignal signal) {
            this.unwind(signal);
            throw signal;
        }
    }

    /**
     * Reads a required input through the owning evaluator.
     *
     * @param <K> the key type
     * @param <V> the value type
     * @param input the input definition
     * @param key the structural key
     * @return the non-null input value
     */
    @NotNull
    @Override
    public <K, V> V input(@NotNull final InputDef<K, V> input, @NotNull final K key) {
        this.requireActive();
        return this.evaluator.readRequiredInput(this.task, input, key);
    }

    /**
     * Reads an optional input through the owning evaluator.
     *
     * @param <K> the key type
     * @param <V> the value type
     * @param input the input definition
     * @param key the structural key
     * @return the value, or {@code null}
     */
    @Nullable
    @Override
    public <K, V> V inputOrNull(@NotNull final InputDef<K, V> input, @NotNull final K key) {
        this.requireActive();
        return this.evaluator.readInput(this.task, input, key);
    }

    /**
     * Appends one side-channel value tagged with the current dependency position.
     *
     * @param <T> the value type
     * @param accumulator the side-channel family
     * @param value the immutable value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the accumulation limit is exceeded
     */
    @Override
    public <T> void accumulate(@NotNull final Accumulator<T> accumulator, @NotNull final T value) {
        this.requireActive();
        Objects.requireNonNull(accumulator, "accumulator");
        Objects.requireNonNull(value, "value");
        if (this.accCount == MAX_ENTRIES) {
            throw new IllegalStateException("query \"" + this.definition.name()
                    + "\" accumulated more than 1048576 values");
        }
        if (this.tags == null) {
            this.tags = new long[8];
            this.values = new Object[8];
        } else if (this.accCount == this.tags.length) {
            final int size = Math.min(MAX_ENTRIES, this.tags.length * 2);
            this.tags = Arrays.copyOf(this.tags, size);
            this.values = Arrays.copyOf(Objects.requireNonNull(this.values, "values"), size);
        }
        this.tags[this.accCount] = ((long) accumulator.index() << 32) | (this.depCount & 0xffff_ffffL);
        Objects.requireNonNull(this.values, "values")[this.accCount] = value;
        this.accCount++;
    }

    /**
     * Lazily creates the sink-backed provider collector.
     *
     * @return the same collector throughout the active execution
     */
    @NotNull
    @Override
    public Diagnostics diagnostics() {
        this.requireActive();
        if (this.diagnostics == null) {
            this.diagnostics = Diagnostics.builder()
                    .policy(this.evaluator.diagnosticPolicy())
                    .sink(diagnostic -> this.accumulate(Accumulator.DIAGNOSTICS, diagnostic))
                    .retain(false)
                    .build();
        }
        return this.diagnostics;
    }

    /**
     * Delegates deterministic child fan-out to the owning evaluator.
     *
     * <p>A failed-provider or depth signal remains pending if provider catch code returns normally. Cycle
     * participants retain their cycle-specific recovery behavior. Fixpoint children can return provisional values and
     * mark the joining frame for provisional publication rather than ordinary memoization.
     *
     * @param <K> the key type
     * @param <V> the result type
     * @param query the child query definition
     * @param keys the ordered child keys
     * @return an unmodifiable result list in key order
     * @throws NullPointerException if an argument or key element is {@code null}
     * @throws IllegalArgumentException if a key element is an array
     * @throws IllegalStateException if this context has finished
     * @throws de.splatgames.aether.nodes.control.CancelledException if the task token is cancelled
     * @throws QueryException if a child cycles, exceeds depth, fails or exceeds a fixpoint iteration limit
     */
    @NotNull
    @Override
    public <K, V> List<V> forkAll(@NotNull final QueryDef<K, V> query,
                                  @NotNull final List<? extends K> keys) {
        this.requireActive();
        try {
            return this.evaluator.forkAll(this, query, keys);
        } catch (final QueryFailedException | QueryDepthException | YieldSignal signal) {
            this.unwind(signal);
            throw signal;
        }
    }

    /**
     * Accepts the incremental-engine marker as a no-op for the batch evaluator.
     */
    @Override
    public void reportUntrackedRead() {
        this.requireActive();
    }

    /**
     * Returns the active task token.
     *
     * @return the root or linked child token
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        this.requireActive();
        return this.task.token;
    }

    /**
     * Polls the active task token.
     */
    @Override
    public void checkCancelled() {
        this.requireActive();
        this.task.token.checkCancelled();
    }

    /**
     * Returns the batch evaluator's fixed revision.
     *
     * @return zero
     */
    @Override
    public long revision() {
        this.requireActive();
        return 0L;
    }

    /**
     * Rejects every operation after the provider execution has completed.
     *
     * @throws IllegalStateException if the provider execution has completed
     */
    private void requireActive() {
        if (!this.active) {
            throw new IllegalStateException(
                    "this query context belongs to an execution that already finished");
        }
    }
}
