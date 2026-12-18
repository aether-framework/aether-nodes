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

package de.splatgames.aether.nodes.preprocess.pattern.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.preprocess.pattern.TokenTree;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * Indexes significant tokens, delimiter partners, group bounds, and unbalanced delimiters in one iterative scan.
 *
 * <p>The matcher and the public token-tree view share the index so bracket semantics cannot drift. Arrays use original
 * token-input indices. Construction does not materialize {@link TokenTree} records, so matching allocates only its
 * index. {@link #materializeRoot(Cancellation)} builds those records on demand for the public token-tree view.
 * Construction is linear in the selected range for a fixed vocabulary and checks cancellation after each 1,024 selected
 * range elements initialized or visited.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TreeIndex {

    /**
     * Marks an absent partner or enclosing opener.
     */
    private static final int ABSENT = -1;

    /**
     * Maximum selected-range elements processed between cancellation checks.
     */
    private static final int CANCELLATION_POLL_INTERVAL = 1_024;

    /**
     * Stores the selected input.
     */
    @NotNull
    private final TokenInput tokens;

    /**
     * Stores the inclusive selected start index.
     */
    private final int from;

    /**
     * Stores the exclusive selected end index.
     */
    private final int to;

    /**
     * Stores significant token indices in input order.
     */
    private @NotNull final int @NotNull [] significant;

    /**
     * Maps an opening or matching closing delimiter to its partner.
     */
    private @NotNull final int @NotNull [] partners;

    /**
     * Maps token indices to the exclusive contents bound of their enclosing group.
     */
    private @NotNull final int @NotNull [] groupEnds;

    /**
     * Stores delimiter depth before each raw token boundary in the selected range.
     */
    private @NotNull final int @NotNull [] boundaryDepths;

    /**
     * Stores unbalanced delimiter indices in reporting order.
     */
    private @NotNull final int @NotNull [] unbalanced;

    /**
     * Stores the lowest unbalanced delimiter index in input order, or {@code -1}.
     */
    private final int firstUnbalanced;

    /**
     * Captures the completed scan arrays.
     *
     * @param tokens the indexed input
     * @param from the selected start index
     * @param to the selected end index
     * @param significant significant token indices
     * @param partners delimiter partner mapping
     * @param groupEnds enclosing group bounds
     * @param boundaryDepths delimiter depth before each raw token boundary
     * @param unbalanced unbalanced delimiter indices
     * @param firstUnbalanced lowest unbalanced delimiter index, or {@code -1}
     */
    private TreeIndex(@NotNull final TokenInput tokens,
            final int from,
            final int to,
            @NotNull final int @NotNull [] significant,
            @NotNull final int @NotNull [] partners,
            @NotNull final int @NotNull [] groupEnds,
            @NotNull final int @NotNull [] boundaryDepths,
            @NotNull final int @NotNull [] unbalanced,
            final int firstUnbalanced) {
        this.tokens = tokens;
        this.from = from;
        this.to = to;
        this.significant = significant;
        this.partners = partners;
        this.groupEnds = groupEnds;
        this.boundaryDepths = boundaryDepths;
        this.unbalanced = unbalanced;
        this.firstUnbalanced = firstUnbalanced;
    }

    /**
     * Builds an index for a half-open range that excludes the input EOF token.
     *
     * @param tokens the token input
     * @param from the inclusive input index
     * @param to the exclusive input index
     * @param cancellation the cancellation token polled after each 1,024 selected-range elements
     * @return the completed index
     * @throws NullPointerException if {@code tokens} or {@code cancellation} is {@code null}
     * @throws IndexOutOfBoundsException if the range is outside {@code [0, tokens.size() - 1]}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested at a polling boundary
     */
    @NotNull
    public static TreeIndex build(@NotNull final TokenInput tokens,
            final int from,
            final int to,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.checkFromToIndex(from, to, tokens.size() - 1);

        final int rangeLength = to - from;
        final int[] partners = new int[rangeLength];
        final int[] groupEnds = new int[rangeLength];
        final int[] boundaryDepths = new int[rangeLength + 1];
        fill(partners, ABSENT, cancellation);
        fill(groupEnds, to, cancellation);
        final List<Integer> significant = new ArrayList<>();
        final List<Integer> unbalanced = new ArrayList<>();
        int firstUnbalanced = ABSENT;
        final ArrayDeque<OpenDelimiter> groups = new ArrayDeque<>();
        final Vocabulary vocabulary = tokens.vocabulary();

        int visited = 0;
        for (int index = from; index < to; index++) {
            boundaryDepths[index - from] = groups.size();
            visited++;
            pollAtBoundary(visited, cancellation);
            final SyntaxKind kind = tokens.kind(index);
            if (kind.isTrivia()) {
                continue;
            }
            significant.add(index);
            if (vocabulary.isOpenBracket(kind.id())) {
                groups.push(new OpenDelimiter(pairFor(vocabulary, kind), index));
            } else if (vocabulary.isCloseBracket(kind.id())
                    && !groups.isEmpty()
                    && groups.peek().pair.close() == kind) {
                final OpenDelimiter completed = groups.pop();
                partners[completed.open - from] = index;
                partners[index - from] = completed.open;
            } else if (vocabulary.isCloseBracket(kind.id())) {
                unbalanced.add(index);
                if (firstUnbalanced == ABSENT || index < firstUnbalanced) {
                    firstUnbalanced = index;
                }
            }
        }

        boundaryDepths[to - from] = groups.size();
        final Iterator<OpenDelimiter> bottomUp = groups.descendingIterator();
        while (bottomUp.hasNext()) {
            final OpenDelimiter unclosed = bottomUp.next();
            unbalanced.add(unclosed.open);
            if (firstUnbalanced == ABSENT || unclosed.open < firstUnbalanced) {
                firstUnbalanced = unclosed.open;
            }
        }
        final int[] significantArray = significant.stream().mapToInt(Integer::intValue).toArray();
        final int[] unbalancedArray = unbalanced.stream().mapToInt(Integer::intValue).toArray();
        computeGroupEnds(tokens, from, significantArray, partners, groupEnds, to, cancellation);
        computeBoundaryDepths(tokens, from, to, partners, boundaryDepths, cancellation);
        return new TreeIndex(
                tokens,
                from,
                to,
                significantArray,
                partners,
                groupEnds,
                boundaryDepths,
                unbalancedArray,
                firstUnbalanced);
    }

    /**
     * Fills one selected-range index array while retaining cancellation responsiveness.
     *
     * @param values selected-range storage to initialize
     * @param value value assigned to every element
     * @param cancellation cancellation token polled at fixed element intervals
     */
    private static void fill(@NotNull final int @NotNull [] values,
            final int value,
            @NotNull final Cancellation cancellation) {
        for (int index = 0; index < values.length; index++) {
            values[index] = value;
            pollAtBoundary(index + 1, cancellation);
        }
    }

    /**
     * Polls cancellation after a fixed number of selected-range elements.
     *
     * @param count number of elements processed by the current bounded operation
     * @param cancellation cancellation token to poll
     */
    private static void pollAtBoundary(final int count, @NotNull final Cancellation cancellation) {
        if ((count & (CANCELLATION_POLL_INTERVAL - 1)) == 0) {
            cancellation.checkCancelled();
        }
    }

    /**
     * Finds the vocabulary pair whose opening kind is the supplied identity.
     *
     * @param vocabulary the selected input vocabulary
     * @param opener the known opening kind
     * @return the vocabulary's bracket pair
     * @throws IllegalStateException if the vocabulary's opener index is inconsistent with its pair list
     */
    @NotNull
    private static BracketPair pairFor(@NotNull final Vocabulary vocabulary, @NotNull final SyntaxKind opener) {
        for (final BracketPair pair : vocabulary.brackets()) {
            if (pair.open() == opener) {
                return pair;
            }
        }
        throw new IllegalStateException("vocabulary has no bracket pair for opener " + opener.qualifiedName());
    }

    /**
     * Computes each significant token's enclosing group-content boundary with a second iterative pass.
     *
     * @param tokens the indexed token input
     * @param from the selected start index used to offset scan arrays
     * @param significant significant token indices
     * @param partners delimiter partner mapping
     * @param groupEnds output array
     * @param to the top-level boundary
     * @param cancellation cancellation token polled at fixed element intervals
     */
    private static void computeGroupEnds(@NotNull final TokenInput tokens,
            final int from,
            @NotNull final int @NotNull [] significant,
            @NotNull final int @NotNull [] partners,
            @NotNull final int @NotNull [] groupEnds,
            final int to,
            @NotNull final Cancellation cancellation) {
        final ArrayDeque<Integer> openers = new ArrayDeque<>();
        final Vocabulary vocabulary = tokens.vocabulary();
        int visited = 0;
        for (final int index : significant) {
            visited++;
            pollAtBoundary(visited, cancellation);
            final SyntaxKind kind = tokens.kind(index);
            if (vocabulary.isOpenBracket(kind.id())) {
                groupEnds[index - from] = enclosingEnd(openers, partners, from, to);
                openers.push(index);
            } else if (vocabulary.isCloseBracket(kind.id()) && partners[index - from] != ABSENT) {
                if (!openers.isEmpty() && openers.peek() == partners[index - from]) {
                    openers.pop();
                }
                groupEnds[index - from] = enclosingEnd(openers, partners, from, to);
            } else {
                groupEnds[index - from] = enclosingEnd(openers, partners, from, to);
            }
        }
    }

    /**
     * Computes delimiter depth at every raw token boundary in the selected range.
     *
     * <p>Matched closers reduce the depth after their boundary. Stray closers remain leaves, while unclosed openers
     * keep the final depth elevated so an incomplete group cannot be accepted as a complete fragment.
     *
     * @param tokens the indexed token input
     * @param from the selected start boundary
     * @param to the selected end boundary
     * @param partners delimiter partner mapping
     * @param boundaryDepths output array
     * @param cancellation cancellation token polled at fixed element intervals
     */
    private static void computeBoundaryDepths(@NotNull final TokenInput tokens,
            final int from,
            final int to,
            @NotNull final int @NotNull [] partners,
            @NotNull final int @NotNull [] boundaryDepths,
            @NotNull final Cancellation cancellation) {
        final Vocabulary vocabulary = tokens.vocabulary();
        int depth = 0;
        int visited = 0;
        for (int index = from; index < to; index++) {
            visited++;
            pollAtBoundary(visited, cancellation);
            boundaryDepths[index - from] = depth;
            final int kind = tokens.kindId(index);
            if (vocabulary.isOpenBracket(kind)) {
                depth++;
            } else if (vocabulary.isCloseBracket(kind) && partners[index - from] != ABSENT) {
                depth--;
            }
        }
        boundaryDepths[to - from] = depth;
    }

    /**
     * Resolves the current innermost enclosing group's content boundary.
     *
     * @param openers the active opening indices
     * @param partners delimiter partner mapping
     * @param from the selected start index used to offset the partner mapping
     * @param fallback the top-level boundary
     * @return the matching closer index, or the top-level boundary when no closed group encloses the token
     */
    private static int enclosingEnd(@NotNull final ArrayDeque<Integer> openers,
            @NotNull final int @NotNull [] partners,
            final int from,
            final int fallback) {
        if (openers.isEmpty()) {
            return fallback;
        }
        final int partner = partners[openers.peek() - from];
        return partner == ABSENT ? fallback : partner;
    }

    /**
     * Returns the indexed input.
     *
     * @return the original token input
     */
    @NotNull
    public TokenInput tokens() {
        return this.tokens;
    }

    /**
     * Returns the selected start index.
     *
     * @return the inclusive range start
     */
    public int from() {
        return this.from;
    }

    /**
     * Returns the selected end index.
     *
     * @return the exclusive range end
     */
    public int to() {
        return this.to;
    }

    /**
     * Returns the number of significant tokens in the selected range.
     *
     * @return the significant-token count
     */
    public int significantCount() {
        return this.significant.length;
    }

    /**
     * Returns one significant token's original input index.
     *
     * @param ordinal the significant-token ordinal
     * @return the original input index
     * @throws IndexOutOfBoundsException if {@code ordinal} is outside the significant-token sequence
     */
    public int significant(final int ordinal) {
        return this.significant[ordinal];
    }

    /**
     * Returns the first significant token index at or after a raw position.
     *
     * @param position the raw input position in the selected range
     * @return a significant token index, or {@link #to()} when none remains
     * @throws IndexOutOfBoundsException if {@code position} is outside {@code [from(), to()]}
     */
    public int nextSignificant(final int position) {
        if (position < this.from || position > this.to) {
            throw new IndexOutOfBoundsException(
                    "position " + position + " outside [" + this.from + ", " + this.to + "]");
        }
        final int found = Arrays.binarySearch(this.significant, position);
        final int ordinal = found >= 0 ? found : -found - 1;
        return ordinal < this.significant.length ? this.significant[ordinal] : this.to;
    }

    /**
     * Returns the partner of an opening or matched closing delimiter.
     *
     * @param index the original input index
     * @return the partner index, or {@code -1} when the token has no matched partner
     * @throws IndexOutOfBoundsException if {@code index} is outside the selected range
     */
    public int partner(final int index) {
        if (index < this.from || index >= this.to) {
            throw new IndexOutOfBoundsException(
                    "index " + index + " outside [" + this.from + ", " + this.to + ")");
        }
        return this.partners[index - this.from];
    }

    /**
     * Returns the exclusive content boundary of the group enclosing a token.
     *
     * @param index the original input index
     * @return the enclosing closer index, or the selected range end at top level
     * @throws IndexOutOfBoundsException if {@code index} is outside the selected range
     */
    public int groupEnd(final int index) {
        if (index < this.from || index >= this.to) {
            throw new IndexOutOfBoundsException(
                    "index " + index + " outside [" + this.from + ", " + this.to + ")");
        }
        return this.groupEnds[index - this.from];
    }

    /**
     * Returns the number of unbalanced delimiters.
     *
     * @return the unbalanced delimiter count
     */
    public int unbalancedCount() {
        return this.unbalanced.length;
    }

    /**
     * Returns the first unbalanced delimiter in input order.
     *
     * <p>This differs from {@link #unbalanced(int)}, whose order groups unmatched closers before unclosed openers for
     * public token-tree reporting.
     *
     * @return the lowest unbalanced input index, or {@code -1} when every delimiter is balanced
     */
    public int firstUnbalanced() {
        return this.firstUnbalanced;
    }

    /**
     * Returns an unbalanced delimiter index in reporting order.
     *
     * @param ordinal the reporting-order ordinal
     * @return the original input index
     * @throws IndexOutOfBoundsException if {@code ordinal} is outside the unbalanced sequence
     */
    public int unbalanced(final int ordinal) {
        return this.unbalanced[ordinal];
    }

    /**
     * Materializes the synthetic root tree after an index-only scan.
     *
     * <p>This is separate from {@link #build(TokenInput, int, int, Cancellation)} so matcher calls do not allocate
     * token-tree records. It traverses the indexed significant tokens iteratively and polls after each 1,024 records.
     *
     * @param cancellation the cancellation token polled during materialization
     * @return the immutable root group
     * @throws NullPointerException if {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested at a polling boundary
     */
    @NotNull
    public TokenTree.Group materializeRoot(@NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        final ArrayDeque<GroupBuilder> groups = new ArrayDeque<>();
        groups.push(new GroupBuilder(null, ABSENT));
        final Vocabulary vocabulary = this.tokens.vocabulary();
        int visited = 0;
        for (final int index : this.significant) {
            visited++;
            if ((visited & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final SyntaxKind kind = this.tokens.kind(index);
            if (vocabulary.isOpenBracket(kind.id())) {
                groups.push(new GroupBuilder(pairFor(vocabulary, kind), index));
            } else if (vocabulary.isCloseBracket(kind.id())
                    && this.partner(index) != ABSENT
                    && groups.size() > 1
                    && groups.peek().open == this.partner(index)) {
                final GroupBuilder completed = groups.pop();
                completed.close = index;
                groups.peek().children.add(completed.finish());
            } else {
                groups.peek().children.add(new TokenTree.Leaf(index));
            }
        }
        while (groups.size() > 1) {
            final GroupBuilder unclosed = groups.pop();
            groups.peek().children.add(unclosed.finish());
        }
        return groups.pop().finish();
    }

    /**
     * Reports whether an exclusive fragment end falls between complete token trees beginning at {@code start}.
     *
     * <p>Equal delimiter depths at both boundaries prove that no group opened in the fragment remains open at its end.
     * The selected matcher input is balanced before this query is used, so the constant-time depth comparison is
     * sufficient.
     *
     * @param start the inclusive fragment start
     * @param end the candidate exclusive fragment end
     * @return {@code true} when {@code [start, end)} contains only complete token trees
     * @throws IndexOutOfBoundsException if either boundary is outside {@code [from(), to()]}
     */
    public boolean isTreeBoundary(final int start, final int end) {
        if (start < this.from || start > this.to || end < this.from || end > this.to) {
            throw new IndexOutOfBoundsException(
                    "boundaries outside [" + this.from + ", " + this.to + "]");
        }
        return this.boundaryDepths[start - this.from] == this.boundaryDepths[end - this.from];
    }

    /**
     * Stores one unmatched opener during the index-only scan.
     *
     * @param pair the opener's vocabulary pair
     * @param open the opener's input index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record OpenDelimiter(@NotNull BracketPair pair, int open) {

        /**
         * Validates the delimiter pair.
         *
         * @throws NullPointerException if {@code pair} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private OpenDelimiter {
            Objects.requireNonNull(pair, "pair");
        }
    }

    /**
     * Accumulates children for one group until its closer or the selected range end is reached.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class GroupBuilder {

        /**
         * Stores the pair, or {@code null} for the root.
         */
        @Nullable
        private final BracketPair pair;

        /**
         * Stores the opening index, or {@code -1} for the root.
         */
        private final int open;

        /**
         * Stores the closing index, or {@code -1} while unclosed.
         */
        private int close = ABSENT;

        /**
         * Stores completed direct children in input order.
         */
        @NotNull
        private final List<TokenTree> children = new ArrayList<>();

        /**
         * Starts one mutable group frame.
         *
         * @param pair the delimiter pair, or {@code null} for the root
         * @param open the opening token index, or {@code -1} for the root
         */
        private GroupBuilder(@Nullable final BracketPair pair, final int open) {
            this.pair = pair;
            this.open = open;
        }

        /**
         * Freezes the accumulated frame as an immutable group value.
         *
         * @return the immutable group
         */
        @NotNull
        private TokenTree.Group finish() {
            return new TokenTree.Group(this.pair, this.open, this.close, this.children);
        }
    }
}
