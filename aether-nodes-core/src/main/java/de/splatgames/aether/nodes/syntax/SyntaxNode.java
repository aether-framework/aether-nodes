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

package de.splatgames.aether.nodes.syntax;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.tree.TreeVisitor;
import de.splatgames.aether.nodes.tree.Traversal;
import de.splatgames.aether.nodes.tree.WalkEvent;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Represents one positioned node cursor in a lossless syntax tree.
 *
 * <h2>Navigation</h2>
 * Direct child methods create fresh cursors in document order. Node-only methods skip token children, while token
 * searches named {@code firstToken} and {@code lastToken} inspect the complete descendant subtree. Lazy traversals are
 * re-iterable and use explicit heap stacks, so syntax depth does not consume the call stack.
 *
 * <h2>Text and positions</h2>
 * The complete range includes all descendant token trivia. The semantic range begins at the first descendant token's
 * token text and ends after the last descendant token's token text. A token-less node has an empty semantic range at
 * its complete start. {@link #text()} and {@link #fullText()} traverse their subtrees iteratively and do not cache
 * text.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Returned iterators are confined to the thread consuming each iterator.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxTree
 * @see SyntaxToken
 * @see SyntaxTraversal
 */
@Debug.Renderer(text = "toString()", childrenArray = "elements().toArray()", hasChildren = "elementCount() > 0")
public final class SyntaxNode implements SyntaxElement {

    /**
     * Tree whose identity defines the cursor's revision.
     */
    @NotNull
    private final SyntaxTree tree;

    /**
     * Immediate containing node, or {@code null} only for the root.
     */
    @Nullable
    private final SyntaxNode parent;

    /**
     * Position-independent node value.
     */
    @NotNull
    private final GreenNode green;

    /**
     * Absolute start of complete text, including trivia.
     */
    private final int offset;

    /**
     * Green child index in the parent, or {@code -1} for the root.
     */
    private final int index;

    /**
     * Number of ancestors, derived once from the parent so that hashing stays constant-time.
     */
    private final int depth;

    /**
     * Creates one cursor whose position has already been derived from its parent.
     *
     * @param tree the owning tree
     * @param parent the immediate parent, or {@code null} for the root
     * @param green the position-independent node
     * @param offset the absolute full start
     * @param index the child index, or {@code -1} for the root
     * @throws NullPointerException if {@code tree} or {@code green} is {@code null}
     */
    SyntaxNode(@NotNull final SyntaxTree tree, @Nullable final SyntaxNode parent,
               @NotNull final GreenNode green, final int offset, final int index) {
        this.tree = Objects.requireNonNull(tree, "tree");
        this.parent = parent;
        this.green = Objects.requireNonNull(green, "green");
        this.offset = offset;
        this.index = index;
        this.depth = parent == null ? 0 : parent.depth + 1;
    }

    /**
     * Returns how many ancestors this cursor has, zero for the root.
     *
     * <p>Two empty elements at one offset differ only in their ancestors, which is why equality walks the parent
     * chain for them. The depth distinguishes them in constant time, so a hash of such elements does not degenerate
     * to one value for a whole chain.
     *
     * @return the number of ancestors
     */
    @Contract(pure = true)
    int depth() {
        return this.depth;
    }

    /**
     * Returns the registered node category.
     *
     * @return the node kind
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public SyntaxKind kind() {
        return this.green.kind();
    }

    /**
     * Returns the position-independent node represented by the cursor.
     *
     * @return the green node
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public GreenNode green() {
        return this.green;
    }

    /**
     * Returns the owning tree whose identity participates in cursor equality.
     *
     * @return the owning tree
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public SyntaxTree tree() {
        return this.tree;
    }

    /**
     * Returns the immediate containing node.
     *
     * @return the parent, or {@code null} exactly for the root
     */
    @Nullable
    @Override
    @Contract(pure = true)
    public SyntaxNode parent() {
        return this.parent;
    }

    /**
     * Returns the green child index within the parent.
     *
     * @return the non-negative child index, or {@code -1} for the root
     */
    @Override
    @Contract(pure = true)
    public @Range(from = -1, to = Integer.MAX_VALUE) int indexInParent() {
        return this.index;
    }

    /**
     * Returns the semantic range with first leading and last trailing trivia excluded.
     *
     * @return the semantic half-open UTF-16 range
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public TextRange range() {
        return RedElements.range(this);
    }

    /**
     * Returns the complete range including every descendant token's trivia.
     *
     * @return the complete half-open UTF-16 range
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public TextRange fullRange() {
        return RedElements.fullRange(this);
    }

    /**
     * Returns the semantic range paired with the attached source unit.
     *
     * @return the semantic source span
     * @throws IllegalStateException if the tree is detached
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public Span span() {
        return RedElements.span(this);
    }

    /**
     * Returns the complete range paired with the attached source unit.
     *
     * @return the complete source span
     * @throws IllegalStateException if the tree is detached
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public Span fullSpan() {
        return RedElements.fullSpan(this);
    }

    /**
     * Materializes semantic text with boundary trivia excluded.
     *
     * <p>The operation iteratively walks descendant tokens and their navigation paths. It is linear in traversed
     * subtree elements plus returned UTF-16 length, so zero-width tokens still require traversal. The result is not
     * cached.
     *
     * <p>On the root of a parsed tree the first token is the first significant token, or the end-of-input token
     * when the
     * input holds only trivia. The root's text therefore omits every trivia piece before that token, and is empty
     * for an
     * input of whitespace and comments only. The lossless contents of the file are {@link #fullText()} of the root or
     * {@link SyntaxTree#text()}.
     *
     * @return the semantic text
     * @see SyntaxTree#text()
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String text() {
        return RedElements.text(this);
    }

    /**
     * Materializes complete subtree text including every trivia piece.
     *
     * <p>The operation iteratively visits every green node, token and trivia piece. It is linear in those subtree
     * elements plus returned UTF-16 length, so zero-width elements still require traversal. The result is not cached.
     *
     * @return the complete lossless subtree text
     */
    @NotNull
    @Contract(pure = true)
    public String fullText() {
        return this.green.text();
    }

    /**
     * Compares semantic text code unit by code unit without creating a concatenated string.
     *
     * @param expected the exact expected UTF-16 sequence
     * @return {@code true} when content and length match exactly
     * @throws NullPointerException if {@code expected} is {@code null}
     */
    @Contract(pure = true)
    public boolean textEquals(@NotNull final CharSequence expected) {
        return RedElements.textEquals(this, Objects.requireNonNull(expected, "expected"));
    }

    /**
     * Reports whether the own kind or any descendant kind is an error kind.
     *
     * @return {@code true} when the green subtree contains an error
     */
    @Override
    @Contract(pure = true)
    public boolean containsError() {
        return this.green.containsError();
    }

    /**
     * Returns the number of direct green children without allocating cursors.
     *
     * @return the non-negative direct element count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int elementCount() {
        return this.green.childCount();
    }

    /**
     * Creates a positioned cursor for one direct child.
     *
     * @param index the zero-based direct child index
     * @return a fresh cursor carrying the exact child offset
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, elementCount())}
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxElement element(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        Objects.checkIndex(index, this.elementCount());
        final GreenElement child = this.green.child(index);
        final int childOffset = Math.addExact(this.offset, this.green.childOffset(index));
        return RedElements.create(this.tree, this, child, childOffset, index);
    }

    /**
     * Returns a fresh stateless random-access view over direct node and token cursors.
     *
     * <p>The view is unmodifiable and thread-safe. Each {@link List#get(int)} creates a cursor and performs one green
     * child-offset lookup; no cursor is cached.
     *
     * @return a new unmodifiable direct-element view in document order
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxElement> elements() {
        return new ElementListView(this);
    }

    /**
     * Materializes direct node children in document order.
     *
     * @return a new unmodifiable list that excludes token children
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxNode> children() {
        final List<SyntaxNode> result = new ArrayList<>();
        for (int index = 0; index < this.elementCount(); index++) {
            final SyntaxElement element = this.element(index);
            if (element instanceof SyntaxNode node) {
                result.add(node);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Materializes direct token children in document order.
     *
     * @return a new unmodifiable list that excludes node children
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxToken> tokens() {
        final List<SyntaxToken> result = new ArrayList<>();
        for (int index = 0; index < this.elementCount(); index++) {
            final SyntaxElement element = this.element(index);
            if (element instanceof SyntaxToken token) {
                result.add(token);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Returns the first direct node child, skipping tokens.
     *
     * @return the first node child, or {@code null} when none exists
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxNode firstChild() {
        for (int index = 0; index < this.elementCount(); index++) {
            final SyntaxElement element = this.element(index);
            if (element instanceof SyntaxNode node) {
                return node;
            }
        }
        return null;
    }

    /**
     * Returns the last direct node child, skipping tokens.
     *
     * @return the last node child, or {@code null} when none exists
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxNode lastChild() {
        for (int index = this.elementCount() - 1; index >= 0; index--) {
            final SyntaxElement element = this.element(index);
            if (element instanceof SyntaxNode node) {
                return node;
            }
        }
        return null;
    }

    /**
     * Returns the first direct node child with an equal kind identity.
     *
     * @param kind the requested node kind
     * @return the first matching node, or {@code null} when none matches
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxNode child(@NotNull final SyntaxKind kind) {
        Objects.requireNonNull(kind, "kind");
        for (int index = 0; index < this.elementCount(); index++) {
            final SyntaxElement element = this.element(index);
            if (element instanceof SyntaxNode node && node.kind().equals(kind)) {
                return node;
            }
        }
        return null;
    }

    /**
     * Returns the first direct node child contained in a kind set.
     *
     * <p>A set from another registry simply matches none of the node's kinds.
     *
     * @param kinds the accepted node kinds
     * @return the first matching node, or {@code null} when none matches
     * @throws NullPointerException if {@code kinds} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxNode child(@NotNull final KindSet kinds) {
        Objects.requireNonNull(kinds, "kinds");
        for (int index = 0; index < this.elementCount(); index++) {
            final SyntaxElement element = this.element(index);
            if (element instanceof SyntaxNode node && kinds.registry().equals(node.kind().registry())
                    && kinds.contains(node.kind())) {
                return node;
            }
        }
        return null;
    }

    /**
     * Materializes every direct node child with an equal kind identity.
     *
     * @param kind the requested node kind
     * @return a new unmodifiable matching list in document order
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public @Unmodifiable List<SyntaxNode> children(@NotNull final SyntaxKind kind) {
        Objects.requireNonNull(kind, "kind");
        final List<SyntaxNode> result = new ArrayList<>();
        for (int index = 0; index < this.elementCount(); index++) {
            final SyntaxElement element = this.element(index);
            if (element instanceof SyntaxNode node && node.kind().equals(kind)) {
                result.add(node);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Returns the first direct token child with an equal kind identity.
     *
     * @param kind the requested token kind
     * @return the first matching token, or {@code null} when none matches
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken token(@NotNull final SyntaxKind kind) {
        Objects.requireNonNull(kind, "kind");
        for (int index = 0; index < this.elementCount(); index++) {
            final SyntaxElement element = this.element(index);
            if (element instanceof SyntaxToken token && token.kind().equals(kind)) {
                return token;
            }
        }
        return null;
    }

    /**
     * Returns the first direct token child contained in a kind set.
     *
     * <p>A set from another registry simply matches none of the node's kinds.
     *
     * @param kinds the accepted token kinds
     * @return the first matching token, or {@code null} when none matches
     * @throws NullPointerException if {@code kinds} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken token(@NotNull final KindSet kinds) {
        Objects.requireNonNull(kinds, "kinds");
        for (int index = 0; index < this.elementCount(); index++) {
            final SyntaxElement element = this.element(index);
            if (element instanceof SyntaxToken token && kinds.registry().equals(token.kind().registry())
                    && kinds.contains(token.kind())) {
                return token;
            }
        }
        return null;
    }

    /**
     * Returns the first descendant token in document order, including zero-width tokens.
     *
     * @return the first descendant token, or {@code null} for a token-less subtree
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken firstToken() {
        return RedElements.firstToken(this);
    }

    /**
     * Returns the last descendant token in document order, including zero-width tokens.
     *
     * @return the last descendant token, or {@code null} for a token-less subtree
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken lastToken() {
        return RedElements.lastToken(this);
    }

    /**
     * Returns the next direct node sibling, skipping intervening token siblings.
     *
     * @return the next node sibling, or {@code null} at the end and for the root
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxNode nextSibling() {
        final SyntaxNode container = this.parent;
        if (container == null) {
            return null;
        }
        for (int target = this.index + 1; target < container.elementCount(); target++) {
            final SyntaxElement candidate = container.element(target);
            if (candidate instanceof SyntaxNode node) {
                return node;
            }
        }
        return null;
    }

    /**
     * Returns the previous direct node sibling, skipping intervening token siblings.
     *
     * @return the previous node sibling, or {@code null} at the beginning and for the root
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxNode previousSibling() {
        final SyntaxNode container = this.parent;
        if (container == null) {
            return null;
        }
        for (int target = this.index - 1; target >= 0; target--) {
            final SyntaxElement candidate = container.element(target);
            if (candidate instanceof SyntaxNode node) {
                return node;
            }
        }
        return null;
    }

    /**
     * Returns a lazy strict node-preorder sequence excluding the receiver.
     *
     * <p>The iterable is re-iterable and iterative. Use
     * {@code SyntaxTraversal.nodes().withCancellation(cancellation).descendants(node)} when cancellation is required.
     *
     * @return a new iterable over descendant nodes in document order
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public Iterable<SyntaxNode> descendants() {
        return ElementIterators.descendants(this);
    }

    /**
     * Returns every descendant token lazily in document order.
     *
     * <p>The iterable is re-iterable and iterative. Use a cancellable element traversal when cancellation is required.
     *
     * @return a new iterable over descendant tokens
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public Iterable<SyntaxToken> descendantTokens() {
        return ElementIterators.descendantTokens(this);
    }

    /**
     * Returns lazy enter and leave events for every descendant node including the receiver.
     *
     * <p>The sequence is iterative and matches {@link SyntaxTraversal#nodes()}. Use
     * {@link Traversal#withCancellation(Cancellation)} on that traversal when cancellation is required.
     *
     * @return a new re-iterable event sequence
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public Iterable<WalkEvent<SyntaxNode>> preorder() {
        return ElementIterators.nodeEvents(this);
    }

    /**
     * Returns lazy enter and leave events for nodes and tokens including the receiver.
     *
     * <p>Every token produces both an enter and a leave event. Use
     * {@link Traversal#withCancellation(Cancellation)} on {@link SyntaxTraversal#elements()} when cancellation is
     * required.
     *
     * @return a new re-iterable element event sequence
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public Iterable<WalkEvent<SyntaxElement>> preorderWithTokens() {
        return ElementIterators.elementEvents(this);
    }

    /**
     * Walks node callbacks with the no-cancellation policy.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=redWalk :
     * final GreenNode green = GreenNode.of(
     *         FILE,
     *         List.of(GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "x")))));
     * final List<String> kinds = new ArrayList<>();
     * SyntaxTree.detached(green).root().walk((node, _) -> {
     *     kinds.add(node.kind().name());
     *     return WalkControl.CONTINUE;
     * });
     * final List<String> result = List.copyOf(kinds);
     * // ["FILE", "ENTRY"]
     * return result;
     * }
     * <!-- @formatter:on -->
     *
     * @param visitor the callback receiver
     * @throws NullPointerException if {@code visitor} or a returned control is {@code null}
     */
    public void walk(@NotNull final TreeVisitor<SyntaxNode> visitor) {
        this.walk(visitor, Cancellation.NONE);
    }

    /**
     * Walks node callbacks with bounded cancellation checks and one live path object.
     *
     * <p>Entry controls, leave behaviour, path lifetime and the 1,024-step cancellation interval are those of
     * {@link Traversal#walk(Object, TreeVisitor)}. Callback exceptions propagate unchanged.
     *
     * @param visitor the callback receiver
     * @param cancellation the cancellation policy
     * @throws NullPointerException if either argument or a returned control is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public void walk(@NotNull final TreeVisitor<SyntaxNode> visitor,
                     @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(visitor, "visitor");
        Objects.requireNonNull(cancellation, "cancellation");
        SyntaxTraversal.nodes().withCancellation(cancellation).walk(this, visitor);
    }

    /**
     * Finds tokens touching an absolute offset inside the receiver's complete range.
     *
     * <p>Strictly inside one token's complete range, both components hold that token. At a boundary, {@code left} is
     * the immediately preceding token ending there and {@code right} is the first token starting there. Zero-width
     * token runs choose their first token as {@code right}; tokens in a neighboring subtree at the same boundary are
     * excluded. Token trivia belongs to its token.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=redTokenAtOffset :
     * final GreenNode green = GreenNode.of(
     *         FILE,
     *         List.of(GreenToken.of(IDENT, "a"), GreenToken.of(IDENT, "b")));
     * final SyntaxTree tree = SyntaxTree.detached(green);
     * final TokenAtOffset atCaret = tree.root().tokenAtOffset(1);
     * final String result = atCaret.preferRight().text();
     * // "b"
     * return result;
     * }
     * <!-- @formatter:on -->
     *
     * @param offset the absolute UTF-16 offset, including the complete end boundary
     * @return a new pair of touching tokens; both are {@code null} for a token-less subtree
     * @throws IllegalArgumentException if {@code offset} lies outside the receiver's complete range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public TokenAtOffset tokenAtOffset(@Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        final TextRange bounds = this.fullRange();
        if (offset < bounds.start() || offset > bounds.end()) {
            throw new IllegalArgumentException("offset " + offset + " is outside full range "
                    + bounds.start() + ".." + bounds.end());
        }
        SyntaxElement located = this;
        while (located instanceof SyntaxNode node && offset < node.fullRange().end()) {
            final SyntaxElement child = node.childContaining(offset);
            if (child == null) {
                break;
            }
            located = child;
        }
        if (located instanceof SyntaxToken token && offset > token.fullRange().start()) {
            return new TokenAtOffset(token, token);
        }

        SyntaxToken right = located instanceof SyntaxToken token
                && token.fullRange().start() == offset ? token : null;
        SyntaxToken candidate = right == null ? this.lastToken() : right.previousToken();
        if (right == null && candidate != null && candidate.fullRange().start() == offset) {
            right = candidate;
            candidate = right.previousToken();
        }
        while (right != null && candidate != null && candidate.fullRange().start() == offset
                && this.containsToken(candidate)) {
            right = candidate;
            candidate = right.previousToken();
        }
        final SyntaxToken left = candidate != null && candidate.fullRange().end() == offset
                && this.containsToken(candidate) ? candidate : null;
        return new TokenAtOffset(left, right);
    }

    /**
     * Determines whether a token belongs to this node's positioned subtree.
     *
     * @param token the token whose ancestry to inspect
     * @return {@code true} when the receiver is an ancestor of {@code token}
     */
    @SuppressWarnings("ReferenceEquality")
    private boolean containsToken(@NotNull final SyntaxToken token) {
        SyntaxNode current = token.parent();
        while (current != null) {
            if (current == this) {
                return true;
            }
            current = current.parent();
        }
        return false;
    }

    /**
     * Finds the innermost element whose complete range covers a requested range, except that asking for the receiver's
     * own complete range returns the receiver.
     *
     * <p>For an empty range, a child containing the offset is preferred; at the subtree end the last child ending there
     * is selected. Asking for the receiver's own complete range always returns the receiver.
     *
     * @param range the absolute half-open UTF-16 range to cover
     * @return the innermost covering node or token
     * @throws NullPointerException if {@code range} is {@code null}
     * @throws IllegalArgumentException if the receiver's complete range does not contain {@code range}
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxElement coveringElement(@NotNull final TextRange range) {
        Objects.requireNonNull(range, "range");
        final TextRange bounds = this.fullRange();
        if (!bounds.contains(range)) {
            throw new IllegalArgumentException("range " + range.start() + ".." + range.end()
                    + " is outside full range " + bounds.start() + ".." + bounds.end());
        }
        if (bounds.equals(range)) {
            return this;
        }
        SyntaxElement current = this;
        while (current instanceof SyntaxNode node) {
            SyntaxElement selected = null;
            SyntaxElement ending = null;
            for (int index = 0; index < node.elementCount(); index++) {
                final SyntaxElement child = node.element(index);
                final TextRange childRange = child.fullRange();
                if (range.isEmpty()) {
                    if (childRange.start() <= range.start() && range.start() < childRange.end()) {
                        selected = child;
                        break;
                    }
                    if (childRange.end() == range.start()) {
                        ending = child;
                    }
                } else if (childRange.start() <= range.start() && range.end() <= childRange.end()) {
                    selected = child;
                    break;
                }
            }
            if (selected == null) {
                selected = ending;
            }
            if (selected == null) {
                return current;
            }
            current = selected;
        }
        return current;
    }

    /**
     * Finds the innermost node whose complete range covers a requested range.
     *
     * @param range the absolute half-open UTF-16 range to cover
     * @return the covering element when it is a node, otherwise its non-null parent
     * @throws NullPointerException if {@code range} is {@code null}
     * @throws IllegalArgumentException if the receiver's complete range does not contain {@code range}
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxNode coveringNode(@NotNull final TextRange range) {
        final SyntaxElement element = this.coveringElement(Objects.requireNonNull(range, "range"));
        return element instanceof SyntaxNode node ? node : Objects.requireNonNull(element.parent(), "parent");
    }

    /**
     * Returns the adjacent direct element without filtering tokens.
     *
     * @return the following direct sibling, or {@code null} at the end and for the root
     */
    @Nullable
    @Override
    @Contract(pure = true)
    public SyntaxElement nextSiblingOrToken() {
        return RedElements.sibling(this, 1);
    }

    /**
     * Returns the preceding direct element without filtering tokens.
     *
     * @return the preceding direct sibling, or {@code null} at the beginning and for the root
     */
    @Nullable
    @Override
    @Contract(pure = true)
    public SyntaxElement previousSiblingOrToken() {
        return RedElements.sibling(this, -1);
    }

    /**
     * Returns strict ancestors from the parent through the root.
     *
     * @return a new nearest-first re-iterable sequence
     */
    @NotNull
    @Override
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public Iterable<SyntaxNode> ancestors() {
        return ElementIterators.ancestors(this);
    }

    /**
     * Rebuilds the root path around one replacement and drops source attachment.
     *
     * @param replacement the new green element
     * @return a new detached tree
     * @throws NullPointerException if {@code replacement} is {@code null}
     * @throws IllegalArgumentException if replacing the root with a token or if a green length overflows
     */
    @NotNull
    @Override
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SyntaxTree replaceWith(@NotNull final GreenElement replacement) {
        return RedElements.replaceWith(this, Objects.requireNonNull(replacement, "replacement"));
    }

    /**
     * Compares exact red positions, including the full parent path for zero-width nodes.
     *
     * @param object the candidate cursor
     * @return {@code true} when both cursors identify the same red position
     */
    @Override
    public boolean equals(@Nullable final Object object) {
        return RedElements.equals(this, object);
    }

    /**
     * Returns the deterministic identity-free hash paired with red position equality.
     *
     * @return the red position hash
     */
    @Override
    public int hashCode() {
        return RedElements.hashCode(this);
    }

    /**
     * Returns a one-line description with a bounded semantic text excerpt.
     *
     * @return the kind, semantic range and at most 32 UTF-16 units of escaped text
     */
    @NotNull
    @Override
    public String toString() {
        return RedElements.toString(this);
    }

    /**
     * Returns the stored absolute full start without allocating a range.
     *
     * @return the non-negative full start
     */
    @Contract(pure = true)
    int offset() {
        return this.offset;
    }

    /**
     * Locates the unique positive-width child containing an offset with a monotone binary search.
     *
     * @param absoluteOffset the absolute offset before the node's complete end
     * @return the containing child, or {@code null} when only zero-width children touch the boundary
     */
    @Nullable
    private SyntaxElement childContaining(final int absoluteOffset) {
        final int relative = absoluteOffset - this.offset;
        int low = 0;
        int high = this.elementCount();
        while (low < high) {
            final int middle = (low + high) >>> 1;
            final GreenElement child = this.green.child(middle);
            final long end = (long) this.green.childOffset(middle) + child.textLength();
            if (end > relative) {
                high = middle;
            } else {
                low = middle + 1;
            }
        }
        return low < this.elementCount() ? this.element(low) : null;
    }
}
