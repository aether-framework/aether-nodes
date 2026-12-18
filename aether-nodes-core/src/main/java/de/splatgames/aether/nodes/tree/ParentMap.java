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

import de.splatgames.aether.nodes.tree.internal.IdentityTable;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Provides immutable identity-based parent and child-index lookups for one proper tree.
 *
 * <h2>Usage</h2>
 * A traversal builds the map in preorder and rejects a node identity reachable more than once. Membership never uses
 * node equality. Ancestor iteration is strict: it starts with the parent and ends with the root.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=ancestorChain :
 * final ParentMap<Entry> parents = traversal.parents(root);
 * final List<String> names = new ArrayList<>();
 * for (final Entry ancestor : parents.ancestors(guide)) {
 *     names.add(ancestor.name());
 * }
 * return List.copyOf(names);
 * }
 * <!-- @formatter:on -->
 *
 * <p>Instances are immutable, safely publishable and thread-safe. Equality and hashing remain object identity
 * operations. The bounded string form never converts a node.
 *
 * @param <N> the node type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Traversal#parents(Object)
 * @see NodeMap
 */
@Debug.Renderer(text = "toString()")
public final class ParentMap<N> {

    /**
     * Retains the tree root for the root-specific sentinel results.
     */
    @NotNull
    private final N root;

    /**
     * Maps every node identity to its preorder array slot.
     */
    @NotNull
    private final IdentityTable index;

    /**
     * Stores nodes in deterministic preorder.
     */
    @NotNull
    private final Object[] nodes;

    /**
     * Stores each node's parent array slot, or minus one for the root.
     */
    @NotNull
    private final int[] parentOrders;

    /**
     * Stores each node's index in its parent, or minus one for the root.
     */
    @NotNull
    private final int[] childIndices;

    /**
     * Takes ownership of arrays produced by one completed traversal.
     *
     * @param root the tree root
     * @param index the identity-to-order lookup table
     * @param nodes nodes in preorder
     * @param parentOrders parent slots parallel to {@code nodes}
     * @param childIndices child indices parallel to {@code nodes}
     */
    ParentMap(@NotNull final N root,
            @NotNull final IdentityTable index,
            @NotNull final Object[] nodes,
            @NotNull final int[] parentOrders,
            @NotNull final int[] childIndices) {
        this.root = root;
        this.index = index;
        this.nodes = nodes;
        this.parentOrders = parentOrders;
        this.childIndices = childIndices;
    }

    /**
     * Returns the tree root.
     *
     * @return the root supplied when the map was built
     */
    @NotNull
    public N root() {
        return this.root;
    }

    /**
     * Reports membership by node identity.
     *
     * @param node the candidate node
     * @return {@code true} only when the identical object belongs to the mapped tree
     * @throws NullPointerException if {@code node} is {@code null}
     */
    public boolean contains(@NotNull final N node) {
        Objects.requireNonNull(node, "node");
        return this.index.orderOf(node) != IdentityTable.ABSENT;
    }

    /**
     * Returns a contained node's parent.
     *
     * @param node the contained node
     * @return the parent, or {@code null} for {@link #root()}
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalArgumentException if {@code node} does not belong to this map
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public N parent(@NotNull final N node) {
        Objects.requireNonNull(node, "node");
        final int order = this.requireOrder(node);
        final int parentOrder = this.parentOrders[order];
        // Traversal fills the array exclusively with values of the map's node type.
        return parentOrder == -1 ? null : (N) this.nodes[parentOrder];
    }

    /**
     * Returns a contained node's zero-based index in its parent.
     *
     * @param node the contained node
     * @return {@code -1} for the root, otherwise the child index
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalArgumentException if {@code node} does not belong to this map
     */
    public int indexInParent(@NotNull final N node) {
        Objects.requireNonNull(node, "node");
        return this.childIndices[this.requireOrder(node)];
    }

    /**
     * Returns a re-iterable strict ancestor sequence, nearest first.
     *
     * <p>Membership is checked when {@link Iterable#iterator()} is called. The root has an empty sequence, and iterator
     * removal is unsupported.
     *
     * @param node the contained node whose parent chain is requested
     * @return a nearest-first sequence ending at the root
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalArgumentException when an iterator is requested for a node outside this map
     */
    @NotNull
    public Iterable<N> ancestors(@NotNull final N node) {
        Objects.requireNonNull(node, "node");
        return new AncestorIterable<>(this, node);
    }

    /**
     * Returns a bounded summary without converting any node.
     *
     * @return the number of mapped nodes
     */
    @NotNull
    @Override
    public String toString() {
        return "ParentMap[size=" + this.nodes.length + "]";
    }

    /**
     * Resolves membership or creates the stable foreign-node failure.
     *
     * @param node the candidate node
     * @return the node's preorder array slot
     * @throws IllegalArgumentException if the node is absent
     */
    private int requireOrder(@NotNull final N node) {
        final int order = this.index.orderOf(node);
        if (order == IdentityTable.ABSENT) {
            throw new IllegalArgumentException(
                    "node of type " + node.getClass().getName() + " does not belong to this parent map");
        }
        return order;
    }

    /**
     * Defers membership validation until iteration begins.
     *
     * @param <N> the node type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AncestorIterable<N> implements Iterable<N> {

        /**
         * Supplies immutable arrays and membership lookup.
         */
        @NotNull
        private final ParentMap<N> map;

        /**
         * Retains the starting node until an iterator is requested.
         */
        @NotNull
        private final N node;

        /**
         * Creates a deferred ancestor sequence.
         *
         * @param map the immutable parent map
         * @param node the requested starting node
         */
        private AncestorIterable(@NotNull final ParentMap<N> map, @NotNull final N node) {
            this.map = map;
            this.node = node;
        }

        /**
         * Validates membership and starts at the requested node's parent.
         *
         * @return a new independent strict ancestor iterator
         * @throws IllegalArgumentException if the retained node is outside the map
         */
        @NotNull
        @Override
        public Iterator<N> iterator() {
            final int order = this.map.requireOrder(this.node);
            return new AncestorIterator<>(this.map, this.map.parentOrders[order]);
        }
    }

    /**
     * Follows immutable parent-order links toward the root.
     *
     * @param <N> the node type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AncestorIterator<N> implements Iterator<N> {

        /**
         * Supplies the immutable node and parent-order arrays.
         */
        @NotNull
        private final ParentMap<N> map;

        /**
         * Names the next ancestor array slot, or minus one at the end.
         */
        private int nextOrder;

        /**
         * Starts at a nullable parent represented by its sentinel slot.
         *
         * @param map the immutable parent map
         * @param nextOrder the first ancestor slot, or minus one
         */
        private AncestorIterator(@NotNull final ParentMap<N> map, final int nextOrder) {
            this.map = map;
            this.nextOrder = nextOrder;
        }

        /**
         * Reports whether another parent slot remains.
         *
         * @return {@code true} until the root has been returned
         */
        @Override
        public boolean hasNext() {
            return this.nextOrder != -1;
        }

        /**
         * Returns one ancestor and advances toward the root.
         *
         * @return the next nearest ancestor
         * @throws NoSuchElementException if the sequence is exhausted
         */
        @NotNull
        @Override
        @SuppressWarnings("unchecked")
        public N next() {
            if (this.nextOrder == -1) {
                throw new NoSuchElementException();
            }
            final int current = this.nextOrder;
            this.nextOrder = this.map.parentOrders[current];
            // Traversal fills the array exclusively with values of the map's node type.
            return (N) this.map.nodes[current];
        }
    }
}
