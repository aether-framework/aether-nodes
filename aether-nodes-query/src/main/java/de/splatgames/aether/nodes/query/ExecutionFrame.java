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
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDepthException;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.pipeline.query.engine.CycleSignal;
import de.splatgames.aether.nodes.pipeline.query.engine.FixpointLoop;
import de.splatgames.aether.nodes.pipeline.query.engine.LoopHead;
import de.splatgames.aether.nodes.pipeline.query.engine.YieldSignal;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Combines one provider invocation with the tracked incremental context handed to it.
 *
 * <p>The dependency, side-channel, diagnostic and unwinding behavior mirrors
 * {@code de.splatgames.aether.nodes.pipeline.query.ExecutionFrame}. Incremental metadata additionally records minimum
 * durability and whether the provider reported an untracked read. Dependency buffers, side channels, diagnostics,
 * durability and unwinding state are confined to the thread running the owning task. The {@link LoopHead} and inherited
 * cycle-frame methods are engine internals; provider code must not reach them by casting its {@link QueryContext}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("EnumOrdinal") // Durability declaration order is the persisted vector-index contract.
final class ExecutionFrame extends ActiveEntry implements QueryContext, LoopHead {

    /**
     * VarHandle installing a fixpoint loop from the owner or a descendant task.
     */
    @NotNull
    private static final VarHandle LOOP;

    /**
     * VarHandle installing the concurrent fallback registry on first hand-over.
     */
    @NotNull
    private static final VarHandle FALLBACK_SLOTS;

