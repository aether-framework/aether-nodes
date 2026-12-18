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
package de.splatgames.aether.nodes.lsp.convert;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.highlight.HighlightLegend;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Encodes normalized highlights as the relative integer stream used by LSP semantic tokens.
 *
 * <p>Every non-empty token is split at LF, CRLF and lone-CR line terminators even when a client supports multiline
 * tokens. Starts and lengths are measured in UTF-16 code units. Input must be sorted by start, non-overlapping and
 * contained in {@code text}; empty tokens are accepted and omitted. The kind index follows {@code legend}, while the
 * modifier mask is copied unchanged because highlight modifiers use the standard LSP bit order.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=semanticTokensEncoding :
 * final SourceText text = SourceText.of("example", "ab cd\nef");
 * final List<HighlightToken> tokens = List.of(
 *         new HighlightToken(0, 2, HighlightKind.KEYWORD, 0),
 *         new HighlightToken(3, 5, HighlightKind.VARIABLE, 1),
 *         new HighlightToken(6, 8, HighlightKind.NUMBER, 0));
 * return SemanticTokensEncoder.encode(tokens, text, HighlightLegend.standard());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and performance</h2>
 * The encoder is stateless and thread-safe. Encoding is linear in the number of input tokens plus emitted line pieces.
 * The cancellable overload polls before work and after each 1,024 tokens, emitted pieces or traversed lines.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HighlightLegend
 */
public final class SemanticTokensEncoder {

    /**
     * Number of integers in one LSP semantic-token tuple.
     */
    private static final int TUPLE_WIDTH = 5;

    /**
     * Number of tokens or emitted pieces between cancellation polls.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Prevents construction of the stateless encoder.
     */
    private SemanticTokensEncoder() {
        throw new AssertionError("no instances");
    }

    /**
     * Encodes semantic tokens without external cancellation.
     *
     * @param tokens sorted, non-overlapping token ranges
     * @param text immutable text whose UTF-16 offsets the tokens use
     * @param legend kind-to-index mapping
     * @return a new relative semantic-token array
     * @throws NullPointerException if an argument or token element is {@code null}
     * @throws IllegalArgumentException if tokens overlap, are out of order or extend beyond {@code text}, or a kind is
     *                                  absent from {@code legend}
     */
    public static int @NotNull [] encode(@NotNull final List<HighlightToken> tokens,
                                         @NotNull final SourceText text,
                                         @NotNull final HighlightLegend legend) {
        return encode(tokens, text, legend, Cancellation.NONE);
    }

    /**
     * Encodes semantic tokens and observes cooperative cancellation at bounded intervals.
     *
     * @param tokens sorted, non-overlapping token ranges
     * @param text immutable text whose UTF-16 offsets the tokens use
     * @param legend kind-to-index mapping
     * @param cancellation token checked before work and throughout long inputs and multiline output
     * @return a new relative semantic-token array
     * @throws NullPointerException if an argument or token element is {@code null}
     * @throws IllegalArgumentException if tokens overlap, are out of order or extend beyond {@code text}, or a kind is
     *                                  absent from {@code legend}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static int @NotNull [] encode(@NotNull final List<HighlightToken> tokens,
                                         @NotNull final SourceText text,
                                         @NotNull final HighlightLegend legend,
                                         @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(legend, "legend");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();

        final LineMap lines = text.lines();
        int[] output = new int[Math.multiplyExact(TUPLE_WIDTH, tokens.size())];
        int size = 0;
        int previousEnd = 0;
        int previousLine = 0;
        int previousCharacter = 0;
        int pieces = 0;
        int traversedLines = 0;
        int index = 0;
        for (final HighlightToken candidate : tokens) {
            final int tokenIndex = index++;
            if (tokenIndex > 0 && tokenIndex % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final HighlightToken token = Objects.requireNonNull(candidate, "tokens[" + tokenIndex + "]");
            if (token.start() < previousEnd) {
                throw new IllegalArgumentException("tokens[" + tokenIndex + "] starts at " + token.start()
                        + " before the previous end " + previousEnd);
            }
            if (token.end() > text.length()) {
                throw new IllegalArgumentException("tokens[" + tokenIndex + "] ends at " + token.end()
                        + " beyond text length " + text.length());
            }
            previousEnd = token.end();
            if (token.start() == token.end()) {
                continue;
            }
            final int type = legend.indexOf(token.kind());
            int position = token.start();
            while (true) {
                final int line = lines.lineOf(position);
                final int contentEnd = lines.lineContentEnd(line);
                if (position < contentEnd) {
                    final int pieceEnd = Math.min(token.end(), contentEnd);
                    if (position < pieceEnd) {
                        output = ensureCapacity(output, size + TUPLE_WIDTH);
                        final int character = position - lines.lineStart(line);
                        final int deltaLine = line - previousLine;
                        output[size] = deltaLine;
                        output[size + 1] = deltaLine == 0 ? character - previousCharacter : character;
                        output[size + 2] = pieceEnd - position;
                        output[size + 3] = type;
                        output[size + 4] = token.modifiers();
                        size += TUPLE_WIDTH;
                        previousLine = line;
                        previousCharacter = character;
                        pieces++;
                        if (pieces % CANCELLATION_INTERVAL == 0) {
                            cancellation.checkCancelled();
                        }
                    }
                }
                traversedLines++;
                if (traversedLines % CANCELLATION_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                final int next = lines.lineEnd(line);
                if (next >= token.end() || line + 1 == lines.lineCount()) {
                    break;
                }
                position = next;
            }
        }
        return Arrays.copyOf(output, size);
    }

    /**
     * Grows the tuple buffer geometrically while preserving already written values.
     *
     * @param current current output storage
     * @param required minimum required length
     * @return {@code current} when it fits, otherwise a larger copied array
     * @throws OutOfMemoryError if the required Java array length cannot be represented
     */
    @NotNull
    private static int[] ensureCapacity(@NotNull final int @NotNull [] current, final int required) {
        if (required <= current.length) {
            return current;
        }
        final int maximum = Integer.MAX_VALUE - 8;
        if (required > maximum) {
            throw new OutOfMemoryError("semantic token data exceeds the maximum Java array length");
        }
        final int doubled = current.length > maximum / 2 ? maximum : current.length * 2;
        final int grown = Math.max(required, Math.max(TUPLE_WIDTH, doubled));
        return Arrays.copyOf(current, grown);
    }
}
