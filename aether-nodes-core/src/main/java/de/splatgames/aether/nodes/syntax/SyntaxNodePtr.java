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
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * Identifies a syntax node by kind and semantic range rather than tree identity.
 *
 * <p>A pointer created in one tree can resolve in another tree with the same positioned text shape. Resolution is an
 * iterative document-order search and returns the outermost matching node when equal-range wrappers share a kind.
 * Semantic ranges exclude surrounding trivia, so trivia-only changes do not invalidate an otherwise matching pointer.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=redPointer :
 * final GreenNode green = GreenNode.of(
 *         FILE,
 *         List.of(GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "x")))));
 * final SyntaxTree first = SyntaxTree.detached(green);
 * final SyntaxNodePtr pointer = SyntaxNodePtr.of(first.root().child(ENTRY));
 * final SyntaxTree second = SyntaxTree.detached(green);
 * final boolean result = pointer.resolve(second) != null;
 * // true
 * return result;
 * }
 * <!-- @formatter:on -->
 *
 * <p>A pointer is not edit-aware. After a structural change it can fail to resolve or can identify a different node
 * that acquired the same kind and range; callers that apply edits retain explicit edit mapping data when identity must
 * survive such changes.
 *
 * <h2>Compatibility</h2>
 * The component list is frozen. Adding another component would break callers of the canonical constructor.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param kind the node kind required during resolution
 * @param range the semantic half-open UTF-16 range
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxNode
 */
public record SyntaxNodePtr(@NotNull SyntaxKind kind, @NotNull TextRange range) {

    /**
     * Validates that both components are present and the kind can describe a node.
     *
     * @throws NullPointerException if {@code kind} or {@code range} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not a node kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SyntaxNodePtr {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(range, "range");
        if (!kind.isNode()) {
            throw new IllegalArgumentException("a node pointer needs a node kind, but " + kind.name()
                    + " is not a node kind");
        }
    }

    /**
     * Captures a node's kind and semantic range.
     *
     * @param node the positioned node to describe
     * @return a new value pointer independent of the node's tree identity
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static SyntaxNodePtr of(@NotNull final SyntaxNode node) {
        Objects.requireNonNull(node, "node");
        return new SyntaxNodePtr(node.kind(), node.range());
    }

    /**
     * Resolves the outermost matching node in document order.
     *
     * <p>Branches whose complete ranges cannot contain the pointer range are pruned. A pointer can resolve in a tree
     * other than the one from which it was created. The search takes linear time in the number of nodes in the tree in
     * the worst case.
     *
     * @param tree the tree to search
     * @return the outermost node with equal kind and semantic range, or {@code null} when absent
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxNode resolve(@NotNull final SyntaxTree tree) {
        Objects.requireNonNull(tree, "tree");
        final Deque<SyntaxNode> pending = new ArrayDeque<>();
        pending.push(tree.root());
        while (!pending.isEmpty()) {
            final SyntaxNode node = pending.pop();
            if (node.kind().equals(this.kind) && node.range().equals(this.range)) {
                return node;
            }
            for (int index = node.elementCount() - 1; index >= 0; index--) {
                final SyntaxElement element = node.element(index);
                if (element instanceof SyntaxNode child && child.fullRange().contains(this.range)) {
                    pending.push(child);
                }
            }
        }
        return null;
    }

    /**
     * Resolves a node or reports that the requested value is absent.
     *
     * @param tree the tree to search
     * @return the outermost matching node
     * @throws NullPointerException if {@code tree} is {@code null}
     * @throws IllegalStateException if no node has the requested kind and semantic range
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxNode require(@NotNull final SyntaxTree tree) {
        Objects.requireNonNull(tree, "tree");
        final SyntaxNode resolved = this.resolve(tree);
        if (resolved == null) {
            throw new IllegalStateException("no " + this.kind.name() + " node at " + this.range.start() + ".."
                    + this.range.end() + " in " + tree);
        }
        return resolved;
    }
}
