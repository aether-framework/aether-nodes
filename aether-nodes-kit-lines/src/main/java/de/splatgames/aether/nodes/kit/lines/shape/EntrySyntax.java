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
 * Describes entry delimiters, key policies, leading value quotes and inline comments.
 *
 * <p>Delimiters retain declaration order for diagnostics, while classification chooses the longest match at one offset.
 * A configured quote opens only at the value's first non-blank character; quote characters elsewhere are ordinary data.
 * Inline-comment matching takes precedence over a merely overlapping delimiter at the same offset. A delimiter exactly
 * equal to an inline prefix is rejected because neither interpretation could win unambiguously.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Builders are mutable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineClassifier
 * @see Builder
 */
public final class EntrySyntax {

    /**
     * Deterministic multiplier used by the structural hash.
     */
    private static final int HASH_MULTIPLIER = 0x9E3779B1;

    /**
     * Ordered delimiter declarations.
     */
    @NotNull
    private final List<String> delimiters;

    /**
     * Bare-key policy.
     */
    @NotNull
    private final BareKeys bareKeys;

    /**
     * Empty-key policy.
     */
    @NotNull
    private final EmptyKeys emptyKeys;

    /**
     * Characters that may open a leading quoted value.
     */
    @NotNull
    private final String quoteChars;

    /**
     * Whether the quote-scanning escape is configured.
     */
    private final boolean hasQuoteEscape;

    /**
     * Quote-scanning escape when configured.
     */
    private final char quoteEscape;

    /**
     * Inline comments consulted during entry scanning, or {@code null}.
     */
    @Nullable
    private final CommentSyntax inlineComments;

    /**
     * Whether multi-piece bare keys are rejected.
     */
    private final boolean rejectsContinuedBareKeys;

    /**
     * Creates one immutable syntax snapshot.
     *
     * @param delimiters the validated delimiter declarations
     * @param bareKeys the bare-key policy
     * @param emptyKeys the empty-key policy
     * @param quoteChars the validated quote characters
     * @param hasQuoteEscape whether the escape is active
     * @param quoteEscape the quote-scanning escape
     * @param inlineComments the optional inline-comment syntax
     * @param rejectsContinuedBareKeys whether continued bare keys are rejected
     */
    private EntrySyntax(@NotNull final List<String> delimiters,
            @NotNull final BareKeys bareKeys,
            @NotNull final EmptyKeys emptyKeys,
            @NotNull final String quoteChars,
            final boolean hasQuoteEscape,
            final char quoteEscape,
            @Nullable final CommentSyntax inlineComments,
            final boolean rejectsContinuedBareKeys
    ) {
        this.delimiters = List.copyOf(delimiters);
        this.bareKeys = bareKeys;
        this.emptyKeys = emptyKeys;
        this.quoteChars = quoteChars;
        this.hasQuoteEscape = hasQuoteEscape;
        this.quoteEscape = quoteEscape;
        this.inlineComments = inlineComments;
        this.rejectsContinuedBareKeys = rejectsContinuedBareKeys;
    }

    /**
     * Controls whether an entry without a delimiter is accepted.
     *
     * <h2>Thread safety</h2>
     * Constants are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum BareKeys {

        /**
         * A non-empty bare key becomes an entry without delimiter or value.
         */
        ALLOW,

