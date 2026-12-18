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

package de.splatgames.aether.nodes.syntax.green;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.green.internal.GreenHash;
import de.splatgames.aether.nodes.syntax.green.internal.TextExcerpt;
import de.splatgames.aether.nodes.syntax.green.internal.TriviaPieces;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Stores one immutable token with exact leading and trailing trivia.
 *
 * <p>Token text may be empty and may contain any UTF-16 sequence, including line terminators and unpaired surrogates.
 * No normalization or source-position information is introduced. Trivia lists are copied and exposed as immutable,
 * random-access lists.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=greenTokenTrivia :
 * final GreenToken token = GreenToken.of(
 *         NUMBER,
 *         "42",
 *         List.of(new GreenTrivia(WHITESPACE, " ")),
 *         List.of(new GreenTrivia(WHITESPACE, "\n")));
 * final List<Object> result = List.of(
 *         token.text(), token.tokenText(), token.textLength(), token.leadingLength());
 * // [" 42\n", "42", 4, 1]
 * return result;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Identity and sharing</h2>
 * Factories and {@code with}-style copies always allocate and retain identity equality. {@link GreenCache#token(
 * SyntaxKind, String, List, List)} provides optional interning. All instances have the same observable value semantics
 * regardless of whether they are interned.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GreenTrivia
 * @see GreenCache
 */
@Debug.Renderer(text = "toString()")
public final class GreenToken implements GreenElement {

    /**
     * Bounds the unescaped source prefix included in debugger text.
     */
    private static final int EXCERPT_UNITS = 32;

    /**
     * Stores the validated non-trivia token kind.
     */
    @NotNull
    private final SyntaxKind kind;

    /**
     * Stores exact token text without trivia.
     */
    @NotNull
    private final String text;

    /**
     * Stores exact leading trivia in document order.
     */
    @NotNull
    private final TriviaPieces leading;

    /**
     * Stores exact trailing trivia in document order.
     */
    @NotNull
    private final TriviaPieces trailing;

    /**
     * Packs the 24-bit structural hash and immutable error/shareability flags.
     */
    private final int flagsAndHash;

