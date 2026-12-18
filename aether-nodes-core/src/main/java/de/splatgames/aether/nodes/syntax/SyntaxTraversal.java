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

import de.splatgames.aether.nodes.tree.Traversal;
import de.splatgames.aether.nodes.tree.TreeShape;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Bridges positioned syntax cursors to generic iterative tree algorithms.
 *
 * <p>Node traversal exposes only direct node children. Element traversal additionally exposes significant tokens as
 * leaves. The returned shapes and traversals are immutable shared instances; adding cancellation through
 * {@link Traversal#withCancellation} creates a separate traversal and does not mutate them.
 *
 * <h2>Performance</h2>
 * Generic traversal asks each node for a materialized child list. Allocation-sensitive code can use
 * {@link SyntaxNode#descendants()}, {@link SyntaxNode#descendantTokens()} and the cursor-specific event methods, which
 * walk direct child indices without materializing lists.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Traversal
 * @see SyntaxNode
 */
public final class SyntaxTraversal {

    /**
     * Shared shape that exposes direct node children only.
     */
    @NotNull
    private static final TreeShape<SyntaxNode> NODE_SHAPE = SyntaxNode::children;

    /**
     * Shared shape that treats tokens as leaves and nodes as ordered element containers.
     */
    @NotNull
    private static final TreeShape<SyntaxElement> ELEMENT_SHAPE = element -> switch (element) {
        case SyntaxNode node -> node.elements();
        case SyntaxToken _ -> List.of();
    };

    /**
     * Shared no-cancellation traversal over nodes.
     */
    @NotNull
    private static final Traversal<SyntaxNode> NODES = Traversal.over(NODE_SHAPE);

    /**
     * Shared no-cancellation traversal over nodes and tokens.
     */
    @NotNull
    private static final Traversal<SyntaxElement> ELEMENTS = Traversal.over(ELEMENT_SHAPE);

    /**
     * Prevents construction of the traversal bridge container.
     */
    private SyntaxTraversal() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the shared generic shape whose children are direct syntax nodes.
     *
     * @return the immutable node-only shape
     */
    @NotNull
    @Contract(pure = true)
    public static TreeShape<SyntaxNode> nodeShape() {
        return NODE_SHAPE;
    }

    /**
     * Returns the shared generic shape whose children include nodes and tokens.
     *
     * @return the immutable element shape, with tokens represented as leaves
     */
    @NotNull
    @Contract(pure = true)
    public static TreeShape<SyntaxElement> elementShape() {
        return ELEMENT_SHAPE;
    }

    /**
     * Returns the shared no-cancellation traversal over node cursors.
     *
     * <p>Call {@code SyntaxTraversal.nodes().withCancellation(cancellation)} for a cancellable operation.
     *
     * @return the immutable shared node traversal
     */
    @NotNull
    @Contract(pure = true)
    public static Traversal<SyntaxNode> nodes() {
        return NODES;
    }

    /**
     * Returns the shared no-cancellation traversal over node and token cursors.
     *
     * <p>Call {@code SyntaxTraversal.elements().withCancellation(cancellation)} for a cancellable operation.
     *
     * @return the immutable shared element traversal
     */
    @NotNull
    @Contract(pure = true)
    public static Traversal<SyntaxElement> elements() {
        return ELEMENTS;
    }
}
