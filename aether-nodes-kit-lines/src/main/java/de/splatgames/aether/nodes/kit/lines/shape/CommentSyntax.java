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

package de.splatgames.aether.nodes.kit.lines.shape;

import de.splatgames.aether.nodes.kit.lines.internal.LineText;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Describes full-line and inline comment prefixes for a line-oriented format.
 *
 * <p>Prefix order is declaration order. Full-line recognition chooses the longest matching prefix and does not skip
 * whitespace itself; {@link #isCommentLine(String, int, int)} is the convenience operation that skips leading spaces
 * and tabs. Inline prefixes are consulted by entry values, by trailing section text and by the bounded scanning methods
 * on this type. A syntax with no prefixes is valid and recognizes no comments.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=commentSyntaxPrefixes :
 * final CommentSyntax comments = CommentSyntax.builder()
 *         .lineComment("#")
 *         .lineComment("//")
 *         .inlineComment("#", CommentSyntax.InlineRule.AFTER_WHITESPACE)
 *         .build();
 * final int hashLength = comments.lineCommentPrefixLength("# value", 0, 7);
 * final int slashLength = comments.lineCommentPrefixLength("// value", 0, 8);
 * final boolean indented = comments.isCommentLine("  # value", 0, 9);
 * // hashLength  -> 1
 * // slashLength -> 2
 * // indented    -> true
 * }
 * <!-- @formatter:on -->
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=commentSyntaxInline :
 * final CommentSyntax comments = CommentSyntax.builder()
 *         .inlineComment("#", CommentSyntax.InlineRule.AFTER_WHITESPACE)
 *         .build();
 * final int afterSpace = comments.inlineCommentStart("k = v #c", 0, 8);
 * final int afterEquals = comments.inlineCommentStart("k=#c", 0, 4);
 * // afterSpace  -> 6
 * // afterEquals -> 4
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Whitespace</h2>
 * Only U+0020 SPACE and U+0009 CHARACTER TABULATION count as indentation. Prefixes may contain any text except CR and
 * LF, including other whitespace and supplementary characters.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Builders are mutable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Builder
 */
public final class CommentSyntax {

    /**
     * Deterministic multiplier used by the structural hash.
     */
    private static final int HASH_MULTIPLIER = 0x9E3779B1;

    /**
     * Full-line prefixes in declaration order.
     */
    @NotNull
    private final List<String> linePrefixes;

    /**
     * Inline prefixes in declaration order.
     */
    @NotNull
    private final List<String> inlinePrefixes;

    /**
     * Placement rules aligned with {@link #inlinePrefixes}.
     */
    @NotNull
    private final List<InlineRule> inlineRules;

    /**
     * Creates an immutable syntax from builder snapshots.
     *
     * @param linePrefixes the full-line prefix snapshot
     * @param inlinePrefixes the inline prefix snapshot
     * @param inlineRules the inline-rule snapshot
     */
    private CommentSyntax(@NotNull final List<String> linePrefixes,
            @NotNull final List<String> inlinePrefixes,
            @NotNull final List<InlineRule> inlineRules
    ) {
        this.linePrefixes = List.copyOf(linePrefixes);
        this.inlinePrefixes = List.copyOf(inlinePrefixes);
        this.inlineRules = List.copyOf(inlineRules);
    }

    /**
     * Controls where an inline prefix may begin in a value.
     *
     * <h2>Thread safety</h2>
     * Constants are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum InlineRule {

        /**
         * The prefix may begin at any eligible value offset.
         */
        ANYWHERE,

