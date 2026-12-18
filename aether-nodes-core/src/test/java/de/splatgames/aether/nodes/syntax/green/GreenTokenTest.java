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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.BAD;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.BINARY;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.COMMENT;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.EOF;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.NUMBER;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.WHITESPACE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact token text, trivia storage, copies, validation and rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenTokenTest {

    @Test
    @DisplayName("a token without trivia exposes exact text and zero trivia lengths")
    void createsTokenWithoutTrivia() {
        final GreenToken token = GreenToken.of(NUMBER, "42");

        assertAll(
                () -> assertThat(token.kind()).isSameAs(NUMBER),
                () -> assertThat(token.textLength()).isEqualTo(2),
                () -> assertThat(token.tokenText()).isEqualTo("42"),
                () -> assertThat(token.text()).isEqualTo("42"),
                () -> assertThat(token.leadingTrivia()).isEmpty(),
                () -> assertThat(token.trailingTrivia()).isEmpty(),
                () -> assertThat(token.leadingLength()).isZero(),
                () -> assertThat(token.trailingLength()).isZero(),
                () -> assertThat(token.containsError()).isFalse());
    }

    @Test
    @DisplayName("leading and trailing trivia contribute exact full text and lengths")
    void retainsTriviaInDocumentOrder() {
        final GreenTrivia space = new GreenTrivia(WHITESPACE, " ");
        final GreenTrivia comment = new GreenTrivia(COMMENT, "# c");
        final GreenToken token = GreenToken.of(NUMBER, "42", List.of(space), List.of(space, comment));

        assertAll(
                () -> assertThat(token.textLength()).isEqualTo(7),
                () -> assertThat(token.text()).isEqualTo(" 42 # c"),
                () -> assertThat(token.leadingLength()).isEqualTo(1),
                () -> assertThat(token.trailingLength()).isEqualTo(4),
                () -> assertThat(token.trailingTrivia()).containsExactly(space, comment));
    }

    @Test
    @DisplayName("empty EOF text and arbitrary UTF-16 token text round-trip unchanged")
    void acceptsZeroWidthAndArbitraryUtf16() {
        final GreenToken eof = GreenToken.of(EOF, "");
        final String unusual = "\r\n" + (char) 0xFEFF + (char) 0xD800 + "x";
        final GreenToken token = GreenToken.of(NUMBER, unusual);

        assertAll(
                () -> assertThat(eof.textLength()).isZero(),
                () -> assertThat(eof.text()).isEmpty(),
                () -> assertThat(token.text()).isEqualTo(unusual),
                () -> assertThat(token.textLength()).isEqualTo(5));
    }

    @Test
    @DisplayName("node and trivia kinds are rejected with their qualified names")
    void rejectsInvalidKindCategories() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> GreenToken.of(BINARY, "x"))
                        .withMessage("token kind required, got calc:BINARY"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> GreenToken.of(WHITESPACE, " "))
                        .withMessage("a trivia kind cannot be a token, got calc:WHITESPACE"));
    }

    @Test
    @DisplayName("null arguments and null trivia elements are rejected by indexed name")
    void rejectsNullInputs() {
        final List<GreenTrivia> withNull = Arrays.asList(new GreenTrivia(WHITESPACE, " "), null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> GreenToken.of(null, "x"))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> GreenToken.of(NUMBER, null))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> GreenToken.of(NUMBER, "x", null, List.of()))
                        .withMessage("leading"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> GreenToken.of(NUMBER, "x", List.of(), null))
                        .withMessage("trailing"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> GreenToken.of(NUMBER, "x", withNull, List.of()))
                        .withMessage("leading[1]"));
    }

    @Test
    @DisplayName("token construction rejects trivia text-length overflow before integer wraparound")
    void rejectsTriviaTextLengthOverflow() {
        final GreenTrivia shared = new GreenTrivia(WHITESPACE, " ".repeat(1_000_000));
        final List<GreenTrivia> leading = new ArrayList<>(3_000);
        for (int index = 0; index < 3_000; index++) {
            leading.add(shared);
        }

        assertThatIllegalArgumentException()
                .isThrownBy(() -> GreenToken.of(NUMBER, "", leading, List.of()))
                .withMessage("green text length exceeds Integer.MAX_VALUE");
    }

    @Test
    @DisplayName("all empty trivia views share one immutable identity")
    void sharesEmptyTriviaStorage() {
        final GreenToken first = GreenToken.of(NUMBER, "1");
        final GreenToken second = GreenToken.of(NUMBER, "2");

        assertAll(
                () -> assertThat(first.leadingTrivia()).isSameAs(second.leadingTrivia()),
                () -> assertThat(first.trailingTrivia()).isSameAs(second.trailingTrivia()),
                () -> assertThat(first.leadingTrivia())
                        .isSameAs(first.trailingTrivia()));
    }

    @Test
    @DisplayName("copy methods always allocate and preserve values not replaced")
    void copiesWithOneReplacement() {
        final GreenTrivia space = new GreenTrivia(WHITESPACE, " ");
        final GreenTrivia comment = new GreenTrivia(COMMENT, "#");
        final GreenToken original = GreenToken.of(NUMBER, "42", List.of(space), List.of(comment));
        final GreenToken textCopy = original.withTokenText("7");
        final GreenToken leadingCopy = original.withLeadingTrivia(List.of(comment));
        final GreenToken trailingCopy = original.withTrailingTrivia(List.of(space));

        assertAll(
                () -> assertThat(textCopy).isNotSameAs(original),
                () -> assertThat(textCopy.text()).isEqualTo(" 7#"),
                () -> assertThat(textCopy.leadingTrivia()).isSameAs(original.leadingTrivia()),
                () -> assertThat(leadingCopy.text()).isEqualTo("#42#"),
                () -> assertThat(leadingCopy.trailingTrivia()).isSameAs(original.trailingTrivia()),
                () -> assertThat(trailingCopy.text()).isEqualTo(" 42 "),
                () -> assertThat(trailingCopy.leadingTrivia()).isSameAs(original.leadingTrivia()),
                () -> assertThat(original.withTokenText("42")).isNotSameAs(original));
    }

    @Test
    @DisplayName("only an error-token kind sets the token error flag")
    void derivesErrorFlagFromKind() {
        assertAll(
                () -> assertThat(GreenToken.of(NUMBER, "x").containsError()).isFalse(),
                () -> assertThat(GreenToken.of(BAD, "?").containsError()).isTrue());
    }

    @Test
    @DisplayName("token rendering bounds and escapes the excerpt")
    void rendersBoundedEscapedExcerpt() {
        final GreenToken token = GreenToken.of(BAD, "\n\"" + "x".repeat(50));
        final String rendered = token.toString();

        assertAll(
                () -> assertThat(rendered).startsWith("BAD len=52 \"\\n\\\""),
                () -> assertThat(rendered).contains("...\" leading=0 trailing=0"),
                () -> assertThat(rendered).doesNotContain("\n", "\r"));
    }

    @Test
    @DisplayName("factory copies trivia lists before callers mutate them")
    void defensivelyCopiesTriviaLists() {
        final ArrayList<GreenTrivia> leading = new ArrayList<>();
        leading.add(new GreenTrivia(WHITESPACE, " "));
        final GreenToken token = GreenToken.of(NUMBER, "1", leading, List.of());

        leading.clear();

        assertAll(
                () -> assertThat(token.leadingTrivia()).hasSize(1),
                () -> assertThat(token.text()).isEqualTo(" 1"));
    }
}
