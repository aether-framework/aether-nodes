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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies traversal order, identity preservation, origins and SPI use across rewrite operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RewriterTest {

    @Test
    @DisplayName("bottomUp visits children first and rebuilds only the changed ancestor spine")
    void rewritesBottomUp() {
        final Node left = leaf("B");
        final Node right = leaf("C");
        final Node root = node("A", left, right);
        final List<String> visits = new ArrayList<>();
        final NodeMap<Node, Node> origins = NodeMap.create();
        final Rewriter<Node> rewriter = Rewriter.over(Shape.INSTANCE).withOrigins(origins);

        final Node result = rewriter.bottomUp(root, current -> {
            visits.add(current.name());
            return current.name().equals("B") ? leaf("X") : null;
        });

        assertThat(visits).containsExactly("B", "C", "A");
        assertThat(result).isNotSameAs(root);
        assertThat(result.children().getFirst()).hasToString("Node[name=X, children=[]]");
        assertThat(result.children().get(1)).isSameAs(right);
        assertThat(origins.keys()).containsExactly(result.children().getFirst(), result);
        assertThat(origins.get(result.children().getFirst())).isSameAs(left);
        assertThat(origins.get(result)).isSameAs(root);
    }

    @Test
    @DisplayName("bottomUp preserves the root identity when strategies fail or return each input")
    void preservesIdentityWhenBottomUpIsUnchanged() {
        final Node root = node("A", leaf("B"));

        assertThat(Rewriter.over(Shape.INSTANCE).bottomUp(root, Strategy.fail())).isSameAs(root);
        assertThat(Rewriter.over(Shape.INSTANCE).bottomUp(root, Strategy.identity())).isSameAs(root);
    }

    @Test
    @DisplayName("topDown visits parents first and traverses replacement children without rematching the replacement")
    void rewritesTopDown() {
        final Node root = node("A", leaf("B"), leaf("C"));
        final List<String> visits = new ArrayList<>();

        final Node result = Rewriter.over(Shape.INSTANCE).topDown(root, current -> {
            visits.add(current.name());
            return switch (current.name()) {
                case "A" -> new Node("P", List.of(leaf("D")));
                case "P" -> leaf("Q");
                case "D" -> leaf("E");
                default -> null;
            };
        });

        assertThat(visits).containsExactly("A", "D");
        assertThat(result.name()).isEqualTo("P");
        assertThat(result.children()).extracting(Node::name).containsExactly("E");
    }

    @Test
    @DisplayName("topDown records changed origins in preorder")
    void recordsTopDownOriginsInVisitOrder() {
        final Node replacementChild = leaf("D");
        final Node root = node("A", leaf("B"));
        final NodeMap<Node, Node> origins = NodeMap.create();

        final Node result = Rewriter.over(Shape.INSTANCE).withOrigins(origins).topDown(root, current -> switch (
                current.name()) {
            case "A" -> node("P", replacementChild);
            case "D" -> leaf("E");
            default -> null;
        });

        final Node childResult = result.children().getFirst();
        assertThat(origins.keys()).containsExactly(result, childResult);
        assertThat(origins.get(result)).isSameAs(root);
        assertThat(origins.get(childResult)).isSameAs(replacementChild);
    }

    @Test
    @DisplayName("innermost reaches normal form and stops on a same-instance success")
    void rewritesInnermostToNormalForm() {
        final AtomicInteger unchangedCalls = new AtomicInteger();
        final Node result = Rewriter.over(Shape.INSTANCE).innermost(leaf("A"), current -> switch (current.name()) {
            case "A" -> leaf("B");
            case "B" -> leaf("C");
            case "C" -> {
                unchangedCalls.incrementAndGet();
                yield current;
            }
            default -> null;
        });

        assertThat(result.name()).isEqualTo("C");
        assertThat(unchangedCalls).hasValue(1);
    }

    @Test
    @DisplayName("innermost skips a reused subtree after its first unchanged normalization")
    void skipsAlreadyNormalSharedSubtree() {
        final Node shared = leaf("S");
        final Node root = node("R", shared, shared);
        final AtomicInteger sharedCalls = new AtomicInteger();

        final Node result = Rewriter.over(Shape.INSTANCE).innermost(root, current -> {
            if (sameIdentity(current, shared)) {
                sharedCalls.incrementAndGet();
            }
            return null;
        });

        assertThat(result).isSameAs(root);
        assertThat(sharedCalls).hasValue(1);
    }

    @Test
    @DisplayName("innermost completes an inner replacement that is already normal")
    void completesAlreadyNormalInnerReplacement() {
        final Node shared = leaf("shared");
        final Node inner = node("inner", shared, leaf("zero"));
        final Node root = node("root", inner, leaf("tail"));
        final NodeMap<Node, Node> origins = NodeMap.create();

        final Node result = Rewriter.over(Shape.INSTANCE).withOrigins(origins).innermost(
                root, current -> sameIdentity(current, inner) ? shared : null);

        assertThat(result).isNotSameAs(root);
        assertThat(result.children().getFirst()).isSameAs(shared);
        assertThat(origins.get(shared)).isSameAs(inner);
        assertThat(origins.get(result)).isSameAs(root);
    }

    @Test
    @DisplayName("innermost returns an already normal root replacement after emptying its frame stack")
    void returnsAlreadyNormalRootReplacement() {
        final Node left = leaf("left");
        final Node root = node("root", left, leaf("right"));
        final NodeMap<Node, Node> origins = NodeMap.create();

        final Node result = Rewriter.over(Shape.INSTANCE).withOrigins(origins).innermost(
                root, current -> sameIdentity(current, root) ? left : null);

        assertThat(result).isSameAs(left);
        assertThat(origins.keys()).containsExactly(left);
        assertThat(origins.get(left)).isSameAs(root);
    }

    @Test
    @DisplayName("once replaces the first preorder match and rebuilds only its ancestor spine")
    void rewritesFirstPreorderMatch() {
        final Node deepest = leaf("D");
        final Node left = node("B", deepest);
        final Node right = leaf("C");
        final Node root = node("A", left, right);
        final List<String> visits = new ArrayList<>();

        final Node result = Rewriter.over(Shape.INSTANCE).once(root, current -> {
            visits.add(current.name());
            return current.name().equals("D") ? leaf("X") : null;
        });

        assertThat(visits).containsExactly("A", "B", "D");
        assertThat(result).isNotNull().isNotSameAs(root);
        assertThat(result.children().getFirst()).isNotSameAs(left);
        assertThat(result.children().getFirst().children().getFirst().name()).isEqualTo("X");
        assertThat(result.children().get(1)).isSameAs(right);
    }

    @Test
    @DisplayName("once records its changed spine in preorder")
    void recordsOnceOriginsInVisitOrder() {
        final Node deepest = leaf("D");
        final Node left = node("B", deepest);
        final Node root = node("A", left, leaf("C"));
        final Node replacement = leaf("X");
        final NodeMap<Node, Node> origins = NodeMap.create();

        final Node result = Rewriter.over(Shape.INSTANCE).withOrigins(origins)
                .once(root, current -> current.name().equals("D") ? replacement : null);

        final Node leftResult = Objects.requireNonNull(result).children().getFirst();
        assertThat(origins.keys()).containsExactly(result, leftResult, replacement);
        assertThat(origins.get(result)).isSameAs(root);
        assertThat(origins.get(leftResult)).isSameAs(left);
        assertThat(origins.get(replacement)).isSameAs(deepest);
    }

    @Test
    @DisplayName("once distinguishes no match, a root match and an unchanged success")
    void distinguishesOnceResults() {
        final Node root = node("A", leaf("B"));
        final Node replacement = leaf("X");

        assertAll(
                () -> assertThat(Rewriter.over(Shape.INSTANCE).once(root, Strategy.fail())).isNull(),
                () -> assertThat(Rewriter.over(Shape.INSTANCE).once(root, node -> replacement))
                        .isSameAs(replacement),
                () -> assertThat(Rewriter.over(Shape.INSTANCE).once(root, Strategy.identity())).isSameAs(root));
    }

    @Test
    @DisplayName("replaceChildren preserves identity or delegates one validated changed list to the shape")
    void replacesChildrenDirectly() {
        final Node left = leaf("B");
        final Node right = leaf("C");
        final Node root = node("A", left, right);
        final Node replacement = leaf("X");
        final Rewriter<Node> rewriter = Rewriter.over(Shape.INSTANCE);

        assertThat(rewriter.replaceChildren(root, List.of(left, right))).isSameAs(root);
        assertThat(rewriter.replaceChildren(root, List.of(replacement, right)))
                .isEqualTo(node("A", replacement, right));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> rewriter.replaceChildren(root, List.of(left)))
                .withMessageContaining("replacement child count 1");
        assertThatNullPointerException()
                .isThrownBy(() -> rewriter.replaceChildren(root, java.util.Arrays.asList(left, null)))
                .withMessageContaining("children contains null at index 1");
    }

    @Test
    @DisplayName("configuration methods return distinct values and retain the receiver settings")
    void copiesConfiguration() {
        final Rewriter<Node> original = Rewriter.over(Shape.INSTANCE);
        final NodeMap<Node, Node> origins = NodeMap.create();
        final Rewriter<Node> cancelled = original.withCancellation(() -> false);
        final Rewriter<Node> recording = original.withOrigins(origins);
        final Rewriter<Node> limited = original.withMaxApplications(7);

        assertAll(
                () -> assertThat(original.shape()).isSameAs(Shape.INSTANCE),
                () -> assertThat(cancelled).isNotSameAs(original),
                () -> assertThat(recording).isNotSameAs(original),
                () -> assertThat(limited).isNotSameAs(original),
                () -> assertThat(original).hasToString(
                        "Rewriter[shape=" + Shape.class.getName() + ", maxApplications=1000000, origins=false]"),
                () -> assertThat(limited).hasToString(
                        "Rewriter[shape=" + Shape.class.getName() + ", maxApplications=7, origins=false]"));
    }

    @Test
    @DisplayName("origins keep first insertion order and overwrite a repeated result with the later original")
    void overwritesRepeatedResultOrigin() {
        final Node first = leaf("A");
        final Node second = leaf("B");
        final Node root = node("R", first, second);
        final Node sharedResult = leaf("X");
        final NodeMap<Node, Node> origins = NodeMap.create();

        final Node result = Rewriter.over(Shape.INSTANCE).withOrigins(origins)
                .bottomUp(root, current -> current.children().isEmpty() ? sharedResult : null);

        assertThat(origins.keys()).containsExactly(sharedResult, result);
        assertThat(origins.get(sharedResult)).isSameAs(second);
    }

    @Test
    @DisplayName("public entry points reject null arguments")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final Rewriter<Node> rewriter = Rewriter.over(Shape.INSTANCE);
        final Node root = leaf("A");

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Rewriter.over(null)).withMessage("shape"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> rewriter.withCancellation(null)).withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> rewriter.withOrigins(null)).withMessage("newToOld"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> rewriter.bottomUp(null, Strategy.identity())).withMessage("root"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> rewriter.bottomUp(root, null)).withMessage("strategy"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> rewriter.replaceChildren(null, List.of())).withMessage("node"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> rewriter.replaceChildren(root, null)).withMessage("children"));
    }

    /**
     * Creates a leaf fixture node.
     *
     * @param name the shallow node name
     * @return a fresh leaf
     */
    @NotNull
    private static Node leaf(@NotNull final String name) {
        return new Node(name, List.of());
    }

    /**
     * Creates a fixture node with ordered children.
     *
     * @param name the shallow node name
     * @param children the ordered child occurrences
     * @return a fresh node
     */
    @NotNull
    private static Node node(@NotNull final String name, @NotNull final Node... children) {
        return new Node(name, List.of(children));
    }

    /**
     * Compares fixture nodes by identity.
     *
     * @param first the first node
     * @param second the second node
     * @return {@code true} only for the same object
     */
    @SuppressWarnings("ReferenceEquality")
    private static boolean sameIdentity(@NotNull final Node first, @NotNull final Node second) {
        return first == second;
    }

    /**
     * Stores shallow test data and immutable child occurrences.
     *
     * @param name the shallow node name
     * @param children ordered child occurrences
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Node(@NotNull String name, @NotNull List<Node> children) {

        /**
         * Validates and snapshots fixture data.
         *
         * @throws NullPointerException if a component or child is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Node {
            Objects.requireNonNull(name, "name");
            children = List.copyOf(Objects.requireNonNull(children, "children"));
        }
    }

    /**
     * Hand-written rebuilding shape proving that rewriting does not assume record-tree internals.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Shape implements RebuildShape<Node> {

        /**
         * Stateless fixture shape.
         */
        INSTANCE;

        /**
         * Returns immutable fixture children.
         *
         * @param node the fixture node
         * @return ordered children
         */
        @NotNull
        @Override
        public List<? extends Node> children(@NotNull final Node node) {
            return Objects.requireNonNull(node, "node").children();
        }

        /**
         * Rebuilds a fixture node with supplied children.
         *
         * @param node the fixture node
         * @param children replacement children
         * @return a new fixture node
         */
        @NotNull
        @Override
        public Node withChildren(@NotNull final Node node, @NotNull final List<? extends Node> children) {
            Objects.requireNonNull(node, "node");
            Objects.requireNonNull(children, "children");
            return new Node(node.name(), List.copyOf(children));
        }
    }
}
