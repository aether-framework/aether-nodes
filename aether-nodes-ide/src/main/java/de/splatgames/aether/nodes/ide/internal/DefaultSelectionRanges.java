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
import de.splatgames.aether.nodes.ide.structure.SelectionChain;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.TokenAtOffset;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Derives trivia-free nested selection ranges from a red syntax tree.
 *
 * <p>Comment trivia strictly containing the caret is the only trivia admitted as an innermost selection. A comment
 * touching the caret yields to a non-empty token that owns the caret. Ancestor semantic ranges are expanded
 * incrementally from sibling edge tokens, avoiding a repeated {@link SyntaxNode#range()} walk on a deep chain.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DefaultSelectionRanges {

    /**
     * Cancellation polling mask for every 1,024 inspected elements.
     */
    private static final int POLL_MASK = 1_023;

    /**
     * Prevents construction of the static selection-range derivation holder.
     */
    private DefaultSelectionRanges() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds the default strictly growing range chain for one validated caret offset.
     *
     * @param root the parsed syntax root
     * @param offset the validated offset within the root's full range, inclusive at the end
     * @param cancellation request-and-revision cancellation
     * @return the immutable innermost-to-outermost selection chain
     * @throws NullPointerException if an object argument is {@code null}
     * @throws IllegalArgumentException if the offset is outside the root's full range
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static SelectionChain chain(@NotNull final SyntaxNode root,
                                       @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                       @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(cancellation, "cancellation");
        final TokenAtOffset at = root.tokenAtOffset(offset);
        final SyntaxToken primary = primary(at, offset);
        if (primary == null) {
            return new SelectionChain(offset, List.of(root.fullRange()));
        }

        final ArrayList<TextRange> ranges = new ArrayList<>();
        final TextRange primaryRange = primary.range();
        final boolean primaryContainsOffset = !primaryRange.isEmpty() && closedContains(primaryRange, offset);
        addCandidate(ranges, commentRange(primary, offset, primaryContainsOffset, cancellation), offset);
        addCandidate(ranges, primaryRange, offset);

        SyntaxElement child = primary;
        int currentStart = primaryRange.start();
        int currentEnd = primaryRange.end();
        int steps = 0;
        SyntaxNode parent = child.parent();
        while (parent != null) {
            if ((steps++ & POLL_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final int childIndex = child.indexInParent();
            int parentStart = currentStart;
            for (int index = 0; index < childIndex; index++) {
                if ((steps++ & POLL_MASK) == 0) {
                    cancellation.checkCancelled();
                }
                final SyntaxToken first = firstToken(parent.element(index));
                if (first != null) {
                    parentStart = first.range().start();
                    break;
                }
            }
            int parentEnd = currentEnd;
            for (int index = parent.elementCount() - 1; index > childIndex; index--) {
                if ((steps++ & POLL_MASK) == 0) {
                    cancellation.checkCancelled();
                }
                final SyntaxToken last = lastToken(parent.element(index));
                if (last != null) {
                    parentEnd = last.range().end();
                    break;
                }
            }
            final TextRange parentRange = TextRange.of(parentStart, parentEnd);
            addCandidate(ranges, parentRange, offset);
            currentStart = parentStart;
            currentEnd = parentEnd;
            child = parent;
            parent = parent.parent();
        }
        addCandidate(ranges, root.fullRange(), offset);
        if (ranges.isEmpty()) {
            ranges.add(root.fullRange());
        }
        return new SelectionChain(offset, ranges);
    }

    /**
     * Chooses the token owning the caret, preferring the right token at a contained boundary.
     *
     * @param at adjacent tokens at the offset
     * @param offset the caret offset
     * @return the selected token, or {@code null} for a token-less tree
     */
    @Nullable
    private static SyntaxToken primary(@NotNull final TokenAtOffset at, final int offset) {
        if (at.right() != null && closedContains(at.right().range(), offset)) {
            return at.right();
        }
        if (at.left() != null && closedContains(at.left().range(), offset)) {
            return at.left();
        }
        return at.right() != null ? at.right() : at.left();
    }

    /**
     * Finds the first comment trivia range eligible to precede the primary token.
     *
     * <p>A strictly containing comment wins. A comment touching the caret is eligible only when no non-empty primary
     * token contains the caret, preserving the token selection at an adjacent comment boundary.
     *
     * @param token the primary token
     * @param offset the caret offset
     * @param primaryContainsOffset whether the non-empty primary token owns the caret
     * @param cancellation request-and-revision cancellation
     * @return the first eligible non-empty comment range, or {@code null}
     */
    @Nullable
    private static TextRange commentRange(@NotNull final SyntaxToken token,
                                          final int offset,
                                          final boolean primaryContainsOffset,
                                          @NotNull final Cancellation cancellation) {
        final GreenToken green = token.green();
        int position = token.fullRange().start();
        int steps = 0;
        for (final GreenTrivia trivia : green.leadingTrivia()) {
            if ((steps++ & POLL_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final int end = position + trivia.text().length();
            if (isEligibleComment(position, end, trivia, offset, primaryContainsOffset)) {
                return TextRange.of(position, end);
            }
            position = end;
        }
        position += green.tokenText().length();
        for (final GreenTrivia trivia : green.trailingTrivia()) {
            if ((steps++ & POLL_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final int end = position + trivia.text().length();
            if (isEligibleComment(position, end, trivia, offset, primaryContainsOffset)) {
                return TextRange.of(position, end);
            }
            position = end;
        }
        return null;
    }

    /**
     * Tests whether one comment can precede the primary token in the chain.
     *
     * @param start the trivia range start
     * @param end the trivia range end
     * @param trivia the inspected trivia piece
     * @param offset the caret offset
     * @param primaryContainsOffset whether a non-empty primary token owns the caret
     * @return {@code true} when the comment contains the caret and does not steal a token boundary
     */
    private static boolean isEligibleComment(final int start,
                                             final int end,
                                             @NotNull final GreenTrivia trivia,
                                             final int offset,
                                             final boolean primaryContainsOffset) {
        return start < end
                && trivia.kind().isComment()
                && start <= offset
                && offset <= end
                && (!primaryContainsOffset || start < offset && offset < end);
    }

    /**
     * Returns the first token represented by one sibling element.
     *
     * @param element the sibling element
     * @return the token itself or a node's first descendant token
     */
    @Nullable
    private static SyntaxToken firstToken(@NotNull final SyntaxElement element) {
        return element instanceof SyntaxToken token ? token : ((SyntaxNode) element).firstToken();
    }

    /**
     * Returns the last token represented by one sibling element.
     *
     * @param element the sibling element
     * @return the token itself or a node's last descendant token
     */
    @Nullable
    private static SyntaxToken lastToken(@NotNull final SyntaxElement element) {
        return element instanceof SyntaxToken token ? token : ((SyntaxNode) element).lastToken();
    }

    /**
     * Adds a valid non-empty candidate that strictly contains the previous range.
     *
     * @param ranges the chain under construction
     * @param candidate the candidate range, or {@code null}
     * @param offset the caret offset
     */
    private static void addCandidate(@NotNull final List<TextRange> ranges,
                                     @Nullable final TextRange candidate,
                                     final int offset) {
        if (candidate == null || candidate.isEmpty() || !closedContains(candidate, offset)) {
            return;
        }
        if (!ranges.isEmpty()) {
            final TextRange previous = ranges.getLast();
            if (candidate.equals(previous) || !candidate.contains(previous)) {
                return;
            }
        }
        ranges.add(candidate);
    }

    /**
     * Tests caret containment with an inclusive end boundary.
     *
     * @param range the half-open source range
     * @param offset the caret offset
     * @return {@code true} when {@code start <= offset <= end}
     */
    private static boolean closedContains(@NotNull final TextRange range, final int offset) {
        return range.start() <= offset && offset <= range.end();
    }
}