        /**
         * A non-empty bare key is unrecognized and reports {@code AN1009}.
         */
        REJECT
    }

    /**
     * Controls whether a delimiter may appear without a key before it.
     *
     * <h2>Thread safety</h2>
     * Constants are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum EmptyKeys {

        /**
         * An empty trimmed key remains an entry.
         */
        ALLOW,

        /**
         * An empty trimmed key is unrecognized and reports {@code AN1008}.
         */
        REJECT
    }

    /**
     * Creates a syntax with the supplied delimiters and every other setting at its rejecting default.
     *
     * <p>Delimiter declaration order is retained. The varargs array is copied. Bare and empty keys are rejected; no
     * quotes, quote escape or inline comments are configured.
     *
     * @param delimiters one or more non-empty delimiter tokens without CR or LF
     * @return a new immutable entry syntax
     * @throws NullPointerException if {@code delimiters} or one of its elements is {@code null}
     * @throws IllegalArgumentException if the array is empty or a delimiter is empty, contains CR or LF, or duplicates
     *         an earlier delimiter
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static EntrySyntax delimiters(@NotNull final String... delimiters) {
        Objects.requireNonNull(delimiters, "delimiters");
        if (delimiters.length == 0) {
            throw new IllegalArgumentException("at least one delimiter is required");
        }
        final Builder builder = builder();
        for (int index = 0; index < delimiters.length; index++) {
            consumeBuilder(builder.delimiter(
                    Objects.requireNonNull(delimiters[index], "delimiters[" + index + ']')));
        }
        return builder.build();
    }

    /**
     * Creates a reusable builder with rejecting key policies and no delimiters, quotes or comments.
     *
     * @return a new mutable builder
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns delimiter declarations in diagnostic order.
     *
     * @return an unmodifiable non-empty list
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<String> delimiterList() {
        return this.delimiters;
    }

    /**
     * Returns the policy for non-empty keys without a delimiter.
     *
     * @return the configured bare-key policy
     */
    @Contract(pure = true)
    @NotNull
    public BareKeys bareKeys() {
        return this.bareKeys;
    }

    /**
     * Returns the policy for a delimiter without a key.
     *
     * @return the configured empty-key policy
     */
    @Contract(pure = true)
    @NotNull
    public EmptyKeys emptyKeys() {
        return this.emptyKeys;
    }

    /**
     * Returns characters that may open a leading quoted value.
     *
     * @return the declaration-order characters, or an empty string when quotes are disabled
     */
    @Contract(pure = true)
    @NotNull
    public String quoteChars() {
        return this.quoteChars;
    }

    /**
     * Reports whether quoted-value scanning skips an escape and its following character.
     *
     * @return {@code true} when a quote-scanning escape is configured
     */
    @Contract(pure = true)
    public boolean hasQuoteEscape() {
        return this.hasQuoteEscape;
    }

    /**
     * Returns the quote-scanning escape.
     *
     * <p>An escape may be configured while {@link #quoteChars()} is empty; it then has no effect until quotes are
     * added.
     *
     * @return the configured escape character
     * @throws IllegalStateException if {@link #hasQuoteEscape()} is {@code false}
     */
    @Contract(pure = true)
    public char quoteEscape() {
        if (!this.hasQuoteEscape) {
            throw new IllegalStateException("the entry syntax has no quote escape");
        }
        return this.quoteEscape;
    }

    /**
     * Returns the syntax consulted for inline comments in keys and values.
     *
     * @return the immutable syntax, or {@code null} when inline comments are disabled
     */
    @Contract(pure = true)
    @Nullable
    public CommentSyntax inlineComments() {
        return this.inlineComments;
    }

    /**
     * Reports whether a bare key assembled from several physical pieces is rejected.
     *
     * <p>The setting has an effect only when {@link #bareKeys()} is {@link BareKeys#ALLOW}; rejecting bare keys already
     * reports {@code AN1009} before this rule is considered.
     *
     * @return the configured continued-bare-key setting
     */
    @Contract(pure = true)
    public boolean rejectsContinuedBareKeys() {
        return this.rejectsContinuedBareKeys;
    }

    /**
     * Creates a reusable builder initialized from every setting.
     *
     * @return a new independent builder
     */
    @Contract(pure = true)
    @NotNull
    public Builder toBuilder() {
        final Builder builder = new Builder();
        builder.delimiters.addAll(this.delimiters);
        builder.bareKeys = this.bareKeys;
        builder.emptyKeys = this.emptyKeys;
        builder.quoteChars = this.quoteChars;
        builder.hasQuoteEscape = this.hasQuoteEscape;
        builder.quoteEscape = this.quoteEscape;
        builder.inlineComments = this.inlineComments;
        builder.rejectsContinuedBareKeys = this.rejectsContinuedBareKeys;
        return builder;
    }

    /**
     * Compares every ordered declaration and policy setting.
     *
     * @param other the value to compare
     * @return {@code true} when every setting is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof EntrySyntax that
                && this.delimiters.equals(that.delimiters)
                && this.bareKeys == that.bareKeys
                && this.emptyKeys == that.emptyKeys
                && this.quoteChars.equals(that.quoteChars)
                && this.hasQuoteEscape == that.hasQuoteEscape
                && this.quoteEscape == that.quoteEscape
                && Objects.equals(this.inlineComments, that.inlineComments)
                && this.rejectsContinuedBareKeys == that.rejectsContinuedBareKeys);
    }

    /**
     * Returns a deterministic hash using enum ordinals and ordered delimiter content.
     *
     * @return the structural configuration hash
     */
    // The frozen enum orders are the specified deterministic hash representation.
    @SuppressWarnings("EnumOrdinal")
    @Override
    public int hashCode() {
        int hash = 1;
        hash = hash * HASH_MULTIPLIER + this.delimiters.size();
        for (final String delimiter : this.delimiters) {
            hash = hash * HASH_MULTIPLIER + delimiter.hashCode();
        }
        hash = hash * HASH_MULTIPLIER + this.bareKeys.ordinal();
        hash = hash * HASH_MULTIPLIER + this.emptyKeys.ordinal();
        hash = hash * HASH_MULTIPLIER + this.quoteChars.hashCode();
        hash = hash * HASH_MULTIPLIER + (this.hasQuoteEscape ? 1 : 2);
        hash = hash * HASH_MULTIPLIER + this.quoteEscape;
        hash = hash * HASH_MULTIPLIER + (this.inlineComments == null
                ? 0x5bd1e995
                : this.inlineComments.hashCode());
        return hash * HASH_MULTIPLIER + (this.rejectsContinuedBareKeys ? 1 : 2);
    }

    /**
     * Returns an escaped bounded summary of every setting.
     *
     * @return a deterministic configuration summary
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("EntrySyntax[delimiters=[");
        for (int index = 0; index < this.delimiters.size(); index++) {
            if (index > 0) {
                result.append(", ");
            }
            result.append(LineText.quoted(this.delimiters.get(index), 60));
        }
        result.append("], bareKeys=").append(this.bareKeys.name())
                .append(", emptyKeys=").append(this.emptyKeys.name())
                .append(", quotes=").append(LineText.quoted(this.quoteChars, 60))
                .append(", quoteEscape=");
        if (this.hasQuoteEscape) {
            result.append(LineText.quoted(String.valueOf(this.quoteEscape), 1));
        } else {
            result.append("none");
        }
        return result.append(", inlineComments=")
                .append(this.inlineComments == null ? "none" : this.inlineComments)
                .append(", rejectContinuedBareKeys=")
                .append(this.rejectsContinuedBareKeys)
                .append(']')
                .toString();
    }

    /**
     * Consumes a fluent builder return whose receiver remains the same builder.
     *
     * @param ignored the deliberately consumed builder result
     */
    private static void consumeBuilder(@NotNull final Builder ignored) {
        // The fluent result is required for caller-side chaining but adds no information here.
    }

    /**
     * Validates one delimiter declaration.
     *
     * @param delimiter the non-null token
     * @throws IllegalArgumentException if the delimiter is empty or contains CR or LF
     */
    private static void validateDelimiter(@NotNull final String delimiter) {
        if (delimiter.isEmpty()) {
            throw new IllegalArgumentException("entry delimiter must not be empty: \"\"");
        }
        if (delimiter.indexOf('\r') >= 0 || delimiter.indexOf('\n') >= 0) {
            throw new IllegalArgumentException(
                    "entry delimiter must not contain CR or LF: " + LineText.quoted(delimiter, 60));
        }
    }

    /**
     * Validates one quote declaration character.
     *
     * @param character the quote character
     * @throws IllegalArgumentException if the character is a surrogate, CR, LF, space or tab
     */
    private static void validateQuoteCharacter(final char character) {
        if (Character.isSurrogate(character)
                || character == '\r'
                || character == '\n'
                || character == ' '
                || character == '\t') {
            throw new IllegalArgumentException(
                    "quote character must not be a surrogate, CR, LF, space or tab: "
                            + LineText.quoted(String.valueOf(character), 1));
        }
    }

    /**
     * Collects entry-syntax settings before creating immutable snapshots.
     *
     * <p>Every successful {@link #build()} creates an independent snapshot without consuming the builder.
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
         * Ordered delimiter declarations.
         */
        @NotNull
        private final List<String> delimiters = new ArrayList<>();

        /**
         * Bare keys are rejected by default.
         */
        @NotNull
        private BareKeys bareKeys = BareKeys.REJECT;

        /**
         * Empty keys are rejected by default.
         */
        @NotNull
        private EmptyKeys emptyKeys = EmptyKeys.REJECT;

        /**
         * No quote characters are configured by default.
         */
        @NotNull
        private String quoteChars = "";

        /**
         * Whether a quote escape was configured.
         */
        private boolean hasQuoteEscape;

        /**
         * Configured quote escape.
         */
        private char quoteEscape;

        /**
         * Optional inline-comment syntax.
         */
        @Nullable
        private CommentSyntax inlineComments;

        /**
         * Continued bare keys are accepted by default.
         */
        private boolean rejectsContinuedBareKeys;

        /**
         * Creates a builder containing rejecting defaults.
         */
        private Builder() {
        }

        /**
         * Appends one delimiter declaration.
         *
         * @param delimiter the non-empty token without CR or LF
         * @return this builder
         * @throws NullPointerException if {@code delimiter} is {@code null}
         * @throws IllegalArgumentException if the token is invalid or duplicates an earlier delimiter
         */
        @Contract("_ -> this")
        @NotNull
        public Builder delimiter(@NotNull final String delimiter) {
            Objects.requireNonNull(delimiter, "delimiter");
            validateDelimiter(delimiter);
            if (this.delimiters.contains(delimiter)) {
                throw new IllegalArgumentException("duplicate entry delimiter " + LineText.quoted(delimiter, 60));
            }
            this.delimiters.add(delimiter);
            return this;
        }

        /**
         * Selects whether non-empty keys without delimiters are accepted.
         *
         * @param policy the bare-key policy
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder bareKeys(@NotNull final BareKeys policy) {
            this.bareKeys = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Selects whether a delimiter may have no key before it.
         *
         * @param policy the empty-key policy
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder emptyKeys(@NotNull final EmptyKeys policy) {
            this.emptyKeys = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Replaces the characters that may open a leading quoted value.
         *
         * @param quoteChars distinct non-surrogate characters excluding CR, LF, space and tab; empty disables quotes
         * @return this builder
         * @throws NullPointerException if {@code quoteChars} is {@code null}
         * @throws IllegalArgumentException if a character is invalid or duplicated
         */
        @Contract("_ -> this")
        @NotNull
        public Builder quotes(@NotNull final String quoteChars) {
            Objects.requireNonNull(quoteChars, "quoteChars");
            for (int index = 0; index < quoteChars.length(); index++) {
                final char quote = quoteChars.charAt(index);
                validateQuoteCharacter(quote);
                if (quoteChars.indexOf(quote) != index) {
                    throw new IllegalArgumentException(
                            "duplicate quote character " + LineText.quoted(String.valueOf(quote), 1));
                }
            }
            this.quoteChars = quoteChars;
            return this;
        }

        /**
         * Sets the character that escapes the next character while a leading quoted value is scanned.
         *
         * <p>Configuring an escape without quote characters is legal and has no effect.
         *
         * @param escape the quote-scanning escape
         * @return this builder
         * @throws IllegalArgumentException if {@code escape} is a surrogate, CR or LF
         */
        @Contract("_ -> this")
        @NotNull
        public Builder quoteEscape(final char escape) {
            if (Character.isSurrogate(escape) || escape == '\r' || escape == '\n') {
                throw new IllegalArgumentException(
                        "quote escape must not be a surrogate, CR or LF: "
                                + LineText.quoted(String.valueOf(escape), 1));
            }
            this.hasQuoteEscape = true;
            this.quoteEscape = escape;
            return this;
        }

        /**
         * Sets the syntax whose inline prefixes are recognized while entries are scanned.
         *
         * @param comments the immutable comment syntax
         * @return this builder
         * @throws NullPointerException if {@code comments} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder inlineComments(@NotNull final CommentSyntax comments) {
            this.inlineComments = Objects.requireNonNull(comments, "comments");
            return this;
        }

        /**
         * Selects whether a multi-piece bare key is rejected.
         *
         * @param enabled {@code true} to reject a continued bare key under {@link BareKeys#ALLOW}
         * @return this builder
         */
        @Contract("_ -> this")
        @NotNull
        public Builder rejectContinuedBareKeys(final boolean enabled) {
            this.rejectsContinuedBareKeys = enabled;
            return this;
        }

        /**
         * Builds an immutable snapshot.
         *
         * @return a new entry syntax containing every current setting
         * @throws IllegalStateException if no delimiter exists, the quote escape is a quote, or a delimiter equals an
         *         inline comment prefix
         */
        @Contract("-> new")
        @NotNull
        public EntrySyntax build() {
            if (this.delimiters.isEmpty()) {
                throw new IllegalStateException("an entry syntax needs at least one delimiter");
            }
            if (this.hasQuoteEscape && this.quoteChars.indexOf(this.quoteEscape) >= 0) {
                throw new IllegalStateException("quote escape must differ from every quote character: "
                        + LineText.quoted(String.valueOf(this.quoteEscape), 1));
            }
            if (this.inlineComments != null) {
                for (final String delimiter : this.delimiters) {
                    if (this.inlineComments.inlineCommentPrefixes().contains(delimiter)) {
                        throw new IllegalStateException("entry delimiter equals inline comment prefix "
                                + LineText.quoted(delimiter, 60));
                    }
                }
            }
            return new EntrySyntax(
                    this.delimiters,
                    this.bareKeys,
                    this.emptyKeys,
                    this.quoteChars,
                    this.hasQuoteEscape,
                    this.quoteEscape,
                    this.inlineComments,
                    this.rejectsContinuedBareKeys);
        }
    }
}
