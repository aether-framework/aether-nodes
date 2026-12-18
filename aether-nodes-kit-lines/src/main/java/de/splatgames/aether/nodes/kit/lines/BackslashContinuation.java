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
 * Continues a logical line when its final content run contains a recognized backslash marker.
 *
 * <p>The strategy can recognize any terminal backslash or only an odd-length run, treat whitespace after a backslash as
 * no marker or as a marked warning, skip configured full-line comments while a marker is pending, preserve markers on
 * comment lines, strip indentation from joined pieces and insert a configured joiner. A blank line after a marker joins
 * as an empty piece and then has no pending marker, so it ends the logical line before the next physical line.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=continuationSystemdStyle :
 * final BackslashContinuation continuation = BackslashContinuation.builder()
 *         .joiner(" ")
 *         .skipCommentLines(CommentSyntax.lineComments("#", ";"))
 *         .stripLeadingWhitespace(true)
 *         .build();
 * final String joiner = continuation.joiner();
 * final boolean strips = continuation.stripsLeadingWhitespace();
 * final List<String> comments = continuation.skippedComments().lineCommentPrefixes();
 * // joiner   -> " "
 * // strips   -> true
 * // comments -> ["#", ";"]
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Whitespace</h2>
 * Only U+0020 SPACE and U+0009 CHARACTER TABULATION count as trailing or leading whitespace. A marker removes the
 * backslash, any recognized trailing whitespace and the physical terminator.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Builders are mutable, reusable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Continuation#backslash()
 * @see Builder
 */
public final class BackslashContinuation implements Continuation {

    /**
     * Shared instance containing every builder default.
     */
    @NotNull
    static final BackslashContinuation DEFAULT = new BackslashContinuation(
            "", Run.ANY, TrailingWhitespace.NOT_A_MARKER, null, true, false);

    /**
     * Text inserted between copied pieces.
     */
    @NotNull
    private final String joiner;

    /**
     * Policy selecting any or odd terminal backslash runs.
     */
    @NotNull
    private final Run backslashRun;

    /**
     * Policy for spaces and tabs following a candidate backslash.
     */
    @NotNull
    private final TrailingWhitespace trailingWhitespace;

    /**
     * Full-line comments skipped while continuation is pending, or {@code null}.
     */
    @Nullable
    private final CommentSyntax skippedComments;

    /**
     * Whether comment lines participate in marker recognition.
     */
    private final boolean markerOnCommentLines;

    /**
     * Whether joined pieces begin after indentation.
     */
    private final boolean stripsLeadingWhitespace;

    /**
     * Selects which terminal run of backslashes creates a marker.
     *
     * <h2>Thread safety</h2>
     * Constants are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Run {

        /**
         * Every non-empty terminal run contributes its final backslash as a marker.
         */
        ANY,

