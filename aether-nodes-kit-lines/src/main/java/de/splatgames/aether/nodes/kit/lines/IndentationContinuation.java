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

package de.splatgames.aether.nodes.kit.lines;

import de.splatgames.aether.nodes.kit.lines.internal.LineText;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Continues a non-blank head with physical lines indented more deeply than that head.
 *
 * <p>Without a head predicate every non-blank, non-comment physical line is eligible to begin indentation processing.
 * A higher-level line format commonly supplies a predicate identifying entry heads. Blank lines either end immediately
 * or stage empty pieces until a later indented line proves they belong to the value. Configured full-line comments
 * never begin continuation; within a value they are skipped or treated as content according to the comment policy.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=continuationConfigparserStyle :
 * final IndentationContinuation continuation = IndentationContinuation.builder()
 *         .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
 *         .commentLines(CommentSyntax.lineComments("#", ";"), IndentationContinuation.CommentLines.SKIP)
 *         .build();
 * final String joiner = continuation.joiner();
 * final boolean strips = continuation.stripsPieces();
 * final IndentationContinuation.BlankLines blanks = continuation.blankLines();
 * // joiner  -> "\n"
 * // strips  -> true
 * // blanks  -> CONTINUE_IF_FOLLOWED
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Whitespace</h2>
 * Only U+0020 SPACE and U+0009 CHARACTER TABULATION count as indentation or trailing piece whitespace. Each occupies
 * one UTF-16 unit, so a tab contributes one indentation unit. With stripping enabled, the head remains unchanged while
 * every joined piece loses leading and trailing horizontal whitespace.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. A configured predicate must also be immutable and thread-safe. Builders are
 * mutable, reusable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Continuation#indentation()
 * @see Builder
 */
public final class IndentationContinuation implements Continuation {

    /**
     * Shared instance containing every builder default.
     */
    @NotNull
    static final IndentationContinuation DEFAULT = new IndentationContinuation(
            "\n", BlankLines.END, null, null, null, true);

    /**
     * Text inserted between copied pieces.
     */
    @NotNull
    private final String joiner;

    /**
     * Policy for blank physical lines.
     */
    @NotNull
    private final BlankLines blankLines;

    /**
     * Full-line comment syntax, or {@code null}.
     */
    @Nullable
    private final CommentSyntax comments;

    /**
     * Policy paired with {@link #comments}, or {@code null}.
     */
    @Nullable
    private final CommentLines commentLines;

    /**
     * Optional eligibility predicate for physical heads.
     */
    @Nullable
    private final LinePredicate headPredicate;

    /**
     * Whether joined pieces lose leading and trailing horizontal whitespace.
     */
    private final boolean stripsPieces;

    /**
     * Controls whether blank lines end immediately or remain tentative.
     *
     * <h2>Thread safety</h2>
     * Constants are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum BlankLines {

        /**
         * A blank physical line ends the open logical line before that blank.
         */
        END,

