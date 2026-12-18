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
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Supplies the ordered children that give arbitrary node values a tree shape.
 *
 * <h2>Contract</h2>
 * The returned list is never {@code null}, contains no {@code null} element and lists children in document order. An
 * empty list identifies a leaf. The result must remain stable for a node throughout one traversal operation: repeated
 * calls during that operation yield the same elements in the same order. Implementations return an unmodifiable list
 * or a list that they do not mutate while an operation uses it. Traversal algorithms never modify the list.
 *
 * <p>Implementations may be confined to one thread. A {@link Traversal} is thread-safe only when its shape is safe for
 * every thread that uses it.
 *
 * @param <N> the node type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Traversal
 * @see RebuildShape
 */
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface TreeShape<N> {

    /**
     * Returns a node's children in document order.
     *
     * @param node the non-null node whose children are requested
     * @return a stable, unmodifiable child list without null elements
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<? extends N> children(@NotNull final N node);
}