        /**
         * Only an odd-length terminal run contributes its final backslash as a marker.
         */
        ODD
    }

    /**
     * Selects how spaces and tabs after a candidate backslash affect marker recognition.
     *
     * <h2>Thread safety</h2>
     * Constants are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum TrailingWhitespace {

        /**
         * A backslash followed by a space or tab is ordinary content.
         */
        NOT_A_MARKER,

        /**
         * The backslash remains a marker and reports a whitespace warning when committed.
         */
        MARKER_WITH_WARNING
    }

    /**
     * Creates one immutable strategy snapshot.
     *
     * @param joiner the inserted text
     * @param backslashRun the terminal-run policy
     * @param trailingWhitespace the trailing-whitespace policy
     * @param skippedComments comment syntax for skipped lines, or {@code null}
     * @param markerOnCommentLines whether comments may have markers
     * @param stripsLeadingWhitespace whether joined pieces start after indentation
     */
    private BackslashContinuation(@NotNull final String joiner,
            @NotNull final Run backslashRun,
            @NotNull final TrailingWhitespace trailingWhitespace,
            @Nullable final CommentSyntax skippedComments,
            final boolean markerOnCommentLines,
            final boolean stripsLeadingWhitespace
    ) {
        this.joiner = joiner;
        this.backslashRun = backslashRun;
        this.trailingWhitespace = trailingWhitespace;
        this.skippedComments = skippedComments;
        this.markerOnCommentLines = markerOnCommentLines;
        this.stripsLeadingWhitespace = stripsLeadingWhitespace;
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
     * Returns the terminal backslash-run policy.
     *
     * @return {@link Run#ANY} by default
     */
    @Contract(pure = true)
    @NotNull
    public Run backslashRun() {
        return this.backslashRun;
    }

    /**
     * Returns how trailing spaces and tabs affect a candidate marker.
     *
     * @return {@link TrailingWhitespace#NOT_A_MARKER} by default
     */
    @Contract(pure = true)
    @NotNull
    public TrailingWhitespace trailingWhitespace() {
        return this.trailingWhitespace;
    }

    /**
     * Returns the comment syntax whose full-line comments are skipped during continuation.
     *
     * @return the configured immutable syntax, or {@code null} when comments are ordinary content
     */
    @Contract(pure = true)
    @Nullable
    public CommentSyntax skippedComments() {
        return this.skippedComments;
    }

    /**
     * Reports whether comment lines participate in marker recognition.
     *
     * @return {@code true} by default
     */
    @Contract(pure = true)
    public boolean markerOnCommentLines() {
        return this.markerOnCommentLines;
    }

    /**
     * Reports whether a joined piece starts after spaces and tabs.
     *
     * @return {@code false} by default
     */
    @Contract(pure = true)
    public boolean stripsLeadingWhitespace() {
        return this.stripsLeadingWhitespace;
    }

    /**
     * Rejects comment heads when marker recognition on comment lines is disabled.
     *
     * @param head the physical head
     * @return {@code false} only for a configured full-line comment under the disabled policy
     * @throws NullPointerException if {@code head} is {@code null}
     */
    @Override
    public boolean canStart(@NotNull final PhysicalLine head) {
        Objects.requireNonNull(head, "head");
        return this.markerOnCommentLines || !this.isCommentLine(head);
    }

    /**
     * Locates the final recognized backslash marker.
     *
     * @param line the physical line
     * @return the final backslash offset, or {@link #NO_MARKER}
     * @throws NullPointerException if {@code line} is {@code null}
     */
    @Override
    public int markerStart(@NotNull final PhysicalLine line) {
        Objects.requireNonNull(line, "line");
        if (!this.markerOnCommentLines && this.isCommentLine(line)) {
            return NO_MARKER;
        }

        final String text = line.text();
        final int start = line.start();
        final int contentEnd = line.contentEnd();
        int withoutWhitespace = contentEnd;
        while (withoutWhitespace > start) {
            final char current = text.charAt(withoutWhitespace - 1);
            if (current != ' ' && current != '\t') {
                break;
            }
            withoutWhitespace--;
        }

        final int candidate;
        if (withoutWhitespace < contentEnd) {
            if (this.trailingWhitespace == TrailingWhitespace.NOT_A_MARKER
                    || withoutWhitespace == start
                    || text.charAt(withoutWhitespace - 1) != '\\') {
                return NO_MARKER;
            }
            candidate = withoutWhitespace - 1;
        } else {
            if (contentEnd == start || text.charAt(contentEnd - 1) != '\\') {
                return NO_MARKER;
            }
            candidate = contentEnd - 1;
        }

        if (this.backslashRun == Run.ANY) {
            return candidate;
        }
        int runStart = candidate;
        while (runStart > start && text.charAt(runStart - 1) == '\\') {
            runStart--;
        }
        return (candidate - runStart + 1) % 2 == 1 ? candidate : NO_MARKER;
    }

    /**
     * Reports trailing whitespace after a recognized marker under the warning policy.
     *
     * @param line the marked physical line
     * @return {@link LineProblemKind#WHITESPACE_AFTER_MARKER} when whitespace follows the marker, otherwise
     *         {@code null}
     * @throws NullPointerException if {@code line} is {@code null}
     */
    @Nullable
    @Override
    public LineProblemKind markerProblem(@NotNull final PhysicalLine line) {
        Objects.requireNonNull(line, "line");
        if (this.trailingWhitespace != TrailingWhitespace.MARKER_WITH_WARNING) {
            return null;
        }
        final int marker = this.markerStart(line);
        return marker != NO_MARKER && marker + 1 < line.contentEnd()
                ? LineProblemKind.WHITESPACE_AFTER_MARKER
                : null;
    }

    /**
     * Skips configured comment lines while a marker is pending and otherwise joins the next line.
     *
     * @param state the current assembly state
     * @param next the next physical line
     * @return {@link Verdict#END} without a pending marker, {@link Verdict#SKIP} for a configured comment, or
     *         {@link Verdict#JOIN}
     * @throws NullPointerException if {@code state} or {@code next} is {@code null}
     */
    @NotNull
    @Override
    public Verdict follow(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(next, "next");
        if (!state.pendingMarker()) {
            return Verdict.END;
        }
        if (this.skippedComments != null && this.isCommentLine(next)) {
            return Verdict.SKIP;
        }
        return Verdict.JOIN;
    }

    /**
     * Returns the joined-piece start selected by the leading-whitespace policy.
     *
     * @param state the current assembly state
     * @param next the contributing physical line
     * @return the line start or indentation end
     * @throws NullPointerException if {@code state} or {@code next} is {@code null}
     */
    @Override
    public int pieceStart(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(next, "next");
        return this.stripsLeadingWhitespace ? next.indentEnd() : next.start();
    }

    /**
     * Returns text inserted between every two pieces.
     *
     * @return the configured joiner; the default is empty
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
        builder.backslashRun = this.backslashRun;
        builder.trailingWhitespace = this.trailingWhitespace;
        builder.skippedComments = this.skippedComments;
        builder.markerOnCommentLines = this.markerOnCommentLines;
        builder.stripsLeadingWhitespace = this.stripsLeadingWhitespace;
        return builder;
    }

    /**
     * Returns a stable summary of every setting.
     *
     * @return an escaped deterministic configuration summary
     */
    @NotNull
    @Override
    public String toString() {
        return "BackslashContinuation[joiner=" + LineText.quoted(this.joiner, 60)
                + ", run=" + this.backslashRun.name()
                + ", trailingWhitespace=" + this.trailingWhitespace.name()
                + ", skipComments=" + (this.skippedComments == null ? "none" : this.skippedComments)
                + ", markerOnCommentLines=" + this.markerOnCommentLines
                + ", stripLeadingWhitespace=" + this.stripsLeadingWhitespace + ']';
    }

    /**
     * Reports whether a physical line is a configured full-line comment.
     *
     * @param line the physical line
     * @return {@code true} only when a comment syntax is configured and recognizes the line
     */
    private boolean isCommentLine(@NotNull final PhysicalLine line) {
        return this.skippedComments != null
                && this.skippedComments.isCommentLine(line.text(), line.start(), line.contentEnd());
    }

    /**
     * Configures an immutable backslash continuation strategy.
     *
     * <p>Builders are reusable: each {@link #build()} call snapshots the current settings. Disabling markers on comment
     * lines requires a comment syntax supplied through {@link #skipCommentLines(CommentSyntax)}.
     *
     * <h2>Thread safety</h2>
     * Builders are mutable and confined to one thread. Built strategies are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @CheckReturnValue
    public static final class Builder {

        /**
         * Inserted text; empty by default.
         */
        @NotNull
        private String joiner = "";

        /**
         * Terminal-run policy; any run by default.
         */
        @NotNull
        private Run backslashRun = Run.ANY;

        /**
         * Trailing-whitespace policy; no marker by default.
         */
        @NotNull
        private TrailingWhitespace trailingWhitespace = TrailingWhitespace.NOT_A_MARKER;

        /**
         * Comment syntax used for skipping and recognition, or {@code null}.
         */
        @Nullable
        private CommentSyntax skippedComments;

        /**
         * Marker recognition on comment lines, enabled by default.
         */
        private boolean markerOnCommentLines = true;

        /**
         * Leading-whitespace stripping, disabled by default.
         */
        private boolean stripsLeadingWhitespace;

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
         * Selects which terminal backslash runs create markers.
         *
         * @param value the run policy
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder backslashRun(@NotNull final Run value) {
            this.backslashRun = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Selects how trailing spaces and tabs affect marker recognition.
         *
         * @param value the whitespace policy
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder trailingWhitespace(@NotNull final TrailingWhitespace value) {
            this.trailingWhitespace = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Sets the syntax whose full-line comments are skipped while a marker is pending.
         *
         * @param value the immutable comment syntax
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder skipCommentLines(@NotNull final CommentSyntax value) {
            this.skippedComments = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Sets whether a configured comment line may end with a marker.
         *
         * @param value {@code true} to recognize markers on comment lines
         * @return this builder
         */
        @Contract("_ -> this")
        @NotNull
        public Builder markerOnCommentLines(final boolean value) {
            this.markerOnCommentLines = value;
            return this;
        }

        /**
         * Sets whether joined pieces start after spaces and tabs.
         *
         * @param value {@code true} to strip leading horizontal whitespace
         * @return this builder
         */
        @Contract("_ -> this")
        @NotNull
        public Builder stripLeadingWhitespace(final boolean value) {
            this.stripsLeadingWhitespace = value;
            return this;
        }

        /**
         * Builds an immutable snapshot without consuming the builder.
         *
         * @return a new strategy snapshot
         * @throws IllegalStateException if marker recognition on comments is disabled without a comment syntax
         */
        @Contract("-> new")
        @NotNull
        public BackslashContinuation build() {
            if (!this.markerOnCommentLines && this.skippedComments == null) {
                throw new IllegalStateException(
                        "markerOnCommentLines(false) requires comment syntax from skipCommentLines");
            }
            return new BackslashContinuation(
                    this.joiner,
                    this.backslashRun,
                    this.trailingWhitespace,
                    this.skippedComments,
                    this.markerOnCommentLines,
                    this.stripsLeadingWhitespace);
        }
    }
}