    /**
     * Creates a token from validated immutable trivia storage.
     *
     * @param kind the non-trivia token kind
     * @param text the exact token text
     * @param leading the immutable leading trivia
     * @param trailing the immutable trailing trivia
     * @param shareable whether cache-created nodes may intern above the token
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not a non-trivia token or the total text length overflows
     */
    GreenToken(@NotNull final SyntaxKind kind, @NotNull final String text, @NotNull final TriviaPieces leading,
               @NotNull final TriviaPieces trailing, final boolean shareable) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.text = Objects.requireNonNull(text, "text");
        this.leading = Objects.requireNonNull(leading, "leading");
        this.trailing = Objects.requireNonNull(trailing, "trailing");
        requireTokenKind(this.kind);
        checkedTextLength(this.text, this.leading, this.trailing);
        int flags = this.kind.isError() ? GreenHash.FLAG_CONTAINS_ERROR : 0;
        if (shareable) {
            flags |= GreenHash.FLAG_SHAREABLE;
        }
        this.flagsAndHash = GreenHash.pack(
                GreenElements.tokenHash(this.kind, this.text, this.leading, this.trailing), flags);
    }

    /**
     * Creates a token without trivia and without interning it.
     *
     * @param kind the non-trivia token kind
     * @param text exact token text, which may be empty
     * @return a new token identity
     * @throws NullPointerException if {@code kind} or {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not a non-trivia token
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static GreenToken of(@NotNull final SyntaxKind kind, @NotNull final String text) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(text, "text");
        requireTokenKind(kind);
        return new GreenToken(kind, text, TriviaPieces.EMPTY, TriviaPieces.EMPTY, false);
    }

    /**
     * Creates a token after defensively copying both trivia lists, without interning it.
     *
     * @param kind the non-trivia token kind
     * @param text exact token text, which may be empty
     * @param leading leading trivia in document order
     * @param trailing trailing trivia in document order
     * @return a new token identity
     * @throws NullPointerException if an argument or trivia element is {@code null}; an element message names its list
     *         and index
     * @throws IllegalArgumentException if {@code kind} is not a non-trivia token or the total text length exceeds
     *         {@link Integer#MAX_VALUE}
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static GreenToken of(@NotNull final SyntaxKind kind, @NotNull final String text,
                                @NotNull final List<GreenTrivia> leading,
                                @NotNull final List<GreenTrivia> trailing) {
        validateInputs(kind, text, leading, trailing);
        final TriviaPieces leadingPieces = TriviaPieces.of(leading, "leading");
        final TriviaPieces trailingPieces = TriviaPieces.of(trailing, "trailing");
        return new GreenToken(kind, text, leadingPieces, trailingPieces, false);
    }

    /**
     * Returns exact token text excluding trivia.
     *
     * @return the retained token text
     */
    @NotNull
    @Contract(pure = true)
    public String tokenText() {
        return this.text;
    }

    /**
     * Returns the immutable leading-trivia list retained by the token.
     *
     * @return the random-access trivia sequence in document order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<GreenTrivia> leadingTrivia() {
        return this.leading;
    }

    /**
     * Returns the immutable trailing-trivia list retained by the token.
     *
     * @return the random-access trivia sequence in document order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<GreenTrivia> trailingTrivia() {
        return this.trailing;
    }

    /**
     * Returns the total UTF-16 length of leading trivia.
     *
     * @return the checked leading length
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int leadingLength() {
        return this.leading.textLength();
    }

    /**
     * Returns the total UTF-16 length of trailing trivia.
     *
     * @return the checked trailing length
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int trailingLength() {
        return this.trailing.textLength();
    }

    /**
     * Copies the token with replacement token text and unchanged trivia, without interning it.
     *
     * @param text exact replacement token text, which may be empty
     * @return a new token identity even when the text is unchanged
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if the total text length exceeds {@link Integer#MAX_VALUE}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public GreenToken withTokenText(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        return new GreenToken(this.kind, text, this.leading, this.trailing, false);
    }

    /**
     * Copies the token with replacement leading trivia and unchanged token text and trailing trivia.
     *
     * @param trivia replacement leading trivia in document order
     * @return a new non-interned token identity
     * @throws NullPointerException if {@code trivia} or an element is {@code null}
     * @throws IllegalArgumentException if the total text length exceeds {@link Integer#MAX_VALUE}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public GreenToken withLeadingTrivia(@NotNull final List<GreenTrivia> trivia) {
        final TriviaPieces pieces = TriviaPieces.of(Objects.requireNonNull(trivia, "trivia"), "trivia");
        return new GreenToken(this.kind, this.text, pieces, this.trailing, false);
    }

    /**
     * Copies the token with replacement trailing trivia and unchanged token text and leading trivia.
     *
     * @param trivia replacement trailing trivia in document order
     * @return a new non-interned token identity
     * @throws NullPointerException if {@code trivia} or an element is {@code null}
     * @throws IllegalArgumentException if the total text length exceeds {@link Integer#MAX_VALUE}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public GreenToken withTrailingTrivia(@NotNull final List<GreenTrivia> trivia) {
        final TriviaPieces pieces = TriviaPieces.of(Objects.requireNonNull(trivia, "trivia"), "trivia");
        return new GreenToken(this.kind, this.text, this.leading, pieces, false);
    }

    /**
     * Returns the retained registered token kind.
     *
     * @return the non-trivia token kind
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public SyntaxKind kind() {
        return this.kind;
    }

    /**
     * Returns leading, token and trailing text length in UTF-16 code units.
     *
     * @return the checked full-text length
     */
    @Override
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int textLength() {
        return this.leading.textLength() + this.text.length() + this.trailing.textLength();
    }

    /**
     * Reports whether the token kind is an error kind.
     *
     * @return {@code true} for an error-token kind
     */
    @Override
    @Contract(pure = true)
    public boolean containsError() {
        return (GreenHash.flagsOf(this.flagsAndHash) & GreenHash.FLAG_CONTAINS_ERROR) != 0;
    }

    /**
     * Materializes leading trivia, token text and trailing trivia in exact order.
     *
     * @return the exact full token text
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String text() {
        final StringBuilder result = new StringBuilder(this.textLength());
        this.writeText(result);
        return result.toString();
    }

    /**
     * Appends leading trivia, token text and trailing trivia without replacing destination contents.
     *
     * @param out the mutable destination
     * @throws NullPointerException if {@code out} is {@code null}
     */
    @Override
    @Contract(mutates = "param1")
    public void writeText(@NotNull final StringBuilder out) {
        GreenElements.writeText(Objects.requireNonNull(out, "out"), this);
    }

    /**
     * Compares exact token or subtree structure independently of interning.
     *
     * @param other the element to compare
     * @return {@code true} when both structures are equivalent
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public boolean isEquivalentTo(@NotNull final GreenElement other) {
        return GreenElements.isEquivalentTo(this, Objects.requireNonNull(other, "other"));
    }

    /**
     * Returns one bounded single-line representation with trivia piece counts.
     *
     * @return kind, full length, escaped token excerpt and trivia counts
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder(96);
        result.append(this.kind.name()).append(" len=").append(this.textLength()).append(' ');
        TextExcerpt.append(result, this.text, EXCERPT_UNITS);
        result.append(" leading=").append(this.leading.size());
        result.append(" trailing=").append(this.trailing.size());
        return result.toString();
    }

    /**
     * Returns the stored 24-bit structural hash for package-level dispatch.
     *
     * @return the non-negative stored hash
     */
    @Contract(pure = true)
    int storedHash() {
        return GreenHash.hashOf(this.flagsAndHash);
    }

    /**
     * Reports whether the token was produced by a cache and may anchor node interning.
     *
     * @return {@code true} for a cache-created token
     */
    @Contract(pure = true)
    boolean shareable() {
        return (GreenHash.flagsOf(this.flagsAndHash) & GreenHash.FLAG_SHAREABLE) != 0;
    }

    /**
     * Tests the complete identity/value key used by the token interner.
     *
     * @param kind the candidate kind identity
     * @param text the candidate token text
     * @param leading the candidate canonical leading list
     * @param trailing the candidate canonical trailing list
     * @return {@code true} when the complete key matches
     */
    @Contract(pure = true)
    @SuppressWarnings("ReferenceEquality")
    boolean matches(@NotNull final SyntaxKind kind, @NotNull final String text,
                    @NotNull final TriviaPieces leading, @NotNull final TriviaPieces trailing) {
        return this.kind == kind && this.text.equals(text) && this.leading == leading && this.trailing == trailing;
    }

    /**
     * Returns internal immutable leading storage to the package-level structural comparator.
     *
     * @return the retained immutable sequence
     */
    @NotNull
    @Contract(pure = true)
    TriviaPieces leadingPieces() {
        return this.leading;
    }

    /**
     * Returns internal immutable trailing storage to the package-level structural comparator.
     *
     * @return the retained immutable sequence
     */
    @NotNull
    @Contract(pure = true)
    TriviaPieces trailingPieces() {
        return this.trailing;
    }

    /**
     * Validates all public factory inputs and the full checked text length before allocation or interning.
     *
     * @param kind the candidate token kind
     * @param text the candidate token text
     * @param leading candidate leading trivia
     * @param trailing candidate trailing trivia
     * @throws NullPointerException if an argument or trivia element is {@code null}
     * @throws IllegalArgumentException if the kind category is invalid or the total text length overflows
     */
    static void validateInputs(@NotNull final SyntaxKind kind, @NotNull final String text,
                               @NotNull final List<GreenTrivia> leading,
                               @NotNull final List<GreenTrivia> trailing) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(leading, "leading");
        Objects.requireNonNull(trailing, "trailing");
        requireTokenKind(kind);
        int length = text.length();
        length = addTriviaLength(length, leading, "leading");
        addTriviaLength(length, trailing, "trailing");
    }

    /**
     * Enforces the token-but-not-trivia category rule with the stable public messages.
     *
     * @param kind the non-null candidate kind
     * @throws IllegalArgumentException if the kind is not a non-trivia token
     */
    static void requireTokenKind(@NotNull final SyntaxKind kind) {
        if (!kind.isToken()) {
            throw new IllegalArgumentException("token kind required, got " + kind.qualifiedName());
        }
        if (kind.isTrivia()) {
            throw new IllegalArgumentException("a trivia kind cannot be a token, got " + kind.qualifiedName());
        }
    }

    /**
     * Adds exact trivia text lengths while validating element nullness.
     *
     * @param base the accumulated length
     * @param trivia the list to validate
     * @param name the public parameter name
     * @return the checked combined length
     * @throws NullPointerException if an element is {@code null}
     * @throws IllegalArgumentException if the combined length overflows
     */
    private static int addTriviaLength(final int base, @NotNull final List<GreenTrivia> trivia,
                                       @NotNull final String name) {
        int result = base;
        for (int index = 0; index < trivia.size(); index++) {
            final GreenTrivia piece = Objects.requireNonNull(trivia.get(index), name + "[" + index + "]");
            try {
                result = Math.addExact(result, piece.text().length());
            } catch (final ArithmeticException exception) {
                throw lengthOverflow(exception);
            }
        }
        return result;
    }

    /**
     * Validates the constant-time text-length sum for internal immutable trivia sequences.
     *
     * @param text token text
     * @param leading leading storage
     * @param trailing trailing storage
     * @return the checked total length
     * @throws IllegalArgumentException if the sum overflows
     */
    private static int checkedTextLength(@NotNull final String text, @NotNull final TriviaPieces leading,
                                         @NotNull final TriviaPieces trailing) {
        try {
            return Math.addExact(Math.addExact(leading.textLength(), text.length()), trailing.textLength());
        } catch (final ArithmeticException exception) {
            throw lengthOverflow(exception);
        }
    }

    /**
     * Creates the stable public overflow exception while retaining the arithmetic cause.
     *
     * @param cause the checked-addition failure
     * @return the public contract exception
     */
    @NotNull
    private static IllegalArgumentException lengthOverflow(@NotNull final ArithmeticException cause) {
        return new IllegalArgumentException("green text length exceeds Integer.MAX_VALUE", cause);
    }
}
