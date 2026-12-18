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

package de.splatgames.aether.nodes.analysis.unify;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Function;

/**
 * Stores inference-variable equivalence classes, bindings and lexical levels with speculative rollback.
 *
 * <p>Variables are created with {@link #newVar(int)}, merged with {@link #union(InferenceVar, InferenceVar)} and bound
 * to user type values with {@link #bind(InferenceVar, Object)}. Direct binding deliberately performs no occurs check;
 * callers that need structural safety use {@link Unifier}. A directly created cyclic binding causes unifier queries to
 * fail with {@link IllegalStateException} rather than recurse indefinitely.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisTableSnapshots :
 * final UnificationTable<String> table = UnificationTable.create();
 * final InferenceVar variable = table.newVar(0);
 * final String observed = table.probe(attempt -> {
 *     attempt.bind(variable, "probe");
 *     return attempt.value(variable);
 * });
 * final String committed = table.commitIfNonNull(attempt -> {
 *     attempt.bind(variable, "commit");
 *     return attempt.value(variable);
 * });
 * final String answer = observed + "/" + committed;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Snapshots</h2>
 * <p>{@link #snapshot()} opens an undo scope. Only the innermost open token may be committed or rolled back. Committing
 * an inner token keeps its undo entries so an enclosing rollback still restores those changes. Variable creation,
 * parent compression, rank, level and binding changes are all restored by rollback.
 *
 * <h2>Thread safety</h2>
 * <p>Tables are mutable and not thread-safe. A table, its snapshots and every {@link Unifier} over it are confined to
 * one thread at a time.
 *
 * <h2>Performance</h2>
 * <p>Root lookup uses iterative full path compression, and union uses rank, giving near-constant amortised table
 * operations. Rollback is linear in the number of writes made since the snapshot. No operation walks user type
 * structure; structural work and its node limit belong to {@link Unifier}.
 *
 * @param <T> the language's type representation
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TableSnapshot
 * @see TypeStructure
 */
public final class UnificationTable<T> {

    /**
     * Initial number of variable slots.
     */
    private static final int INITIAL_CAPACITY = 16;

    /**
     * Largest array length supported by the table's storage policy.
     */
    private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

    /**
     * Parent links; roots point to themselves.
     */
    @NotNull
    private int[] parent = new int[INITIAL_CAPACITY];

    /**
     * Union ranks, meaningful only at roots.
     */
    @NotNull
    private int[] rank = new int[INITIAL_CAPACITY];

    /**
     * Lexical levels, meaningful only at roots.
     */
    @NotNull
    private int[] level = new int[INITIAL_CAPACITY];

    /**
     * User bindings, read only from roots.
     */
    @NotNull
    private Object[] value = new Object[INITIAL_CAPACITY];

    /**
     * Number of allocated variable slots.
     */
    private int size;

    /**
     * Writes made while at least one snapshot is open.
     */
    @NotNull
    private final UndoLog log = new UndoLog();

    /**
     * Stack of open snapshot tokens.
     */
    @NotNull
    private final ArrayList<TableSnapshot> open = new ArrayList<>();

    /**
     * Per-variable scratch marks used by bounded unifier walks.
     */
    @NotNull
    private int[] marks = new int[INITIAL_CAPACITY];

    /**
     * Current non-zero scratch-mark epoch.
     */
    private int epoch;

    /**
     * Creates an empty table.
     */
    private UnificationTable() {
    }

    /**
     * Creates an empty inference-variable table.
     *
     * @param <T> the language's type representation
     * @return a new table with no variables or snapshots
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static <T> UnificationTable<T> create() {
        return new UnificationTable<>();
    }

    /**
     * Allocates an unbound variable at a lexical level.
     *
     * <p>Creation inside a snapshot is undone by rollback. A later allocation may reuse the same index, so callers do
     * not retain variables created by an unsuccessful speculative operation.
     *
     * @param level the non-negative lexical level
     * @return the newly allocated variable
     * @throws IllegalArgumentException if {@code level} is negative
     * @throws IllegalStateException if the table has reached the maximum supported array size
     */
    @NotNull
    public InferenceVar newVar(@Range(from = 0, to = Integer.MAX_VALUE) final int level) {
        if (level < 0) {
            throw new IllegalArgumentException("level must not be negative: " + level);
        }
        if (this.size >= MAX_ARRAY_SIZE) {
            throw new IllegalStateException("the unification table cannot contain more than " + MAX_ARRAY_SIZE
                    + " variables");
        }
        this.ensureVariableCapacity(this.size + 1);
        final int index = this.size;
        this.parent[index] = index;
        this.rank[index] = 0;
        this.level[index] = level;
        this.value[index] = null;
        this.marks[index] = 0;
        this.size++;
        return new InferenceVar(index);
    }

