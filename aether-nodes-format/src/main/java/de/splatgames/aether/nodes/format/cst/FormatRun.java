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

package de.splatgames.aether.nodes.format.cst;

import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.comment.CommentMap;
import de.splatgames.aether.nodes.format.comment.PlacedComment;
import de.splatgames.aether.nodes.format.internal.CancellationCadence;
import de.splatgames.aether.nodes.format.internal.CommentMarker;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Owns one iterative post-order formatting walk and its confined context state.
 *
 * <p>Frames carry first and last token offsets upward, avoiding a semantic-range search at every level of a deep tree.
 * Completed red nodes are stored by value equality because independent navigation creates equal cursor objects.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FormatRun implements FormatContext {

    /**
     * Exact exception text for a captured context used after its call.
     */
    @NotNull
    private static final String CLOSED_MESSAGE = "format context used after its formatting call finished";

    /**
     * Input tree whose identity validates every context argument.
     */
    @NotNull
    private final SyntaxTree tree;

    /**
     * Complete lossless input text used by verbatim and whitespace helpers.
     */
    @NotNull
    private final String treeText;

    /**
     * User callback invoked after selected children.
     */
    @NotNull
    private final NodeFormatter formatter;

    /**
     * Immutable settings exposed by the context.
     */
    @NotNull
    private final FormatOptions options;

    /**
     * Complete comment placement map for the input tree.
     */
    @NotNull
    private final CommentMap comments;

    /**
     * Shared bounded cancellation cadence for the node walk and context work.
     */
    @NotNull
    private final CancellationCadence cadence;

    /**
     * Completed documents and semantic ranges keyed by red-node value equality.
     */
    @NotNull
    private final Map<SyntaxNode, Formatted> formatted = new HashMap<>();

    /**
     * Roots of subtrees retained verbatim because they contain an error kind.
     */
    @NotNull
    private final Set<SyntaxNode> errorRegions = new HashSet<>();

    /**
     * Raw blank-line counts memoized by semantic start offset.
     */
    @NotNull
    private final Map<Integer, Integer> blankLinesByStart = new HashMap<>();

    /**
     * Number of disjoint syntax-error regions retained during the walk.
     */
    private int regions;

    /**
     * Semantic range of the first retained region in document order.
     */
    @Nullable
    private TextRange firstRegionRange;

    /**
     * Node currently inside the user callback, or {@code null} outside it.
     */
    @Nullable
    private SyntaxNode currentNode;

    /**
     * Precomputed semantic range of the node currently inside the callback.
     */
    @Nullable
    private TextRange currentRange;

    /**
     * Whether the dynamic extent of this run has ended.
     */
    private boolean closed;

    /**
     * Creates one context around validated per-call objects.
     *
     * @param tree formatted tree
     * @param treeText complete lossless input text
     * @param formatter node callback
     * @param options immutable settings
     * @param comments complete comment placement map
     * @param cadence cancellation cadence already checked before work
     * @throws NullPointerException if an argument is {@code null}
     */
    FormatRun(@NotNull final SyntaxTree tree, @NotNull final String treeText,
              @NotNull final NodeFormatter formatter, @NotNull final FormatOptions options,
              @NotNull final CommentMap comments, @NotNull final CancellationCadence cadence) {
        this.tree = Objects.requireNonNull(tree, "tree");
        this.treeText = Objects.requireNonNull(treeText, "treeText");
        this.formatter = Objects.requireNonNull(formatter, "formatter");
        this.options = Objects.requireNonNull(options, "options");
        this.comments = Objects.requireNonNull(comments, "comments");
        this.cadence = Objects.requireNonNull(cadence, "cadence");
    }

    /**
     * Formats the root and adds its automatic leading and trailing comment documents.
     *
     * @return complete document for the formatted tree
     * @throws NullPointerException if the node formatter returns {@code null}
     */
    @NotNull
    Doc run() {
        try {
            final Doc rootDoc = this.walk();
            final SyntaxNode root = this.tree.root();
            return Docs.concat(this.leadingComments(root), rootDoc, this.trailingComments(root));
        } finally {
            this.currentNode = null;
            this.currentRange = null;
            this.closed = true;
        }
    }

    /**
     * Returns the number of disjoint retained syntax-error regions.
     *
     * @return non-negative region count
     */
    int regionCount() {
        return this.regions;
    }

    /**
     * Returns the first retained region's semantic range.
     *
     * @return first region range, or {@code null} when no region was retained
     */
    @Nullable
    TextRange firstRegionRange() {
        return this.firstRegionRange;
    }

    /**
     * Performs the explicit-stack post-order walk.
     *
     * @return the stored root document without automatic root comments
     * @throws NullPointerException if the node formatter returns {@code null}
     */
    @NotNull
    private Doc walk() {
        final SyntaxNode root = this.tree.root();
        final Deque<Frame> stack = new ArrayDeque<>();
        stack.push(new Frame(root));
        this.cadence.step();
        while (!stack.isEmpty()) {
            final Frame frame = stack.peek();
            if (frame.hasNext()) {
                final SyntaxElement element = frame.next();
                if (element instanceof SyntaxToken token) {
                    this.cadence.step();
                    frame.accept(token.range());
                } else if (element instanceof SyntaxNode child) {
                    this.cadence.step();
                    if (this.options.errorPolicy() == SyntaxErrorPolicy.VERBATIM && child.containsError()) {
                        final TextRange range = child.range();
                        final boolean hasToken = child.firstToken() != null;
                        final Doc document = this.verbatim(range);
                        this.formatted.put(child, new Formatted(document, range));
                        this.errorRegions.add(child);
                        this.regions++;
                        if (this.firstRegionRange == null) {
                            this.firstRegionRange = range;
                        }
                        if (hasToken) {
                            frame.accept(range);
                        }
                    } else {
                        stack.push(new Frame(child));
                    }
                }
                continue;
            }

            final TextRange range = frame.range();
            this.currentNode = frame.node();
            this.currentRange = range;
            final Doc document;
            try {
                final Doc returned = this.formatter.format(frame.node(), this);
                if (returned == null) {
                    throw new NullPointerException("node formatter returned null for " + frame.node());
                }
                document = returned;
            } finally {
                this.currentNode = null;
                this.currentRange = null;
            }
            this.formatted.put(frame.node(), new Formatted(document, range));
            stack.pop();
            if (!stack.isEmpty() && frame.hasToken()) {
                stack.peek().accept(range);
            }
        }
        return Objects.requireNonNull(this.formatted.get(root), "root document").document();
    }

    /**
     * Returns the immutable settings while the call remains active.
     *
     * @return configured options
     * @throws IllegalStateException if the formatting call has finished
     */
    @NotNull
    @Override
    public FormatOptions options() {
        this.ensureOpen();
        return this.options;
    }

    /**
     * Returns the placement map while the call remains active.
     *
     * @return complete comment map
     * @throws IllegalStateException if the formatting call has finished
     */
    @NotNull
    @Override
    public CommentMap comments() {
        this.ensureOpen();
        return this.comments;
    }

    /**
     * Composes a completed node document with new leading and trailing comment documents.
     *
     * @param descendant completed descendant
     * @return document including automatic comments
     */
    @NotNull
    @Override
    public Doc doc(@NotNull final SyntaxNode descendant) {
        final Formatted stored = this.requireFormatted(descendant);
        return Docs.concat(
                this.leadingComments(descendant), stored.document(), this.trailingComments(descendant));
    }

    /**
     * Returns a completed node's stored document without comments.
     *
     * @param descendant completed descendant
     * @return exact stored document
     */
    @NotNull
    @Override
    public Doc docWithoutComments(@NotNull final SyntaxNode descendant) {
        return this.requireFormatted(descendant).document();
    }

    /**
     * Converts exact token text to a literal document.
     *
     * @param token token in the formatted tree
     * @return literal token text
     * @throws NullPointerException if {@code token} is {@code null}
     */
    @NotNull
    @Override
    public Doc token(@NotNull final SyntaxToken token) {
        this.ensureOpen();
        this.requireTree(Objects.requireNonNull(token, "token").tree(), "token");
        return Docs.literalText(token.text());
    }

    /**
     * Finds and converts the first direct token child of a kind.
     *
     * @param parent node whose token is requested
     * @param kind requested token kind
     * @return token text or an empty document
     * @throws NullPointerException if {@code parent} or {@code kind} is {@code null}
     */
    @NotNull
    @Override
    public Doc token(@NotNull final SyntaxNode parent, @NotNull final SyntaxKind kind) {
        this.ensureOpen();
        final SyntaxNode checkedParent = Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(kind, "kind");
        this.requireTree(checkedParent.tree(), "parent");
        final SyntaxToken found = checkedParent.token(kind);
        return found == null ? Docs.empty() : Docs.literalText(found.text());
    }

    /**
     * Converts leading placements for one owner.
     *
     * @param node owner in the formatted tree
     * @return leading-comment document
     */
    @NotNull
    @Override
    public Doc leadingComments(@NotNull final SyntaxNode node) {
        final SyntaxNode checked = this.requireNode(node);
        return CommentDocs.leading(
                this.comments.leading(checked), this.options.maxBlankLines(), this.cadence);
    }

    /**
     * Converts trailing placements for one owner.
     *
     * @param node owner in the formatted tree
     * @return trailing-comment document
     */
    @NotNull
    @Override
    public Doc trailingComments(@NotNull final SyntaxNode node) {
        final SyntaxNode checked = this.requireNode(node);
        return CommentDocs.trailing(
                this.comments.trailing(checked), this.options.maxBlankLines(), this.cadence);
    }

    /**
     * Converts dangling placements for one owner.
     *
     * @param node owner in the formatted tree
     * @return dangling-comment document
     */
    @NotNull
    @Override
    public Doc danglingComments(@NotNull final SyntaxNode node) {
        final SyntaxNode checked = this.requireNode(node);
        return CommentDocs.dangling(
                this.comments.dangling(checked), this.options.maxBlankLines(), this.cadence);
    }

    /**
     * Builds original source text and zero-width markers for contained comments.
     *
     * <p>The root uses the complete lossless tree text, including trivia that precedes its first token. Other nodes use
     * their semantic range.
     *
     * @param node node in the formatted tree
     * @return source-preserving document
     */
    @NotNull
    @Override
    public Doc verbatim(@NotNull final SyntaxNode node) {
        final SyntaxNode checked = this.requireNode(node);
        final TextRange range = checked.parent() == null
                ? TextRange.of(0, this.treeText.length()) : this.rangeOf(checked);
        return this.verbatim(range);
    }

    /**
     * Builds a source-preserving document from an already known semantic range.
     *
     * @param range precomputed semantic range
     * @return literal text followed by markers for every contained comment
     */
    @NotNull
    private Doc verbatim(@NotNull final TextRange range) {
        final List<PlacedComment> all = this.comments.all();
        final ArrayList<Doc> parts = new ArrayList<>();
        parts.add(Docs.literalText(this.treeText.substring(range.start(), range.end())));
        for (int index = this.firstCommentAtOrAfter(all, range.start()); index < all.size(); index++) {
            this.cadence.step();
            final PlacedComment comment = all.get(index);
            final TextRange commentRange = comment.range();
            if (commentRange.start() >= range.end()) {
                break;
            }
            if (commentRange.end() <= range.end()) {
                parts.add(Docs.annotated(new CommentMarker(comment), Docs.empty()));
            }
        }
        return parts.size() == 1 ? parts.getFirst() : Docs.concat(parts);
    }

    /**
     * Finds the first comment whose range can lie within a requested semantic range.
     *
     * <p>Comment placements are ordered by source start, so searching avoids re-reading unrelated comments for each
     * verbatim region.
     *
     * @param comments source-ordered comment placements
     * @param start inclusive semantic-range start
     * @return first placement index with a start at or after {@code start}
     */
    private int firstCommentAtOrAfter(@NotNull final List<PlacedComment> comments, final int start) {
        int low = 0;
        int high = comments.size();
        while (low < high) {
            final int middle = (low + high) >>> 1;
            if (comments.get(middle).range().start() < start) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    /**
     * Returns the capped raw blank-line count before a node.
     *
     * @param node node in the formatted tree
     * @return value in {@code [0, options.maxBlankLines()]}
     */
    @Override
    public @Range(from = 0, to = 100) int blankLinesBefore(@NotNull final SyntaxNode node) {
        final SyntaxNode checked = this.requireNode(node);
        final List<PlacedComment> leading = this.comments.leading(checked);
        final int raw;
        if (!leading.isEmpty()) {
            raw = leading.getFirst().blankLinesBefore();
        } else {
            final int start = this.startOf(checked);
            final Integer memoized = this.blankLinesByStart.get(start);
            if (memoized == null) {
                raw = this.scanBlankLinesBefore(start);
                this.blankLinesByStart.put(start, raw);
            } else {
                raw = memoized;
            }
        }
        return Math.min(raw, this.options.maxBlankLines());
    }

    /**
     * Creates one line plus the preserved blank-line count.
     *
     * @param node node in the formatted tree
     * @return hard-line separator document
     */
    @NotNull
    @Override
    public Doc separatorBefore(@NotNull final SyntaxNode node) {
        final int blankLines = this.blankLinesBefore(node);
        final Doc[] lines = new Doc[blankLines + 1];
        java.util.Arrays.fill(lines, Docs.hardLine());
        return Docs.concat(lines);
    }

    /**
     * Returns one known semantic range without re-walking completed or current nodes.
     *
     * @param node validated node
     * @return semantic range
     */
    @NotNull
    private TextRange rangeOf(@NotNull final SyntaxNode node) {
        final Formatted stored = this.formatted.get(node);
        if (stored != null) {
            return stored.range();
        }
        if (node.equals(this.currentNode)) {
            return Objects.requireNonNull(this.currentRange, "currentRange");
        }
        return node.range();
    }

    /**
     * Returns a known semantic start for blank-line scanning.
     *
     * @param node validated node
     * @return UTF-16 semantic start
     */
    private int startOf(@NotNull final SyntaxNode node) {
        return this.rangeOf(node).start();
    }

    /**
     * Scans spaces, tabs and physical terminators immediately before one offset.
     *
     * @param start exclusive scan start
     * @return raw whitespace-only line count
     */
    private int scanBlankLinesBefore(final int start) {
        int index = start;
        int terminators = 0;
        while (index > 0) {
            this.cadence.step();
            final char unit = this.treeText.charAt(index - 1);
            if (unit == ' ' || unit == '\t') {
                index--;
            } else if (unit == '\n') {
                if (index >= 2 && this.treeText.charAt(index - 2) == '\r') {
                    this.cadence.step();
                    index -= 2;
                } else {
                    index--;
                }
                terminators++;
            } else if (unit == '\r') {
                index--;
                terminators++;
            } else {
                break;
            }
        }
        return index == 0 ? terminators : Math.max(0, terminators - 1);
    }

    /**
     * Returns a completed document or explains why none exists.
     *
     * @param node requested node
     * @return stored document and range
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalArgumentException if the node belongs to another tree
     * @throws IllegalStateException if the run ended or the node was bypassed or not reached
     */
    @NotNull
    private Formatted requireFormatted(@NotNull final SyntaxNode node) {
        final SyntaxNode checked = this.requireNode(node);
        final Formatted stored = this.formatted.get(checked);
        if (stored != null) {
            return stored;
        }
        SyntaxNode ancestor = checked.parent();
        while (ancestor != null) {
            this.cadence.step();
            if (this.errorRegions.contains(ancestor)) {
                throw new IllegalStateException(
                        "node lies inside a region kept verbatim because it contains syntax errors: " + ancestor);
            }
            ancestor = ancestor.parent();
        }
        throw new IllegalStateException("node has not been formatted yet: " + checked);
    }

    /**
     * Validates context lifetime, nullness and tree identity for a node.
     *
     * @param node node to validate
     * @return the same node
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @NotNull
    private SyntaxNode requireNode(@NotNull final SyntaxNode node) {
        this.ensureOpen();
        final SyntaxNode checked = Objects.requireNonNull(node, "node");
        this.requireTree(checked.tree(), "node");
        return checked;
    }

    /**
     * Rejects a syntax element from another tree by identity.
     *
     * @param candidate candidate owning tree
     * @param argument argument name used in the failure
     * @throws IllegalArgumentException if the candidate is not the formatted tree
     */
    @SuppressWarnings("ReferenceEquality")
    private void requireTree(@NotNull final SyntaxTree candidate, @NotNull final String argument) {
        if (candidate != this.tree) {
            throw new IllegalArgumentException(argument + " belongs to another syntax tree");
        }
    }

    /**
     * Rejects every operation after the run's dynamic extent.
     *
     * @throws IllegalStateException if the formatting call has finished
     */
    private void ensureOpen() {
        if (this.closed) {
            throw new IllegalStateException(CLOSED_MESSAGE);
        }
    }

    /**
     * Stores one completed node document and its precomputed semantic range.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Formatted {

        /**
         * Completed node document excluding automatic leading and trailing comments.
         */
        @NotNull
        private final Doc document;

        /**
         * Semantic range obtained during the single post-order walk.
         */
        @NotNull
        private final TextRange range;

        /**
         * Captures one completed node.
         *
         * @param document completed node document
         * @param range semantic range
         * @throws NullPointerException if {@code document} or {@code range} is {@code null}
         */
        Formatted(@NotNull final Doc document, @NotNull final TextRange range) {
            this.document = Objects.requireNonNull(document, "document");
            this.range = Objects.requireNonNull(range, "range");
        }

        /**
         * Returns the completed node document.
         *
         * @return stored document
         */
        @NotNull
        Doc document() {
            return this.document;
        }

        /**
         * Returns the precomputed semantic range.
         *
         * @return stored range
         */
        @NotNull
        TextRange range() {
            return this.range;
        }
    }

    /**
     * Tracks one node's next child and semantic token endpoints on the explicit stack.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {

        /**
         * Node represented by this stack entry.
         */
        @NotNull
        private final SyntaxNode node;

        /**
         * Next direct element index to visit.
         */
        private int nextElementIndex;

        /**
         * First descendant token start, or {@code -1} before any token.
         */
        private int firstTokenStart = -1;

        /**
         * Last descendant token end, or {@code -1} before any token.
         */
        private int lastTokenEnd = -1;

        /**
         * Starts one unvisited node frame.
         *
         * @param node node to visit
         * @throws NullPointerException if {@code node} is {@code null}
         */
        Frame(@NotNull final SyntaxNode node) {
            this.node = Objects.requireNonNull(node, "node");
        }

        /**
         * Reports whether a direct element remains.
         *
         * @return {@code true} before all direct elements are visited
         */
        boolean hasNext() {
            return this.nextElementIndex < this.node.elementCount();
        }

        /**
         * Returns and advances past the next direct element.
         *
         * @return next node or token cursor
         */
        @NotNull
        SyntaxElement next() {
            final SyntaxElement element = this.node.element(this.nextElementIndex);
            this.nextElementIndex++;
            return element;
        }

        /**
         * Extends token endpoints with one child semantic range.
         *
         * @param range token-bearing child range
         */
        void accept(@NotNull final TextRange range) {
            if (this.firstTokenStart < 0) {
                this.firstTokenStart = range.start();
            }
            this.lastTokenEnd = range.end();
        }

        /**
         * Reports whether this subtree contains at least one token.
         *
         * @return {@code true} after one token-bearing child was accepted
         */
        boolean hasToken() {
            return this.firstTokenStart >= 0;
        }

        /**
         * Returns the semantic range accumulated without a descendant search.
         *
         * @return first-to-last token range or an empty full-range start
         */
        @NotNull
        TextRange range() {
            if (this.hasToken()) {
                return TextRange.of(this.firstTokenStart, this.lastTokenEnd);
            }
            return TextRange.empty(this.node.fullRange().start());
        }

        /**
         * Returns the represented node.
         *
         * @return stack-frame node
         */
        @NotNull
        SyntaxNode node() {
            return this.node;
        }
    }
}
