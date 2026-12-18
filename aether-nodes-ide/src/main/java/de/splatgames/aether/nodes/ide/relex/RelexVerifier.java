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

package de.splatgames.aether.nodes.ide.relex;

import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Compares an incrementally assembled token buffer with its full-tokenization reference.
 *
 * <p>Comparison covers the source-unit id, vocabulary identity, covered offsets, optional-column presence, mode-table
 * identity, and every token's kind, start, complete flag byte, state, lookahead end and diagnostic list. The first
 * observable difference is returned as a single bounded line suitable for a verification failure message.
 *
 * <h2>Performance</h2>
 * Comparison is linear in the common token count. Looking up each token's diagnostics adds the token buffer's
 * logarithmic sparse-diagnostic lookup cost. No cancellation overload is provided because both complete buffers are
 * already held by the caller.
 *
 * <h2>Thread safety</h2>
 * The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RelexResult#tokens()
 */
@ApiStatus.Experimental
public final class RelexVerifier {

    /**
     * Maximum UTF-16 length of a returned difference description.
     */
    private static final int MAX_DESCRIPTION_LENGTH = 1_000;

    /**
     * Prevents construction of the static utility.
     */
    private RelexVerifier() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the first observable difference between incremental and full token buffers.
     *
     * <p>Vocabulary and mode tables are compared by identity because token kind ids and mode-state ids are local to
     * those registries. Diagnostics are compared structurally in attachment order. A returned description contains no
     * line terminator, is at most 1,000 UTF-16 units long and never cuts a surrogate pair. It ends in {@code ...} when
     * truncation is required.
     *
     * @param incremental the buffer assembled by incremental relexing
     * @param full the reference buffer produced by full tokenization
     * @return null when every observable column agrees, otherwise the first one-line difference
     * @throws NullPointerException if {@code incremental} or {@code full} is null
     */
    @Nullable
    @Contract(pure = true)
    @SuppressWarnings("ReferenceEquality")
    public static String firstDifference(@NotNull final TokenBuffer incremental, @NotNull final TokenBuffer full) {
        Objects.requireNonNull(incremental, "incremental");
        Objects.requireNonNull(full, "full");

        if (!incremental.unit().id().equals(full.unit().id())) {
            return bounded("unit differs: incremental=" + incremental.unit().id() + ", full=" + full.unit().id());
        }
        if (incremental.vocabulary() != full.vocabulary()) {
            return "vocabulary differs";
        }
        if (incremental.startOffset() != full.startOffset()) {
            return scalarDifference("startOffset", incremental.startOffset(), full.startOffset());
        }
        if (incremental.endOffset() != full.endOffset()) {
            return scalarDifference("endOffset", incremental.endOffset(), full.endOffset());
        }
        if (incremental.hasStates() != full.hasStates()) {
            return scalarDifference("states recorded", incremental.hasStates(), full.hasStates());
        }
        if (incremental.hasLookahead() != full.hasLookahead()) {
            return scalarDifference("lookahead recorded", incremental.hasLookahead(), full.hasLookahead());
        }
        if (incremental.hasStates() && incremental.modeTable() != full.modeTable()) {
            return "mode table differs";
        }

        final int commonSize = Math.min(incremental.size(), full.size());
        for (int index = 0; index < commonSize; index++) {
            if (!incremental.kind(index).equals(full.kind(index))) {
                return tokenDifference("kind", index, incremental.kind(index).name(), full.kind(index).name());
            }
            if (incremental.start(index) != full.start(index)) {
                return tokenDifference("start", index, incremental.start(index), full.start(index));
            }
            if (incremental.flags(index) != full.flags(index)) {
                return tokenDifference("flags", index, TokenFlags.describe(incremental.flags(index)),
                        TokenFlags.describe(full.flags(index)));
            }
            if (incremental.hasStates() && incremental.state(index) != full.state(index)) {
                return tokenDifference("state", index, incremental.state(index), full.state(index));
            }
            if (incremental.hasLookahead() && incremental.lookaheadEnd(index) != full.lookaheadEnd(index)) {
                return tokenDifference(
                        "lookaheadEnd", index, incremental.lookaheadEnd(index), full.lookaheadEnd(index));
            }
            if (!incremental.diagnostics(index).equals(full.diagnostics(index))) {
                return tokenDifference("diagnostics", index, incremental.diagnostics(index), full.diagnostics(index));
            }
        }
        if (incremental.size() != full.size()) {
            return scalarDifference("size", incremental.size(), full.size());
        }
        return null;
    }

    /**
     * Formats a difference between two buffer-level scalar values.
     *
     * @param field the public field name
     * @param incremental the incremental value
     * @param full the full-tokenization value
     * @return the bounded one-line description
     */
    @NotNull
    private static String scalarDifference(@NotNull final String field, @NotNull final Object incremental,
                                           @NotNull final Object full) {
        return bounded(field + " differs: incremental=" + incremental + ", full=" + full);
    }

    /**
     * Formats a difference in one token column.
     *
     * @param field the public column name
     * @param index the token index
     * @param incremental the incremental value
     * @param full the full-tokenization value
     * @return the bounded one-line description
     */
    @NotNull
    private static String tokenDifference(@NotNull final String field, final int index,
                                          @NotNull final Object incremental, @NotNull final Object full) {
        return bounded(field + " differs at token " + index + ": incremental=" + incremental + ", full=" + full);
    }

    /**
     * Replaces line separators and truncates a difference without splitting a surrogate pair.
     *
     * @param description the raw difference description
     * @return a one-line description of at most {@link #MAX_DESCRIPTION_LENGTH} UTF-16 units
     */
    @NotNull
    private static String bounded(@NotNull final String description) {
        final StringBuilder oneLine = new StringBuilder(description.length());
        for (int index = 0; index < description.length(); index++) {
            final char character = description.charAt(index);
            oneLine.append(character == '\n' || character == '\r' || character == '\u0085'
                    || character == ' ' || character == ' ' ? ' ' : character);
        }
        if (oneLine.length() <= MAX_DESCRIPTION_LENGTH) {
            return oneLine.toString();
        }
        int prefixLength = MAX_DESCRIPTION_LENGTH - 3;
        if (Character.isHighSurrogate(oneLine.charAt(prefixLength - 1))
                && Character.isLowSurrogate(oneLine.charAt(prefixLength))) {
            prefixLength--;
        }
        return oneLine.substring(0, prefixLength) + "...";
    }
}
