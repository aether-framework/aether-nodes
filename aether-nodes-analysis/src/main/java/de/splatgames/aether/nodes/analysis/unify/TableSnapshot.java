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

import org.jetbrains.annotations.NotNull;

/**
 * Marks one open speculative scope in a {@link UnificationTable}.
 *
 * <p>Tokens are created only by {@link UnificationTable#snapshot()}. A token is valid until the owning table commits
 * or rolls back that exact token, and only the innermost open token may be closed. Equality and hashing use object
 * identity deliberately, so structurally similar tokens cannot be exchanged.
 *
 * <p>Instances are immutable after construction. A token may be passed between threads as a value, but its owning table
 * and all operations on it remain confined to one thread at a time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UnificationTable#rollbackTo(TableSnapshot)
 * @see UnificationTable#commit(TableSnapshot)
 */
public final class TableSnapshot {

    /**
     * Owning table identity used to reject tokens from another table.
     */
    @NotNull
    private final UnificationTable<?> owner;

    /**
     * Undo-log length before the speculative scope began.
     */
    private final int undoLength;

    /**
     * Number of variables before the speculative scope began.
     */
    private final int variableCount;

    /**
     * Zero-based nesting depth, where zero denotes the outermost scope.
     */
    private final int depth;

    /**
     * Creates a token for one table-owned speculative scope.
     *
     * @param owner the table that created the token
     * @param undoLength the undo-log length at entry
     * @param variableCount the table size at entry
     * @param depth the zero-based nesting depth
     * @throws NullPointerException if {@code owner} is {@code null}
     */
    TableSnapshot(@NotNull final UnificationTable<?> owner, final int undoLength, final int variableCount,
                  final int depth) {
        this.owner = java.util.Objects.requireNonNull(owner, "owner");
        this.undoLength = undoLength;
        this.variableCount = variableCount;
        this.depth = depth;
    }

    /**
     * Tests whether this token belongs to the supplied table identity.
     *
     * @param table the table to compare by identity
     * @return {@code true} only for the creating table
     */
    boolean ownedBy(@NotNull final UnificationTable<?> table) {
        return this.owner == table;
    }

    /**
     * Returns the undo-log boundary captured at entry.
     *
     * @return the non-negative entry count
     */
    int undoLength() {
        return this.undoLength;
    }

    /**
     * Returns the variable count captured at entry.
     *
     * @return the non-negative table size
     */
    int variableCount() {
        return this.variableCount;
    }

    /**
     * Returns the nesting depth captured at entry.
     *
     * @return zero for the outermost token
     */
    int depth() {
        return this.depth;
    }

    /**
     * Returns a bounded structural description without exposing the owner identity.
     *
     * @return the depth, undo boundary and variable count
     */
    @NotNull
    @Override
    public String toString() {
        return "TableSnapshot[depth=" + this.depth + ", undo=" + this.undoLength
                + ", variables=" + this.variableCount + "]";
    }
}
