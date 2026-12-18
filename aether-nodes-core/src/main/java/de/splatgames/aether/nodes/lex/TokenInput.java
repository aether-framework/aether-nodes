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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Supplies the indexed token sequence consumed by parsers and tree builders.
 *
 * <h2>Contract</h2>
 * Every input contains at least one token, and the final token is exactly {@link #vocabulary()}{@code .eof()}. Every
 * token has a non-negative unit id and a local half-open range satisfying {@code start <= end}. Index-taking methods
 * reject values outside {@code [0, size())} with {@link IndexOutOfBoundsException}; implementations do not clamp.
 *
 * <p>{@link #flags(int)} includes lexer-settable flags and the derived {@link TokenFlags#JOINT_WITH_NEXT},
 * {@link TokenFlags#PRECEDED_BY_NEWLINE} and {@link TokenFlags#AT_LINE_START} bits. {@link #isContiguous()} is true
 * only when every token belongs to one unit, ranges are ordered and gap-free, and concatenating {@link #text(int)}
 * reproduces
 * the complete covered source range. Lossless tree construction requires a contiguous input.
 *
 * <p>{@link #diagnostics()} contains lexer diagnostics attached to these tokens in token order. The producer does not
 * emit them; a parser emits each value exactly once when it advances past the corresponding raw token.
 *
 * <p>Syntax hygiene is not stored in token inputs. A caller derives it from a source unit and offset where needed.
 * Implementations state their own mutability and thread-safety guarantees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenBuffer
 */
public interface TokenInput {

    /**
     * Returns the vocabulary that defines the final EOF kind and kind registry.
     *
     * @return the input vocabulary
     */
    @NotNull
    @Contract(pure = true)
    Vocabulary vocabulary();

    /**
     * Returns the token count including the final EOF token.
     *
     * @return a positive token count
     */
    @Contract(pure = true)
    @Range(from = 1, to = Integer.MAX_VALUE)
    int size();

    /**
     * Returns the kind at an input index.
     *
     * @param index the token index
     * @return the kind defined by {@link #vocabulary()}'s registry
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @NotNull
    @Contract(pure = true)
    SyntaxKind kind(final int index);

    /**
     * Returns the complete lexer and derived flag combination at an input index.
     *
     * @param index the token index
     * @return a combination contained by {@link TokenFlags#ALL}
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    int flags(final int index);

    /**
     * Returns the dense source-unit id that owns a token range.
     *
     * @param index the token index
     * @return a non-negative source-unit id
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int unitId(final int index);

    /**
     * Returns the inclusive UTF-16 offset in the token's source unit.
     *
     * @param index the token index
     * @return the non-negative start offset
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int start(final int index);

    /**
     * Returns the exclusive UTF-16 offset in the token's source unit.
     *
     * @param index the token index
     * @return an offset no smaller than {@link #start(int)} for the same index
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int end(final int index);

    /**
     * Returns the exact source spelling covered by a token.
     *
     * @param index the token index
     * @return the token text, empty for a zero-width token
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @NotNull
    @Contract(pure = true)
    String text(final int index);

    /**
     * Returns the dense registry-local kind id at an input index.
     *
     * @param index the token index
     * @return {@code kind(index).id()}
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    default int kindId(final int index) {
        return this.kind(index).id();
    }

    /**
     * Compares a token's complete spelling with an expected string.
     *
     * @param index the token index
     * @param expected the complete expected spelling
     * @return {@code true} when the strings are equal
     * @throws NullPointerException if {@code expected} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    default boolean textEquals(final int index, @NotNull final String expected) {
        Objects.requireNonNull(expected, "expected");
        return this.text(index).equals(expected);
    }

    /**
     * Reports whether ranges form one ordered gap-free source-unit region.
     *
     * @return {@code false}; contiguous implementations override the default
     */
    @Contract(pure = true)
    default boolean isContiguous() {
        return false;
    }

    /**
     * Returns unconsumed lexer diagnostics in token order.
     *
     * @return the empty unmodifiable list; diagnostic-bearing implementations override the default
     */
    @NotNull
    @Contract(pure = true)
    default @Unmodifiable List<Diagnostic> diagnostics() {
        return List.of();
    }
}
