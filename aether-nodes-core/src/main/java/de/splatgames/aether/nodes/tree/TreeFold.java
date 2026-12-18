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
 * Reduces one node and its already-computed child results to a non-null value.
 *
 * <h2>Contract</h2>
 * Child results are unmodifiable, contain no null element and follow the shape's child order. The list has exactly as
 * many elements as the current node has children and is not retained by the framework after the callback returns.
 * Implementations return a non-null result.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=treeShapeFold :
 * final Traversal<Entry> traversal = Traversal.over(Entry::children);
 * final long total = traversal.fold(root, (entry, childTotals) -> {
 *     long sum = entry.size();
 *     for (final long childTotal : childTotals) {
 *         sum += childTotal;
 *     }
 *     return sum;
 * });
 * return total;
 * }
 * <!-- @formatter:on -->
 *
 * @param <N> the node type
 * @param <R> the reduction result type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Traversal#fold(Object, TreeFold)
 */
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface TreeFold<N, R> {

    /**
     * Computes one result after all child results are available.
     *
     * @param node the node being reduced
     * @param childResults the unmodifiable results in child order
     * @return a non-null result for {@code node}
     * @throws NullPointerException if {@code node} or {@code childResults} is {@code null}
     */
    @NotNull
    R apply(@NotNull final N node, @NotNull @Unmodifiable final List<R> childResults);
}
