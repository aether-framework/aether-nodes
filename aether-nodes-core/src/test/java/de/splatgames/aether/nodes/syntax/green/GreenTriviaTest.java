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

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.COMMENT;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.NUMBER;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.WHITESPACE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies green-trivia validation, value equality and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenTriviaTest {

    @Test
    @DisplayName("record accessors retain the trivia kind and exact text")
    void retainsComponents() {
        final GreenTrivia trivia = new GreenTrivia(WHITESPACE, " \r\n");

        assertAll(
                () -> assertThat(trivia.kind()).isSameAs(WHITESPACE),
                () -> assertThat(trivia.text()).isEqualTo(" \r\n"));
    }

    @Test
    @DisplayName("non-trivia kinds and empty text are rejected with stable messages")
    void rejectsInvalidValues() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new GreenTrivia(NUMBER, " "))
                        .withMessage("trivia kind required, got calc:NUMBER"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new GreenTrivia(WHITESPACE, ""))
                        .withMessage("trivia text must not be empty"));
    }

    @Test
    @DisplayName("null components are rejected by name")
    void rejectsNullComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new GreenTrivia(null, " "))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new GreenTrivia(WHITESPACE, null))
                        .withMessage("text"));
    }

    @Test
    @DisplayName("record equality uses kind identity and text value")
    void comparesRecordComponents() {
        final GreenTrivia first = new GreenTrivia(WHITESPACE, " ");
        final GreenTrivia same = new GreenTrivia(WHITESPACE, " ");
        final SyntaxKind isolatedKind = KindRegistry.create()
                .register("calc", "WHITESPACE", KindSpec.trivia());
        final GreenTrivia isolated = new GreenTrivia(isolatedKind, " ");

        assertAll(
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first.hashCode()).isEqualTo(same.hashCode()),
                () -> assertThat(first).isNotEqualTo(isolated));
    }

    @Test
    @DisplayName("toString quotes a short comment and bounds a large comment")
    void rendersBoundedText() {
        final GreenTrivia shortComment = new GreenTrivia(COMMENT, "# c");
        final GreenTrivia longComment = new GreenTrivia(COMMENT, "x".repeat(100_000));
        final String rendered = longComment.toString();

        assertAll(
                () -> assertThat(shortComment).hasToString("COMMENT \"# c\""),
                () -> assertThat(rendered).hasSizeLessThanOrEqualTo(48),
                () -> assertThat(rendered).endsWith("...\""),
                () -> assertThat(rendered).doesNotContain("\n", "\r"));
    }
}
