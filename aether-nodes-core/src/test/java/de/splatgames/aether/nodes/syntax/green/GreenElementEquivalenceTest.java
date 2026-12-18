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

package de.splatgames.aether.nodes.syntax.green;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.BINARY;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.COMMENT;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.LIST;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.NUMBER;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.PLUS;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.WHITESPACE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative structural equivalence independently of identity and interning.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenElementEquivalenceTest {

    @Test
    @DisplayName("equivalence is reflexive and matches independently built trees")
    void comparesEquivalentTrees() {
        final GreenNode first = tree(" ", "2");
        final GreenNode second = tree(" ", "2");

        assertAll(
                () -> assertThat(first.isEquivalentTo(first)).isTrue(),
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first.isEquivalentTo(second)).isTrue(),
                () -> assertThat(second.isEquivalentTo(first)).isTrue());
    }

    @Test
    @DisplayName("different trivia token text kind arity and child order are not equivalent")
    void rejectsStructuralDifferences() {
        final GreenNode base = tree(" ", "2");
        final GreenNode trivia = tree("#", "2");
        final GreenNode text = tree(" ", "3");
        final GreenNode kind = GreenNode.of(LIST, base.children());
        final GreenNode arity = GreenNode.of(BINARY, List.of(base.child(0), base.child(1)));
        final GreenNode order = GreenNode.of(
                BINARY, List.of(base.child(2), base.child(1), base.child(0)));

        assertAll(
                () -> assertThat(base.isEquivalentTo(trivia)).isFalse(),
                () -> assertThat(base.isEquivalentTo(text)).isFalse(),
                () -> assertThat(base.isEquivalentTo(kind)).isFalse(),
                () -> assertThat(base.isEquivalentTo(arity)).isFalse(),
                () -> assertThat(base.isEquivalentTo(order)).isFalse(),
                () -> assertThat(base.isEquivalentTo(base.child(0))).isFalse());
    }

    @Test
    @DisplayName("nested final-child differences retain distinct structural hashes")
    void preservesFinalChildHashEntropyAcrossNesting() {
        GreenElement first = GreenToken.of(NUMBER, "first");
        GreenElement second = GreenToken.of(NUMBER, "second");
        for (int depth = 0; depth < 5; depth++) {
            first = GreenNode.of(LIST, List.of(first));
            second = GreenNode.of(LIST, List.of(second));
        }

        final GreenElement nestedFirst = first;
        final GreenElement nestedSecond = second;
        assertAll(
                () -> assertThat(GreenElements.structuralHash(nestedFirst))
                        .isNotEqualTo(GreenElements.structuralHash(nestedSecond)),
                () -> assertThat(nestedFirst.isEquivalentTo(nestedSecond)).isFalse());
    }

    @Test
    @DisplayName("null comparison is rejected")
    void rejectsNullComparison() {
        final GreenNode node = tree(" ", "2");

        assertThatNullPointerException()
                .isThrownBy(() -> node.isEquivalentTo(null))
                .withMessage("other");
    }

    @Test
    @DisplayName("interned and non-interned builds of one value are equivalent")
    void comparesAcrossInterning() {
        final GreenNode plain = tree(" ", "2");
        final GreenCache cache = GreenCache.create();
        final GreenToken one = cache.token(NUMBER, "1", List.of(), List.of());
        final GreenToken plus = cache.token(
                PLUS, "+", List.of(new GreenTrivia(WHITESPACE, " ")), List.of());
        final GreenToken two = cache.token(NUMBER, "2", List.of(), List.of());
        final GreenNode interned = cache.node(BINARY, List.of(one, plus, two));

        assertThat(plain.isEquivalentTo(interned)).isTrue();
    }

    /**
     * Builds one non-interned three-child expression tree.
     *
     * @param leading exact trivia before the operator
     * @param right exact right-operand text
     * @return a fresh tree
     */
    @NotNull
    private static GreenNode tree(@NotNull final String leading, @NotNull final String right) {
        final GreenTrivia trivia = leading.equals("#")
                ? new GreenTrivia(COMMENT, leading) : new GreenTrivia(WHITESPACE, leading);
        final GreenToken plus = GreenToken.of(PLUS, "+", List.of(trivia), List.of());
        return GreenNode.of(BINARY, List.of(GreenFixtures.token("1"), plus, GreenFixtures.token(right)));
    }
}