    /**
     * Returns the number of currently allocated variables.
     *
     * @return the size visible in the current speculative state
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int size() {
        return this.size;
    }

    /**
     * Finds the canonical representative and fully compresses the traversed parent path.
     *
     * <p>Compression writes participate in snapshot rollback. A handle from another table cannot be detected if its
     * index is also valid in this table.
     *
     * @param variable the variable to canonicalise
     * @return the representative variable
     * @throws NullPointerException if {@code variable} is {@code null}
     * @throws IllegalArgumentException if its index is outside this table
     */
    @NotNull
    public InferenceVar root(@NotNull final InferenceVar variable) {
        final int index = this.requireIndex(variable);
        int root = index;
        while (this.parent[root] != root) {
            root = this.parent[root];
        }
        int current = index;
        while (this.parent[current] != current) {
            final int next = this.parent[current];
            if (this.parent[current] != root) {
                this.writeParent(current, root);
            }
            current = next;
        }
        return new InferenceVar(root);
    }

    /**
     * Tests whether the variable's representative has a user value.
     *
     * @param variable the variable to inspect
     * @return {@code true} when its equivalence class is bound
     * @throws NullPointerException if {@code variable} is {@code null}
     * @throws IllegalArgumentException if its index is outside this table
     */
    public boolean isBound(@NotNull final InferenceVar variable) {
        final int root = this.root(variable).index();
        return this.value[root] != null;
    }

    /**
     * Returns the binding of the variable's representative.
     *
     * @param variable the variable to inspect
     * @return the bound value, or {@code null} when the class is unbound
     * @throws NullPointerException if {@code variable} is {@code null}
     * @throws IllegalArgumentException if its index is outside this table
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public T value(@NotNull final InferenceVar variable) {
        final int root = this.root(variable).index();
        return (T) this.value[root];
    }

    /**
     * Returns the lexical level of the variable's representative.
     *
     * <p>The last level remains available after a root is bound, although inference algorithms generally consult levels
     * only for unbound variables.
     *
     * @param variable the variable to inspect
     * @return the non-negative representative level
     * @throws NullPointerException if {@code variable} is {@code null}
     * @throws IllegalArgumentException if its index is outside this table
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int level(@NotNull final InferenceVar variable) {
        final int root = this.root(variable).index();
        return this.level[root];
    }

    /**
     * Binds one unbound equivalence-class root to a user type value.
     *
     * <p>The value is stored as supplied: no structural resolution, occurs check or level adjustment is performed.
     * {@link Unifier#unify(Object, Object)} performs those checks for normal inference.
     *
     * @param variable the variable whose class is bound
     * @param value the non-null user value to store
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if the variable index is outside this table
     * @throws IllegalStateException if the representative is already bound
     */
    public void bind(@NotNull final InferenceVar variable, @NotNull final T value) {
        Objects.requireNonNull(value, "value");
        final InferenceVar root = this.root(variable);
        if (this.value[root.index()] != null) {
            throw new IllegalStateException(root + " is already bound");
        }
        this.writeValue(root.index(), value);
    }