        /**
         * Blank lines contribute empty staged pieces only when a later indented line joins.
         */
        CONTINUE_IF_FOLLOWED
    }

    /**
     * Controls how configured full-line comments behave inside an open logical line.
     *
     * <h2>Thread safety</h2>
     * Constants are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum CommentLines {

        /**
         * A recognized comment is consumed without contributing text when continuation later succeeds.
         */
        SKIP,

        /**
         * A recognized comment follows ordinary indentation and piece-stripping rules.
         */
        CONTENT
    }

    /**
     * Creates one immutable strategy snapshot.
     *
     * @param joiner the inserted text
     * @param blankLines the blank-line policy
     * @param comments the full-line comment syntax, or {@code null}
     * @param commentLines the paired comment policy, or {@code null}
     * @param headPredicate the optional head predicate
     * @param stripsPieces whether joined pieces are stripped
     */
    private IndentationContinuation(@NotNull final String joiner,
            @NotNull final BlankLines blankLines,
            @Nullable final CommentSyntax comments,
            @Nullable final CommentLines commentLines,
            @Nullable final LinePredicate headPredicate,
            final boolean stripsPieces
    ) {
        this.joiner = joiner;
        this.blankLines = blankLines;
        this.comments = comments;
        this.commentLines = commentLines;
        this.headPredicate = headPredicate;
        this.stripsPieces = stripsPieces;
    }

    /**
     * Creates a mutable builder containing the documented defaults.
     *
     * @return a new builder
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the blank-line policy.
     *
     * @return {@link BlankLines#END} by default
     */
    @Contract(pure = true)
    @NotNull
    public BlankLines blankLines() {
        return this.blankLines;
    }

    /**
     * Returns the full-line comment syntax.
     *
     * @return the configured immutable syntax, or {@code null} when comments are ordinary content
     */
    @Contract(pure = true)
    @Nullable
    public CommentSyntax comments() {
        return this.comments;
    }

    /**
     * Returns the policy paired with {@link #comments()}.
     *
     * @return {@link CommentLines#SKIP}, {@link CommentLines#CONTENT}, or {@code null} without comment syntax
     */
    @Contract(pure = true)
    @Nullable
    public CommentLines commentLines() {
        return this.commentLines;
    }

    /**
     * Returns the optional physical-head eligibility predicate.
     *
     * @return the configured predicate, or {@code null} when every non-blank non-comment head is eligible
     */
    @Contract(pure = true)
    @Nullable
    public LinePredicate headPredicate() {
        return this.headPredicate;
    }

    /**
     * Reports whether joined pieces lose leading and trailing spaces and tabs.
     *
     * @return {@code true} by default
     */
    @Contract(pure = true)
    public boolean stripsPieces() {
        return this.stripsPieces;
    }

    /**
     * Accepts a non-blank, non-comment head that also satisfies the optional predicate.
     *
     * @param head the physical head
     * @return whether indentation continuation may begin
     * @throws NullPointerException if {@code head} is {@code null}
     */
    @Override
    public boolean canStart(@NotNull final PhysicalLine head) {
        Objects.requireNonNull(head, "head");
        if (head.isBlank() || this.isCommentLine(head)) {
            return false;
        }
        return this.headPredicate == null
                || this.headPredicate.test(head.text(), head.start(), head.contentEnd());
    }

    /**
     * Reports that indentation continuation has no explicit marker.
     *
     * @param line the physical line
     * @return always {@link #NO_MARKER}
     * @throws NullPointerException if {@code line} is {@code null}
     */
    @Override
    public int markerStart(@NotNull final PhysicalLine line) {
        Objects.requireNonNull(line, "line");
        return NO_MARKER;
    }

    /**
     * Applies blank, comment and relative-indentation rules to the next line.
     *
     * @param state the current assembly state
     * @param next the next physical line
     * @return the configured blank or comment verdict, {@link Verdict#JOIN} for deeper content, or {@link Verdict#END}
     * @throws NullPointerException if {@code state} or {@code next} is {@code null}
     */
    @NotNull
    @Override
    public Verdict follow(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(next, "next");
        if (next.isBlank()) {
            return this.blankLines == BlankLines.END ? Verdict.END : Verdict.JOIN_TENTATIVELY;
        }
        if (this.isCommentLine(next) && this.commentLines == CommentLines.SKIP) {
            return Verdict.SKIP;
        }
        return next.indentWidth() > state.headIndentWidth() ? Verdict.JOIN : Verdict.END;
    }

    /**
     * Returns the joined-piece start selected by the stripping policy.
     *
     * @param state the current assembly state
     * @param next the contributing physical line
     * @return the indentation end when stripping, otherwise the line start
     * @throws NullPointerException if {@code state} or {@code next} is {@code null}
     */
    @Override
    public int pieceStart(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(next, "next");
        return this.stripsPieces ? next.indentEnd() : next.start();
    }

    /**
     * Returns the joined-piece end selected by the stripping policy.
     *
     * @param state the current assembly state
     * @param next the contributing physical line
     * @return the content end, moved left over trailing spaces and tabs when stripping
     * @throws NullPointerException if {@code state} or {@code next} is {@code null}
     */
    @Override
    public int pieceEnd(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(next, "next");
        if (!this.stripsPieces) {
            return next.contentEnd();
        }
        final int minimum = next.indentEnd();
        int end = next.contentEnd();
        while (end > minimum) {
            final char current = next.text().charAt(end - 1);
            if (current != ' ' && current != '\t') {
                break;
            }
            end--;
        }
        return end;
    }

    /**
     * Returns text inserted between every two pieces.
     *
     * @return the configured joiner; the default is one LF character
     */
    @NotNull
    @Override
    public String joiner() {
        return this.joiner;
    }

    /**
     * Creates a reusable builder initialized from every current setting.
     *
     * @return a new independent builder
     */
    @Contract(pure = true)
    @NotNull
    public Builder toBuilder() {
        final Builder builder = new Builder();
        builder.joiner = this.joiner;
        builder.blankLines = this.blankLines;
        builder.comments = this.comments;
        builder.commentLines = this.commentLines;
        builder.headPredicate = this.headPredicate;
        builder.stripsPieces = this.stripsPieces;
        return builder;
    }

    /**
     * Returns a stable summary without rendering the predicate object's runtime-specific class name.
     *
     * @return an escaped deterministic configuration summary
     */
    @NotNull
    @Override
    public String toString() {
        return "IndentationContinuation[joiner=" + LineText.quoted(this.joiner, 60)
                + ", blankLines=" + this.blankLines.name()
                + ", comments=" + (this.comments == null ? "none" : this.comments)
                + ", stripPieces=" + this.stripsPieces
                + ", headPredicate=" + (this.headPredicate == null ? "unset" : "set") + ']';
    }

    /**
     * Reports whether a physical line is a configured full-line comment.
     *
     * @param line the physical line
     * @return {@code true} only when a syntax is configured and recognizes the line
     */
    private boolean isCommentLine(@NotNull final PhysicalLine line) {
        return this.comments != null && this.comments.isCommentLine(line.text(), line.start(), line.contentEnd());
    }

    /**
     * Configures an immutable indentation continuation strategy.
     *
     * <p>Builders are reusable: each {@link #build()} call snapshots the current settings.
     *
     * <h2>Thread safety</h2>
     * Builders are mutable and confined to one thread. Built strategies are immutable and thread-safe when their head
     * predicate is thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @CheckReturnValue
    public static final class Builder {

        /**
         * Inserted text; one LF by default.
         */
        @NotNull
        private String joiner = "\n";

        /**
         * Blank-line policy; immediate end by default.
         */
        @NotNull
        private BlankLines blankLines = BlankLines.END;

        /**
         * Full-line comment syntax, or {@code null}.
         */
        @Nullable
        private CommentSyntax comments;

        /**
         * Comment policy paired with {@link #comments}, or {@code null}.
         */
        @Nullable
        private CommentLines commentLines;

        /**
         * Optional head predicate.
         */
        @Nullable
        private LinePredicate headPredicate;

        /**
         * Piece stripping, enabled by default.
         */
        private boolean stripsPieces = true;

        /**
         * Creates a builder containing default settings.
         */
        private Builder() {
        }

        /**
         * Sets text inserted between every two pieces.
         *
         * @param value the non-null joiner
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder joiner(@NotNull final String value) {
            this.joiner = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Selects how blank physical lines affect the open logical line.
         *
         * @param value the blank-line policy
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder blankLines(@NotNull final BlankLines value) {
            this.blankLines = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Sets full-line comment syntax and its within-value policy.
         *
         * @param syntax the immutable comment syntax
         * @param policy whether recognized comments are skipped or content
         * @return this builder
         * @throws NullPointerException if {@code syntax} or {@code policy} is {@code null}
         */
        @Contract("_, _ -> this")
        @NotNull
        public Builder commentLines(@NotNull final CommentSyntax syntax, @NotNull final CommentLines policy) {
            this.comments = Objects.requireNonNull(syntax, "syntax");
            this.commentLines = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Sets the predicate that identifies eligible physical heads.
         *
         * @param predicate the pure deterministic thread-safe predicate
         * @return this builder
         * @throws NullPointerException if {@code predicate} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder headPredicate(@NotNull final LinePredicate predicate) {
            this.headPredicate = Objects.requireNonNull(predicate, "predicate");
            return this;
        }

        /**
         * Sets whether joined pieces lose leading and trailing spaces and tabs.
         *
         * @param value {@code true} to strip joined pieces
         * @return this builder
         */
        @Contract("_ -> this")
        @NotNull
        public Builder stripPieces(final boolean value) {
            this.stripsPieces = value;
            return this;
        }

        /**
         * Builds an immutable snapshot without consuming the builder.
         *
         * @return a new strategy snapshot
         */
        @Contract("-> new")
        @NotNull
        public IndentationContinuation build() {
            return new IndentationContinuation(
                    this.joiner,
                    this.blankLines,
                    this.comments,
                    this.commentLines,
                    this.headPredicate,
                    this.stripsPieces);
        }
    }
}
