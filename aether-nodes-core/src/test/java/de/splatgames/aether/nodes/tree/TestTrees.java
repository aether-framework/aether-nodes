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

import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Supplies deterministic node fixtures shared by tree contract tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TestTrees {

    /**
     * Projects the fixture record's child component.
     */
    @NotNull
    static final TreeShape<Node> SHAPE = Node::children;

    /**
     * Prevents construction of the fixture container.
     */
    private TestTrees() {
    }

    /**
     * Builds {@code A(B(D,E),C(F(G)))} with seven distinct node identities.
     *
     * @return the canonical root
     */
    @NotNull
    static Node canonical() {
        final Node d = leaf("D");
        final Node e = leaf("E");
        final Node g = leaf("G");
        final Node b = new Node("B", List.of(d, e));
        final Node f = new Node("F", List.of(g));
        final Node c = new Node("C", List.of(f));
        return new Node("A", List.of(b, c));
    }

    /**
     * Creates a named leaf.
     *
     * @param name the fixture name
     * @return a fresh leaf
     */
    @NotNull
    static Node leaf(@NotNull final String name) {
        return new Node(name, List.of());
    }

    /**
     * Finds one uniquely named node in the canonical fixture iteratively.
     *
     * @param root the fixture root
     * @param name the unique name
     * @return the matching node
     * @throws IllegalArgumentException if no node has the requested name
     */
    @NotNull
    static Node named(@NotNull final Node root, @NotNull final String name) {
        for (final Node node : Traversal.over(SHAPE).preorder(root)) {
            if (node.name().equals(name)) {
                return node;
            }
        }
        throw new IllegalArgumentException("unknown fixture node " + name);
    }

    /**
     * Builds a left-deep one-child chain with a requested edge count.
     *
     * @param edges the number of parent-child edges
     * @return a chain containing {@code edges + 1} nodes
     * @throws IllegalArgumentException if {@code edges} is negative
     */
    @NotNull
    static Node chain(final int edges) {
        if (edges < 0) {
            throw new IllegalArgumentException("edges must be non-negative");
        }
        Node node = leaf(Integer.toString(edges));
        for (int index = edges - 1; index >= 0; index--) {
            node = new Node(Integer.toString(index), List.of(node));
        }
        return node;
    }

    /**
     * Builds a binary sharing graph in which each parent references one child twice.
     *
     * @param depth the number of shared parent levels
     * @return the sharing graph root
     * @throws IllegalArgumentException if {@code depth} is negative
     */
    @NotNull
    static Node sharingDag(final int depth) {
        if (depth < 0) {
            throw new IllegalArgumentException("depth must be non-negative");
        }
        Node node = leaf("0");
        for (int index = 1; index <= depth; index++) {
            node = new Node(Integer.toString(index), List.of(node, node));
        }
        return node;
    }

    /**
     * Represents one immutable fixture node.
     *
     * @param name the shallow data used by literal expectations
     * @param children the immutable children in document order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Node(@NotNull String name, @NotNull List<Node> children) {

        /**
         * Validates and snapshots the fixture components.
         *
         * @throws NullPointerException if a component or child is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Node {
            Objects.requireNonNull(name, "name");
            children = List.copyOf(Objects.requireNonNull(children, "children"));
        }
    }
}
