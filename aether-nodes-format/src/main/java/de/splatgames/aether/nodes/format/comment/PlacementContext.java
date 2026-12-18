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
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Captures structural and line-layout facts before invoking user placement code.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PlacementContext implements CommentContext {

    /**
     * Comment currently being placed.
     */
    @NotNull
    private final SyntaxTrivia comment;

    /**
     * Deepest enclosing node within the build root.
     */
    @NotNull
    private final SyntaxNode enclosing;

    /**
     * Last eligible direct child before the comment.
     */
    @Nullable
    private final SyntaxNode preceding;

    /**
     * First eligible direct child after the comment.
     */
    @Nullable
    private final SyntaxNode following;

    /**
     * Whether spaces and tabs connect the comment to a preceding boundary.
     */
    private final boolean lineBreakBefore;

    /**
     * Whether the comment or following spaces and tabs reach a boundary.
     */
    private final boolean lineBreakAfter;

    /**
     * Creates one immutable callback context.
     *
     * @param comment the positioned comment trivia
     * @param enclosing the deepest enclosing node
     * @param preceding the preceding direct child, or {@code null}
     * @param following the following direct child, or {@code null}
     * @param lineBreakBefore whether the comment starts after a line boundary
     * @param lineBreakAfter whether the comment ends before a line boundary
     * @throws NullPointerException if {@code comment} or {@code enclosing} is {@code null}
     */
    PlacementContext(@NotNull final SyntaxTrivia comment, @NotNull final SyntaxNode enclosing,
                     @Nullable final SyntaxNode preceding, @Nullable final SyntaxNode following,
                     final boolean lineBreakBefore, final boolean lineBreakAfter) {
        this.comment = Objects.requireNonNull(comment, "comment");
        this.enclosing = Objects.requireNonNull(enclosing, "enclosing");
        this.preceding = preceding;
        this.following = following;
        this.lineBreakBefore = lineBreakBefore;
        this.lineBreakAfter = lineBreakAfter;
    }

    /**
     * Returns the positioned trivia supplied to the walk.
     *
     * @return the comment trivia
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public SyntaxTrivia comment() {
        return this.comment;
    }

    /**
     * Returns the deepest enclosing node computed by the walk.
     *
     * @return the enclosing node
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public SyntaxNode enclosing() {
        return this.enclosing;
    }

    /**
     * Returns the last eligible direct child before the comment.
     *
     * @return the preceding node, or {@code null}
     */
    @Nullable
    @Override
    @Contract(pure = true)
    public SyntaxNode preceding() {
        return this.preceding;
    }

    /**
     * Returns the first eligible direct child after the comment.
     *
     * @return the following node, or {@code null}
     */
    @Nullable
    @Override
    @Contract(pure = true)
    public SyntaxNode following() {
        return this.following;
    }

    /**
     * Reports whether the trivia belongs to the trailing side of its token.
     *
     * @return {@code true} for trailing trivia
     */
    @Override
    @Contract(pure = true)
    public boolean isTrailingTrivia() {
        return !this.comment.isLeading();
    }

    /**
     * Returns the precomputed boundary fact before the comment.
     *
     * @return whether the comment starts after a line boundary
     */
    @Override
    @Contract(pure = true)
    public boolean lineBreakBefore() {
        return this.lineBreakBefore;
    }

    /**
     * Returns the precomputed boundary fact after the comment.
     *
     * @return whether the comment ends before a line boundary
     */
    @Override
    @Contract(pure = true)
    public boolean lineBreakAfter() {
        return this.lineBreakAfter;
    }

    /**
     * Applies the standard neighbour and trivia-side decision table.
     *
     * @return a fresh deterministic default decision
     */
    @NotNull
    @Override
    @Contract(value = "-> new", pure = true)
    public CommentDecision defaultDecision() {
        if (this.isTrailingTrivia() && this.preceding != null) {
            return CommentDecision.trailing(this.preceding);
        }
        if (this.following != null) {
            return CommentDecision.leading(this.following);
        }
        if (this.preceding != null) {
            return CommentDecision.trailing(this.preceding);
        }
        return CommentDecision.dangling(this.enclosing);
    }

    /**
     * Returns a bounded description of the comment and enclosing node.
     *
     * @return {@code CommentContext[comment in enclosing]}
     */
    @NotNull
    @Override
    public String toString() {
        return "CommentContext[" + this.comment + " in " + this.enclosing + "]";
    }
}
