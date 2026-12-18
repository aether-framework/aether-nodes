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

import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies common positioned-element hierarchy, span and navigation contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxElementTest {

    @Test
    @DisplayName("the sealed element hierarchy is permanently limited to nodes and tokens")
    void permittedSetIsFrozen() {
        assertThat(SyntaxElement.class.getPermittedSubclasses())
                .containsExactlyInAnyOrder(SyntaxNode.class, SyntaxToken.class);
    }

    @Test
    @DisplayName("attached elements expose semantic and complete source spans")
    void attachedElementsExposeSpans() {
        final SourceId unit = SourceId.of(3);
        final SyntaxNode entry = SyntaxFixtures.config().withUnit(unit).root().children().getFirst();

        assertAll(
                () -> assertThat(entry.span()).isEqualTo(Span.of(unit, 0, 5)),
                () -> assertThat(entry.fullSpan()).isEqualTo(Span.of(unit, 0, 10)));
    }

    @Test
    @DisplayName("detached elements reject both source-span operations")
    void detachedElementsRejectSpans() {
        final SyntaxNode entry = SyntaxFixtures.config().root().children().getFirst();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(entry::span)
                        .withMessageContaining("tree is detached"),
                () -> assertThatIllegalStateException().isThrownBy(entry::fullSpan)
                        .withMessageContaining("withUnit"));
    }

    @Test
    @DisplayName("ancestors are strict nearest-first and re-iterable")
    void ancestorsAreNearestFirst() {
        final SyntaxNode root = SyntaxFixtures.config().root();
        final SyntaxToken integer = root.children().getFirst().child(SyntaxFixtures.VALUE)
                .token(SyntaxFixtures.INT);
        final List<String> first = new ArrayList<>();
        final List<String> second = new ArrayList<>();
        integer.ancestors().forEach(node -> first.add(node.kind().name()));
        integer.ancestors().forEach(node -> second.add(node.kind().name()));

        assertAll(
                () -> assertThat(first).containsExactly("VALUE", "ENTRY", "FILE"),
                () -> assertThat(second).isEqualTo(first),
                () -> assertThat(root.ancestors()).isEmpty());
    }

    @Test
    @DisplayName("unfiltered direct sibling navigation returns null at sequence edges")
    void unfilteredSiblingNavigationHonorsEdges() {
        final SyntaxNode entry = SyntaxFixtures.config().root().children().getFirst();
        final SyntaxElement first = entry.element(0);
        final SyntaxElement last = entry.element(2);

        assertAll(
                () -> assertThat(first.previousSiblingOrToken()).isNull(),
                () -> assertThat(first.nextSiblingOrToken().kind()).isEqualTo(SyntaxFixtures.EQ),
                () -> assertThat(last.nextSiblingOrToken()).isNull(),
                () -> assertThat(last.previousSiblingOrToken().kind()).isEqualTo(SyntaxFixtures.EQ));
    }
}