    /**
     * Merges two equivalence classes by rank and retains their minimum lexical level.
     *
     * <p>When ranks are equal, the first argument's root becomes the representative and its rank increases. A binding
     * on exactly one root moves logically to the selected representative. Merging two bound roots is misuse; structural
     * values must instead be unified by {@link Unifier}.
     *
     * @param a the first variable
     * @param b the second variable
     * @throws NullPointerException if either variable is {@code null}
     * @throws IllegalArgumentException if either index is outside this table
     * @throws IllegalStateException if both distinct roots are bound
     */
    public void union(@NotNull final InferenceVar a, @NotNull final InferenceVar b) {
        final InferenceVar aRootVariable = this.root(a);
        final InferenceVar bRootVariable = this.root(b);
        final int aRoot = aRootVariable.index();
        final int bRoot = bRootVariable.index();
        if (aRoot == bRoot) {
            return;
        }
        final Object aValue = this.value[aRoot];
        final Object bValue = this.value[bRoot];
        if (aValue != null && bValue != null) {
            throw new IllegalStateException(aRootVariable + " and " + bRootVariable + " are both bound");
        }

        final boolean aWins = this.rank[aRoot] >= this.rank[bRoot];
        final int winner = aWins ? aRoot : bRoot;
        final int loser = aWins ? bRoot : aRoot;
        this.writeParent(loser, winner);
        if (this.rank[aRoot] == this.rank[bRoot]) {
            this.writeRank(winner, this.rank[winner] + 1);
        }
        final int mergedLevel = Math.min(this.level[aRoot], this.level[bRoot]);
        if (this.level[winner] != mergedLevel) {
            this.writeLevel(winner, mergedLevel);
        }
        final Object binding = aValue != null ? aValue : bValue;
        if (binding != null && this.value[winner] == null) {
            this.writeValue(winner, binding);
        }
    }

    /**
     * Lowers a representative's lexical level when the supplied level is smaller.
     *
     * @param variable the variable whose class is adjusted
     * @param level the non-negative upper bound for the current level
     * @throws NullPointerException if {@code variable} is {@code null}
     * @throws IllegalArgumentException if the variable index is outside this table or {@code level} is negative
     */
    public void lowerLevel(@NotNull final InferenceVar variable,
                           @Range(from = 0, to = Integer.MAX_VALUE) final int level) {
        if (level < 0) {
            throw new IllegalArgumentException("level must not be negative: " + level);
        }
        final int root = this.root(variable).index();
        if (level < this.level[root]) {
            this.writeLevel(root, level);
        }
    }

    /**
     * Opens a speculative scope at the current mutation and variable boundaries.
     *
     * @return the new innermost token
     */
    @NotNull
    public TableSnapshot snapshot() {
        final TableSnapshot snapshot = new TableSnapshot(this, this.log.length(), this.size, this.open.size());
        this.open.add(snapshot);
        return snapshot;
    }

    /**
     * Restores all changes made since the specified innermost snapshot and closes it.
     *
     * @param snapshot the exact innermost open token
     * @throws NullPointerException if {@code snapshot} is {@code null}
     * @throws IllegalStateException if it is foreign, closed or not innermost
     */
    public void rollbackTo(@NotNull final TableSnapshot snapshot) {
        this.requireInnermost(snapshot);
        this.log.truncate(snapshot.undoLength(), this);
        this.size = snapshot.variableCount();
        this.open.removeLast();
    }

    /**
     * Keeps changes made since the specified innermost snapshot and closes it.
     *
     * <p>An inner commit retains undo entries for an enclosing snapshot. Closing the outermost snapshot clears all
     * retained entries and may release exceptionally large log storage.
     *
     * @param snapshot the exact innermost open token
     * @throws NullPointerException if {@code snapshot} is {@code null}
     * @throws IllegalStateException if it is foreign, closed or not innermost
     */
    public void commit(@NotNull final TableSnapshot snapshot) {
        this.requireInnermost(snapshot);
        this.open.removeLast();
        if (this.open.isEmpty()) {
            this.log.clear();
        }
    }

    /**
     * Tests whether at least one speculative scope is open.
     *
     * @return {@code true} while writes are being logged
     */
    public boolean inSnapshot() {
        return !this.open.isEmpty();
    }

    /**
     * Returns the number of nested speculative scopes.
     *
     * @return zero when mutation logging is disabled
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int openSnapshots() {
        return this.open.size();
    }

    /**
     * Runs an attempt and always restores the table to its entry state.
     *
     * <p>If the callback opens snapshots and leaves them open, all changes are restored before an exception names the
     * number of leaked scopes. A callback exception is propagated unchanged after rollback.
     *
     * @param <R> the non-null attempt result type
     * @param attempt the operation to run against this table
     * @return the callback's non-null result after rollback
     * @throws NullPointerException if {@code attempt} is {@code null} or returns {@code null}
     * @throws IllegalStateException if the callback leaves an inner snapshot open
     */
    @NotNull
    public <R> R probe(@NotNull final Function<? super UnificationTable<T>, ? extends R> attempt) {
        Objects.requireNonNull(attempt, "attempt");
        final TableSnapshot snapshot = this.snapshot();
        final R result;
        try {
            result = attempt.apply(this);
        } catch (final Throwable exception) {
            this.abandonTo(snapshot);
            throw exception;
        }
        final int leaked = this.snapshotsAbove(snapshot);
        if (leaked != 0) {
            this.abandonTo(snapshot);
            throw new IllegalStateException("attempt left " + leaked + " snapshots open");
        }
        if (result == null) {
            this.rollbackTo(snapshot);
            throw new NullPointerException("attempt returned null");
        }
        this.rollbackTo(snapshot);
        return result;
    }

