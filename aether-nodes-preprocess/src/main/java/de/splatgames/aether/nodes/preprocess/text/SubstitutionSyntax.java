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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.preprocess.text.internal.TextNames;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Defines delimited text-macro invocations, argument punctuation, quotes, and an optional escape spelling.
 *
 * <p>The default delimited grammar uses {@code (}, {@code ,}, {@code )}, and double quotes. Macro names are ASCII and
 * case-sensitive. An invocation and its complete argument list must end on the line where it starts. Quotes suppress
 * punctuation without interpreting escapes. A closing delimiter cannot start with an ASCII macro-name character,
 * because the greedy name scan would otherwise consume it. Equal open and close delimiters are allowed; nested
 * invocation depth
 * inside arguments is then not tracked.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=substitutionSyntax :
 * final String open = "$" + Character.toString(123);
 * final String close = Character.toString(125);
 * final SubstitutionSyntax syntax = SubstitutionSyntax.delimited(open, close)
 *         .withEscape("$" + open)
 *         .withArguments('[', ';', ']')
 *         .withQuotes("\"'");
 * return syntax;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. {@link #none()} returns one shared disabled value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextPreprocessor.Builder#substitution(SubstitutionSyntax)
 */
public final class SubstitutionSyntax {

    /**
     * Stores the shared disabled syntax.
     */
    private static final SubstitutionSyntax NONE = new SubstitutionSyntax("", "", null, '(', ',', ')', "", true);

    /**
     * Stores the opening delimiter.
     */
    @NotNull
    private final String open;

    /**
     * Stores the closing delimiter.
     */
    @NotNull
    private final String close;

    /**
     * Stores the optional escape spelling.
     */
    @Nullable
    private final String escape;

    /**
     * Stores the argument-list opener.
     */
    private final char argumentOpen;

    /**
     * Stores the top-level argument separator.
     */
    private final char argumentSeparator;

    /**
     * Stores the argument-list closer.
     */
    private final char argumentClose;

    /**
     * Stores quote characters, each of which opens and closes its own quote.
     */
    @NotNull
    private final String quotes;

    /**
     * Records whether substitution is disabled.
     */
    private final boolean none;

    /**
     * Creates an already validated immutable syntax.
     *
     * @param open the opening delimiter
     * @param close the closing delimiter
     * @param escape the optional escape spelling
     * @param argumentOpen the argument-list opener
     * @param argumentSeparator the separator
     * @param argumentClose the argument-list closer
     * @param quotes the quote characters
     * @param none whether substitution is disabled
     */
    private SubstitutionSyntax(@NotNull final String open,
            @NotNull final String close,
            @Nullable final String escape,
            final char argumentOpen,
            final char argumentSeparator,
            final char argumentClose,
            @NotNull final String quotes,
            final boolean none) {
        this.open = open;
        this.close = close;
        this.escape = escape;
        this.argumentOpen = argumentOpen;
        this.argumentSeparator = argumentSeparator;
        this.argumentClose = argumentClose;
        this.quotes = quotes;
        this.none = none;
    }

    /**
     * Returns the shared syntax that performs no substitutions.
     *
     * @return one immutable disabled syntax
     */
    @NotNull
    @Contract(pure = true)
    public static SubstitutionSyntax none() {
        return NONE;
    }

    /**
     * Creates a delimited syntax with conventional argument and quote punctuation.
     *
     * @param open the non-empty opening delimiter
     * @param close the non-empty closing delimiter
     * @return a new syntax using {@code (}, {@code ,}, {@code )}, and double quotes
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a delimiter contains a line terminator or unpaired surrogate, or the closing
     *         delimiter starts with a macro-name character
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static SubstitutionSyntax delimited(@NotNull final String open, @NotNull final String close) {
        final String checkedOpen = TextNames.requireSyntaxString("open", open);
        final String checkedClose = TextNames.requireSyntaxString("close", close);
        if (TextNames.isMacroNamePart(checkedClose.charAt(0))) {
            throw new IllegalArgumentException("close must not start with a macro-name character");
        }
        return new SubstitutionSyntax(checkedOpen, checkedClose, null, '(', ',', ')', "\"", false);
    }

    /**
     * Returns a copy with an escape spelling that emits its opening-delimiter suffix literally.
     *
     * @param escape the non-empty escape ending with the configured opening delimiter and longer than it
     * @return a new syntax with the escape
     * @throws NullPointerException if {@code escape} is {@code null}
     * @throws IllegalArgumentException if it is invalid, not longer than the opener, or does not end with the opener
     * @throws IllegalStateException if substitution is disabled
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SubstitutionSyntax withEscape(@NotNull final String escape) {
        this.requireEnabled();
        final String checked = TextNames.requireSyntaxString("escape", escape);
        if (checked.length() <= this.open.length() || !checked.endsWith(this.open)) {
            throw new IllegalArgumentException("escape must be longer than and end with open");
        }
        return new SubstitutionSyntax(this.open, this.close, checked, this.argumentOpen, this.argumentSeparator,
                this.argumentClose, this.quotes, false);
    }

    /**
     * Returns a copy with custom argument-list punctuation.
     *
     * @param open the list opener
     * @param separator the top-level separator
     * @param close the list closer
     * @return a new syntax with the three punctuation characters
     * @throws IllegalArgumentException if characters repeat, are name characters, space, tab, line terminators,
     *         surrogates, or configured quote characters
     * @throws IllegalStateException if substitution is disabled
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public SubstitutionSyntax withArguments(final char open, final char separator, final char close) {
        this.requireEnabled();
        if (open == separator || open == close || separator == close) {
            throw new IllegalArgumentException("argument punctuation must be pairwise distinct");
        }
        requireArgumentCharacter("open", open, this.quotes);
        requireArgumentCharacter("separator", separator, this.quotes);
        requireArgumentCharacter("close", close, this.quotes);
        return new SubstitutionSyntax(this.open, this.close, this.escape, open, separator, close, this.quotes, false);
    }

    /**
     * Returns a copy with the characters that delimit quoted argument text.
     *
     * <p>An empty value disables quotes. Each configured character independently opens and closes its quote.
     *
     * @param quoteChars the distinct quote characters in recognition order
     * @return a new syntax with the selected quote characters
     * @throws NullPointerException if {@code quoteChars} is {@code null}
     * @throws IllegalArgumentException if a quote repeats or is a name character, whitespace, argument punctuation, or
     *         a surrogate
     * @throws IllegalStateException if substitution is disabled
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SubstitutionSyntax withQuotes(@NotNull final String quoteChars) {
        this.requireEnabled();
        Objects.requireNonNull(quoteChars, "quoteChars");
        for (int index = 0; index < quoteChars.length(); index++) {
            final char quote = quoteChars.charAt(index);
            if (quoteChars.indexOf(quote) != index) {
                throw new IllegalArgumentException("quote characters must be distinct");
            }
            if (TextNames.isMacroNamePart(quote)
                    || Character.isWhitespace(quote)
                    || Character.isSpaceChar(quote)
                    || Character.isSurrogate(quote)
                    || quote == this.argumentOpen
                    || quote == this.argumentSeparator
                    || quote == this.argumentClose) {
                throw new IllegalArgumentException("invalid quote character U+" + String.format("%04X", (int) quote));
            }
        }
        return new SubstitutionSyntax(this.open, this.close, this.escape, this.argumentOpen, this.argumentSeparator,
                this.argumentClose, quoteChars, false);
    }

    /**
     * Reports whether substitution is disabled.
     *
     * @return {@code true} only for {@link #none()}
     */
    @Contract(pure = true)
    public boolean isNone() {
        return this.none;
    }

    /**
     * Returns the opening delimiter.
     *
     * @return the configured delimiter, or an empty string for {@link #none()}
     */
    @NotNull
    @Contract(pure = true)
    public String open() {
        return this.open;
    }

    /**
     * Returns the closing delimiter.
     *
     * @return the configured delimiter, or an empty string for {@link #none()}
     */
    @NotNull
    @Contract(pure = true)
    public String close() {
        return this.close;
    }

    /**
     * Returns the optional escape spelling.
     *
     * @return the escape, or {@code null} when no escape is configured
     */
    @Nullable
    @Contract(pure = true)
    public String escape() {
        return this.escape;
    }

    /**
     * Returns the argument-list opening character.
     *
     * @return the configured opener
     */
    @Contract(pure = true)
    public char argumentOpen() {
        return this.argumentOpen;
    }

    /**
     * Returns the top-level argument separator.
     *
     * @return the configured separator
     */
    @Contract(pure = true)
    public char argumentSeparator() {
        return this.argumentSeparator;
    }

    /**
     * Returns the argument-list closing character.
     *
     * @return the configured closer
     */
    @Contract(pure = true)
    public char argumentClose() {
        return this.argumentClose;
    }

    /**
     * Returns quote characters in recognition order.
     *
     * @return the possibly empty quote-character string
     */
    @NotNull
    @Contract(pure = true)
    public String quotes() {
        return this.quotes;
    }

    /**
     * Compares all immutable syntax components.
     *
     * @param other the candidate value
     * @return {@code true} when all delimiters and punctuation are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof SubstitutionSyntax syntax
                && this.none == syntax.none
                && this.argumentOpen == syntax.argumentOpen
                && this.argumentSeparator == syntax.argumentSeparator
                && this.argumentClose == syntax.argumentClose
                && this.open.equals(syntax.open)
                && this.close.equals(syntax.close)
                && Objects.equals(this.escape, syntax.escape)
                && this.quotes.equals(syntax.quotes);
    }

    /**
     * Hashes every syntax component, including optional escape and disabled state.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.open, this.close, this.escape, this.argumentOpen, this.argumentSeparator,
                this.argumentClose, this.quotes, this.none);
    }

    /**
     * Returns a bounded summary without dumping delimiter content.
     *
     * @return delimiter lengths, escape presence, punctuation, and quote count
     */
    @NotNull
    @Override
    public String toString() {
        if (this.none) {
            return "SubstitutionSyntax[none]";
        }
        return "SubstitutionSyntax[open=" + this.open.length() + " chars, close=" + this.close.length()
                + " chars, escape=" + (this.escape == null ? "none" : this.escape.length() + " chars")
                + ", arguments=" + this.argumentOpen + this.argumentSeparator + this.argumentClose
                + ", quotes=" + this.quotes.length() + ']';
    }

    /**
     * Rejects mutation-like copies of the shared disabled value.
     *
     * @throws IllegalStateException if substitution is disabled
     */
    private void requireEnabled() {
        if (this.none) {
            throw new IllegalStateException("cannot configure disabled substitution syntax");
        }
    }

    /**
     * Validates one argument punctuation code unit.
     *
     * @param name the punctuation role used in failures
     * @param value the proposed punctuation
     * @param quotes the currently configured quote characters
     * @throws IllegalArgumentException if the character conflicts with the grammar
     */
    private static void requireArgumentCharacter(@NotNull final String name,
            final char value,
            @NotNull final String quotes) {
        if (TextNames.isMacroNamePart(value)
                || TextNames.isHorizontalSpace(value)
                || value == '\r'
                || value == '\n'
                || Character.isSurrogate(value)
                || quotes.indexOf(value) >= 0) {
            throw new IllegalArgumentException("invalid argument " + name + " U+" + String.format("%04X", (int) value));
        }
    }
}
