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

package de.splatgames.aether.nodes.format.comment;

import de.splatgames.aether.nodes.format.internal.CancellationCadence;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Places comments during one iterative document-order syntax walk.
 *
 * <p>The walk derives each gap's enclosing node from open node frames rather than repeatedly asking red nodes for their
 * semantic ranges. Lazy nearest-node tables keep neighbour lookup linear even for nodes with many direct tokens.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PlacementWalk {

    /**
     * Prevents instantiation of the traversal container.
     *
     * @throws AssertionError always
     */
    private PlacementWalk() {
        throw new AssertionError("no instances");
    }

    /**
     * Walks one map root and applies the user rule in comment document order.
     *
     * @param root the subtree root
     * @param commentKinds the comment-kind membership set
     * @param rule the placement callback
     * @param text the complete owning tree text
     * @param cadence the already-started cancellation cadence
     * @return mutable build storage owned by the caller
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Result walk(@NotNull final SyntaxNode root, @NotNull final KindSet commentKinds,
                       @NotNull final CommentRule rule, @NotNull final String text,
                       @NotNull final CancellationCadence cadence) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(commentKinds, "commentKinds");
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(cadence, "cadence");

        final Result result = new Result();
        final ArrayList<Frame> stack = new ArrayList<>();
        final Frame rootFrame = new Frame(root, -1, 0);
        cadence.step();
        stack.add(rootFrame);
        SyntaxToken previous = null;
        int tokensVisited = 0;

        while (!stack.isEmpty()) {
            final Frame frame = stack.getLast();
            if (frame.nextChild >= frame.node.elementCount()) {
                cadence.step();
                stack.removeLast();
                if (!stack.isEmpty() && frame.openedAt < tokensVisited) {
                    stack.getLast().lastTokenChild = frame.indexInParent;
                }
                continue;
            }

            final int childIndex = frame.nextChild++;
            final SyntaxElement element = frame.node.element(childIndex);
            if (element instanceof SyntaxNode node) {
                cadence.step();
                stack.add(new Frame(node, childIndex, tokensVisited));
                continue;
            }

            final SyntaxToken token = (SyntaxToken) element;
            cadence.step();
            final int enclosingIndex = findEnclosingFrame(stack, tokensVisited, cadence);
            final Frame enclosing = stack.get(enclosingIndex);
            final int currentChild = enclosingIndex == stack.size() - 1
                    ? childIndex : stack.get(enclosingIndex + 1).indexInParent;

            if (previous != null) {
                placeTrivia(previous.trailingTrivia(), previous.range().end(), enclosing, enclosing.lastTokenChild,
                        true, root, commentKinds, rule, text, cadence, result);
            }
            placeTrivia(token.leadingTrivia(), token.fullRange().start(), enclosing, currentChild, false,
                    root, commentKinds, rule, text, cadence, result);

            frame.lastTokenChild = childIndex;
            previous = token;
            tokensVisited++;
        }

        if (previous != null) {
            placeTrivia(previous.trailingTrivia(), previous.range().end(), rootFrame, rootFrame.lastTokenChild, true,
                    root, commentKinds, rule, text, cadence, result);
        }
        return result;
    }

    /**
     * Finds the deepest open frame entered before the preceding token was visited.
     *
     * @param stack the root-to-current open node path
     * @param tokensVisited the number of preceding tokens
     * @param cadence the shared cancellation cadence
     * @return the enclosing frame index, with zero used before the first token
     */
    private static int findEnclosingFrame(@NotNull final List<Frame> stack, final int tokensVisited,
                                          @NotNull final CancellationCadence cadence) {
        if (tokensVisited == 0) {
            return 0;
        }
        for (int index = stack.size() - 1; index >= 0; index--) {
            cadence.step();
            if (stack.get(index).openedAt < tokensVisited) {
                return index;
            }
        }
        throw new AssertionError("root frame does not enclose the preceding token");
    }

    /**
     * Inspects one trivia side and places each matching comment.
     *
     * @param pieces trivia pieces in source order
     * @param start the absolute start of the first trivia piece
     * @param enclosing the gap's enclosing frame
     * @param tokenChild the direct child containing the adjacent token
     * @param trailing whether these pieces trail the preceding token
     * @param root the map root used to validate overrides
     * @param commentKinds the accepted comment kinds
     * @param rule the placement callback
     * @param text the complete tree text
     * @param cadence the shared cancellation cadence
     * @param result the mutable build storage
     */
    private static void placeTrivia(@NotNull final List<SyntaxTrivia> pieces, final int start,
                                    @NotNull final Frame enclosing, final int tokenChild, final boolean trailing,
                                    @NotNull final SyntaxNode root,
                                    @NotNull final KindSet commentKinds, @NotNull final CommentRule rule,
                                    @NotNull final String text, @NotNull final CancellationCadence cadence,
                                    @NotNull final Result result) {
        final SyntaxNode preceding = trailing
                ? enclosing.nodeAtOrBefore(tokenChild, cadence)
                : enclosing.nodeAtOrBefore(tokenChild - 1, cadence);
        final SyntaxNode following = trailing
                ? enclosing.nodeAtOrAfter(tokenChild + 1, cadence)
                : enclosing.nodeAtOrAfter(tokenChild, cadence);
        final KindRegistry registry = root.kind().registry();
        int offset = start;
        for (final SyntaxTrivia trivia : pieces) {
            final TextRange range = TextRange.of(offset, Math.addExact(offset, trivia.text().length()));
            offset = range.end();
            cadence.step();
            if (trivia.kind().registry() != registry || !commentKinds.containsId(trivia.kind().id())) {
                continue;
            }
            place(trivia, range, enclosing.node, preceding, following, root, rule, text, cadence, result);
        }
    }

    /**
     * Invokes the placement rule, validates its owner and records one immutable placement.
     *
     * @param trivia the matching comment
     * @param range the matching comment's absolute range
     * @param enclosing the gap's enclosing node
     * @param preceding the preceding direct child node, or {@code null}
     * @param following the following direct child node, or {@code null}
     * @param root the map root
     * @param rule the placement callback
     * @param text the complete tree text
     * @param cadence the shared cancellation cadence
     * @param result the mutable build storage
     * @throws IllegalArgumentException if the rule chooses an owner from another tree or outside the map root
     */
    @SuppressWarnings("ReferenceEquality")
    private static void place(@NotNull final SyntaxTrivia trivia, @NotNull final TextRange range,
                              @NotNull final SyntaxNode enclosing, @Nullable final SyntaxNode preceding,
                              @Nullable final SyntaxNode following,
                              @NotNull final SyntaxNode root, @NotNull final CommentRule rule,
                              @NotNull final String text, @NotNull final CancellationCadence cadence,
                              @NotNull final Result result) {
        final CommentLayout.Facts facts = CommentLayout.facts(text, range, cadence);
        final PlacementContext context = new PlacementContext(
                trivia, enclosing, preceding, following, facts.lineBreakBefore(), facts.lineBreakAfter());
        final CommentDecision standard = context.defaultDecision();
        final CommentDecision override = rule.place(context);
        final CommentDecision decision = override == null ? standard : override;
        final SyntaxNode owner = decision.owner();
        if (owner.tree() != root.tree()) {
            throw new IllegalArgumentException(
                    "comment rule placed " + trivia + " on a node of another syntax tree: " + owner);
        }
        if (!decision.equals(standard) && root.parent() != null && !owner.equals(root)
                && !hasAncestor(owner, root, cadence)) {
            throw new IllegalArgumentException(
                    "comment rule placed " + trivia + " outside the map's root " + root + ": " + owner);
        }
        final PlacedComment placed = new PlacedComment(
                trivia, decision.placement(), owner, range, facts.lineBreakBefore(), facts.lineBreakAfter(),
                facts.blankLinesBefore(), facts.blankLinesAfter());
        result.add(placed);
    }

    /**
     * Checks subtree membership through the owner's iterative ancestor view.
     *
     * @param owner the candidate owner
     * @param root the required ancestor
     * @param cadence the shared cancellation cadence
     * @return {@code true} when {@code root} occurs among the owner's ancestors
     */
    private static boolean hasAncestor(@NotNull final SyntaxNode owner, @NotNull final SyntaxNode root,
                                       @NotNull final CancellationCadence cadence) {
        for (final SyntaxNode ancestor : owner.ancestors()) {
            cadence.step();
            if (ancestor.equals(root)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Holds one open node and lazily indexes its direct node children.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {

        /**
         * Positioned node represented by the frame.
         */
        @NotNull
        private final SyntaxNode node;

        /**
         * Direct index in the parent frame, or {@code -1} for the root.
         */
        private final int indexInParent;

        /**
         * Token count observed when the node was entered.
         */
        private final int openedAt;

        /**
         * Next direct child index to visit.
         */
        private int nextChild;

        /**
         * Most recent direct child containing a visited token.
         */
        private int lastTokenChild = -1;

        /**
         * Nearest node child at or before each index, built on first lookup.
         */
        @Nullable
        private int[] nearestNodeAtOrBefore;

        /**
         * Nearest node child at or after each index, built on first lookup.
         */
        @Nullable
        private int[] nearestNodeAtOrAfter;

        /**
         * Creates one unopened frame.
         *
         * @param node the positioned node
         * @param indexInParent its direct index in the parent frame
         * @param openedAt the token count at entry
         * @throws NullPointerException if {@code node} is {@code null}
         */
        Frame(@NotNull final SyntaxNode node, final int indexInParent, final int openedAt) {
            this.node = Objects.requireNonNull(node, "node");
            this.indexInParent = indexInParent;
            this.openedAt = openedAt;
        }

        /**
         * Returns the nearest direct node child at or before an index.
         *
         * @param index the inclusive upper child index
         * @param cadence the shared cancellation cadence
         * @return the positioned node, or {@code null} when none exists
         */
        @Nullable
        SyntaxNode nodeAtOrBefore(final int index, @NotNull final CancellationCadence cadence) {
            if (index < 0 || this.node.elementCount() == 0) {
                return null;
            }
            this.ensureNeighbours(cadence);
            final int bounded = Math.min(index, this.node.elementCount() - 1);
            final int found = Objects.requireNonNull(this.nearestNodeAtOrBefore)[bounded];
            return found < 0 ? null : (SyntaxNode) this.node.element(found);
        }

        /**
         * Returns the nearest direct node child at or after an index.
         *
         * @param index the inclusive lower child index
         * @param cadence the shared cancellation cadence
         * @return the positioned node, or {@code null} when none exists
         */
        @Nullable
        SyntaxNode nodeAtOrAfter(final int index, @NotNull final CancellationCadence cadence) {
            if (index >= this.node.elementCount() || this.node.elementCount() == 0) {
                return null;
            }
            this.ensureNeighbours(cadence);
            final int bounded = Math.max(0, index);
            final int found = Objects.requireNonNull(this.nearestNodeAtOrAfter)[bounded];
            return found < 0 ? null : (SyntaxNode) this.node.element(found);
        }

        /**
         * Builds both nearest-node tables once in linear time.
         *
         * @param cadence the shared cancellation cadence
         */
        private void ensureNeighbours(@NotNull final CancellationCadence cadence) {
            if (this.nearestNodeAtOrBefore != null) {
                return;
            }
            final int count = this.node.elementCount();
            final int[] before = new int[count];
            final int[] after = new int[count];
            int nearest = -1;
            for (int index = 0; index < count; index++) {
                cadence.step();
                if (this.node.green().child(index) instanceof GreenNode) {
                    nearest = index;
                }
                before[index] = nearest;
            }
            nearest = -1;
            for (int index = count - 1; index >= 0; index--) {
                cadence.step();
                if (this.node.green().child(index) instanceof GreenNode) {
                    nearest = index;
                }
                after[index] = nearest;
            }
            this.nearestNodeAtOrBefore = before;
            this.nearestNodeAtOrAfter = after;
        }
    }

    /**
     * Accumulates document-order placements and owner buckets without exposing map iteration as output order.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Result {

        /**
         * All placements in document order.
         */
        @NotNull
        private final ArrayList<PlacedComment> all = new ArrayList<>();

        /**
         * Mutable placement buckets keyed by red value equality.
         */
        @NotNull
        private final HashMap<SyntaxNode, Bucket> byOwner = new HashMap<>();

        /**
         * Creates empty traversal storage.
         */
        Result() {
        }

        /**
         * Records one placement in both lookup forms.
         *
         * @param comment the newly placed comment
         */
        void add(@NotNull final PlacedComment comment) {
            this.all.add(comment);
            this.byOwner.computeIfAbsent(comment.owner(), _ -> new Bucket()).add(comment);
        }

        /**
         * Returns the mutable document-order list for one-time freezing.
         *
         * @return all placements
         */
        @NotNull
        List<PlacedComment> all() {
            return this.all;
        }

        /**
         * Returns mutable owner buckets for one-time freezing.
         *
         * @return lookup-only owner map
         */
        @NotNull
        Map<SyntaxNode, Bucket> byOwner() {
            return this.byOwner;
        }
    }

    /**
     * Accumulates one owner's three placement lists during the walk.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Bucket {

        /**
         * Leading comments in document order.
         */
        @NotNull
        private final ArrayList<PlacedComment> leading = new ArrayList<>();

        /**
         * Trailing comments in document order.
         */
        @NotNull
        private final ArrayList<PlacedComment> trailing = new ArrayList<>();

        /**
         * Dangling comments in document order.
         */
        @NotNull
        private final ArrayList<PlacedComment> dangling = new ArrayList<>();

        /**
         * Creates an empty owner bucket.
         */
        Bucket() {
        }

        /**
         * Adds a comment to exactly one placement list.
         *
         * @param comment the placement to store
         */
        void add(@NotNull final PlacedComment comment) {
            switch (comment.placement()) {
                case LEADING -> this.leading.add(comment);
                case TRAILING -> this.trailing.add(comment);
                case DANGLING -> this.dangling.add(comment);
            }
        }

        /**
         * Returns mutable leading placements for one-time freezing.
         *
         * @return leading comments
         */
        @NotNull
        List<PlacedComment> leading() {
            return this.leading;
        }

        /**
         * Returns mutable trailing placements for one-time freezing.
         *
         * @return trailing comments
         */
        @NotNull
        List<PlacedComment> trailing() {
            return this.trailing;
        }

        /**
         * Returns mutable dangling placements for one-time freezing.
         *
         * @return dangling comments
         */
        @NotNull
        List<PlacedComment> dangling() {
            return this.dangling;
        }
    }
}
