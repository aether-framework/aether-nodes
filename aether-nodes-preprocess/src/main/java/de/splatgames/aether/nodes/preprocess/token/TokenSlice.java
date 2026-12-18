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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Views a half-open token range without including its input's final EOF token.
 *
 * <h2>Contract</h2>
 * The range includes trivia. {@link #significant()} returns indices of non-trivia tokens in ascending input order.
 * Equality compares token kinds by registry identity and spellings by content, so equal slices may come from different
 * immutable inputs. The view assumes that its input remains immutable; all framework token inputs satisfy that rule.
 *
 * <h2>Text and locations</h2>
 * Text preserves explicit trivia tokens. Adjacent significant tokens without trivia receive one space unless the first
 * carries {@link TokenFlags#JOINT_WITH_NEXT}. A range spanning source units reports the first token's span because one
 * {@link Span} cannot cover multiple units.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=tokenSliceOf :
 * final TokenBuffer tokens = Tokenizer.tokenize(
 *         SourceText.of("macro.c", "alpha + beta"), VOCABULARY, LEXER);
 * final TokenSlice operands = TokenSlice.of(tokens, 0, tokens.size() - 1);
 * return operands.text();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe when the viewed input is immutable. The deterministic content hash is cached
 * after its first computation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenInput
 */
public final class TokenSlice {

    /**
     * Stores the immutable token input being viewed.
     */
    @NotNull
    private final TokenInput tokens;

    /**
     * Stores the inclusive input index.
     */
    private final int from;

    /**
     * Stores the exclusive input index.
     */
    private final int to;

    /**
     * Stores significant input indices, computed once.
     */
    private final int @NotNull [] significant;

    /**
     * Stores the cached deterministic content hash.
     */
    private volatile int hash;

    /**
     * Records whether even a zero hash has been computed.
     */
    private volatile boolean hashComputed;

    /**
     * Creates a validated view and indexes its significant tokens.
     *
     * @param tokens the immutable input
     * @param from the inclusive input index
     * @param to the exclusive input index
     */
    private TokenSlice(@NotNull final TokenInput tokens, final int from, final int to) {
        this.tokens = tokens;
        this.from = from;
        this.to = to;
        int count = 0;
        for (int index = from; index < to; index++) {
            if (!tokens.kind(index).isTrivia()) {
                count++;
            }
        }
        final int[] indices = new int[count];
        int target = 0;
        for (int index = from; index < to; index++) {
            if (!tokens.kind(index).isTrivia()) {
                indices[target++] = index;
            }
        }
        this.significant = indices;
    }

    /**
     * Creates an immutable view over {@code [from, to)} excluding the final EOF token.
     *
     * @param tokens the immutable input to view
     * @param from the inclusive token index
     * @param to the exclusive token index, no greater than {@code tokens.size() - 1}
     * @return a new range view
     * @throws NullPointerException if {@code tokens} is {@code null}
     * @throws IndexOutOfBoundsException if the range is invalid or includes EOF
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static TokenSlice of(@NotNull final TokenInput tokens, final int from, final int to) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.checkFromToIndex(from, to, tokens.size() - 1);
        return new TokenSlice(tokens, from, to);
    }

    /**
     * Returns the immutable input that owns the viewed tokens.
     *
     * @return the original input
     */
    @NotNull
    @Contract(pure = true)
    public TokenInput tokens() {
        return this.tokens;
    }

    /**
     * Returns the inclusive token index.
     *
     * @return the range start
     */
    @Contract(pure = true)
    public int from() {
        return this.from;
    }

    /**
     * Returns the exclusive token index.
     *
     * @return the range end
     */
    @Contract(pure = true)
    public int to() {
        return this.to;
    }

    /**
     * Returns the number of tokens including trivia.
     *
     * @return {@code to() - from()}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.to - this.from;
    }

    /**
     * Reports whether the range contains no significant token.
     *
     * @return {@code true} for an empty or trivia-only range
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.significant.length == 0;
    }

    /**
     * Returns significant token indices in ascending order.
     *
     * @return a fresh copy that callers may modify
     */
    @Contract(pure = true)
    public int @NotNull [] significant() {
        return this.significant.clone();
    }

    /**
     * Returns one source location representing the viewed range.
     *
     * <p>An empty range uses an empty span at the next token's start. A non-empty single-unit range covers the first
     * token start through the last token end when those offsets are in source order. A mixed-unit range, or a
     * same-unit range whose rows are out of source order, returns only the first token span.
     *
     * @return a source span in the input's location space
     */
    @NotNull
    public Span span() {
        if (this.from == this.to) {
            return Span.of(this.tokens.unitId(this.from), this.tokens.start(this.from), this.tokens.start(this.from));
        }
        final int last = this.to - 1;
        if (this.tokens.unitId(this.from) == this.tokens.unitId(last)
                && this.tokens.start(this.from) <= this.tokens.end(last)) {
            return Span.of(this.tokens.unitId(this.from), this.tokens.start(this.from), this.tokens.end(last));
        }
        return Span.of(this.tokens.unitId(this.from), this.tokens.start(this.from), this.tokens.end(this.from));
    }

    /**
     * Materializes the range's spelling with deterministic separation for row inputs without trivia.
     *
     * @return the complete slice text
     */
    @NotNull
    public String text() {
        final StringBuilder result = new StringBuilder();
        for (int index = this.from; index < this.to; index++) {
            if (index > this.from
                    && !this.tokens.kind(index - 1).isTrivia()
                    && !this.tokens.kind(index).isTrivia()
                    && (this.tokens.flags(index - 1) & TokenFlags.JOINT_WITH_NEXT) == 0) {
                result.append(' ');
            }
            result.append(this.tokens.text(index));
        }
        return result.toString();
    }

    /**
     * Compares token count, kind identity, and spelling content.
     *
     * @param other the candidate value
     * @return {@code true} when every viewed token has the same kind and text
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TokenSlice slice) || this.size() != slice.size()) {
            return false;
        }
        for (int offset = 0; offset < this.size(); offset++) {
            final int left = this.from + offset;
            final int right = slice.from + offset;
            if (this.tokens.kind(left) != slice.tokens.kind(right)
                    || !this.tokens.text(left).equals(slice.tokens.text(right))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a deterministic content hash based on kind ids and spelling strings.
     *
     * @return the cached content hash
     */
    @Override
    public int hashCode() {
        if (!this.hashComputed) {
            int value = 1;
            for (int index = this.from; index < this.to; index++) {
                value = 31 * value + this.tokens.kindId(index);
                value = 31 * value + this.tokens.text(index).hashCode();
            }
            this.hash = value;
            this.hashComputed = true;
        }
        return this.hash;
    }

    /**
     * Returns a bounded range summary without materializing token text.
     *
     * @return the range and significant-token count
     */
    @NotNull
    @Override
    public String toString() {
        return "TokenSlice[" + this.from + ".." + this.to + ", "
                + this.significant.length + " significant]";
    }
}
