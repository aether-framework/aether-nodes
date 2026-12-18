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

import de.splatgames.aether.nodes.pipeline.query.CycleStrategy;
import de.splatgames.aether.nodes.pipeline.query.QueryCycle;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Coordinates provisional values and secondary heads for one connected fixpoint cycle structure.
 *
 * <p>The owner mutates the assumption, iteration and merge link only while no descendant task is live. Those scalar
 * fields are volatile because descendant tasks read them while evaluating fan-out participants. Held-slot and secondary
 * collections are monitor-guarded: fork children can append completed provisional values concurrently. User callbacks
 * are never invoked while this monitor is held.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class FixpointLoop {

    /**
     * Stamp that can never identify a current iteration.
     */
    public static final int STALE = -1;

    /**
     * Frame whose provider drives convergence for the connected structure.
     */
    @NotNull
    public final LoopHead owner;

    /**
     * Owner strategy whose limit bounds the connected structure.
     */
    @NotNull
    public final CycleStrategy.Fixpoint<Object, Object> strategy;

    /**
     * First cycle that established the loop, retained for limit diagnostics.
     */
    @NotNull
    public final QueryCycle cycle;

    /**
     * Completed non-converging owner executions.
     */
    private volatile int iteration;

    /**
     * Assumption returned when the owner slot is re-entered.
     */
    @NotNull
    private volatile Object assumption;

    /**
     * Lower loop that absorbed this loop, or {@code null} while this is a root.
     */
    @Nullable
    private volatile FixpointLoop mergedInto;

    /**
     * Provisional slots in first-registration order, guarded by this monitor.
     */
    @NotNull
    private final ArrayList<ClaimSlot> held = new ArrayList<>();

    /**
     * Identity membership for {@link #held}; its iteration order is never observed.
     */
    @NotNull
    private final Set<ClaimSlot> heldMembership = Collections.newSetFromMap(new IdentityHashMap<>());

    /**
     * Secondary heads in first-entry order, guarded by this monitor.
     */
    @NotNull
    private final ArrayList<Secondary> secondaryEntries = new ArrayList<>();

    /**
     * Identity index into {@link #secondaryEntries}, guarded by this monitor.
     */
    @NotNull
    private final IdentityHashMap<ClaimSlot, Secondary> secondaryIndex = new IdentityHashMap<>();

    /**
     * Creates a root loop for a newly detected fixpoint head.
     *
     * @param owner the active fixpoint head frame
     * @param strategy the erased owner strategy
     * @param cycle the first detected cycle
     * @param initial the non-null initial owner assumption
     * @throws NullPointerException if an argument is {@code null}
     */
    public FixpointLoop(@NotNull final LoopHead owner,
                 @NotNull final CycleStrategy.Fixpoint<Object, Object> strategy,
                 @NotNull final QueryCycle cycle,
                 @NotNull final Object initial) {
        this.owner = Objects.requireNonNull(owner, "owner");
        this.strategy = Objects.requireNonNull(strategy, "strategy");
        this.cycle = Objects.requireNonNull(cycle, "cycle");
        this.assumption = Objects.requireNonNull(initial, "initial");
    }

    /**
     * Returns the stamp of the active iteration.
     *
     * @return the number of completed non-converging owner executions
     */
    public int iteration() {
        return this.iteration;
    }

    /**
     * Returns the current owner assumption.
     *
     * @return the non-null assumption for the active iteration
     */
    @NotNull
    public Object assumption() {
        return this.assumption;
    }

    /**
     * Advances to a new assumption and then publishes the next iteration stamp.
     *
     * @param next the non-null assumption for the next iteration
     * @throws NullPointerException if {@code next} is {@code null}
     * @throws IllegalStateException if the loop has already been merged
     */
    public void advance(@NotNull final Object next) {
        if (this.merged()) {
            throw new IllegalStateException("a merged fixpoint loop cannot advance");
        }
        this.assumption = Objects.requireNonNull(next, "next");
        this.iteration = Math.incrementExact(this.iteration);
    }

    /**
     * Follows merge links iteratively to the current root loop.
     *
     * @return the unmerged root of this loop's connected structure
     */
    @NotNull
    public FixpointLoop find() {
        FixpointLoop result = this;
        while (result.mergedInto != null) {
            result = result.mergedInto;
        }
        return result;
    }

    /**
     * Reports whether a lower loop has absorbed this loop.
     *
     * @return {@code true} after {@link #mergeInto(FixpointLoop, HoldTransfer)} succeeds
     */
    public boolean merged() {
        return this.mergedInto != null;
    }

    /**
     * Registers a provisional slot once while preserving first-registration order.
     *
     * @param slot the slot retained by this loop
     * @throws NullPointerException if {@code slot} is {@code null}
     */
    public synchronized void hold(@NotNull final ClaimSlot slot) {
        final ClaimSlot checked = Objects.requireNonNull(slot, "slot");
        if (this.heldMembership.add(checked)) {
            this.held.add(checked);
        }
    }

    /**
     * Returns an insertion-ordered snapshot of every registered provisional slot.
     *
     * @return an unmodifiable snapshot independent of later registrations
     */
    @NotNull
    public synchronized @Unmodifiable List<ClaimSlot> heldSlots() {
        return List.copyOf(this.held);
    }

    /**
     * Enters an existing secondary for the current iteration when its seed is available.
     *
     * <p>An entry already current returns its assumption. An older entry with a seed adopts that seed, clears its
     * computed value and becomes current. Absence, or an older entry without a seed, returns {@code null} so the caller
     * can run the initial-value callback outside the monitor.
     *
     * @param slot the secondary-head slot
     * @return the current non-null assumption, or {@code null} when initialization is required
     * @throws NullPointerException if {@code slot} is {@code null}
     */
    @Nullable
    public synchronized Object tryEnterSecondary(@NotNull final ClaimSlot slot) {
        final Secondary secondary = this.secondaryIndex.get(Objects.requireNonNull(slot, "slot"));
        if (secondary == null) {
            return null;
        }
        if (secondary.assumedAt == this.iteration) {
            return secondary.assumed;
        }
        if (secondary.seed == null) {
            return null;
        }
        secondary.assumed = secondary.seed;
        secondary.assumedAt = this.iteration;
        secondary.computed = null;
        secondary.computedAt = STALE;
        return secondary.assumed;
    }

    /**
     * Reports whether the supplied slot already identifies a secondary head.
     *
     * @param slot the candidate secondary-head slot
     * @return {@code true} when an entry exists
     * @throws NullPointerException if {@code slot} is {@code null}
     */
    public synchronized boolean hasSecondary(@NotNull final ClaimSlot slot) {
        return this.secondaryIndex.containsKey(Objects.requireNonNull(slot, "slot"));
    }

    /**
     * Creates or races to initialize one secondary head for the active iteration.
     *
     * <p>The caller computes {@code initial} and any new {@code cycle} outside the monitor. A concurrently created
     * older entry uses {@code initial} as a missing seed; an already current entry retains its assumption.
     *
     * @param head the active secondary-head frame
     * @param cycle the newly detected cycle, or {@code null} when an entry was known to exist
     * @param initial the non-null initial value computed outside the monitor
     * @return {@code true} only when a new entry was created
     * @throws NullPointerException if {@code head} or {@code initial} is {@code null}
     * @throws IllegalStateException if a new entry needs a cycle and {@code cycle} is {@code null}
     */
    public synchronized boolean enterSecondary(@NotNull final LoopHead head,
                                        @Nullable final QueryCycle cycle,
                                        @NotNull final Object initial) {
        final LoopHead checkedHead = Objects.requireNonNull(head, "head");
        final Object checkedInitial = Objects.requireNonNull(initial, "initial");
        final Secondary existing = this.secondaryIndex.get(checkedHead.slot());
        if (existing == null) {
            if (cycle == null) {
                throw new IllegalStateException("a new secondary fixpoint head requires its detected cycle");
            }
            final Secondary created = new Secondary(checkedHead, cycle, checkedInitial, this.iteration);
            this.secondaryEntries.add(created);
            this.secondaryIndex.put(checkedHead.slot(), created);
            return true;
        }
        if (existing.assumedAt != this.iteration) {
            if (existing.seed == null) {
                existing.seed = checkedInitial;
            }
            existing.assumed = Objects.requireNonNull(existing.seed, "seed");
            existing.assumedAt = this.iteration;
            existing.computed = null;
            existing.computedAt = STALE;
        }
        return false;
    }

    /**
     * Records the provider result of a secondary head in the active iteration.
     *
     * @param slot the secondary-head slot
     * @param value the non-null computed value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the slot has no secondary entry or was not entered this iteration
     */
    public synchronized void recordComputed(@NotNull final ClaimSlot slot, @NotNull final Object value) {
        final Secondary secondary = this.secondaryIndex.get(Objects.requireNonNull(slot, "slot"));
        if (secondary == null) {
            throw new IllegalStateException("a computed secondary fixpoint head has no entry");
        }
        if (secondary.assumedAt != this.iteration) {
            throw new IllegalStateException("a computed secondary fixpoint head was not entered this iteration");
        }
        secondary.computed = Objects.requireNonNull(value, "value");
        secondary.computedAt = this.iteration;
    }

    /**
     * Returns the active assumption for one entered secondary head.
     *
     * @param slot the secondary-head slot
     * @return the non-null current assumption
     * @throws NullPointerException if {@code slot} is {@code null}
     * @throws IllegalStateException if no entry exists or it was not entered this iteration
     */
    @NotNull
    public synchronized Object secondaryAssumption(@NotNull final ClaimSlot slot) {
        final Secondary secondary = this.secondaryIndex.get(Objects.requireNonNull(slot, "slot"));
        if (secondary == null) {
            throw new IllegalStateException("a secondary fixpoint head has no entry");
        }
        if (secondary.assumedAt != this.iteration) {
            throw new IllegalStateException("a secondary fixpoint head has no assumption for this iteration");
        }
        return secondary.assumed;
    }

    /**
     * Returns an insertion-ordered snapshot of secondary entry identities.
     *
     * <p>Mutable entry fields remain guarded by this loop's monitor. The owner takes a snapshot of those fields before
     * invoking user iteration or equivalence callbacks.
     *
     * @return an unmodifiable snapshot of secondary entries
     */
    @NotNull
    public synchronized @Unmodifiable List<Secondary> secondaries() {
        return List.copyOf(this.secondaryEntries);
    }

    /**
     * Copies one secondary's mutable convergence state while holding the loop monitor.
     *
     * @param secondary an entry from {@link #secondaries()}
     * @return an immutable convergence snapshot
     * @throws NullPointerException if {@code secondary} is {@code null}
     * @throws IllegalArgumentException if the entry does not belong to this loop
     */
    @NotNull
    public synchronized SecondaryState secondaryState(@NotNull final Secondary secondary) {
        final Secondary checked = Objects.requireNonNull(secondary, "secondary");
        if (this.secondaryIndex.get(checked.slot) != checked) {
            throw new IllegalArgumentException("the secondary entry belongs to another fixpoint loop");
        }
        return new SecondaryState(
                checked, checked.assumed, checked.assumedAt, checked.computed, checked.computedAt, checked.seed);
    }

    /**
     * Stores the next seed selected for a secondary after user callbacks have completed.
     *
     * @param secondary the entry being advanced
     * @param expectedIteration the iteration whose snapshot was evaluated
     * @param seed the non-null next seed
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the loop or entry advanced unexpectedly
     */
    public synchronized void seedSecondary(@NotNull final Secondary secondary, final int expectedIteration,
                                    @NotNull final Object seed) {
        final Secondary checked = Objects.requireNonNull(secondary, "secondary");
        if (this.iteration != expectedIteration || this.secondaryIndex.get(checked.slot) != checked) {
            throw new IllegalStateException("secondary convergence state changed during owner completion");
        }
        checked.seed = Objects.requireNonNull(seed, "seed");
    }

    /**
     * Merges this root loop into a different lower root and transfers every provisional claim.
     *
     * <p>The source owner becomes a secondary of the target. Current source entries and holds are restamped to the
     * target iteration; stale ones retain only their next seed or remain stale. Claim transfer uses the engine's
     * atomic hook so parked outsiders are woken and can register against the new owner.
     *
     * @param root the different lower root loop
     * @param transfer the engine callback that atomically replaces each transferred claim
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if either loop is ineligible, the target is not lower, or a transfer loses
     */
    public void mergeInto(@NotNull final FixpointLoop root, @NotNull final HoldTransfer transfer) {
        final FixpointLoop target = Objects.requireNonNull(root, "root").find();
        final HoldTransfer checkedTransfer = Objects.requireNonNull(transfer, "transfer");
        if (this.merged()) {
            throw new IllegalStateException("a merged fixpoint loop cannot be merged again");
        }
        if (target == this) {
            throw new IllegalStateException("a fixpoint loop cannot merge into itself");
        }
        if (target.merged()) {
            throw new IllegalStateException("a fixpoint loop must merge into an unmerged root");
        }
        if (target.owner.position() >= this.owner.position()) {
            throw new IllegalStateException("a fixpoint loop must merge into a lower head");
        }

        final int sourceIteration = this.iteration;
        final int targetIteration = target.iteration();
        final List<ClaimSlot> sourceHeld = this.heldSlots();
        final List<Secondary> sourceSecondaries = this.secondaries();
        target.absorbOwner(this.owner, this.cycle, this.assumption, targetIteration);
        for (final Secondary secondary : sourceSecondaries) {
            final SecondaryState state = this.secondaryState(secondary);
            target.absorbSecondary(state, sourceIteration, targetIteration);
        }
        for (final ClaimSlot slot : sourceHeld) {
            final Object state = slot.state();
            if (!(state instanceof Claim<?> claim)
                    || !(claim.hold() instanceof ProvisionalHold hold)
                    || hold.loop != this) {
                continue;
            }
            final int stamp = hold.iteration == sourceIteration ? targetIteration : STALE;
            final ProvisionalHold transferred = new ProvisionalHold(
                    target, stamp, hold.memo, hold.description, hold.nanos);
            target.hold(slot);
            checkedTransfer.transfer(slot, claim, transferred);
        }
        this.mergedInto = target;
        this.owner.loop(target);
    }

    /**
     * Adds the source owner as a current secondary during a merge.
     *
     * @param sourceOwner the owner of the absorbed loop
     * @param sourceCycle the cycle that created the absorbed loop
     * @param sourceAssumption the source loop's current assumption
     * @param targetIteration the target iteration receiving the secondary
     * @throws IllegalStateException if the target already has the source owner as a secondary
     */
    private synchronized void absorbOwner(@NotNull final LoopHead sourceOwner,
                                          @NotNull final QueryCycle sourceCycle,
                                          @NotNull final Object sourceAssumption,
                                          final int targetIteration) {
        if (this.secondaryIndex.containsKey(sourceOwner.slot())) {
            throw new IllegalStateException("the target loop already contains the merged owner as a secondary");
        }
        final Secondary secondary = new Secondary(
                sourceOwner, sourceCycle, sourceAssumption, targetIteration);
        this.secondaryEntries.add(secondary);
        this.secondaryIndex.put(sourceOwner.slot(), secondary);
    }

    /**
     * Copies one source secondary into the target loop without invoking user code.
     *
     * @param state the source entry snapshot
     * @param sourceIteration the source loop's current iteration
     * @param targetIteration the target loop's current iteration
     * @throws IllegalStateException if the target already contains the secondary slot
     */
    private synchronized void absorbSecondary(@NotNull final SecondaryState state,
                                              final int sourceIteration,
                                              final int targetIteration) {
        final Secondary source = state.secondary();
        if (this.secondaryIndex.containsKey(source.slot)) {
            throw new IllegalStateException("the target loop already contains a merged secondary");
        }
        final boolean current = state.assumedAt() == sourceIteration;
        final Object assumed = current
                ? state.assumed()
                : Objects.requireNonNullElse(state.seed(), state.assumed());
        final int assumedAt = current ? targetIteration : STALE;
        final Object computed = current && state.computedAt() == sourceIteration ? state.computed() : null;
        final int computedAt = computed == null ? STALE : targetIteration;
        final Secondary copy = new Secondary(
                source.slot, source.definition, source.strategy, source.key, source.cycle,
                assumed, assumedAt, computed, computedAt, state.seed());
        this.secondaryEntries.add(copy);
        this.secondaryIndex.put(copy.slot, copy);
    }

    /**
     * Returns a bounded loop description without invoking key or value rendering.
     *
     * @return the owner definition name, iteration and held-slot count
     */
    @NotNull
    @Override
    public String toString() {
        final int heldCount;
        synchronized (this) {
            heldCount = this.held.size();
        }
        return "FixpointLoop[head=" + this.owner.definition().name() + ", iteration=" + this.iteration
                + ", held=" + heldCount + "]";
    }

    /**
     * Stores one demoted fixpoint head's assumptions and provider result under its root loop's monitor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public static final class Secondary {

        /**
         * Secondary-head slot.
         */
        @NotNull
        public final ClaimSlot slot;

        /**
         * Erased definition used for equivalence checks.
         */
        @NotNull
        public final QueryDef<Object, Object> definition;

        /**
         * Secondary head's own fixpoint functions.
         */
        @NotNull
        public final CycleStrategy.Fixpoint<Object, Object> strategy;

        /**
         * Erased structural key supplied to fixpoint callbacks.
         */
        @NotNull
        public final Object key;

        /**
         * Cycle that first demoted this head.
         */
        @NotNull
        public final QueryCycle cycle;

        /**
         * Assumption returned during {@link #assumedAt}.
         */
        @NotNull
        Object assumed;

        /**
         * Root-loop iteration in which {@link #assumed} is active.
         */
        int assumedAt;

        /**
         * Provider result for {@link #computedAt}, or {@code null} before completion.
         */
        @Nullable
        Object computed;

        /**
         * Root-loop iteration in which {@link #computed} was produced.
         */
        int computedAt;

        /**
         * Assumption selected for the next entered iteration, or {@code null} until one is known.
         */
        @Nullable
        Object seed;

        /**
         * Creates a current secondary from an active frame.
         *
         * @param head the active secondary-head frame
         * @param cycle the cycle that demoted it
         * @param assumed the current non-null assumption
         * @param assumedAt the root iteration receiving the entry
         */
        @SuppressWarnings("unchecked") // The frame's definition, key and strategy were paired by typed fetch.
        Secondary(@NotNull final LoopHead head, @NotNull final QueryCycle cycle,
                  @NotNull final Object assumed, final int assumedAt) {
            this(
                    head.slot(),
                    (QueryDef<Object, Object>) head.definition(),
                    (CycleStrategy.Fixpoint<Object, Object>) head.definition().cycleStrategy(),
                    head.key(),
                    cycle,
                    assumed,
                    assumedAt,
                    null,
                    STALE,
                    null);
        }

        /**
         * Creates a copied secondary during loop merge.
         *
         * @param slot the secondary-head slot
         * @param definition the erased secondary definition
         * @param strategy the erased secondary strategy
         * @param key the erased secondary key
         * @param cycle the cycle that first demoted the head
         * @param assumed the copied assumption
         * @param assumedAt the receiving root iteration, or {@link FixpointLoop#STALE}
         * @param computed the copied provider result, or {@code null}
         * @param computedAt the receiving root iteration, or {@link FixpointLoop#STALE}
         * @param seed the carried next seed, or {@code null}
         */
        private Secondary(@NotNull final ClaimSlot slot,
                          @NotNull final QueryDef<Object, Object> definition,
                          @NotNull final CycleStrategy.Fixpoint<Object, Object> strategy,
                          @NotNull final Object key,
                          @NotNull final QueryCycle cycle,
                          @NotNull final Object assumed,
                          final int assumedAt,
                          @Nullable final Object computed,
                          final int computedAt,
                          @Nullable final Object seed) {
            this.slot = slot;
            this.definition = definition;
            this.strategy = strategy;
            this.key = key;
            this.cycle = cycle;
            this.assumed = assumed;
            this.assumedAt = assumedAt;
            this.computed = computed;
            this.computedAt = computedAt;
            this.seed = seed;
        }
    }

    /**
     * Copies one secondary's monitor-guarded fields before convergence callbacks run.
     *
     * @param secondary the stable secondary identity
     * @param assumed the assumption used in the captured iteration
     * @param assumedAt the root iteration that owns the assumption
     * @param computed the provider result, or {@code null} before completion
     * @param computedAt the root iteration that owns the result
     * @param seed the next assumption, or {@code null} before one is selected
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public record SecondaryState(@NotNull Secondary secondary,
                          @NotNull Object assumed,
                          int assumedAt,
                          @Nullable Object computed,
                          int computedAt,
                          @Nullable Object seed) {

        /**
         * Validates non-null snapshot components.
         *
         * @throws NullPointerException if {@code secondary} or {@code assumed} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public SecondaryState {
            Objects.requireNonNull(secondary, "secondary");
            Objects.requireNonNull(assumed, "assumed");
        }

    }
}
