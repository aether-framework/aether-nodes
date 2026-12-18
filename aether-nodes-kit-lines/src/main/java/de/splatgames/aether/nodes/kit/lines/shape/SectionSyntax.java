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

import java.util.Objects;

/**
 * Describes section-header delimiters, an optional quoted qualifier and trailing-text policy.
 *
 * <p>The opening token is matched after leading spaces and tabs. The closing token ends the header outside an optional
 * quoted qualifier. Qualifier text remains raw in {@link LineShape.Section}; decoding is a format-specific operation.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=sectionQualifier :
 * final SectionSyntax sections = SectionSyntax.builder()
 *         .quotedQualifier('"', '\\')
 *         .build();
 * final LineClassifier classifier = LineClassifier.of(null, sections, null);
 * final String text = "[remote \"origin\"]";
 * final LineShape.Section section = (LineShape.Section) classifier.classify(
 *         text, 0, text.length(), LineProblemSink.ignoring());
 * final String name = text.substring(section.name().start(), section.name().end());
 * final TextRange qualifierRange = Objects.requireNonNull(section.qualifier());
 * final String qualifier = text.substring(qualifierRange.start(), qualifierRange.end());
 * // name      -> "remote"
 * // qualifier -> "origin"
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Builders are mutable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineClassifier
 * @see Builder
 */
public final class SectionSyntax {

    /**
     * Deterministic multiplier used by the structural hash.
     */
    private static final int HASH_MULTIPLIER = 0x9E3779B1;

    /**
     * Shared conventional bracket syntax.
     */
    @NotNull
    private static final SectionSyntax BRACKETS = new SectionSyntax(
            "[", "]", false, '\0', '\0', Trailing.COMMENT_ALLOWED);

    /**
     * Opening token.
     */
    @NotNull
    private final String open;

    /**
     * Closing token.
     */
    @NotNull
    private final String close;

    /**
     * Whether one qualifier pair is recognized.
     */
    private final boolean hasQualifier;

    /**
     * Qualifier quote when configured.
     */
    private final char qualifierQuote;

    /**
     * Qualifier escape when configured.
     */
    private final char qualifierEscape;

    /**
     * Policy for text after the closing token.
     */
    @NotNull
    private final Trailing trailing;

    /**
     * Creates one immutable syntax snapshot.
     *
     * @param open the validated opening token
     * @param close the validated closing token
     * @param hasQualifier whether quote and escape are active
     * @param qualifierQuote the qualifier quote
     * @param qualifierEscape the qualifier escape
     * @param trailing the trailing-text policy
     */
    private SectionSyntax(@NotNull final String open,
            @NotNull final String close,
            final boolean hasQualifier,
            final char qualifierQuote,
            final char qualifierEscape,
            @NotNull final Trailing trailing
    ) {
        this.open = open;
        this.close = close;
        this.hasQualifier = hasQualifier;
        this.qualifierQuote = qualifierQuote;
        this.qualifierEscape = qualifierEscape;
        this.trailing = trailing;
    }

    /**
     * Controls text after a closed section header.
     *
     * <h2>Thread safety</h2>
     * Constants are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Trailing {

        /**
         * Only U+0020 spaces and U+0009 tabs may follow the closing token.
         */
        WHITESPACE_ONLY,

