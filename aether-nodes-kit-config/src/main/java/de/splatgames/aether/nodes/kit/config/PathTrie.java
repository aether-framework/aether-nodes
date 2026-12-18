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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Indexes values by configuration-path segments without allocating each prefix path.
 *
 * <p>Children retain insertion order for deterministic traversals. The trie supports exact nodes, values encountered on
 * a root-to-leaf path, and iterative post-order traversal for resolution shape analysis.
 *
 * @param <V> the optional value stored at each path
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PathTrie<V> {

    /**
     * Root before the first path segment.
     */
    @NotNull
    private final Node<V> root = new Node<>();

    /**
     * Creates an empty trie.
     */
    PathTrie() {
    }

    /**
     * Returns the root node.
     *
     * @return the mutable root owned by this trie
     */
    @NotNull
    Node<V> root() {
        return this.root;
    }

    /**
     * Finds or creates the node for a non-empty path.
     *
     * @param path the path to index
     * @return the node at {@code path}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    Node<V> node(@NotNull final ConfigPath path) {
        Objects.requireNonNull(path, "path");
        Node<V> node = this.root;
        for (final String segment : path.segments()) {
            Node<V> child = node.children.get(segment);
            if (child == null) {
                child = new Node<>();
                node.children.put(segment, child);
            }
            node = child;
        }
        return node;
    }

    /**
     * Finds the exact node without modifying the trie.
     *
     * @param path the path to find
     * @return the node, or {@code null} when no indexed path reaches it
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    Node<V> find(@NotNull final ConfigPath path) {
        Objects.requireNonNull(path, "path");
        Node<V> node = this.root;
        for (final String segment : path.segments()) {
            node = node.children.get(segment);
            if (node == null) {
                return null;
            }
        }
        return node;
    }

    /**
     * Stores a value at one exact path.
     *
     * @param path the indexed path
     * @param value the non-null value
     * @return the previous value, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    V put(@NotNull final ConfigPath path, @NotNull final V value) {
        Objects.requireNonNull(value, "value");
        final Node<V> node = this.node(path);
        final V previous = node.value;
        node.value = value;
        return previous;
    }

    /**
     * Returns the deepest stored value along a path.
     *
     * @param path the path whose prefixes are inspected
     * @return the deepest value, or {@code null} when no prefix has a value
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    V longestPrefix(@NotNull final ConfigPath path) {
        Objects.requireNonNull(path, "path");
        Node<V> node = this.root;
        V selected = node.value;
        for (final String segment : path.segments()) {
            node = node.children.get(segment);
            if (node == null) {
                break;
            }
            if (node.value != null) {
                selected = node.value;
            }
        }
        return selected;
    }

    /**
     * Collects every stored value encountered from the root through a path.
     *
     * @param path the path whose prefixes are inspected
     * @return a new list from the shallowest to the deepest value
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    List<V> valuesOnPath(@NotNull final ConfigPath path) {
        Objects.requireNonNull(path, "path");
        final List<V> values = new ArrayList<>();
        Node<V> node = this.root;
        if (node.value != null) {
            values.add(node.value);
        }
        for (final String segment : path.segments()) {
            node = node.children.get(segment);
            if (node == null) {
                break;
            }
            if (node.value != null) {
                values.add(node.value);
            }
        }
        return values;
    }

    /**
     * Returns all nodes in child-before-parent order without recursion.
     *
     * @param cancellation cooperative cancellation checked every 256 nodes
     * @return a new post-order node list ending with the root
     * @throws NullPointerException if {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    List<Node<V>> postOrder(@NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        final List<Node<V>> preorder = new ArrayList<>();
        final List<Node<V>> pending = new ArrayList<>();
        pending.add(this.root);
        long visited = 0;
        long nextPoll = 0;
        while (!pending.isEmpty()) {
            if (visited >= nextPoll) {
                cancellation.checkCancelled();
                nextPoll += 256;
            }
            final Node<V> node = pending.removeLast();
            preorder.add(node);
            for (final Node<V> child : node.children.values()) {
                pending.add(child);
            }
            visited++;
        }
        final List<Node<V>> result = new ArrayList<>(preorder.size());
        int nextReversePoll = preorder.size() - 1;
        for (int index = preorder.size() - 1; index >= 0; index--) {
            if (index <= nextReversePoll) {
                cancellation.checkCancelled();
                nextReversePoll -= 256;
            }
            result.add(preorder.get(index));
        }
        return result;
    }

    /**
     * Holds one optional value and insertion-ordered segment children.
     *
     * @param <V> the stored value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Node<V> {

        /**
         * Child nodes keyed by one normalized segment.
         */
        @NotNull
        private final LinkedHashMap<String, Node<V>> children = new LinkedHashMap<>();

        /**
         * Value stored exactly at this node, or {@code null}.
         */
        @Nullable
        private V value;

        /**
         * Creates an empty trie node.
         */
        private Node() {
        }

        /**
         * Returns the exact value.
         *
         * @return the stored value, or {@code null}
         */
        @Nullable
        V value() {
            return this.value;
        }

        /**
         * Replaces the exact value.
         *
         * @param value the value, or {@code null}
         */
        void value(@Nullable final V value) {
            this.value = value;
        }

        /**
         * Returns insertion-ordered children for iterative internal analysis.
         *
         * @return the mutable child map owned by the trie
         */
        @NotNull
        Map<String, Node<V>> children() {
            return this.children;
        }
    }
}
