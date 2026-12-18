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

import de.splatgames.aether.nodes.syntax.green.GreenCache;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies value equality for ordinary and repeated zero-width red positions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxElementEqualityTest {

    @Test
    @DisplayName("fresh cursors for one position compare equally and work as map keys")
    void equalPositionsCompareByValue() {
        final SyntaxNode root = SyntaxFixtures.config().root();
        final SyntaxNode first = (SyntaxNode) root.element(0);
        final SyntaxNode second = (SyntaxNode) root.element(0);
        final Map<SyntaxNode, String> values = new LinkedHashMap<>();
        values.put(first, "entry");

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(values.get(second)).isEqualTo("entry"),
                () -> assertThat(first).isNotEqualTo(root.element(1)),
                () -> assertThat(first).isNotEqualTo(SyntaxTree.detached(root.tree().green()).root().element(0)));
    }

    @Test
    @DisplayName("interned zero-width elements under different parents remain unequal")
    void zeroWidthEqualityIncludesParentPosition() {
        final GreenCache cache = GreenCache.create();
        final GreenNode empty = cache.node(SyntaxFixtures.ERROR_NODE, List.of());
        final GreenNode list = cache.node(SyntaxFixtures.LIST, List.of(empty));
        final GreenNode wrap = cache.node(SyntaxFixtures.WRAP, List.of(empty));
        final SyntaxNode root = SyntaxTree.detached(
                cache.node(SyntaxFixtures.FILE, List.of(list, wrap))).root();
        final SyntaxNode first = (SyntaxNode) ((SyntaxNode) root.element(0)).element(0);
        final SyntaxNode second = (SyntaxNode) ((SyntaxNode) root.element(1)).element(0);

        assertAll(
                () -> assertThat(first.green()).isSameAs(second.green()),
                () -> assertThat(first.fullRange()).isEqualTo(second.fullRange()),
                () -> assertThat(first.indexInParent()).isEqualTo(second.indexInParent()),
                () -> assertThat(first).isNotEqualTo(second));
    }

    @Test
    @DisplayName("adjacent repeated zero-width greens differ by parent index")
    void zeroWidthSiblingsDifferByIndex() {
        final GreenCache cache = GreenCache.create();
        final GreenNode empty = cache.node(SyntaxFixtures.ERROR_NODE, List.of());
        final SyntaxNode root = SyntaxTree.detached(
                cache.node(SyntaxFixtures.LIST, List.of(empty, empty))).root();

        assertThat(root.element(0)).isNotEqualTo(root.element(1));
    }

    @Test
    @DisplayName("a chain of empty nodes does not collapse into one hash bucket")
    void nestedZeroWidthNodesHashApart() {
        final int depth = 2_000;
        final GreenCache cache = GreenCache.create();
        GreenNode green = cache.node(SyntaxFixtures.LIST, List.of());
        for (int level = 1; level < depth; level++) {
            green = cache.node(SyntaxFixtures.LIST, List.of(green));
        }

        final Set<Integer> hashes = new HashSet<>();
        SyntaxNode node = SyntaxTree.detached(green).root();
        while (node != null) {
            hashes.add(node.hashCode());
            node = node.elementCount() == 0 ? null : (SyntaxNode) node.element(0);
        }

        assertThat(hashes).hasSize(depth);
    }
}