    /**
     * Runs an attempt and commits it exactly when the callback returns a non-null result.
     *
     * <p>A {@code null} result rolls back normally. Callback exceptions are propagated unchanged after rollback. Leaked
     * inner snapshots make the entire attempt fail and roll back, including when the callback returned non-null.
     *
     * @param <R> the attempt result type
     * @param attempt the operation to run against this table
     * @return the committed result, or {@code null} after rollback
     * @throws NullPointerException if {@code attempt} is {@code null}
     * @throws IllegalStateException if the callback leaves an inner snapshot open
     */
    @Nullable
    public <R> R commitIfNonNull(@NotNull final Function<? super UnificationTable<T>, ? extends @Nullable R> attempt) {
        Objects.requireNonNull(attempt, "attempt");
        final TableSnapshot snapshot = this.snapshot();
        final R result;
        try {
            result = attempt.apply(this);
        } catch (final Throwable exception) {
            this.abandonTo(snapshot);
            throw exception;
        }
        final int leaked = this.snapshotsAbove(snapshot);
        if (leaked != 0) {
            this.abandonTo(snapshot);
            throw new IllegalStateException("attempt left " + leaked + " snapshots open");
        }
        if (result == null) {
            this.rollbackTo(snapshot);
        } else {
            this.commit(snapshot);
        }
        return result;
    }

    /**
     * Returns a bounded description of the mutable table state.
     *
     * @return the current variable and snapshot counts
     */
    @NotNull
    @Override
    public String toString() {
        return "UnificationTable[variables=" + this.size + ", snapshots=" + this.open.size() + "]";
    }

    /**
     * Returns the number of active undo entries for same-package invariant tests.
     *
     * @return the current log length
     */
    int undoLength() {
        return this.log.length();
    }

    /**
     * Begins a fresh scratch-mark epoch, clearing marks only on integer wraparound.
     *
     * @return a non-zero epoch unique among marks not explicitly cleared
     */
    int nextMarkEpoch() {
        if (this.epoch == Integer.MAX_VALUE) {
            Arrays.fill(this.marks, 0);
            this.epoch = 1;
        } else {
            this.epoch++;
            if (this.epoch == 0) {
                this.epoch = 1;
            }
        }
        return this.epoch;
    }

    /**
     * Tests whether an index carries a particular scratch epoch.
     *
     * @param index a validated variable index
     * @param markEpoch the current non-zero epoch
     * @return {@code true} when the index was marked in that epoch
     */
    boolean isMarked(final int index, final int markEpoch) {
        return this.marks[index] == markEpoch;
    }

    /**
     * Marks an index in a caller-owned scratch epoch.
     *
     * @param index a validated variable index
     * @param markEpoch the current non-zero epoch
     */
    void mark(final int index, final int markEpoch) {
        this.marks[index] = markEpoch;
    }

    /**
     * Counts scopes above a token that must still be open at its captured depth.
     *
     * @param snapshot the operation-owned token
     * @return the number of callback-created scopes above it
     * @throws IllegalStateException if the operation token is no longer open at its depth
     */
    int snapshotsAbove(@NotNull final TableSnapshot snapshot) {
        if (!snapshot.ownedBy(this) || snapshot.depth() >= this.open.size()
                || this.open.get(snapshot.depth()) != snapshot) {
            throw new IllegalStateException("snapshot is not open in this table");
        }
        return this.open.size() - snapshot.depth() - 1;
    }