        /**
         * A configured full-line or inline comment prefix may follow the closing token.
         */
        COMMENT_ALLOWED
    }

    /**
     * Returns the shared syntax using {@code [} and {@code ]}, no qualifier and trailing comments when available.
     *
     * @return the shared immutable bracket syntax
     */
    @Contract(pure = true)
    @NotNull
    public static SectionSyntax brackets() {
        return BRACKETS;
    }

    /**
     * Creates a reusable builder containing the {@link #brackets()} defaults.
     *
     * @return a new mutable builder
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the opening token matched after indentation.
     *
     * @return the non-empty token without CR or LF
     */
    @Contract(pure = true)
    @NotNull
    public String open() {
        return this.open;
    }

    /**
     * Returns the closing token searched for after the opening token.
     *
     * @return the non-empty token without CR or LF
     */
    @Contract(pure = true)
    @NotNull
    public String close() {
        return this.close;
    }

    /**
     * Reports whether one quoted qualifier may occur in a section header.
     *
     * @return {@code true} when quote and escape characters are configured
     */
    @Contract(pure = true)
    public boolean hasQualifier() {
        return this.hasQualifier;
    }

    /**
     * Returns the configured qualifier quote.
     *
     * @return the qualifier-opening and closing character
     * @throws IllegalStateException if {@link #hasQualifier()} is {@code false}
     */
    @Contract(pure = true)
    public char qualifierQuote() {
        if (!this.hasQualifier) {
            throw new IllegalStateException("the section syntax has no quoted qualifier");
        }
        return this.qualifierQuote;
    }

    /**
     * Returns the character that escapes the next qualifier character during scanning.
     *
     * @return the configured qualifier escape
     * @throws IllegalStateException if {@link #hasQualifier()} is {@code false}
     */
    @Contract(pure = true)
    public char qualifierEscape() {
        if (!this.hasQualifier) {
            throw new IllegalStateException("the section syntax has no quoted qualifier");
        }
        return this.qualifierEscape;
    }

    /**
     * Returns the policy for non-blank text after the closing token.
     *
     * @return the configured trailing-text policy
     */
    @Contract(pure = true)
    @NotNull
    public Trailing trailing() {
        return this.trailing;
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
        builder.open = this.open;
        builder.close = this.close;
        builder.hasQualifier = this.hasQualifier;
        builder.qualifierQuote = this.qualifierQuote;
        builder.qualifierEscape = this.qualifierEscape;
        builder.trailing = this.trailing;
        return builder;
    }

    /**
     * Compares all delimiter, qualifier and trailing settings.
     *
     * @param other the value to compare
     * @return {@code true} when every setting is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof SectionSyntax that
                && this.open.equals(that.open)
                && this.close.equals(that.close)
                && this.hasQualifier == that.hasQualifier
                && this.qualifierQuote == that.qualifierQuote
                && this.qualifierEscape == that.qualifierEscape
                && this.trailing == that.trailing);
    }

    /**
     * Returns a deterministic hash using the trailing-policy ordinal.
     *
     * @return the structural configuration hash
     */
    // The frozen enum order is the specified deterministic hash representation.
    @SuppressWarnings("EnumOrdinal")
    @Override
    public int hashCode() {
        int hash = 1;
        hash = hash * HASH_MULTIPLIER + this.open.hashCode();
        hash = hash * HASH_MULTIPLIER + this.close.hashCode();
        hash = hash * HASH_MULTIPLIER + (this.hasQualifier ? 1 : 2);
        hash = hash * HASH_MULTIPLIER + this.qualifierQuote;
        hash = hash * HASH_MULTIPLIER + this.qualifierEscape;
        return hash * HASH_MULTIPLIER + this.trailing.ordinal();
    }

    /**
     * Returns an escaped bounded summary of every setting.
     *
     * @return a deterministic configuration summary
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("SectionSyntax[open=")
                .append(LineText.quoted(this.open, 60))
                .append(", close=")
                .append(LineText.quoted(this.close, 60))
                .append(", qualifier=");
        if (this.hasQualifier) {
            result.append(LineText.quoted(String.valueOf(this.qualifierQuote), 1))
                    .append(" escape=")
                    .append(LineText.quoted(String.valueOf(this.qualifierEscape), 1));
        } else {
            result.append("none");
        }
        return result.append(", trailing=").append(this.trailing.name()).append(']').toString();
    }

    /**
     * Validates one section delimiter.
     *
     * @param token the non-null token
     * @param role the role used in the failure message
     * @throws IllegalArgumentException if the token is empty or contains CR or LF
     */
    private static void validateDelimiter(@NotNull final String token, @NotNull final String role) {
        if (token.isEmpty()) {
            throw new IllegalArgumentException(role + " section delimiter must not be empty: \"\"");
        }
        if (token.indexOf('\r') >= 0 || token.indexOf('\n') >= 0) {
            throw new IllegalArgumentException(
                    role + " section delimiter must not contain CR or LF: " + LineText.quoted(token, 60));
        }
    }

    /**
     * Validates one qualifier-control character.
     *
     * @param character the character to validate
     * @param role the role used in the failure message
     * @throws IllegalArgumentException if the character is a surrogate, line break, space or tab
     */
    private static void validateQualifierCharacter(final char character, @NotNull final String role) {
        if (Character.isSurrogate(character)
                || character == '\r'
                || character == '\n'
                || character == ' '
                || character == '\t') {
            throw new IllegalArgumentException(
                    role + " must not be a surrogate, CR, LF, space or tab: "
                            + LineText.quoted(String.valueOf(character), 1));
        }
    }

    /**
     * Collects section-syntax settings before creating immutable snapshots.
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
         * Opening delimiter, brackets by default.
         */
        @NotNull
        private String open = "[";

        /**
         * Closing delimiter, brackets by default.
         */
        @NotNull
        private String close = "]";

        /**
         * Whether qualifier scanning is enabled.
         */
        private boolean hasQualifier;

        /**
         * Qualifier quote when enabled.
         */
        private char qualifierQuote;

        /**
         * Qualifier escape when enabled.
         */
        private char qualifierEscape;

        /**
         * Trailing comments are allowed by default.
         */
        @NotNull
        private Trailing trailing = Trailing.COMMENT_ALLOWED;

        /**
         * Creates a builder containing bracket defaults.
         */
        private Builder() {
        }

        /**
         * Replaces the opening and closing tokens.
         *
         * @param open the non-empty opening token without CR or LF and not starting with space or tab
         * @param close the non-empty closing token without CR or LF
         * @return this builder
         * @throws NullPointerException if {@code open} or {@code close} is {@code null}
         * @throws IllegalArgumentException if either token is invalid
         */
        @Contract("_, _ -> this")
        @NotNull
        public Builder delimiters(@NotNull final String open, @NotNull final String close) {
            Objects.requireNonNull(open, "open");
            Objects.requireNonNull(close, "close");
            validateDelimiter(open, "opening");
            validateDelimiter(close, "closing");
            if (open.charAt(0) == ' ' || open.charAt(0) == '\t') {
                throw new IllegalArgumentException(
                        "opening section delimiter must not start with space or tab: " + LineText.quoted(open, 60));
            }
            this.open = open;
            this.close = close;
            return this;
        }

        /**
         * Enables one quoted qualifier with an independent scanning escape.
         *
         * @param quote the opening and closing qualifier character
         * @param escape the character that escapes the next qualifier character
         * @return this builder
         * @throws IllegalArgumentException if either character is a surrogate, CR, LF, space or tab, or both are equal
         */
        @Contract("_, _ -> this")
        @NotNull
        public Builder quotedQualifier(final char quote, final char escape) {
            validateQualifierCharacter(quote, "qualifier quote");
            validateQualifierCharacter(escape, "qualifier escape");
            if (quote == escape) {
                throw new IllegalArgumentException("qualifier quote and escape must differ: "
                        + LineText.quoted(String.valueOf(quote), 1));
            }
            this.hasQualifier = true;
            this.qualifierQuote = quote;
            this.qualifierEscape = escape;
            return this;
        }

        /**
         * Disables qualifier recognition.
         *
         * @return this builder
         */
        @Contract("-> this")
        @NotNull
        public Builder noQualifier() {
            this.hasQualifier = false;
            this.qualifierQuote = '\0';
            this.qualifierEscape = '\0';
            return this;
        }

        /**
         * Selects the policy for text after the closing token.
         *
         * @param policy the trailing-text policy
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder trailing(@NotNull final Trailing policy) {
            this.trailing = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Builds an immutable snapshot.
         *
         * @return a new section syntax containing every current setting
         * @throws IllegalStateException if the qualifier quote is the first character of an opening or closing token
         */
        @Contract("-> new")
        @NotNull
        public SectionSyntax build() {
            if (this.hasQualifier
                    && (this.open.charAt(0) == this.qualifierQuote
                    || this.close.charAt(0) == this.qualifierQuote)) {
                throw new IllegalStateException("qualifier quote must differ from the first character of both section "
                        + "delimiters: " + LineText.quoted(String.valueOf(this.qualifierQuote), 1));
            }
            return new SectionSyntax(
                    this.open,
                    this.close,
                    this.hasQualifier,
                    this.qualifierQuote,
                    this.qualifierEscape,
                    this.trailing);
        }
    }
}
