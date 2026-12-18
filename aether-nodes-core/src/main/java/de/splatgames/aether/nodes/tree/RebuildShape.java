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

package de.splatgames.aether.nodes.tree;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Extends a tree shape with immutable child replacement.
 *
 * <h2>Contract</h2>
 * {@link #withChildren(Object, List)} returns a node equivalent to its input except that its children are exactly the
 * supplied elements in order. The replacement list has the same size as {@link #children(Object)}, contains no null
 * element and is not retained in mutable form. Implementations never mutate the input node.
 *
 * <p>A caller invokes replacement only when at least one supplied child is not identical to the corresponding current
 * child. Implementations may therefore omit an identity-based unchanged fast path.
 *
 * @param <N> the immutable node type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TreeShape
 */
@ApiStatus.OverrideOnly
public interface RebuildShape<N> extends TreeShape<N> {

    /**
     * Returns an equivalent node with the supplied ordered children.
     *
     * @param node the node whose non-child data is retained
     * @param children the replacement children, in document order
     * @return a non-null node whose children equal {@code children}
     * @throws NullPointerException if {@code node}, {@code children} or a child is {@code null}
     * @throws IllegalArgumentException if {@code children} has a different size than the node's current child list
     */
    @NotNull
    N withChildren(@NotNull final N node, @NotNull final List<? extends N> children);
}
