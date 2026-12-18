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

import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies kind-and-range pointers across equivalent trees and ambiguous wrappers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxNodePtrTest {

    @Test
    @DisplayName("a pointer resolves corresponding nodes across tree identities")
    void resolvesAcrossEquivalentTrees() {
        final SyntaxNode value = SyntaxFixtures.config().root().children().getFirst().child(SyntaxFixtures.VALUE);
        final SyntaxNodePtr pointer = SyntaxNodePtr.of(value);
        final SyntaxTree other = SyntaxFixtures.config();

        assertAll(
                () -> assertThat(pointer.kind()).isEqualTo(SyntaxFixtures.VALUE),
                () -> assertThat(pointer.range()).isEqualTo(TextRange.of(4, 5)),
                () -> assertThat(pointer.resolve(value.tree())).isEqualTo(value),
                () -> assertThat(pointer.resolve(other).kind()).isEqualTo(SyntaxFixtures.VALUE),
                () -> assertThat(pointer).isEqualTo(new SyntaxNodePtr(SyntaxFixtures.VALUE, TextRange.of(4, 5))));
    }

    @Test
    @DisplayName("nested equal-kind nodes with equal ranges resolve to the outermost node")
    void resolvesOutermostEqualRangeWrapper() {
        final GreenToken token = GreenToken.of(SyntaxFixtures.IDENT, "x");
        final GreenNode inner = GreenNode.of(SyntaxFixtures.LIST, List.of(token));
        final GreenNode outer = GreenNode.of(SyntaxFixtures.LIST, List.of(inner));
        final SyntaxTree tree = SyntaxTree.detached(outer);
        final SyntaxNodePtr pointer = new SyntaxNodePtr(SyntaxFixtures.LIST, TextRange.of(0, 1));

        assertThat(pointer.resolve(tree)).isSameAs(tree.root());
    }

    @Test
    @DisplayName("missing pointers return null and require names the failed target")
    void missingPointerHasNullableAndFailFastForms() {
        final SyntaxTree tree = SyntaxFixtures.config();
        final SyntaxNodePtr pointer = new SyntaxNodePtr(SyntaxFixtures.VALUE, TextRange.of(7, 8));

        assertAll(
                () -> assertThat(pointer.resolve(tree)).isNull(),
                () -> assertThatIllegalStateException().isThrownBy(() -> pointer.require(tree))
                        .withMessageContaining("VALUE").withMessageContaining("7..8"));
    }

    @Test
    @DisplayName("constructor and operations reject impossible or null inputs")
    void rejectsInvalidInputs() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new SyntaxNodePtr(null, TextRange.empty(0))),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new SyntaxNodePtr(SyntaxFixtures.LIST, null)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new SyntaxNodePtr(SyntaxFixtures.IDENT, TextRange.empty(0)))
                        .withMessageContaining("node kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> SyntaxNodePtr.of(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new SyntaxNodePtr(SyntaxFixtures.LIST, TextRange.empty(0)).resolve(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new SyntaxNodePtr(SyntaxFixtures.LIST, TextRange.empty(0)).require(null)));
    }
}