    static {
        try {
            final MethodHandles.Lookup lookup = MethodHandles.lookup();
            LOOP = lookup.findVarHandle(ExecutionFrame.class, "loop", FixpointLoop.class);
            FALLBACK_SLOTS = lookup.findVarHandle(
                    ExecutionFrame.class, "fallbackSlots", ConcurrentLinkedQueue.class);
        } catch (final ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    /**
     * Maximum dependencies or accumulated values accepted from one provider execution.
     */
    private static final int MAX_ENTRIES = 1_048_576;

    /**
     * Owning runtime.
     */
    @NotNull
    private final QueryRuntime runtime;

    /**
     * Previous memo available for early cutoff, or {@code null} on first execution.
     */
    @Nullable
    final Memo previous;

    /**
     * Whether execution restores the value of an evicted memo already proved current.
     */
    final boolean restoresEvicted;

    /**
     * Lowest fixpoint head on which this result depends, confined to the task thread.
     */
    @Nullable
    ExecutionFrame dependsOn;

    /**
     * Loop whose stale provisional claim this execution replaced, confined to the task thread.
     */
    @Nullable
    FixpointLoop takenOverFrom;

    /**
     * Stale provisional claim restored when this take-over fails before publication.
     */
    @Nullable
    Running replacedProvisionalClaim;

    /**
     * Installed loop for a fixpoint head, published by the owner or a descendant.
     */
    @Nullable
    private volatile FixpointLoop loop;

    /**
     * Slots handed to this fallback head, installed lazily and appended concurrently.
     */
    @Nullable
    private volatile ConcurrentLinkedQueue<QuerySlot> fallbackSlots;

    /**
     * Growable dependency buffer in exact read order.
     */
    @NotNull
    private EngineSlot[] deps = new EngineSlot[8];

    /**
     * Number of populated dependency entries.
     */
    private int depCount;

    /**
     * Growable packed side-channel tags, allocated on demand.
     */
    @Nullable
    private long[] tags;

    /**
     * Side-channel values parallel to {@link #tags}.
     */
    @Nullable
    private Object[] values;

    /**
     * Number of populated side-channel entries.
     */
    private int accCount;

    /**
     * Least durable successful or failed tracked read.
     */
    int minDurability = Durability.HIGH.ordinal();

    /**
     * Whether a read occurred that cannot be represented by a slot.
     */
    boolean untracked;

    /**
     * Lazily created sink-backed provider diagnostic collector.
     */
    @Nullable
    private Diagnostics diagnostics;

    /**
     * Whether public context methods remain valid.
     */
    private boolean active;

    /**
     * Whether a terminal query signal survived provider catch code.
     */
    private boolean unwinding;

    /**
     * First terminal signal that must be rethrown.
     */
    @Nullable
    private Throwable pendingSignal;

    /**
     * Creates an inactive frame under an installed running claim.
     *
     * @param runtime the owning query runtime
     * @param slot the claimed query slot
     * @param task the owning task
     * @param index the task-local stack position
     * @param claim the exact running claim
     * @param previous the previous memo, or {@code null}
     * @param restoresEvicted whether execution restores a clean evicted memo
     * @throws NullPointerException if a required reference argument is {@code null}
     */
    ExecutionFrame(@NotNull final QueryRuntime runtime, @NotNull final QuerySlot slot,
                   @NotNull final QueryTask task, final int index, @NotNull final Running claim,
                   @Nullable final Memo previous, final boolean restoresEvicted) {
        super(slot, task, index, claim);
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.previous = previous;
        this.restoresEvicted = restoresEvicted;
    }

    /**
     * Returns the loop installed when the frame became a fixpoint head.
     *
     * @return the installed loop, possibly merged, or {@code null}
     */
    @Nullable
    FixpointLoop loop() {
        return this.loop;
    }

    /**
     * Atomically installs the first loop prepared for this fixpoint head.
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
     * Publishes the lower root that absorbed a loop owned by the frame.
     *
     * @param root the unmerged lower root
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @Override
    public void loop(@NotNull final FixpointLoop root) {
        LOOP.setVolatile(this, Objects.requireNonNull(root, "root"));
    }

    /**
     * Returns or atomically creates the registry of slots handed to this fallback head.
     *
     * @return the stable concurrent queue
     */
    @NotNull
    @SuppressWarnings("unchecked") // The VarHandle field fixes the queue's QuerySlot element convention.
    ConcurrentLinkedQueue<QuerySlot> fallbackSlots() {
        final ConcurrentLinkedQueue<QuerySlot> current = this.fallbackSlots;
        if (current != null) {
            return current;
        }
        final ConcurrentLinkedQueue<QuerySlot> created = new ConcurrentLinkedQueue<>();
        final ConcurrentLinkedQueue<QuerySlot> witness =
                (ConcurrentLinkedQueue<QuerySlot>) FALLBACK_SLOTS.compareAndExchange(this, null, created);
        return witness == null ? created : witness;
    }

    /**
     * Returns the fallback registry without allocating one.
     *
     * @return the existing concurrent queue, or {@code null}
     */
    @Nullable
    ConcurrentLinkedQueue<QuerySlot> existingFallbackSlots() {
        return this.fallbackSlots;
    }

    /**
     * Clears iteration-local buffers and incremental metadata before owner re-invocation.
     *
     * <p>Loop identity, description and terminal unwinding state remain intact.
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
        this.minDurability = Durability.HIGH.ordinal();
        this.untracked = false;
    }

    /**
     * Makes context methods valid after the frame is pushed.
     */
    void activate() {
        this.active = true;
    }

    /**
     * Invalidates context methods before the invocation leaves.
     */
    void deactivate() {
        this.active = false;
    }

    /**
     * Appends a dependency before its state is consulted.
     *
     * @param dependency the slot being read
     * @throws NullPointerException if {@code dependency} is {@code null}
     * @throws IllegalStateException if the execution exceeds the dependency limit
     */
    void addDependency(@NotNull final EngineSlot dependency) {
        Objects.requireNonNull(dependency, "dependency");
        if (this.depCount == MAX_ENTRIES) {
            throw new IllegalStateException("query \"" + this.slot.query().name()
                    + "\" recorded more than 1048576 dependencies");
        }
        if (this.depCount == this.deps.length) {
            this.deps = Arrays.copyOf(this.deps, Math.min(MAX_ENTRIES, this.deps.length * 2));
        }
        this.deps[this.depCount] = dependency;
        this.depCount++;
    }

    /**
     * Lowers the derived durability after a tracked read.
     *
     * @param durability the dependency durability ordinal
     */
    void lowerDurability(final int durability) {
        this.minDurability = Math.min(this.minDurability, durability);
    }

    /**
     * Returns an exact dependency copy for memo publication.
     *
     * @return the shared empty array or exact read-ordered dependencies
     */
    @NotNull
    EngineSlot[] dependencies() {
        return this.depCount == 0 ? Memo.EMPTY_DEPS : Arrays.copyOf(this.deps, this.depCount);
    }

    /**
     * Returns exact packed side-channel tags for publication.
     *
     * @return the tags, or {@code null} when nothing was accumulated
     */
    @Nullable
    long[] tags() {
        return this.accCount == 0 ? null : Arrays.copyOf(Objects.requireNonNull(this.tags, "tags"), this.accCount);
    }

    /**
     * Returns exact side-channel values for publication.
     *
     * @return the values, or {@code null} when nothing was accumulated
     */
    @Nullable
    Object[] accumulatedValues() {
        return this.accCount == 0
                ? null
                : Arrays.copyOf(Objects.requireNonNull(this.values, "values"), this.accCount);
    }

    /**
     * Returns the diagnostic collector when one was allocated.
     *
     * @return the active collector, or {@code null}
     */
    @Nullable
    Diagnostics allocatedDiagnostics() {
        return this.diagnostics;
    }

    /**
     * Reports whether a terminal signal must survive provider catch code.
     *
     * @return {@code true} after a protected signal reached the context
     */
    boolean unwinding() {
        return this.unwinding;
    }

    /**
     * Preserves the first terminal signal reaching this frame.
     *
     * @param signal the non-null signal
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
     * Returns the signal stored by {@link #unwind(Throwable)}.
     *
     * @return the non-null preserved signal
     */
    @NotNull
    Throwable pendingSignal() {
        return Objects.requireNonNull(this.pendingSignal, "pendingSignal");
    }

    /**
     * Reads another query and records its slot before state inspection.
     *
     * @param <K> the key type
     * @param <V> the result type
     * @param query the query definition
     * @param key the structural key
     * @return the current query value
     */
    @NotNull
    @Override
    public <K, V> V get(@NotNull final QueryDef<K, V> query, @NotNull final K key) {
        this.requireActive();
        try {
            return this.runtime.fetch(this.task, query, key);
        } catch (final RuntimeException | Error failure) {
            this.readFailed(failure);
            throw failure;
        }
    }

    /**
     * Reads a required tracked input.
     *
     * @param <K> the key type
     * @param <V> the value type
     * @param input the input definition
     * @param key the structural key
     * @return the non-null stored value
     * @throws NoSuchElementException if the input pair is absent
     */
    @NotNull
    @Override
    public <K, V> V input(@NotNull final InputDef<K, V> input, @NotNull final K key) {
        this.requireActive();
        try {
            final V value = this.runtime.readInput(this.task, input, key, true);
            if (value == null) {
                throw new NoSuchElementException(
                        "no value for input \"" + input.name() + "\" and key " + key);
            }
            return value;
        } catch (final RuntimeException | Error failure) {
            this.readFailed(failure);
            throw failure;
        }
    }

    /**
     * Reads an optional tracked input.
     *
     * @param <K> the key type
     * @param <V> the value type
     * @param input the input definition
     * @param key the structural key
     * @return the stored value, or {@code null}
     */
    @Nullable
    @Override
    public <K, V> V inputOrNull(@NotNull final InputDef<K, V> input, @NotNull final K key) {
        this.requireActive();
        try {
            return this.runtime.readInput(this.task, input, key, true);
        } catch (final RuntimeException | Error failure) {
            this.readFailed(failure);
            throw failure;
        }
    }

    /**
     * Appends one side-channel value at the current dependency position.
     *
     * @param <T> the side-channel value type
     * @param accumulator the accumulator family
     * @param value the immutable value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the context expired or the accumulation limit was exceeded
     */
    @Override
    public <T> void accumulate(@NotNull final Accumulator<T> accumulator, @NotNull final T value) {
        this.requireActive();
        Objects.requireNonNull(accumulator, "accumulator");
        Objects.requireNonNull(value, "value");
        if (this.accCount == MAX_ENTRIES) {
            throw new IllegalStateException("query \"" + this.slot.query().name()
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
     * Returns the lazily created sink-backed diagnostic collector.
     *
     * @return the same collector during this execution
     */
    @NotNull
    @Override
    public Diagnostics diagnostics() {
        this.requireActive();
        if (this.diagnostics == null) {
            this.diagnostics = Diagnostics.builder()
                    .policy(this.runtime.diagnosticPolicy())
                    .sink(diagnostic -> this.accumulate(Accumulator.DIAGNOSTICS, diagnostic))
                    .retain(false)
                    .build();
        }
        return this.diagnostics;
    }

    /**
     * Runs child tasks concurrently and records every child slot before the first execution.
     *
     * @param <K> the child key type
     * @param <V> the child result type
     * @param query the child query definition
     * @param keys the ordered child keys
     * @return immutable results in key order
     */
    @NotNull
    @Override
    public <K, V> List<V> forkAll(@NotNull final QueryDef<K, V> query,
                                  @NotNull final List<? extends K> keys) {
        this.requireActive();
        try {
            return this.runtime.forkAll(this, query, keys);
        } catch (final RuntimeException | Error failure) {
            this.readFailed(failure);
            throw failure;
        }
    }

    /**
     * Marks the memo untracked and lowers it to low durability.
     */
    @Override
    public void reportUntrackedRead() {
        this.requireActive();
        this.untracked = true;
        this.minDurability = Durability.LOW.ordinal();
    }

    /**
     * Marks a loader failure as an untracked low-durability observation.
     */
    void markLoadFailed() {
        this.untracked = true;
        this.minDurability = Durability.LOW.ordinal();
    }

    /**
     * Returns the active snapshot token.
     *
     * @return the task token
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        this.requireActive();
        return this.task.token;
    }

    /**
     * Polls the active snapshot token.
     */
    @Override
    public void checkCancelled() {
        this.requireActive();
        this.task.token.checkCancelled();
    }

    /**
     * Returns the snapshot revision executing this provider.
     *
     * @return the positive captured revision
     */
    @Override
    public long revision() {
        this.requireActive();
        return this.task.revision;
    }

    /**
     * Lowers durability on every throwing read and preserves terminal query signals.
     *
     * @param failure the unchecked signal leaving a context read
     */
    private void readFailed(@NotNull final Throwable failure) {
        this.minDurability = Durability.LOW.ordinal();
        if (failure instanceof QueryFailedException
                || failure instanceof QueryDepthException
                || failure instanceof YieldSignal
                || failure instanceof CycleSignal
                || failure instanceof DirtySignal) {
            this.unwind(failure);
        }
    }

    /**
     * Rejects every context operation after execution completion.
     *
     * @throws IllegalStateException if the execution finished
     */
    private void requireActive() {
        if (!this.active) {
            throw new IllegalStateException("this query context belongs to an execution that already finished");
        }
    }
}
