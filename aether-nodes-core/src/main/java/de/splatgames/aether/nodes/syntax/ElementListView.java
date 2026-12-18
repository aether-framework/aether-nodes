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

import org.jetbrains.annotations.NotNull;

import java.util.AbstractList;
import java.util.Objects;
import java.util.RandomAccess;

/**
 * Exposes one node's direct elements as an unmodifiable stateless random-access view.
 *
 * <p>No cursor or offset is cached. Each lookup delegates to the node, preserving immutability and thread safety while
 * relying on the green node's bounded child-offset calculation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ElementListView extends AbstractList<SyntaxElement> implements RandomAccess {

    /**
     * Node whose direct element sequence backs the view.
     */
    @NotNull
    private final SyntaxNode node;

    /**
     * Creates a view that retains its backing node cursor.
     *
     * @param node the positioned node
     * @throws NullPointerException if {@code node} is {@code null}
     */
    ElementListView(@NotNull final SyntaxNode node) {
        this.node = Objects.requireNonNull(node, "node");
    }

    /**
     * Creates a fresh cursor for the requested direct element.
     *
     * @param index the direct element index
     * @return a fresh node or token cursor
     * @throws IndexOutOfBoundsException if {@code index} is outside the view
     */
    @NotNull
    @Override
    public SyntaxElement get(final int index) {
        return this.node.element(index);
    }

    /**
     * Returns the backing node's direct element count.
     *
     * @return the non-negative view size
     */
    @Override
    public int size() {
        return this.node.elementCount();
    }
}
