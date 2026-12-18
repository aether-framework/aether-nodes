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

package de.splatgames.aether.nodes.kind;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes the stable properties assigned to a syntax kind when it is registered.
 *
 * <h2>Categories</h2>
 * A specification is created through one of the named factories. Token specifications may additionally identify
 * trivia, comments, errors, end of input, virtual tokens, keywords or contextual keywords. Node specifications may
 * identify ordinary or error nodes. Documentation comments are also comments and trivia. Keywords and contextual
 * keywords retain fixed text, while contextual keywords are excluded from automatic keyword and punctuation lookup.
 *
 * <h2>Display text</h2>
 * {@link #withDisplay(String)} sets an explicit, single-line display phrase. Without an override, registration derives
 * display text from fixed text, the end-of-input role or the declared name. The override does not affect equality of
 * kinds after registration; it is copied into the resulting {@link SyntaxKind}.
 *
 * <h2>Growth and thread safety</h2>
 * Instances are immutable and thread-safe. Callers use factories rather than constructors so later releases can add
 * attributes and corresponding factories or {@code with}-style copies without exposing a constructor shape.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxKind
 * @see KindDeclaration
 */
public final class KindSpec {

    /**
     * Marks a token kind.
     */
    private static final int TOKEN = 1;

    /**
     * Marks a node kind.
     */
    private static final int NODE = 1 << 1;

    /**
     * Marks trivia that a parser may skip while preserving it for lossless trees.
     */
    private static final int TRIVIA = 1 << 2;

    /**
     * Marks comment trivia.
     */
    private static final int COMMENT = 1 << 3;

    /**
     * Marks documentation-comment trivia.
     */
    private static final int DOC = 1 << 4;

    /**
     * Marks an error token or error node.
     */
    private static final int ERROR = 1 << 5;

    /**
     * Marks the end-of-input token.
     */
    private static final int EOF = 1 << 6;

    /**
     * Marks a virtual token that has no source spelling.
     */
    private static final int VIRTUAL = 1 << 7;

    /**
     * Marks a reserved keyword entered into a vocabulary's keyword table.
     */
    private static final int KEYWORD = 1 << 8;

    /**
     * Marks fixed text interpreted contextually rather than by automatic lookup.
     */
    private static final int CONTEXTUAL = 1 << 9;

    /**
     * Stores the complete category bit mask copied into a registered kind.
     */
    private final int flags;

    /**
     * Stores exact fixed text for fixed, keyword and contextual kinds.
     */
    @Nullable
    private final String fixedText;

    /**
     * Stores an explicit display override; {@code null} requests derivation during registration.
     */
    @Nullable
    private final String display;

    /**
     * Creates a specification after its factory has established a valid flag combination.
     *
     * @param flags the complete category bit mask
     * @param fixedText the exact fixed text, or {@code null} when the category has none
     * @param display the explicit display override, or {@code null} when registration derives it
     */
    private KindSpec(final int flags, @Nullable final String fixedText, @Nullable final String display) {
        this.flags = flags;
        this.fixedText = fixedText;
        this.display = display;
    }

    /**
     * Creates an ordinary token specification without fixed text.
     *
     * @return a new ordinary token specification
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static KindSpec token() {
        return new KindSpec(TOKEN, null, null);
    }

    /**
     * Creates a token specification with exact fixed text.
     *
     * <p>Spaces, lone surrogates and Unicode line-separator characters are retained. LF and CR are rejected because
     * fixed text is used in single-line messages and maximal-munch punctuation lookup.
     *
     * @param text the non-empty fixed UTF-16 text
     * @return a new fixed-token specification
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is empty or contains LF or CR
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static KindSpec fixed(@NotNull final String text) {
        return withFixedText(TOKEN, text);
    }

    /**
     * Creates a reserved-keyword specification with exact, case-sensitive text.
     *
     * <p>A vocabulary enters the text into its zero-allocation region lookup table.
     *
     * @param text the non-empty keyword text
     * @return a new keyword specification
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is empty or contains LF or CR
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static KindSpec keyword(@NotNull final String text) {
        return withFixedText(TOKEN | KEYWORD, text);
    }

    /**
     * Creates a contextual-keyword specification with exact text.
     *
     * <p>Contextual text is retained for language-specific recognition but is omitted from automatic keyword and
     * punctuation lookup. It may therefore duplicate another fixed text in the same vocabulary.
     *
     * @param text the non-empty contextual text
     * @return a new contextual-keyword specification
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is empty or contains LF or CR
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static KindSpec contextual(@NotNull final String text) {
        return withFixedText(TOKEN | CONTEXTUAL, text);
    }

    /**
     * Creates non-comment trivia without fixed text.
     *
     * @return a new token and trivia specification
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static KindSpec trivia() {
        return new KindSpec(TOKEN | TRIVIA, null, null);
    }

    /**
     * Creates ordinary comment trivia.
     *
     * @return a new token, trivia and comment specification
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static KindSpec comment() {
        return new KindSpec(TOKEN | TRIVIA | COMMENT, null, null);
    }

    /**
     * Creates documentation-comment trivia.
     *
     * <p>The result is both a comment and a documentation comment.
     *
     * @return a new token, trivia, comment and documentation-comment specification
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static KindSpec docComment() {
        return new KindSpec(TOKEN | TRIVIA | COMMENT | DOC, null, null);
    }

    /**
     * Creates a virtual token without a source spelling.
     *
     * @return a new token and virtual specification
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static KindSpec virtual() {
        return new KindSpec(TOKEN | VIRTUAL, null, null);
    }

    /**
     * Creates an error-token specification.
     *
     * @return a new token and error specification
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static KindSpec errorToken() {
        return new KindSpec(TOKEN | ERROR, null, null);
    }

    /**
     * Creates the end-of-input token specification.
     *
     * @return a new token and end-of-input specification
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static KindSpec eof() {
        return new KindSpec(TOKEN | EOF, null, null);
    }

    /**
     * Creates an ordinary syntax-node specification.
     *
     * @return a new node specification
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static KindSpec node() {
        return new KindSpec(NODE, null, null);
    }

    /**
     * Creates an error-node specification.
     *
     * @return a new node and error specification
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static KindSpec errorNode() {
        return new KindSpec(NODE | ERROR, null, null);
    }

    /**
     * Returns a copy with explicit single-line display text.
     *
     * <p>The display may contain non-breaking spaces and any other non-blank text except LF or CR. The category and
     * fixed text remain unchanged.
     *
     * @param display the non-blank display phrase
     * @return a new specification with the requested display override
     * @throws NullPointerException if {@code display} is {@code null}
     * @throws IllegalArgumentException if {@code display} is blank or contains LF or CR
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public KindSpec withDisplay(@NotNull final String display) {
        Objects.requireNonNull(display, "display");
        if (display.isBlank()) {
            throw new IllegalArgumentException("display must not be blank");
        }
        if (hasLineTerminator(display)) {
            throw new IllegalArgumentException("display must not contain a line terminator");
        }
        return new KindSpec(this.flags, this.fixedText, display);
    }

    /**
     * Reports whether the specification describes a token.
     *
     * @return {@code true} for every token category
     */
    @Contract(pure = true)
    public boolean isToken() {
        return hasFlag(TOKEN);
    }

    /**
     * Reports whether the specification describes a syntax node.
     *
     * @return {@code true} for ordinary and error nodes
     */
    @Contract(pure = true)
    public boolean isNode() {
        return hasFlag(NODE);
    }

    /**
     * Reports whether the specification describes trivia.
     *
     * @return {@code true} for trivia, comments and documentation comments
     */
    @Contract(pure = true)
    public boolean isTrivia() {
        return hasFlag(TRIVIA);
    }

    /**
     * Reports whether the specification describes a comment.
     *
     * @return {@code true} for ordinary and documentation comments
     */
    @Contract(pure = true)
    public boolean isComment() {
        return hasFlag(COMMENT);
    }

    /**
     * Reports whether the specification describes a documentation comment.
     *
     * @return {@code true} only for documentation comments
     */
    @Contract(pure = true)
    public boolean isDocComment() {
        return hasFlag(DOC);
    }

    /**
     * Reports whether the specification describes an error token or node.
     *
     * @return {@code true} for error-token and error-node specifications
     */
    @Contract(pure = true)
    public boolean isError() {
        return hasFlag(ERROR);
    }

    /**
     * Reports whether the specification describes end of input.
     *
     * @return {@code true} only for an end-of-input specification
     */
    @Contract(pure = true)
    public boolean isEof() {
        return hasFlag(EOF);
    }

    /**
     * Reports whether the specification describes a virtual token.
     *
     * @return {@code true} only for a virtual-token specification
     */
    @Contract(pure = true)
    public boolean isVirtual() {
        return hasFlag(VIRTUAL);
    }

    /**
     * Reports whether the specification describes a reserved keyword.
     *
     * @return {@code true} only for a keyword specification
     */
    @Contract(pure = true)
    public boolean isKeyword() {
        return hasFlag(KEYWORD);
    }

    /**
     * Reports whether the specification describes a contextual keyword.
     *
     * @return {@code true} only for a contextual-keyword specification
     */
    @Contract(pure = true)
    public boolean isContextual() {
        return hasFlag(CONTEXTUAL);
    }

    /**
     * Returns exact fixed text when the category has one.
     *
     * @return the retained fixed text for fixed, keyword and contextual specifications; otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String fixedText() {
        return this.fixedText;
    }

    /**
     * Returns the explicit display override without deriving a default.
     *
     * @return the explicit display phrase, or {@code null} when registration must derive one
     */
    @Nullable
    @Contract(pure = true)
    public String display() {
        return this.display;
    }

    /**
     * Returns the internal flag mask copied into a syntax kind.
     *
     * @return the complete category mask
     */
    @Contract(pure = true)
    int flags() {
        return this.flags;
    }

    /**
     * Compares category flags, fixed text and explicit display text structurally.
     *
     * @param other the value to compare
     * @return {@code true} when all three components are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof final KindSpec that
                && this.flags == that.flags
                && Objects.equals(this.fixedText, that.fixedText)
                && Objects.equals(this.display, that.display);
    }

    /**
     * Returns the structural hash of category flags, fixed text and explicit display text.
     *
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return 31 * (31 * this.flags + Objects.hashCode(this.fixedText)) + Objects.hashCode(this.display);
    }

    /**
     * Returns a bounded summary naming the factory category and retained text attributes.
     *
     * @return a summary in the form {@code KindSpec[category ...]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        final StringBuilder result = new StringBuilder("KindSpec[").append(category());
        if (this.fixedText != null) {
            result.append(" \"").append(this.fixedText).append('"');
        }
        if (this.display != null) {
            result.append(" display=\"").append(this.display).append('"');
        }
        return result.append(']').toString();
    }

    /**
     * Creates a specification after validating text shared by fixed-text factories.
     *
     * @param flags the factory's category flags
     * @param text the fixed text to validate and retain
     * @return a new specification with the validated fixed text
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is empty or contains LF or CR
     */
    @NotNull
    private static KindSpec withFixedText(final int flags, @NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            throw new IllegalArgumentException("fixed text must not be empty");
        }
        if (hasLineTerminator(text)) {
            throw new IllegalArgumentException("fixed text must not contain a line terminator");
        }
        return new KindSpec(flags, text, null);
    }

    /**
     * Reports whether text contains either framework line terminator code unit.
     *
     * @param text the non-null text to inspect
     * @return {@code true} when LF or CR occurs
     */
    @Contract(pure = true)
    private static boolean hasLineTerminator(@NotNull final String text) {
        return text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0;
    }

    /**
     * Tests one category flag without exposing the internal bit assignments.
     *
     * @param flag the single flag to test
     * @return {@code true} when the flag is set
     */
    @Contract(pure = true)
    private boolean hasFlag(final int flag) {
        return (this.flags & flag) != 0;
    }

    /**
     * Returns the factory name represented by the valid internal flag combination.
     *
     * @return the stable category name used in summaries
     */
    @NotNull
    @Contract(pure = true)
    private String category() {
        return switch (this.flags) {
            case TOKEN -> this.fixedText == null ? "token" : "fixed";
            case TOKEN | KEYWORD -> "keyword";
            case TOKEN | CONTEXTUAL -> "contextual";
            case TOKEN | TRIVIA -> "trivia";
            case TOKEN | TRIVIA | COMMENT -> "comment";
            case TOKEN | TRIVIA | COMMENT | DOC -> "docComment";
            case TOKEN | VIRTUAL -> "virtual";
            case TOKEN | ERROR -> "errorToken";
            case TOKEN | EOF -> "eof";
            case NODE -> "node";
            case NODE | ERROR -> "errorNode";
            default -> throw new AssertionError("unknown kind flags: " + this.flags);
        };
    }
}
