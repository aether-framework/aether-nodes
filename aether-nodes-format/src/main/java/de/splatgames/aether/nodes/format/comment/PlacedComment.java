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

import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Stores one syntax comment's formatting owner and raw surrounding layout facts.
 *
 * <p>Identity distinguishes placements: two map builds produce distinct, unequal instances even for the same syntax
 * trivia. The deterministic hash nevertheless follows the trivia position so document annotations never expose an
 * identity hash. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CommentMap
 */
public final class PlacedComment {

    /**
     * Positioned trivia from which text and range were captured.
     */
    @NotNull
    private final SyntaxTrivia trivia;

    /**
     * Relative emission role chosen by the placement rule.
     */
    @NotNull
    private final CommentPlacement placement;

    /**
     * Syntax node responsible for emission.
     */
    @NotNull
    private final SyntaxNode owner;

    /**
     * Exact trivia text captured at construction.
     */
    @NotNull
    private final String text;

    /**
     * Absolute trivia range captured at construction.
     */
    @NotNull
    private final TextRange range;

    /**
     * Whether a line boundary lies before the comment through spaces or tabs.
     */
    private final boolean lineBreakBefore;

    /**
     * Whether a line boundary lies in or after the comment through spaces or tabs.
     */
    private final boolean lineBreakAfter;

    /**
     * Number of blank lines immediately before the comment.
     */
    private final int blankLinesBefore;

    /**
     * Number of blank lines immediately after the comment.
     */
    private final int blankLinesAfter;

    /**
     * Creates one placed comment with text and a range calculated during the source-order trivia walk.
     *
     * @param trivia the positioned comment trivia
     * @param placement the relative emission role
     * @param owner the syntax node responsible for emission
     * @param range the absolute comment range calculated during the trivia walk
     * @param lineBreakBefore whether the comment begins after a line boundary
     * @param lineBreakAfter whether the comment ends before a line boundary
     * @param blankLinesBefore the uncapped number of blank lines before the comment
     * @param blankLinesAfter the uncapped number of blank lines after the comment
     * @throws NullPointerException if {@code trivia}, {@code placement}, {@code owner} or {@code range} is {@code null}
     * @throws IllegalArgumentException if either blank-line count is negative
     */
    PlacedComment(@NotNull final SyntaxTrivia trivia, @NotNull final CommentPlacement placement,
                  @NotNull final SyntaxNode owner, @NotNull final TextRange range, final boolean lineBreakBefore,
                  final boolean lineBreakAfter, @Range(from = 0, to = Integer.MAX_VALUE) final int blankLinesBefore,
                  @Range(from = 0, to = Integer.MAX_VALUE) final int blankLinesAfter) {
        this.trivia = Objects.requireNonNull(trivia, "trivia");
        this.placement = Objects.requireNonNull(placement, "placement");
        this.owner = Objects.requireNonNull(owner, "owner");
        this.range = Objects.requireNonNull(range, "range");
        if (blankLinesBefore < 0) {
            throw new IllegalArgumentException("blankLinesBefore must be non-negative: " + blankLinesBefore);
        }
        if (blankLinesAfter < 0) {
            throw new IllegalArgumentException("blankLinesAfter must be non-negative: " + blankLinesAfter);
        }
        this.text = trivia.text();
        this.lineBreakBefore = lineBreakBefore;
        this.lineBreakAfter = lineBreakAfter;
        this.blankLinesBefore = blankLinesBefore;
        this.blankLinesAfter = blankLinesAfter;
    }

    /**
     * Returns the positioned syntax trivia represented by the placement.
     *
     * @return the original comment trivia
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxTrivia trivia() {
        return this.trivia;
    }

    /**
     * Returns where the formatter emits the comment relative to its owner.
     *
     * @return the chosen placement role
     */
    @NotNull
    @Contract(pure = true)
    public CommentPlacement placement() {
        return this.placement;
    }

    /**
     * Returns the syntax node responsible for emitting the comment.
     *
     * @return the chosen owner
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxNode owner() {
        return this.owner;
    }

    /**
     * Returns exact comment text captured when the map was built.
     *
     * @return the trivia text, including any terminator retained by the lexer
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.text;
    }

    /**
     * Returns the absolute UTF-16 comment range captured when the map was built.
     *
     * @return the trivia's half-open range in the syntax tree
     */
    @NotNull
    @Contract(pure = true)
    public TextRange range() {
        return this.range;
    }

    /**
     * Reports whether scanning backward from the comment start over spaces and tabs reaches a line boundary or text
     * start.
     *
     * <p>Line boundaries are LF, CRLF as one terminator, and lone CR. Text is the whole syntax tree, including for a
     * subtree map. Other Unicode whitespace and line separators stop the scan.
     *
     * @return {@code true} when the comment begins after a line boundary or at text start
     */
    @Contract(pure = true)
    public boolean lineBreakBefore() {
        return this.lineBreakBefore;
    }

    /**
     * Reports whether the comment ends in a line terminator or scanning forward over spaces and tabs reaches a line
     * boundary or text end.
     *
     * <p>Line boundaries are LF, CRLF as one terminator, and lone CR. Text is the whole syntax tree, including for a
     * subtree map. Other Unicode whitespace and line separators stop the scan.
     *
     * @return {@code true} when the comment ends before a line boundary or at text end
     */
    @Contract(pure = true)
    public boolean lineBreakAfter() {
        return this.lineBreakAfter;
    }

    /**
     * Returns whitespace-only lines immediately before the comment.
     *
     * <p>The maximal preceding run contains only spaces, tabs and LF, CRLF or lone CR terminators. Away from text
     * start,
     * one terminator separates the previous content line from the comment line and does not count. At text start every
     * terminator counts because every preceding line is blank. The value is raw and uncapped.
     *
     * @return the non-negative number of blank lines before the comment
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int blankLinesBefore() {
        return this.blankLinesBefore;
    }

    /**
     * Returns whitespace-only lines immediately after the comment.
     *
     * <p>The maximal following run contains only spaces, tabs and LF, CRLF or lone CR terminators. A retained
     * terminator
     * at the end of comment text joins this run, including a CR followed by a following LF. One terminator ends the
     * comment line and does not count, including at text end. The value is raw and uncapped.
     *
     * @return the non-negative number of blank lines after the comment
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int blankLinesAfter() {
        return this.blankLinesAfter;
    }

    /**
     * Compares placements by identity rather than their syntax values.
     *
     * @param other the candidate placement
     * @return {@code true} only when {@code other} is this same instance
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return super.equals(other);
    }

    /**
     * Returns the deterministic positioned-trivia hash while preserving identity equality.
     *
     * @return {@code trivia().hashCode()}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.trivia.hashCode();
    }

    /**
     * Returns a bounded one-line placement description.
     *
     * @return {@code PLACEMENT trivia -> owner}
     */
    @NotNull
    @Override
    public String toString() {
        return this.placement.name() + " " + this.trivia + " -> " + this.owner;
    }
}
