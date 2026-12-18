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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Describes one comment and its structural neighbours for a {@link CommentRule} call.
 *
 * <p>A context is valid for the duration of one {@link CommentRule#place(CommentContext)} call. It is immutable and
 * thread-safe, so retaining it is harmless, but it describes only that comment and never reflects later placements.
 * Callers consume contexts but do not implement the interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CommentRule
 */
@ApiStatus.NonExtendable
public interface CommentContext {

    /**
     * Returns the comment being placed.
     *
     * @return the positioned comment trivia
     */
    @NotNull
    @Contract(pure = true)
    SyntaxTrivia comment();

    /**
     * Returns the deepest structurally enclosing node inside the map root.
     *
     * <p>Descent starts at the map root and continues only through child nodes whose semantic range contains the whole
     * comment range. When no child contains it, the map root is returned even if its own semantic range excludes the
     * comment, as in a comment-only file.
     *
     * @return the deepest enclosing node, or the map root
     */
    @NotNull
    @Contract(pure = true)
    SyntaxNode enclosing();

    /**
     * Returns the last direct child node of {@link #enclosing()} ending at or before the comment starts.
     *
     * @return the preceding direct child node, or {@code null} when none exists
     */
    @Nullable
    @Contract(pure = true)
    SyntaxNode preceding();

    /**
     * Returns the first direct child node of {@link #enclosing()} starting at or after the comment ends.
     *
     * @return the following direct child node, or {@code null} when none exists
     */
    @Nullable
    @Contract(pure = true)
    SyntaxNode following();

    /**
     * Reports whether the comment is trailing trivia of its significant token.
     *
     * @return {@code !comment().isLeading()}
     */
    @Contract(pure = true)
    boolean isTrailingTrivia();

    /**
     * Reports whether only spaces and tabs separate the comment start from a preceding line terminator or text start.
     *
     * <p>Line terminators are LF, CRLF as one terminator, and lone CR. Other Unicode line separators and whitespace do
     * not participate.
     *
     * @return {@code true} when the comment begins after a line boundary or at text start
     */
    @Contract(pure = true)
    boolean lineBreakBefore();

    /**
     * Reports whether the comment or following spaces and tabs reach a line terminator or text end.
     *
     * <p>A comment ending in LF, CRLF or lone CR returns {@code true}. Other Unicode line separators and whitespace do
     * not participate.
     *
     * @return {@code true} when the comment ends before a line boundary or at text end
     */
    @Contract(pure = true)
    boolean lineBreakAfter();

    /**
     * Returns the standard structural placement.
     *
     * <p>Trailing trivia with a preceding node attaches after that node. Otherwise a following node receives a leading
     * comment; when no following node exists, a preceding node receives a trailing comment. With neither neighbour the
     * comment dangles on {@link #enclosing()}.
     *
     * @return a non-null decision derived from trivia side and direct neighbours
     */
    @NotNull
    @Contract(pure = true)
    CommentDecision defaultDecision();
}
