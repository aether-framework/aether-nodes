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

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies direct-child access, text, range and node-only navigation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxNodeTest {

    @Test
    @DisplayName("direct elements preserve document order and expose an unmodifiable view")
    void directElementsPreserveOrder() {
        final SyntaxNode root = SyntaxFixtures.config().root();
        final List<SyntaxElement> elements = root.elements();

        assertAll(
                () -> assertThat(root.elementCount()).isEqualTo(3),
                () -> assertThat(elements).extracting(element -> element.kind().name())
                        .containsExactly("ENTRY", "ENTRY", "EOF"),
                () -> assertThatThrownBy(() -> elements.add(root)).isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatExceptionOfType(IndexOutOfBoundsException.class)
                        .isThrownBy(() -> root.element(3)));
    }

    @Test
    @DisplayName("node and token filters inspect only direct children")
    void directFiltersSelectFirstMatches() {
        final SyntaxNode root = SyntaxFixtures.config().root();
        final SyntaxNode entry = root.children().getFirst();
        final SyntaxNode value = entry.child(SyntaxFixtures.VALUE);

        assertAll(
                () -> assertThat(root.children()).extracting(node -> node.kind().name())
                        .containsExactly("ENTRY", "ENTRY"),
                () -> assertThat(root.tokens()).extracting(token -> token.kind().name()).containsExactly("EOF"),
                () -> assertThat(entry.child(KindSet.of(SyntaxFixtures.VALUE))).isEqualTo(value),
                () -> assertThat(root.children(SyntaxFixtures.ENTRY)).hasSize(2),
                () -> assertThat(entry.token(SyntaxFixtures.EQ).text()).isEqualTo("="),
                () -> assertThat(entry.token(KindSet.of(SyntaxFixtures.EQ)).text()).isEqualTo("="));
    }

    @Test
    @DisplayName("materialized filters create distinct lists even when empty")
    void materializedFiltersCreateDistinctEmptyLists() {
        final SyntaxNode tokenOnly = SyntaxFixtures.empty().root();
        final SyntaxNode nodeOnly = SyntaxTree.detached(GreenNode.of(SyntaxFixtures.LIST, List.of())).root();

        assertAll(
                () -> assertThat(tokenOnly.children()).isNotSameAs(tokenOnly.children()),
                () -> assertThat(nodeOnly.tokens()).isNotSameAs(nodeOnly.tokens()),
                () -> assertThat(tokenOnly.children(SyntaxFixtures.ENTRY))
                        .isNotSameAs(tokenOnly.children(SyntaxFixtures.ENTRY)));
    }

    @Test
    @DisplayName("semantic ranges exclude boundary trivia while full ranges tile the file")
    void rangesAndTextExcludeBoundaryTrivia() {
        final SyntaxNode root = SyntaxFixtures.config().root();
        final SyntaxNode first = root.children().getFirst();
        final SyntaxNode firstValue = first.child(SyntaxFixtures.VALUE);
        final SyntaxNode second = root.children().getLast();

        assertAll(
                () -> assertThat(root.fullRange()).isEqualTo(TextRange.of(0, 16)),
                () -> assertThat(root.range()).isEqualTo(TextRange.of(0, 16)),
                () -> assertThat(first.fullRange()).isEqualTo(TextRange.of(0, 10)),
                () -> assertThat(first.range()).isEqualTo(TextRange.of(0, 5)),
                () -> assertThat(first.text()).isEqualTo("a = 1"),
                () -> assertThat(first.fullText()).isEqualTo("a = 1 # c\n"),
                () -> assertThat(firstValue.range()).isEqualTo(TextRange.of(4, 5)),
                () -> assertThat(second.range()).isEqualTo(TextRange.of(10, 15)),
                () -> assertThat(second.text()).isEqualTo("b = 2"));
    }

    @Test
    @DisplayName("textEquals compares exact semantic text without accepting prefixes")
    void textEqualsRequiresExactContent() {
        final SyntaxNode entry = SyntaxFixtures.config().root().children().getFirst();

        assertAll(
                () -> assertThat(entry.textEquals("a = 1")).isTrue(),
                () -> assertThat(entry.textEquals("a = 1 ")).isFalse(),
                () -> assertThat(entry.textEquals("a = ")).isFalse(),
                () -> assertThatNullPointerException().isThrownBy(() -> entry.textEquals(null))
                        .withMessageContaining("expected"));
    }

    @Test
    @DisplayName("first and last token searches include zero-width EOF tokens")
    void descendantTokenEdgesAreFound() {
        final SyntaxNode root = SyntaxFixtures.config().root();

        assertAll(
                () -> assertThat(root.firstToken().kind()).isEqualTo(SyntaxFixtures.IDENT),
                () -> assertThat(root.lastToken().kind()).isEqualTo(SyntaxFixtures.EOF),
                () -> assertThat(root.firstChild()).isEqualTo(root.children().getFirst()),
                () -> assertThat(root.lastChild()).isEqualTo(root.children().getLast()),
                () -> assertThat(root.children().getFirst().nextSibling()).isEqualTo(root.children().getLast()),
                () -> assertThat(root.children().getFirst().previousSibling()).isNull());
    }

    @Test
    @DisplayName("a token-less node has empty semantic text at its full start")
    void tokenlessNodeHasEmptySemanticRange() {
        final SyntaxNode root = SyntaxTree.detached(GreenNode.of(SyntaxFixtures.LIST, List.of())).root();

        assertAll(
                () -> assertThat(root.range()).isEqualTo(TextRange.empty(0)),
                () -> assertThat(root.text()).isEmpty(),
                () -> assertThat(root.firstToken()).isNull(),
                () -> assertThat(root.lastToken()).isNull());
    }

    @Test
    @DisplayName("kind sets from another registry match no direct child")
    void foreignKindSetsMatchNothing() {
        final KindRegistry registry = KindRegistry.create();
        final KindSet foreignNodes = KindSet.of(registry.register("foreign", "NODE", KindSpec.node()));
        final KindSet foreignTokens = KindSet.of(registry.register("foreign", "TOKEN", KindSpec.token()));
        final SyntaxNode root = SyntaxFixtures.config().root();

        assertAll(
                () -> assertThat(root.child(foreignNodes)).isNull(),
                () -> assertThat(root.token(foreignTokens)).isNull());
    }

    @Test
    @DisplayName("a comment-only file has complete trivia text and an empty semantic range at EOF")
    void commentOnlyFileExcludesLeadingEofTrivia() {
        final SyntaxNode root = SyntaxFixtures.commentOnly().root();

        assertAll(
                () -> assertThat(root.fullRange()).isEqualTo(TextRange.of(0, 4)),
                () -> assertThat(root.range()).isEqualTo(TextRange.empty(4)),
                () -> assertThat(root.text()).isEmpty(),
                () -> assertThat(root.fullText()).isEqualTo("# c\n"));
    }

    @Test
    @DisplayName("a trivia-only root has empty semantic text but retains the complete file text")
    void rootTextOfTriviaOnlyFileIsEmpty() {
        final SyntaxTree tree = SyntaxFixtures.commentOnly();
        final SyntaxNode root = tree.root();

        assertAll(
                () -> assertThat(root.text()).isEmpty(),
                () -> assertThat(root.fullText()).isEqualTo("# c\n"),
                () -> assertThat(tree.text()).isEqualTo(root.fullText()));
    }

    @Test
    @DisplayName("reference-valued filters reject null")
    void filtersRejectNull() {
        final SyntaxNode root = SyntaxFixtures.config().root();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> root.child((de.splatgames.aether.nodes.kind.SyntaxKind) null)),
                () -> assertThatNullPointerException().isThrownBy(() -> root.child((KindSet) null)),
                () -> assertThatNullPointerException().isThrownBy(() -> root.children(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> root.token((de.splatgames.aether.nodes.kind.SyntaxKind) null)),
                () -> assertThatNullPointerException().isThrownBy(() -> root.token((KindSet) null)));
    }
}
