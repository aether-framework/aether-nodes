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

package de.splatgames.aether.nodes.preprocess.text.internal;

import de.splatgames.aether.nodes.preprocess.text.SubstitutionSyntax;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded substitution parsing, argument nesting, and malformed-input recovery.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SubstitutionParserTest {

    /**
     * Standard syntax used by the text engine fixture.
     */
    @NotNull
    private static final SubstitutionSyntax SYNTAX = SubstitutionSyntax.delimited("${", "}").withEscape("$${");

    @Test
    @DisplayName("parses bare and explicit-empty invocations")
    void parsesBasicInvocations() {
        final SubstitutionParser.Invocation bare = invocation("${X}", 0, 4, SYNTAX);
        final SubstitutionParser.Invocation empty = invocation("${f()}", 0, 6, SYNTAX);

        assertAll(
                () -> assertThat(bare.nameStart()).isEqualTo(2),
                () -> assertThat(bare.nameEnd()).isEqualTo(3),
                () -> assertThat(bare.hasArgumentList()).isFalse(),
                () -> assertThat(bare.argumentCount()).isZero(),
                () -> assertThat(bare.end()).isEqualTo(4),
                () -> assertThat(empty.hasArgumentList()).isTrue(),
                () -> assertThat(empty.argumentCount()).isEqualTo(1),
                () -> assertThat(empty.argumentStart(0)).isEqualTo(4),
                () -> assertThat(empty.argumentEnd(0)).isEqualTo(4),
                () -> assertThat(empty.end()).isEqualTo(6));
    }

    @Test
    @DisplayName("trims arguments and keeps nested invocations quotes and parentheses together")
    void parsesNestedArguments() {
        final String text = "${f(${g(1,2)}, \"a,b\", (x,y))}";
        final SubstitutionParser.Invocation invocation = invocation(text, 0, text.length(), SYNTAX);

        assertAll(
                () -> assertThat(invocation.argumentCount()).isEqualTo(3),
                () -> assertThat(text.substring(invocation.argumentStart(0), invocation.argumentEnd(0)))
                        .isEqualTo("${g(1,2)}"),
                () -> assertThat(text.substring(invocation.argumentStart(1), invocation.argumentEnd(1)))
                        .isEqualTo("\"a,b\""),
                () -> assertThat(text.substring(invocation.argumentStart(2), invocation.argumentEnd(2)))
                        .isEqualTo("(x,y)"),
                () -> assertThat(invocation.end()).isEqualTo(text.length()));
    }

    @Test
    @DisplayName("an opener without a following name is literal")
    void treatsNonNamesAsLiteral() {
        assertAll(
                () -> assertThat(SubstitutionParser.parse("${ x}", 0, 5, SYNTAX))
                        .isEqualTo(new SubstitutionParser.Literal(2)),
                () -> assertThat(SubstitutionParser.parse("${1}", 0, 4, SYNTAX))
                        .isEqualTo(new SubstitutionParser.Literal(2)),
                () -> assertThat(SubstitutionParser.parse("${", 0, 2, SYNTAX))
                        .isEqualTo(new SubstitutionParser.Literal(2)));
    }

    @Test
    @DisplayName("a parsed name without one complete closing form is unterminated")
    void reportsUnterminatedForms() {
        assertUnterminated("${a b}", 3);
        assertUnterminated("${a", 3);
        assertUnterminated("${f(a", 3);
        assertUnterminated("${f(a)x}", 3);
        assertUnterminated("${f(\"a)}", 3);
    }

    @Test
    @DisplayName("the parse limit prevents invocations from crossing a line")
    void respectsLimit() {
        final SubstitutionParser.Result result = SubstitutionParser.parse("${X\n}", 0, 3, SYNTAX);

        assertThat(result).isEqualTo(new SubstitutionParser.Unterminated(2, 3, 3));
    }

    @Test
    @DisplayName("equal opening and closing delimiters do not track nested invocations")
    void handlesEqualDelimiters() {
        final SubstitutionSyntax syntax = SubstitutionSyntax.delimited("%", "%");
        final SubstitutionParser.Invocation bare = invocation("%A%", 0, 3, syntax);
        final SubstitutionParser.Invocation nestedText = invocation("%f(%x%)%", 0, 8, syntax);

        assertAll(
                () -> assertThat(bare.nameStart()).isEqualTo(1),
                () -> assertThat(bare.end()).isEqualTo(3),
                () -> assertThat(nestedText.argumentCount()).isEqualTo(1),
                () -> assertThat("%f(%x%)%".substring(
                        nestedText.argumentStart(0), nestedText.argumentEnd(0))).isEqualTo("%x%"));
    }

    @Test
    @DisplayName("rejects disabled syntax and a position without the configured opener")
    void rejectsApiMisuse() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SubstitutionParser.parse("x", 0, 1, SubstitutionSyntax.none())),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SubstitutionParser.parse("text", 0, 4, SYNTAX)));
    }

    /**
     * Extracts a completed invocation result.
     *
     * @param text the parsed text
     * @param start the opening-delimiter offset
     * @param limit the exclusive parse limit
     * @param syntax the substitution syntax
     * @return the completed invocation
     */
    @NotNull
    private static SubstitutionParser.Invocation invocation(@NotNull final String text,
            final int start,
            final int limit,
            @NotNull final SubstitutionSyntax syntax) {
        return (SubstitutionParser.Invocation) SubstitutionParser.parse(text, start, limit, syntax);
    }

    /**
     * Asserts the standard unterminated-name bounds.
     *
     * @param text the malformed invocation
     * @param nameEnd the expected name end and resume offset
     */
    private static void assertUnterminated(@NotNull final String text, final int nameEnd) {
        assertThat(SubstitutionParser.parse(text, 0, text.length(), SYNTAX))
                .isEqualTo(new SubstitutionParser.Unterminated(2, nameEnd, nameEnd));
    }
}
