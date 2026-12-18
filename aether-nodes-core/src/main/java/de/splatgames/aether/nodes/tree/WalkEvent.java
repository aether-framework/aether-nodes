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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Marks entry to or departure from a node in a depth-first walk.
 *
 * <h2>Identity and determinism</h2>
 * Events compare their nodes by identity when either node is a record because two structurally equal records can occupy
 * different positions in one tree. Events compare two non-record nodes through the node's {@link Object#equals(Object)}
 * contract. The corresponding record-node hash uses {@link System#identityHashCode(Object)}. Hash-based event
 * collections therefore have no deterministic iteration order for record nodes and must not be used to produce output;
 * ordered collections preserve the traversal order.
 *
 * <p>The string form names only the event and node class. It never invokes the node's string conversion, so rendering
 * an event remains bounded even when a record tree is too deep for its generated {@code toString()}.
 *
 * <p>The permitted cases are frozen for exhaustive pattern matching.
 *
 * @param <N> the node type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Traversal#events(Object)
 */
public sealed interface WalkEvent<N> permits WalkEvent.Enter, WalkEvent.Leave {

    /**
     * Returns the node associated with the event.
     *
     * @return the entered or left node
     */
    @NotNull
    @Contract(pure = true)
    N node();

    /**
     * Marks the point immediately before a node's children are visited.
     *
     * @param <N> the node type
     * @param node the entered node
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Leave
     */
    record Enter<N>(@NotNull N node) implements WalkEvent<N> {

        /**
         * Validates the event node.
         *
         * @throws NullPointerException if {@code node} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Enter {
            Objects.requireNonNull(node, "node");
        }

        /**
         * Compares event kind and node position.
         *
         * @param object the candidate event
         * @return {@code true} when both entries represent the same node position
         */
        @Override
        public boolean equals(@Nullable final Object object) {
            return object instanceof Enter<?> other && sameNode(this.node, other.node);
        }

        /**
         * Returns a hash consistent with the node comparison rule.
         *
         * @return an identity hash for a record node, otherwise the node's value hash
         */
        @Override
        public int hashCode() {
            return nodeHash(this.node);
        }

        /**
         * Returns a bounded description without converting the node.
         *
         * @return the event kind and fully qualified node class name
         */
        @NotNull
        @Override
        public String toString() {
            return "Enter[node=" + this.node.getClass().getName() + "]";
        }
    }

    /**
     * Marks the point after a node's visited children have been left.
     *
     * @param <N> the node type
     * @param node the left node
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Enter
     */
    record Leave<N>(@NotNull N node) implements WalkEvent<N> {

        /**
         * Validates the event node.
         *
         * @throws NullPointerException if {@code node} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Leave {
            Objects.requireNonNull(node, "node");
        }

        /**
         * Compares event kind and node position.
         *
         * @param object the candidate event
         * @return {@code true} when both departures represent the same node position
         */
        @Override
        public boolean equals(@Nullable final Object object) {
            return object instanceof Leave<?> other && sameNode(this.node, other.node);
        }

        /**
         * Returns a hash consistent with the node comparison rule.
         *
         * @return an identity hash for a record node, otherwise the node's value hash
         */
        @Override
        public int hashCode() {
            return nodeHash(this.node);
        }

        /**
         * Returns a bounded description without converting the node.
         *
         * @return the event kind and fully qualified node class name
         */
        @NotNull
        @Override
        public String toString() {
            return "Leave[node=" + this.node.getClass().getName() + "]";
        }
    }

    /**
     * Applies identity equality when either node is a record and value equality otherwise.
     *
     * @param first the first node
     * @param second the second node
     * @return whether the nodes represent the same event position
     */
    // Record positions deliberately use object identity rather than generated record equality.
    @SuppressWarnings("ReferenceEquality")
    private static boolean sameNode(@NotNull final Object first, @NotNull final Object second) {
        return (first instanceof Record || second instanceof Record) ? first == second : first.equals(second);
    }

    /**
     * Applies the hash rule paired with {@link #sameNode(Object, Object)}.
     *
     * @param node the event node
     * @return the identity or value hash selected by the node type
     */
    private static int nodeHash(@NotNull final Object node) {
        return node instanceof Record ? System.identityHashCode(node) : node.hashCode();
    }
}
