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

package de.splatgames.aether.nodes.format.comment;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Selects one placement and owner for a syntax comment.
 *
 * <p>The record components form a frozen value shape. Instances are immutable and thread-safe. An owner returned by a
 * {@link CommentRule} must belong to the tree and subtree accepted by the corresponding {@link CommentMap#build} call.
 *
 * @param placement where the formatter emits the comment relative to the owner
 * @param owner the syntax node responsible for emitting the comment
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CommentContext#defaultDecision()
 */
public record CommentDecision(@NotNull CommentPlacement placement, @NotNull SyntaxNode owner) {

    /**
     * Rejects a missing placement or owner.
     *
     * @throws NullPointerException if {@code placement} or {@code owner} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CommentDecision {
        Objects.requireNonNull(placement, "placement");
        Objects.requireNonNull(owner, "owner");
    }

    /**
     * Creates a decision that prints a comment before an owner.
     *
     * @param owner the syntax node responsible for emission
     * @return a new leading decision
     * @throws NullPointerException if {@code owner} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static CommentDecision leading(@NotNull final SyntaxNode owner) {
        return new CommentDecision(CommentPlacement.LEADING, Objects.requireNonNull(owner, "owner"));
    }

    /**
     * Creates a decision that prints a comment after an owner.
     *
     * @param owner the syntax node responsible for emission
     * @return a new trailing decision
     * @throws NullPointerException if {@code owner} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static CommentDecision trailing(@NotNull final SyntaxNode owner) {
        return new CommentDecision(CommentPlacement.TRAILING, Objects.requireNonNull(owner, "owner"));
    }

    /**
     * Creates a decision whose owner places a comment without an attachment child.
     *
     * @param owner the syntax node responsible for emission
     * @return a new dangling decision
     * @throws NullPointerException if {@code owner} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static CommentDecision dangling(@NotNull final SyntaxNode owner) {
        return new CommentDecision(CommentPlacement.DANGLING, Objects.requireNonNull(owner, "owner"));
    }

    /**
     * Compares the frozen placement and red owner value.
     *
     * @param other the candidate decision
     * @return {@code true} when both components are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return other instanceof CommentDecision decision
                && this.placement == decision.placement && this.owner.equals(decision.owner);
    }

    /**
     * Returns a deterministic hash that avoids enum identity.
     *
     * @return {@code 31 * owner.hashCode() + placement.ordinal()}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return 31 * this.owner.hashCode() + this.placement.ordinal();
    }
}
