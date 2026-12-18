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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.kind.KindSet;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies literal end-to-end expected and found message rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpectedMessageTest {

    @Test
    @DisplayName("one, two and three expected items use the documented joins")
    void rendersJoinShapes() {
        final String one = expectedMessage(parser -> parser.at(TestParsers.kind(ParseKind.SEMI)));
        final String two = expectedMessage(parser -> {
            parser.at(TestParsers.kind(ParseKind.R_PAREN));
            parser.at(TestParsers.kind(ParseKind.COMMA));
        });
        final String three = expectedMessage(parser -> {
            parser.expected("ident");
            parser.expected("number");
            parser.at(TestParsers.kind(ParseKind.L_PAREN));
        });

        assertAll(
                () -> assertThat(one).isEqualTo("expected `;`, found `x`"),
                () -> assertThat(two).isEqualTo("expected `)` or `,`, found `x`"),
                () -> assertThat(three).isEqualTo("expected ident, number or `(`, found `x`"));
    }

    @Test
    @DisplayName("kind-set expansion is ascending and removes a kind recorded directly")
    void expandsKindSetsInRegistryOrder() {
        final String message = expectedMessage(parser -> {
            parser.at(TestParsers.kind(ParseKind.IDENT));
            parser.atAny(KindSet.of(TestParsers.kind(ParseKind.IDENT),
                    TestParsers.kind(ParseKind.PLUS), TestParsers.kind(ParseKind.SEMI)));
        });

        assertThat(message).isEqualTo("expected ident, `+` or `;`, found `x`");
    }

    @Test
    @DisplayName("an empty expected set falls back to unexpected-token wording")
    void fallsBackWhenEmpty() {
        final ParseResult<Void> result = TestParsers.result(
                TestParsers.buffer(TestParsers.piece(ParseKind.PLUS, "+")), ParseOptions.defaults(), parser -> {
                    parser.errorExpected();
                    parser.bump();
                    return null;
                });

        assertAll(
                () -> assertThat(result.diagnostics().getFirst().code()).isSameAs(ParseCodes.UNEXPECTED_TOKEN),
                () -> assertThat(result.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("unexpected `+`"));
    }

    @Test
    @DisplayName("found text escapes control characters and truncates long UTF-16 spellings")
    void rendersEscapedFoundText() {
        final String spelling = "😀\n" + "a".repeat(40);
        final ParseResult<Void> result = TestParsers.result(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, spelling)), ParseOptions.defaults(), parser -> {
                    parser.at(TestParsers.kind(ParseKind.SEMI));
                    parser.errorExpected();
                    parser.bump();
                    return null;
                });

        assertThat(result.diagnostics().getFirst().message().toPlainString())
                .isEqualTo("expected `;`, found `😀\\n" + "a".repeat(29) + "...`");
    }

    /**
     * Records expectations against one identifier, reports them and returns the plain message.
     *
     * @param action expectation-recording action
     * @return the emitted diagnostic message
     */
    @NotNull
    private static String expectedMessage(@NotNull final java.util.function.Consumer<Parser> action) {
        final ParseResult<Void> result = TestParsers.result(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "x")), ParseOptions.defaults(), parser -> {
                    action.accept(parser);
                    parser.errorExpected();
                    parser.bump();
                    return null;
                });
        return result.diagnostics().getFirst().message().toPlainString();
    }
}
