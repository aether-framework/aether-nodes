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
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Represents a positioned node or significant token cursor in a lossless syntax tree.
 *
 * <h2>Cursor model</h2>
 * Implementations are immutable, thread-safe value cursors and are cheap to create during navigation. They are not
 * cached by the tree. Long-lived data uses {@link SyntaxNodePtr} rather than retaining a cursor across tree revisions.
 * Equality includes tree identity, green identity, full offset and parent index; zero-width elements also include their
 * complete parent position so repeated interned empty elements remain distinct.
 *
 * <h2>Ranges and spans</h2>
 * {@link #fullRange()} includes token trivia. {@link #range()} excludes the first token's leading trivia and the last
 * token's trailing trivia. Offsets are zero-based UTF-16 code-unit indices and ranges are half-open. Span operations
 * require an attached source unit and reject detached trees.
 *
 * <p>The permitted set is permanently closed to {@link SyntaxNode} and {@link SyntaxToken}. Adding another subtype
 * would break exhaustive switches by callers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxTree
 * @see SyntaxTrivia
 */
public sealed interface SyntaxElement permits SyntaxNode, SyntaxToken {

    /**
     * Returns the registered category carried by the green element.
     *
     * @return the node or token kind
     */
    @NotNull
    @Contract(pure = true)
    SyntaxKind kind();

    /**
     * Returns the position-independent value represented by the cursor.
     *
     * @return the green node or token
     */
    @NotNull
    @Contract(pure = true)
    GreenElement green();

    /**
     * Returns the tree whose identity participates in cursor equality.
     *
     * @return the owning tree
     */
    @NotNull
    @Contract(pure = true)
    SyntaxTree tree();

    /**
     * Returns the immediate containing node.
     *
     * @return the parent, or {@code null} exactly for the tree root
     */
    @Nullable
    @Contract(pure = true)
    SyntaxNode parent();

    /**
     * Returns the green child index within the parent.
     *
     * @return the non-negative child index, or {@code -1} exactly for the tree root
     */
    @Contract(pure = true)
    @Range(from = -1, to = Integer.MAX_VALUE)
    int indexInParent();

    /**
     * Returns the half-open semantic range with boundary trivia excluded.
     *
     * <p>For a node, finding the first and last descendant token is iterative and normally proportional to depth; a
     * tree made entirely of token-less subtrees can require work proportional to subtree size.
     *
     * @return the semantic UTF-16 range
     */
    @NotNull
    @Contract(pure = true)
    TextRange range();

    /**
     * Returns the half-open range of complete represented text including trivia.
     *
     * @return the complete UTF-16 range
     */
    @NotNull
    @Contract(pure = true)
    TextRange fullRange();

    /**
     * Returns the semantic range paired with the attached source unit.
     *
     * @return the semantic source span
     * @throws IllegalStateException if the tree is detached
     */
    @NotNull
    @Contract(pure = true)
    Span span();

    /**
     * Returns the complete range paired with the attached source unit.
     *
     * @return the complete source span including trivia
     * @throws IllegalStateException if the tree is detached
     */
    @NotNull
    @Contract(pure = true)
    Span fullSpan();

    /**
     * Materializes semantic text with boundary trivia excluded.
     *
     * <p>For a node, the operation iteratively walks descendant tokens and their navigation paths. It is linear in
     * traversed subtree elements plus returned UTF-16 length, so zero-width tokens still require traversal. The result
     * is not cached.
     *
     * @return the semantic text
     */
    @NotNull
    @Contract(pure = true)
    String text();

    /**
     * Reports whether the green subtree contains an error kind.
     *
     * @return {@code true} when the own kind or a descendant kind is an error kind
     */
    @Contract(pure = true)
    boolean containsError();

    /**
     * Returns the adjacent element in the same parent's child sequence.
     *
     * @return the following node or token, or {@code null} at the end and for the root
     */
    @Nullable
    @Contract(pure = true)
    SyntaxElement nextSiblingOrToken();

    /**
     * Returns the preceding element in the same parent's child sequence.
     *
     * @return the preceding node or token, or {@code null} at the beginning and for the root
     */
    @Nullable
    @Contract(pure = true)
    SyntaxElement previousSiblingOrToken();

    /**
     * Returns a lazy strict ancestor sequence from the parent through the root.
     *
     * <p>The receiver is excluded. The iterable is re-iterable, and each iterator is independent and confined to its
     * consuming thread.
     *
     * @return a new nearest-first ancestor iterable
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    Iterable<SyntaxNode> ancestors();

    /**
     * Rebuilds the path to the root with one green element replaced.
     *
     * <p>The result is always detached because an edit can change offsets. Unchanged green subtrees remain shared. A
     * caller that knows the original source unit still applies can explicitly attach it with
     * {@link SyntaxTree#withUnit}.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=redReplaceWith :
     * final GreenNode green = GreenNode.of(
     *         FILE,
     *         List.of(GreenToken.of(IDENT, "old")));
     * final SyntaxToken oldName = SyntaxTree.detached(green).root().token(IDENT);
     * final SyntaxTree replaced = oldName.replaceWith(GreenToken.of(IDENT, "new"));
     * final String result = replaced.text();
     * // "new"
     * return result;
     * }
     * <!-- @formatter:on -->
     *
     * @param replacement the green node or token replacing the receiver
     * @return a new detached tree containing the replacement
     * @throws NullPointerException if {@code replacement} is {@code null}
     * @throws IllegalArgumentException if the receiver is the root and {@code replacement} is a token, or green length
     *                                  construction overflows
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    SyntaxTree replaceWith(@NotNull final GreenElement replacement);
}