    /**
     * Discards every nested scope above a token, then rolls back and closes the token itself.
     *
     * @param snapshot the operation-owned token
     */
    void abandonTo(@NotNull final TableSnapshot snapshot) {
        final int above = this.snapshotsAbove(snapshot);
        for (int index = 0; index < above; index++) {
            this.open.removeLast();
        }
        this.rollbackTo(snapshot);
    }

    /**
     * Restores one parent slot without creating another undo entry.
     *
     * @param index the slot to restore
     * @param oldValue the prior parent index
     */
    void restoreParent(final int index, final int oldValue) {
        this.parent[index] = oldValue;
    }

    /**
     * Restores one rank slot without creating another undo entry.
     *
     * @param index the slot to restore
     * @param oldValue the prior rank
     */
    void restoreRank(final int index, final int oldValue) {
        this.rank[index] = oldValue;
    }

    /**
     * Restores one level slot without creating another undo entry.
     *
     * @param index the slot to restore
     * @param oldValue the prior level
     */
    void restoreLevel(final int index, final int oldValue) {
        this.level[index] = oldValue;
    }

    /**
     * Restores one binding slot without creating another undo entry.
     *
     * @param index the slot to restore
     * @param oldValue the prior binding, or {@code null}
     */
    void restoreValue(final int index, @Nullable final Object oldValue) {
        this.value[index] = oldValue;
    }

    /**
     * Validates a variable and returns its index.
     *
     * @param variable the non-null handle to validate
     * @return the in-range index
     * @throws NullPointerException if {@code variable} is {@code null}
     * @throws IllegalArgumentException if its index is outside the current table
     */
    private int requireIndex(@NotNull final InferenceVar variable) {
        Objects.requireNonNull(variable, "variable");
        if (variable.index() >= this.size) {
            throw new IllegalArgumentException(variable + " is not a variable of this table (size " + this.size + ")");
        }
        return variable.index();
    }

    /**
     * Validates that a token is the exact innermost open token.
     *
     * @param snapshot the token supplied by the caller
     * @throws NullPointerException if {@code snapshot} is {@code null}
     * @throws IllegalStateException if the token cannot be closed now
     */
    private void requireInnermost(@NotNull final TableSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (!snapshot.ownedBy(this) || this.open.isEmpty() || this.open.getLast() != snapshot) {
            throw new IllegalStateException("snapshot is not the innermost open snapshot of this table");
        }
    }

    /**
     * Grows all variable-indexed storage to cover a required size.
     *
     * @param required the positive number of slots required
     */
    private void ensureVariableCapacity(final int required) {
        if (required <= this.parent.length) {
            return;
        }
        final long doubled = (long) this.parent.length * 2L;
        final int capacity = (int) Math.min(MAX_ARRAY_SIZE, Math.max(doubled, required));
        this.parent = Arrays.copyOf(this.parent, capacity);
        this.rank = Arrays.copyOf(this.rank, capacity);
        this.level = Arrays.copyOf(this.level, capacity);
        this.value = Arrays.copyOf(this.value, capacity);
        this.marks = Arrays.copyOf(this.marks, capacity);
    }

    /**
     * Writes a parent and logs the prior value when speculative.
     *
     * @param index the changed slot
     * @param newValue the new parent
     */
    private void writeParent(final int index, final int newValue) {
        if (!this.open.isEmpty()) {
            this.log.pushParent(index, this.parent[index]);
        }
        this.parent[index] = newValue;
    }

    /**
     * Writes a rank and logs the prior value when speculative.
     *
     * @param index the changed slot
     * @param newValue the new rank
     */
    private void writeRank(final int index, final int newValue) {
        if (!this.open.isEmpty()) {
            this.log.pushRank(index, this.rank[index]);
        }
        this.rank[index] = newValue;
    }

    /**
     * Writes a level and logs the prior value when speculative.
     *
     * @param index the changed slot
     * @param newValue the new level
     */
    private void writeLevel(final int index, final int newValue) {
        if (!this.open.isEmpty()) {
            this.log.pushLevel(index, this.level[index]);
        }
        this.level[index] = newValue;
    }

    /**
     * Writes a binding and logs the prior reference when speculative.
     *
     * @param index the changed slot
     * @param newValue the new binding
     */
    private void writeValue(final int index, @NotNull final Object newValue) {
        if (!this.open.isEmpty()) {
            this.log.pushValue(index, this.value[index]);
        }
        this.value[index] = newValue;
    }
}
