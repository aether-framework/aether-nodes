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

import de.splatgames.aether.nodes.pipeline.query.engine.Claim;
import de.splatgames.aether.nodes.pipeline.query.engine.Hold;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Marks a query slot claimed by one root or descendant task.
 *
 * <p>The owner, prior memo and task-local stack index are final and safely published by the claiming compare-and-set.
 * The active entry is owner-confined for an ordinary claim and is bound before a hold claim is published. The previous
 * memo is restored when execution fails or cycle recovery aborts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Running extends Claim<QueryTask> {

    /**
     * Memo replaced by the claim, or {@code null} for an empty slot.
     */
    @Nullable
    final Memo previous;

    /**
     * Owner-local stack index represented by the claim.
     */
    final int index;

    /**
     * Owner-confined active entry, or the safely published entry of a hold claim.
     */
    @Nullable
    ActiveEntry entry;

    /**
     * Elects one observer to report a cycle re-entering this exact active claim.
     */
    @NotNull
    private final AtomicBoolean cycleReported = new AtomicBoolean();

    /**
     * Creates an unbound active claim before its entry is pushed.
     *
     * @param owner the claiming task
     * @param previous the replaced memo, or {@code null}
     * @param index the non-negative owner-local stack index
     * @throws NullPointerException if {@code owner} is {@code null}
     * @throws IllegalArgumentException if {@code index} is negative
     */
    Running(@NotNull final QueryTask owner, @Nullable final Memo previous, final int index) {
        super(owner, null);
        if (index < 0) {
            throw new IllegalArgumentException("claim index must not be negative: " + index);
        }
        this.previous = previous;
        this.index = index;
    }

    /**
     * Creates a safely bound cycle-recovery hold claim.
     *
     * @param owner the task of the loop or fallback head
     * @param previous the memo present before recovery, or {@code null}
     * @param index the non-negative owner-local stack index
     * @param entry the loop or fallback head entry
     * @param hold the completed recovery payload
     * @throws NullPointerException if {@code hold}, {@code owner} or {@code entry} is {@code null}
     * @throws IllegalArgumentException if {@code index} is negative or the entry does not occupy that index in
     *         {@code owner}
     */
    Running(@NotNull final QueryTask owner, @Nullable final Memo previous, final int index,
            @NotNull final ActiveEntry entry, @NotNull final Hold hold) {
        super(owner, Objects.requireNonNull(hold, "hold"));
        final ActiveEntry checkedEntry = Objects.requireNonNull(entry, "entry");
        if (index < 0) {
            throw new IllegalArgumentException("claim index must not be negative: " + index);
        }
        if (checkedEntry.task != owner || checkedEntry.index != index) {
            throw new IllegalArgumentException("a hold claim must reference its owner's entry");
        }
        this.previous = previous;
        this.index = index;
        this.entry = checkedEntry;
    }

    /**
     * Returns the final owner-local stack index without consulting the later-bound entry.
     *
     * @return the non-negative stack index
     */
    @Override
    protected int entryIndex() {
        return this.index;
    }

    /**
     * Elects one direct observer to report a cycle re-entering this claim.
     *
     * <p>Fan-out children defer reporting to the join that selects their failure in key order. Direct re-entries can
     * still occur repeatedly while one claim is active, so this election reports their shared logical cycle once.
     *
     * @return {@code true} for the one direct observer that must report the cycle
     */
    boolean markCycleReported() {
        return this.cycleReported.compareAndSet(false, true);
    }

    /**
     * Returns a bounded claim summary safe before the owner binds its entry.
     *
     * @return the query name, stack index and optional hold
     */
    @NotNull
    @Override
    public String toString() {
        final ActiveEntry current = this.entry;
        final String name = current == null ? "unbound" : current.slot.query().name();
        final Hold hold = this.hold();
        if (hold == null) {
            return "Running[query=" + name + ", index=" + this.index + "]";
        }
        return "Running[query=" + name + ", index=" + this.index + ", hold=" + hold + "]";
    }
}