        /**
         * The prefix must be preceded by horizontal whitespace.
         */
        AFTER_WHITESPACE
    }

    /**
     * Creates a syntax containing only the supplied full-line prefixes.
     *
     * <p>The varargs array is copied. Prefixes keep declaration order; an empty array creates a syntax that recognizes
     * no comments.
     *
     * @param prefixes the full-line prefixes
     * @return a new immutable syntax with no inline prefixes
     * @throws NullPointerException if {@code prefixes} or one of its elements is {@code null}
     * @throws IllegalArgumentException if a prefix is empty, contains CR or LF, or duplicates an earlier prefix
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static CommentSyntax lineComments(@NotNull final String... prefixes) {
        Objects.requireNonNull(prefixes, "prefixes");
        final List<String> lines = new ArrayList<>(prefixes.length);
        for (int index = 0; index < prefixes.length; index++) {
            final String prefix = Objects.requireNonNull(prefixes[index], "prefixes[" + index + ']');
            addUniquePrefix(lines, prefix, "full-line");
        }
        return new CommentSyntax(lines, List.of(), List.of());
    }

    /**
     * Creates an empty mutable syntax builder.
     *
     * @return a new builder
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns full-line prefixes in declaration order.
     *
     * @return an unmodifiable list, possibly empty
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<String> lineCommentPrefixes() {
        return this.linePrefixes;
    }

    /**
     * Returns inline prefixes in declaration order.
     *
     * @return an unmodifiable list, possibly empty
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<String> inlineCommentPrefixes() {
        return this.inlinePrefixes;
    }

    /**
     * Returns the placement rule of a declared inline prefix.
     *
     * @param prefix the inline prefix to query
     * @return the placement rule paired with the declaration
     * @throws NullPointerException if {@code prefix} is {@code null}
     * @throws IllegalArgumentException if {@code prefix} is not an inline declaration
     */
    @Contract(pure = true)
    @NotNull
    public InlineRule inlineRule(@NotNull final String prefix) {
        Objects.requireNonNull(prefix, "prefix");
        final int index = this.inlinePrefixes.indexOf(prefix);
        if (index < 0) {
            throw new IllegalArgumentException("undeclared inline comment prefix " + LineText.quoted(prefix, 60));
        }
        return this.inlineRules.get(index);
    }

    /**
     * Returns the longest full-line prefix at an exact offset.
     *
     * <p>The search is bounded by {@code end}; a prefix crossing it does not match. No indentation is skipped.
     *
     * @param text the complete immutable text containing the line
     * @param offset the candidate prefix start
     * @param end the exclusive line-content boundary
     * @return the longest matching prefix length, or zero when none matches
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= offset <= end <= text.length()} does not hold
     */
    @Contract(pure = true)
    public int lineCommentPrefixLength(@NotNull final String text,
            final int offset,
            final int end
    ) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(offset, end, text.length());
        int longest = 0;
        for (final String prefix : this.linePrefixes) {
            if (prefix.length() > longest
                    && prefix.length() <= end - offset
                    && text.startsWith(prefix, offset)) {
                longest = prefix.length();
            }
        }
        return longest;
    }

    /**
     * Returns the longest inline prefix whose placement rule holds at an exact offset.
     *
     * <p>The search is bounded by {@code end}; a prefix crossing it does not match. An
     * {@link InlineRule#AFTER_WHITESPACE} prefix matches at offset zero or after U+0020, U+0009, LF or CR. The
     * character immediately before {@code offset} is inspected even when it lies before a caller's later scanning
     * range.
     * Full-line prefixes are not consulted, and quotes have no special meaning.
     *
     * @param text the complete immutable text containing the line
     * @param offset the candidate prefix start
     * @param end the exclusive line-content boundary
     * @return the longest matching inline prefix length, or zero when none matches
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= offset <= end <= text.length()} does not hold
     */
    @Contract(pure = true)
    public int inlineCommentPrefixLength(@NotNull final String text,
            final int offset,
            final int end
    ) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(offset, end, text.length());
        final boolean afterWhitespace = offset == 0 || isPlacementWhitespace(text.charAt(offset - 1));
        int longest = 0;
        for (int index = 0; index < this.inlinePrefixes.size(); index++) {
            final String prefix = this.inlinePrefixes.get(index);
            if (prefix.length() > longest
                    && prefix.length() <= end - offset
                    && text.startsWith(prefix, offset)
                    && (this.inlineRules.get(index) == InlineRule.ANYWHERE || afterWhitespace)) {
                longest = prefix.length();
            }
        }
        return longest;
    }

    /**
     * Returns the first inline-comment start in one bounded range.
     *
     * <p>The scan checks every UTF-16 offset in ascending order with
     * {@link #inlineCommentPrefixLength(String, int, int)} and returns {@code end} when no prefix matches. Full-line
     * prefixes are not consulted, and quotes have no special meaning.
     *
     * @param text the complete immutable text containing the line
     * @param start the inclusive scan start
     * @param end the exclusive line-content boundary
     * @return the first matching inline-prefix offset, or {@code end}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= start <= end <= text.length()} does not hold
     */
    @Contract(pure = true)
    public int inlineCommentStart(@NotNull final String text,
            final int start,
            final int end
    ) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        for (int offset = start; offset < end; offset++) {
            if (this.inlineCommentPrefixLength(text, offset, end) > 0) {
                return offset;
            }
        }
        return end;
    }

    /**
     * Reports whether a character permits an after-whitespace inline prefix.
     *
     * @param character the immediately preceding UTF-16 code unit
     * @return {@code true} for space, tab, LF or CR
     */
    @Contract(pure = true)
    private static boolean isPlacementWhitespace(final char character) {
        return character == ' ' || character == '\t' || character == '\n' || character == '\r';
    }

    /**
     * Reports whether a bounded physical line is a full-line comment after indentation.
     *
     * <p>Leading U+0020 SPACE and U+0009 CHARACTER TABULATION are skipped before matching the longest full-line prefix.
     *
     * @param text the complete immutable text containing the line
     * @param start the inclusive physical-line start
     * @param contentEnd the exclusive line-content boundary
     * @return {@code true} when a declared full-line prefix follows indentation
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= start <= contentEnd <= text.length()} does not hold
     */
    @Contract(pure = true)
    public boolean isCommentLine(@NotNull final String text,
            final int start,
            final int contentEnd
    ) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, contentEnd, text.length());
        int offset = start;
        while (offset < contentEnd) {
            final char current = text.charAt(offset);
            if (current != ' ' && current != '\t') {
                break;
            }
            offset++;
        }
        return this.lineCommentPrefixLength(text, offset, contentEnd) > 0;
    }

    /**
     * Compares ordered declarations and inline placement rules.
     *
     * @param other the value to compare
     * @return {@code true} when both syntaxes declare equal ordered lists and rules
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof CommentSyntax that
                && this.linePrefixes.equals(that.linePrefixes)
                && this.inlinePrefixes.equals(that.inlinePrefixes)
                && this.inlineRules.equals(that.inlineRules);
    }

    /**
     * Returns a deterministic hash using inline-rule ordinals instead of enum identity hashes.
     *
     * @return a structural hash of both ordered prefix lists and their rules
     */
    // The frozen enum order is the specified deterministic hash representation.
    @SuppressWarnings("EnumOrdinal")
    @Override
    public int hashCode() {
        int hash = 1;
        hash = hash * HASH_MULTIPLIER + this.linePrefixes.size();
        for (final String prefix : this.linePrefixes) {
            hash = hash * HASH_MULTIPLIER + prefix.hashCode();
        }
        hash = hash * HASH_MULTIPLIER + this.inlinePrefixes.size();
        for (int index = 0; index < this.inlinePrefixes.size(); index++) {
            hash = hash * HASH_MULTIPLIER + this.inlinePrefixes.get(index).hashCode();
            hash = hash * HASH_MULTIPLIER + this.inlineRules.get(index).ordinal();
        }
        return hash;
    }

    /**
     * Returns an escaped declaration-order summary.
     *
     * @return both prefix lists and each inline rule
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("CommentSyntax[line=[");
        appendPrefixes(result, this.linePrefixes, null);
        result.append("], inline=[");
        appendPrefixes(result, this.inlinePrefixes, this.inlineRules);
        return result.append("]]").toString();
    }

    /**
     * Appends one ordered prefix list with optional aligned inline rules.
     *
     * @param result the destination
     * @param prefixes the prefixes to append
     * @param rules aligned rules, or {@code null} for full-line prefixes
     */
    private static void appendPrefixes(@NotNull final StringBuilder result,
            @NotNull final List<String> prefixes,
            @Nullable final List<InlineRule> rules
    ) {
        for (int index = 0; index < prefixes.size(); index++) {
            if (index > 0) {
                result.append(", ");
            }
            result.append(LineText.quoted(prefixes.get(index), 60));
            if (rules != null) {
                result.append(' ').append(rules.get(index).name());
            }
        }
    }

    /**
     * Validates one prefix before it enters a declaration list.
     *
     * @param prefix the non-null prefix
     * @throws IllegalArgumentException if the prefix is empty or contains a physical line terminator
     */
    private static void validatePrefix(@NotNull final String prefix) {
        if (prefix.isEmpty()) {
            throw new IllegalArgumentException("comment prefix must not be empty: \"\"");
        }
        if (prefix.indexOf('\n') >= 0 || prefix.indexOf('\r') >= 0) {
            throw new IllegalArgumentException(
                    "comment prefix must not contain CR or LF: " + LineText.quoted(prefix, 60));
        }
    }

    /**
     * Validates and appends a prefix that must be unique in one declaration list.
     *
     * @param prefixes the destination declaration list
     * @param prefix the non-null prefix to add
     * @param role the list role named in a duplicate error
     * @throws IllegalArgumentException if the prefix is invalid or duplicated
     */
    private static void addUniquePrefix(@NotNull final List<String> prefixes,
            @NotNull final String prefix,
            @NotNull final String role
    ) {
        validatePrefix(prefix);
        if (prefixes.contains(prefix)) {
            throw new IllegalArgumentException(
                    "duplicate " + role + " comment prefix " + LineText.quoted(prefix, 60));
        }
        prefixes.add(prefix);
    }

    /**
     * Collects full-line and inline prefix declarations before creating an immutable syntax.
     *
     * <p>Duplicate prefixes are rejected within each list; one prefix may appear once in each list. A successful build
     * consumes the builder.
     *
     * <h2>Thread safety</h2>
     * Builders are mutable and confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @CheckReturnValue
    public static final class Builder {

        /**
         * Full-line prefixes accumulated in declaration order.
         */
        @NotNull
        private final List<String> linePrefixes = new ArrayList<>();

        /**
         * Inline prefixes accumulated in declaration order.
         */
        @NotNull
        private final List<String> inlinePrefixes = new ArrayList<>();

        /**
         * Rules aligned with {@link #inlinePrefixes}.
         */
        @NotNull
        private final List<InlineRule> inlineRules = new ArrayList<>();

        /**
         * Whether a successful build has consumed the builder.
         */
        private boolean built;

        /**
         * Creates an empty builder through {@link CommentSyntax#builder()}.
         */
        private Builder() {
        }

        /**
         * Adds a full-line comment prefix.
         *
         * @param prefix the non-empty prefix without CR or LF
         * @return this builder
         * @throws NullPointerException if {@code prefix} is {@code null}
         * @throws IllegalArgumentException if the prefix is invalid or already a full-line prefix
         * @throws IllegalStateException if {@link #build()} already succeeded
         */
        @Contract("_ -> this")
        @NotNull
        public Builder lineComment(@NotNull final String prefix) {
            this.ensureOpen();
            Objects.requireNonNull(prefix, "prefix");
            addUniquePrefix(this.linePrefixes, prefix, "full-line");
            return this;
        }

        /**
         * Adds an inline comment prefix and its placement rule.
         *
         * @param prefix the non-empty prefix without CR or LF
         * @param rule the placement rule
         * @return this builder
         * @throws NullPointerException if {@code prefix} or {@code rule} is {@code null}
         * @throws IllegalArgumentException if the prefix is invalid or already an inline prefix
         * @throws IllegalStateException if {@link #build()} already succeeded
         */
        @Contract("_, _ -> this")
        @NotNull
        public Builder inlineComment(@NotNull final String prefix, @NotNull final InlineRule rule) {
            this.ensureOpen();
            Objects.requireNonNull(prefix, "prefix");
            Objects.requireNonNull(rule, "rule");
            addUniquePrefix(this.inlinePrefixes, prefix, "inline");
            this.inlineRules.add(rule);
            return this;
        }

        /**
         * Builds an immutable snapshot and consumes the builder.
         *
         * @return a new immutable syntax, including when no prefix was added
         * @throws IllegalStateException if a previous build consumed the builder
         */
        @Contract("-> new")
        @NotNull
        public CommentSyntax build() {
            this.ensureOpen();
            this.built = true;
            return new CommentSyntax(this.linePrefixes, this.inlinePrefixes, this.inlineRules);
        }

        /**
         * Rejects operations after a successful build.
         *
         * @throws IllegalStateException if the builder has been consumed
         */
        private void ensureOpen() {
            if (this.built) {
                throw new IllegalStateException("the comment syntax builder has already built a syntax");
            }
        }
    }
}
