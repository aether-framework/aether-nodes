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
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies innermost complete-range lookup for empty and non-empty ranges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CoveringElementTest {

    @Test
    @DisplayName("exact token text resolves to its token and containing node")
    void exactTokenRangeResolvesInnermost() {
        final SyntaxNode root = SyntaxFixtures.config().root();

        assertAll(
                () -> assertThat(root.coveringElement(TextRange.of(4, 5)).kind()).isEqualTo(SyntaxFixtures.INT),
                () -> assertThat(root.coveringNode(TextRange.of(4, 5)).kind()).isEqualTo(SyntaxFixtures.VALUE),
                () -> assertThat(root.coveringElement(TextRange.of(0, 5)).kind()).isEqualTo(SyntaxFixtures.ENTRY));
    }

    @Test
    @DisplayName("empty ranges prefer containing text and the last child at the end")
    void emptyRangesUseBoundaryRules() {
        final SyntaxNode root = SyntaxFixtures.config().root();

        assertAll(
                () -> assertThat(root.coveringElement(TextRange.empty(1)).kind()).isEqualTo(SyntaxFixtures.IDENT),
                () -> assertThat(root.coveringElement(TextRange.empty(16)).kind()).isEqualTo(SyntaxFixtures.EOF));
    }

    @Test
    @DisplayName("the receiver wins for its complete range and ranges crossing direct children")
    void receiverWinsWhenNoChildCovers() {
        final SyntaxNode root = SyntaxFixtures.config().root();

        assertAll(
                () -> assertThat(root.coveringElement(root.fullRange())).isSameAs(root),
                () -> assertThat(root.coveringElement(TextRange.of(5, 11))).isSameAs(root));
    }

    @Test
    @DisplayName("the receiver wins its complete range over an equally ranged child")
    void completeRangeKeepsReceiverOverEqualRangeChild() {
        final GreenNode entry = GreenNode.of(
                SyntaxFixtures.ENTRY, List.of(GreenToken.of(SyntaxFixtures.IDENT, "abcd")));
        final SyntaxNode root = SyntaxTree.detached(GreenNode.of(SyntaxFixtures.FILE, List.of(entry))).root();

        assertAll(
                () -> assertThat(root.element(0).fullRange()).isEqualTo(root.fullRange()),
                () -> assertThat(root.coveringElement(root.fullRange())).isSameAs(root),
                () -> assertThat(root.coveringNode(root.fullRange())).isSameAs(root));
    }

    @Test
    @DisplayName("null and out-of-bounds ranges are rejected")
    void invalidRangesAreRejected() {
        final SyntaxNode root = SyntaxFixtures.config().root();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> root.coveringElement(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> root.coveringNode(null)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> root.coveringElement(TextRange.of(0, 17))).withMessageContaining("0..16"));
    }
}
