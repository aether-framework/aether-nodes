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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightLegend;
import de.splatgames.aether.nodes.ide.highlight.TokenClassifier;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.TokenAtOffset;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Walks syntax tokens and trivia in document order and emits layer-zero highlight paint operations.
 *
 * <p>Trivia positions are advanced from each token's full-range start instead of asking positioned trivia for each
 * range. The zero-width EOF token is still visited because its leading trivia can contain comments at the end of a
 * file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SyntacticHighlighter {

    /**
     * Cancellation polling mask for every 1,024 tokens or trivia pieces.
     */
    private static final int POLL_MASK = 1_023;

    /**
     * Prevents construction of the static walker.
     */
    private SyntacticHighlighter() {
        throw new AssertionError("no instances");
    }

    /**
     * Collects classified token and trivia ranges intersecting one request.
     *
     * @param root the parsed syntax root
     * @param range the requested range, or {@code null} for the whole file
     * @param classifier the language's pure token classifier
     * @param legend the language highlight legend
     * @param uncoloured the ranges whose pieces are skipped, fresh for this walk
     * @param cancellation request-and-revision cancellation
     * @param out the destination paint list
     * @throws NullPointerException if a non-nullable argument is {@code null}
     * @throws IllegalStateException if the classifier returns a kind absent from the legend
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static void collect(@NotNull final SyntaxNode root,
                               @Nullable final TextRange range,
                               @NotNull final TokenClassifier classifier,
                               @NotNull final HighlightLegend legend,
                               @NotNull final UncolouredRanges uncoloured,
                               @NotNull final Cancellation cancellation,
                               @NotNull final List<HighlightNormalizer.Painted> out) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(classifier, "classifier");
        Objects.requireNonNull(legend, "legend");
        Objects.requireNonNull(uncoloured, "uncoloured");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(out, "out");

        SyntaxToken token = firstToken(root, range);
        int tokenSteps = 0;
        int triviaSteps = 0;
        int order = out.size();
        while (token != null && (range == null || token.fullRange().start() < range.end())) {
            if ((tokenSteps++ & POLL_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final GreenToken green = token.green();
            int position = token.fullRange().start();
            for (final GreenTrivia trivia : green.leadingTrivia()) {
                if ((triviaSteps++ & POLL_MASK) == 0) {
                    cancellation.checkCancelled();
                }
                final int end = position + trivia.text().length();
                order = collectPiece(position, end, trivia.kind(), range, classifier, legend, uncoloured, out, order);
                position = end;
            }

            final int tokenEnd = position + green.tokenText().length();
            order = collectPiece(position, tokenEnd, token.kind(), range, classifier, legend, uncoloured, out, order);
            position = tokenEnd;

            for (final GreenTrivia trivia : green.trailingTrivia()) {
                if ((triviaSteps++ & POLL_MASK) == 0) {
                    cancellation.checkCancelled();
                }
                final int end = position + trivia.text().length();
                order = collectPiece(position, end, trivia.kind(), range, classifier, legend, uncoloured, out, order);
                position = end;
            }
            token = token.nextToken();
        }
    }

    /**
     * Extends a request to whole tokens with their trivia.
     *
     * <p>A piece is coloured or skipped as a whole. A filter that looks only at the request itself would miss a range
     * in the part of a piece that lies outside it, and the piece would have a colour here that it does not have in the
     * result for the whole file.
     *
     * @param root the parsed syntax root
     * @param range the request range, or {@code null} for the whole file
     * @return a range that contains every piece intersecting the request, or {@code null} for the whole file
     * @throws NullPointerException if {@code root} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    static TextRange wholeTokens(@NotNull final SyntaxNode root, @Nullable final TextRange range) {
        Objects.requireNonNull(root, "root");
        if (range == null) {
            return null;
        }
        final SyntaxToken first = firstToken(root, range);
        final SyntaxToken last = root.tokenAtOffset(range.end()).left();
        final TextRange fromFirst = first == null ? range : range.cover(first.fullRange());
        return last == null ? fromFirst : fromFirst.cover(last.fullRange());
    }

    /**
     * Finds the first token whose full range can intersect the request.
     *
     * @param root the parsed syntax root
     * @param range the request range, or {@code null}
     * @return the first candidate token, or {@code null} for a token-less tree
     */
    @Nullable
    private static SyntaxToken firstToken(@NotNull final SyntaxNode root, @Nullable final TextRange range) {
        if (range == null) {
            return root.firstToken();
        }
        final TokenAtOffset at = root.tokenAtOffset(range.start());
        if (at.left() != null && at.left().fullRange().end() > range.start()) {
            return at.left();
        }
        if (at.right() != null) {
            return at.right();
        }
        return at.left();
    }

    /**
     * Classifies and emits one non-empty intersecting syntax piece.
     *
     * @param start the piece start
     * @param end the piece end
     * @param syntaxKind the token or trivia kind
     * @param range the request range, or {@code null}
     * @param classifier the language classifier
     * @param legend the language legend
     * @param uncoloured the ranges whose pieces are skipped
     * @param out the destination list
     * @param order the next emission index
     * @return the next emission index
     * @throws IllegalStateException if the classifier returns an unregistered kind
     */
    private static int collectPiece(final int start,
                                    final int end,
                                    @NotNull final SyntaxKind syntaxKind,
                                    @Nullable final TextRange range,
                                    @NotNull final TokenClassifier classifier,
                                    @NotNull final HighlightLegend legend,
                                    @NotNull final UncolouredRanges uncoloured,
                                    @NotNull final List<HighlightNormalizer.Painted> out,
                                    final int order) {
        if (start == end || range != null && (start >= range.end() || end <= range.start())
                || uncoloured.intersects(start, end)) {
            return order;
        }
        final HighlightKind highlight = classifier.classify(syntaxKind);
        if (highlight == null) {
            return order;
        }
        if (!legend.contains(highlight)) {
            throw new IllegalStateException("classifier returned an unregistered highlight kind: " + highlight);
        }
        out.add(new HighlightNormalizer.Painted(start, end, highlight, 0, 0, order));
        return order + 1;
    }
}
