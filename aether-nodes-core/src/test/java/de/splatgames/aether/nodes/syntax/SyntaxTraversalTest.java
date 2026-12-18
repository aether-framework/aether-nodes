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

import de.splatgames.aether.nodes.tree.WalkEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cursor-specific iterables and the generic traversal bridge.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxTraversalTest {

    @Test
    @DisplayName("shared shapes expose node-only and element child sequences")
    void shapesExposeExpectedChildren() {
        final SyntaxNode root = SyntaxFixtures.config().root();
        final SyntaxToken token = root.firstToken();

        assertAll(
                () -> assertThat(SyntaxTraversal.nodeShape().children(root)).isEqualTo(root.children()),
                () -> assertThat(SyntaxTraversal.elementShape().children(root)).isEqualTo(root.elements()),
                () -> assertThat(SyntaxTraversal.elementShape().children(token)).isEmpty(),
                () -> assertThat(SyntaxTraversal.nodes()).isSameAs(SyntaxTraversal.nodes()),
                () -> assertThat(SyntaxTraversal.elements()).isSameAs(SyntaxTraversal.elements()));
    }

    @Test
    @DisplayName("node preorder and descendants match the generic traversal")
    void nodeIterablesMatchGenericTraversal() {
        final SyntaxNode root = SyntaxFixtures.config().root();
        final List<String> preorderKinds = new ArrayList<>();
        SyntaxTraversal.nodes().preorder(root).forEach(node -> preorderKinds.add(node.kind().name()));

        assertAll(
                () -> assertThat(preorderKinds).containsExactly("FILE", "ENTRY", "VALUE", "ENTRY", "VALUE"),
                () -> assertThat(toList(root.descendants()))
                        .isEqualTo(toList(SyntaxTraversal.nodes().descendants(root))),
                () -> assertThat(toList(root.preorder())).isEqualTo(toList(SyntaxTraversal.nodes().events(root))));
    }

    @Test
    @DisplayName("element events include enter and leave for every token")
    void elementEventsIncludeTokenLeaves() {
        final SyntaxNode root = SyntaxFixtures.config().root();
        final List<WalkEvent<SyntaxElement>> events = toList(root.preorderWithTokens());
        final int elements = SyntaxTraversal.elements().size(root);
        final List<String> tokens = new ArrayList<>();
        root.descendantTokens().forEach(token -> tokens.add(token.kind().name()));

        assertAll(
                () -> assertThat(events).hasSize(elements * 2),
                () -> assertThat(tokens).containsExactly("IDENT", "EQ", "INT", "IDENT", "EQ", "INT", "EOF"),
                () -> assertThat(events).anyMatch(event -> event instanceof WalkEvent.Enter<?>
                        && event.node() instanceof SyntaxToken),
                () -> assertThat(events).anyMatch(event -> event instanceof WalkEvent.Leave<?>
                        && event.node() instanceof SyntaxToken));
    }

    /**
     * Materializes one finite iterable in encounter order for literal comparison.
     *
     * @param values the values to collect
     * @param <T> the value type
     * @return a new mutable encounter-order list
     */
    @org.jetbrains.annotations.NotNull
    private static <T> List<T> toList(@org.jetbrains.annotations.NotNull final Iterable<T> values) {
        final List<T> result = new ArrayList<>();
        values.forEach(result::add);
        return result;
    }
}
