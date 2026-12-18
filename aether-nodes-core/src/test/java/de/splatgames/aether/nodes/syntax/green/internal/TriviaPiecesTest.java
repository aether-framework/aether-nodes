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

package de.splatgames.aether.nodes.syntax.green.internal;

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.RandomAccess;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable trivia-list metadata, identities, values and list behaviour.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TriviaPiecesTest {

    /**
     * Owns isolated trivia kinds for internal list tests.
     */
    private static final KindRegistry REGISTRY = KindRegistry.create();

    /**
     * Whitespace fixture kind.
     */
    private static final SyntaxKind WHITESPACE = REGISTRY.register("internal", "WS", KindSpec.trivia());

    /**
     * Comment fixture kind.
     */
    private static final SyntaxKind COMMENT = REGISTRY.register("internal", "COMMENT", KindSpec.comment());

    @Test
    @DisplayName("all empty factories return the one shared empty identity")
    void sharesEmptyInstance() {
        assertAll(
                () -> assertThat(TriviaPieces.of(List.of(), "leading")).isSameAs(TriviaPieces.EMPTY),
                () -> assertThat(TriviaPieces.of(new GreenTrivia[0], 0)).isSameAs(TriviaPieces.EMPTY),
                () -> assertThat(TriviaPieces.EMPTY.textLength()).isZero(),
                () -> assertThat(TriviaPieces.EMPTY.hash()).isZero());
    }

    @Test
    @DisplayName("list stores exact lengths ordered hash and concatenated text")
    void storesMetadataAndText() {
        final GreenTrivia space = new GreenTrivia(WHITESPACE, " ");
        final GreenTrivia comment = new GreenTrivia(COMMENT, "# c");
        final TriviaPieces pieces = TriviaPieces.of(List.of(space, comment), "leading");
        final int expectedHash = 547_387_268;
        final StringBuilder out = new StringBuilder("prefix:");
        pieces.writeText(out);

        assertAll(
                () -> assertThat(pieces).isInstanceOf(RandomAccess.class),
                () -> assertThat(pieces).containsExactly(space, comment),
                () -> assertThat(pieces.textLength()).isEqualTo(4),
                () -> assertThat(pieces.hash()).isEqualTo(expectedHash),
                () -> assertThat(out).hasToString("prefix: # c"),
                () -> assertThat(pieces).isEqualTo(List.of(space, comment)),
                () -> assertThatThrownBy(() -> pieces.add(space))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("identity matching differs from value equivalence")
    void distinguishesIdentityAndValueKeys() {
        final GreenTrivia stored = new GreenTrivia(WHITESPACE, " ");
        final GreenTrivia equalValue = new GreenTrivia(WHITESPACE, " ");
        final TriviaPieces pieces = TriviaPieces.of(List.of(stored), "leading");
        final TriviaPieces equivalent = TriviaPieces.of(List.of(equalValue), "leading");

        assertAll(
                () -> assertThat(pieces.matches(new GreenTrivia[]{stored}, 1)).isTrue(),
                () -> assertThat(pieces.matches(new GreenTrivia[]{equalValue}, 1)).isFalse(),
                () -> assertThat(pieces.isEquivalentTo(equivalent)).isTrue());
    }

    @Test
    @DisplayName("factory copies input and reports null elements by caller-selected index")
    void copiesAndValidatesInput() {
        final GreenTrivia space = new GreenTrivia(WHITESPACE, " ");
        final List<GreenTrivia> withNull = Arrays.asList(null, space);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TriviaPieces.of(withNull, "leading"))
                        .withMessage("leading[0]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TriviaPieces.of(null, "leading"))
                        .withMessage("pieces"));
    }
}
