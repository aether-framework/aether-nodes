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

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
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
 * Represents one positioned significant token cursor in a lossless syntax tree.
 *
 * <p>The semantic range and {@link #text()} contain token text only. The complete range additionally contains leading
 * and trailing trivia, each exposed as positioned {@link SyntaxTrivia} values. Whole-tree token navigation climbs and
 * descends iteratively, skips token-less subtrees and includes zero-width tokens such as end-of-file markers.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Trivia lists are freshly materialized and unmodifiable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxNode
 * @see SyntaxTrivia
 */
@Debug.Renderer(text = "toString()")
public final class SyntaxToken implements SyntaxElement {

    /**
     * Tree whose identity defines the cursor's revision.
     */
    @NotNull
    private final SyntaxTree tree;

    /**
     * Immediate containing node.
     */
    @NotNull
    private final SyntaxNode parent;

    /**
     * Position-independent token including trivia.
     */
    @NotNull
    private final GreenToken green;

    /**
     * Absolute start of complete text, including leading trivia.
     */
    private final int offset;

    /**
     * Green child index in the parent.
     */
    private final int index;

    /**
     * Creates one token cursor whose position has been derived from its parent.
     *
     * @param tree the owning tree
     * @param parent the immediate parent
     * @param green the position-independent token
     * @param offset the absolute full start
     * @param index the child index
     * @throws NullPointerException if {@code tree}, {@code parent} or {@code green} is {@code null}
     */
    SyntaxToken(@NotNull final SyntaxTree tree, @NotNull final SyntaxNode parent,
                @NotNull final GreenToken green, final int offset, final int index) {
        this.tree = Objects.requireNonNull(tree, "tree");
        this.parent = Objects.requireNonNull(parent, "parent");
        this.green = Objects.requireNonNull(green, "green");
        this.offset = offset;
        this.index = index;
    }

    /**
     * Returns how many ancestors this cursor has.
     *
     * <p>A token always has a parent, so its depth is one more than the parent's. See
     * {@link SyntaxNode#depth()} for why the value exists.
     *
     * @return the number of ancestors
     */
    @Contract(pure = true)
    int depth() {
        return this.parent.depth() + 1;
    }

    /**
     * Returns the registered significant-token category.
     *
     * @return the token kind
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public SyntaxKind kind() {
        return this.green.kind();
    }

    /**
     * Returns the position-independent token represented by the cursor.
     *
     * @return the green token including trivia
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public GreenToken green() {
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
     * @return the non-null parent
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public SyntaxNode parent() {
        return this.parent;
    }

    /**
     * Returns the green child index within the parent.
     *
     * @return the non-negative child index
     */
    @Override
    @Contract(pure = true)
    public @Range(from = -1, to = Integer.MAX_VALUE) int indexInParent() {
        return this.index;
    }

    /**
     * Returns the token-text range with leading and trailing trivia excluded.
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
     * Returns the complete token range including leading and trailing trivia.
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
     * Returns the token-text range paired with the attached source unit.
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
     * Returns the complete token range paired with the attached source unit.
     *
     * @return the complete source span including trivia
     * @throws IllegalStateException if the tree is detached
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public Span fullSpan() {
        return RedElements.fullSpan(this);
    }

    /**
     * Returns exact token text without leading or trailing trivia.
     *
     * @return the token text stored by the green token
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String text() {
        return this.green.tokenText();
    }

    /**
     * Reports whether the token kind is an error kind.
     *
     * @return {@code true} for an error token
     */
    @Override
    @Contract(pure = true)
    public boolean containsError() {
        return this.green.containsError();
    }

    /**
     * Materializes positioned leading trivia in document order.
     *
     * @return a new unmodifiable list, empty when no leading trivia exists
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxTrivia> leadingTrivia() {
        final List<SyntaxTrivia> result = new ArrayList<>(this.green.leadingTrivia().size());
        for (int index = 0; index < this.green.leadingTrivia().size(); index++) {
            result.add(new SyntaxTrivia(this, true, index));
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Materializes positioned trailing trivia in document order.
     *
     * @return a new unmodifiable list, empty when no trailing trivia exists
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxTrivia> trailingTrivia() {
        final List<SyntaxTrivia> result = new ArrayList<>(this.green.trailingTrivia().size());
        for (int index = 0; index < this.green.trailingTrivia().size(); index++) {
            result.add(new SyntaxTrivia(this, false, index));
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Returns the next token anywhere in the owning tree.
     *
     * <p>The iterative parent walk is worst-case linear in tree depth and amortized constant-time during a complete
     * document-order token walk.
     *
     * @return the next descendant token in document order, or {@code null} at the end
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nextToken() {
        return RedElements.nextToken(this);
    }

    /**
     * Returns the previous token anywhere in the owning tree.
     *
     * <p>The iterative parent walk is worst-case linear in tree depth and amortized constant-time during a complete
     * reverse document-order token walk.
     *
     * @return the previous descendant token in document order, or {@code null} at the beginning
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken previousToken() {
        return RedElements.previousToken(this);
    }

    /**
     * Returns the adjacent direct element without filtering nodes.
     *
     * @return the following direct sibling, or {@code null} at the end
     */
    @Nullable
    @Override
    @Contract(pure = true)
    public SyntaxElement nextSiblingOrToken() {
        return RedElements.sibling(this, 1);
    }

    /**
     * Returns the preceding direct element without filtering nodes.
     *
     * @return the preceding direct sibling, or {@code null} at the beginning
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
     * @throws IllegalArgumentException if a green length overflows
     */
    @NotNull
    @Override
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SyntaxTree replaceWith(@NotNull final GreenElement replacement) {
        return RedElements.replaceWith(this, Objects.requireNonNull(replacement, "replacement"));
    }

    /**
     * Compares exact red positions, including the full parent path for zero-width tokens.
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
     * Returns a one-line description with a bounded token-text excerpt.
     *
     * @return the kind, semantic range and at most 32 UTF-16 units of escaped token text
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
}
