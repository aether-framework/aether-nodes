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

package de.splatgames.aether.nodes.examples.calc;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.testkit.Expect;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies calculator values, diagnostics, bounds and malformed-input recovery.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CalculatorTest {

    @Test
    @DisplayName("the default expression evaluates with unary and binary precedence")
    void evaluatesTheDefaultExpression() {
        final LanguageResult<Long> result = Calculator.evaluate("1 + 2 * (3 - -4)");

        assertAll(
                () -> assertEquals(15L, result.valueOrThrow()),
                () -> assertEquals(InputStatus.COMPLETE, result.status()),
                () -> assertFalse(result.hasErrors()));
    }

    @Test
    @DisplayName("a missing operand returns a recovered value and one positioned diagnostic")
    void reportsAMissingOperand() {
        final LanguageResult<Long> result = Calculator.evaluate("1 + * 2");

        Expect.expect("""
                error[AN0200]: expected expression, found `*`
                 --> <input>:1:4
                  |
                1 | 1 + * 2
                  |    ^

                error: aborting due to 1 previous error
                """).assertMatches(result.render());
        assertAll(
                () -> assertEquals(1L, result.value()),
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertTrue(result.hasErrors()),
                () -> assertEquals(List.of("AN0200"), codes(result)));
    }

    @Test
    @DisplayName("empty and trivia-only input are incomplete at their respective ends")
    void emptyInputIsIncomplete() {
        final LanguageResult<Long> empty = Calculator.evaluate("");
        final LanguageResult<Long> spaces = Calculator.evaluate("   ");

        assertAll(
                () -> assertNull(empty.value()),
                () -> assertEquals(InputStatus.INCOMPLETE, empty.status()),
                () -> assertEquals(0, primary(empty).start()),
                () -> assertEquals(0, primary(empty).end()),
                () -> assertNull(spaces.value()),
                () -> assertEquals(InputStatus.INCOMPLETE, spaces.status()),
                () -> assertEquals(3, primary(spaces).start()),
                () -> assertEquals(3, primary(spaces).end()),
                () -> assertEquals(List.of("AN0200"), codes(empty)),
                () -> assertEquals(List.of("AN0200"), codes(spaces)));
    }

    @Test
    @DisplayName("one unclosed parenthesis reports an incomplete expression and preserves its value")
    void unclosedParenthesisIsIncomplete() {
        final LanguageResult<Long> result = Calculator.evaluate("(1 + 2");

        assertAll(
                () -> assertEquals(3L, result.value()),
                () -> assertEquals(InputStatus.INCOMPLETE, result.status()),
                () -> assertEquals(List.of("AN0200"), codes(result)));
    }

    @Test
    @DisplayName("fifty unclosed parentheses remain an ordinary incomplete input")
    void fiftyUnclosedParenthesesStayIncomplete() {
        final LanguageResult<Long> result = Calculator.evaluate("(".repeat(50) + "1");

        assertAll(
                () -> assertEquals(1L, result.value()),
                () -> assertEquals(InputStatus.INCOMPLETE, result.status()),
                () -> assertEquals(List.of("AN0200"), codes(result)));
    }

    @ParameterizedTest(name = "depth {0}")
    @ValueSource(ints = {51, 100, 511})
    @DisplayName("deeper unclosed parentheses remain ordinary incomplete input")
    void deeperUnclosedParenthesesStayIncomplete(final int depth) {
        final LanguageResult<Long> result = Calculator.evaluate("(".repeat(depth) + "1");

        assertAll(
                () -> assertEquals(1L, result.value()),
                () -> assertEquals(InputStatus.INCOMPLETE, result.status()),
                () -> assertEquals(List.of("AN0200"), codes(result)));
    }

    @Test
    @DisplayName("unclosed parentheses beyond available grammar nesting report only AN0202")
    void unclosedParenthesesPastNestingLimitStayBounded() {
        final LanguageResult<Long> result = Calculator.evaluate("(".repeat(512) + "1");

        assertAll(
                () -> assertEquals(0L, result.value()),
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertEquals(List.of("AN0202"), codes(result)));
    }

    @Test
    @DisplayName("the largest signed long literal is accepted exactly")
    void largestLongIsAccepted() {
        final LanguageResult<Long> result = Calculator.evaluate("9223372036854775807");

        assertAll(
                () -> assertEquals(Long.MAX_VALUE, result.valueOrThrow()),
                () -> assertEquals(InputStatus.COMPLETE, result.status()));
    }

    @Test
    @DisplayName("a literal one above the long range reports AN0103 over the full spelling")
    void tooLargeLiteralReportsAn0103() {
        final LanguageResult<Long> result = Calculator.evaluate("9223372036854775808");

        assertAll(
                () -> assertEquals(0L, result.value()),
                () -> assertEquals(List.of("AN0103"), codes(result)),
                () -> assertEquals(0, primary(result).start()),
                () -> assertEquals(19, primary(result).end()),
                () -> assertEquals(InputStatus.INCOMPLETE, result.status()));
    }

    @Test
    @DisplayName("the minimum signed long spelling overflows before prefix negation")
    void minimumLongIsNotWritable() {
        final LanguageResult<Long> result = Calculator.evaluate("-9223372036854775808");

        assertAll(
                () -> assertEquals(0L, result.value()),
                () -> assertEquals(List.of("AN0103"), codes(result)),
                () -> assertEquals(1, primary(result).start()),
                () -> assertEquals(20, primary(result).end()));
    }

    @Test
    @DisplayName("arithmetic overflow follows Java long wrap-around")
    void overflowWraps() {
        final LanguageResult<Long> result = Calculator.evaluate("9223372036854775807 + 1");

        assertAll(
                () -> assertEquals(Long.MIN_VALUE, result.valueOrThrow()),
                () -> assertFalse(result.hasErrors()));
    }

    @Test
    @DisplayName("operator precedence, left associativity and nested prefix operators are stable")
    void precedenceAndAssociativity() {
        assertAll(
                () -> assertEquals(10L, Calculator.evaluate("2 * 3 + 4").valueOrThrow()),
                () -> assertEquals(1L, Calculator.evaluate("3 - 1 - 1").valueOrThrow()),
                () -> assertEquals(5L, Calculator.evaluate("--5").valueOrThrow()),
                () -> assertEquals(-6L, Calculator.evaluate("-2 * 3").valueOrThrow()),
                () -> assertEquals(1L, Calculator.evaluate("((((1))))").valueOrThrow()));
    }

    @Test
    @DisplayName("a second literal after an expression reports AN0203")
    void trailingInputReportsAn0203() {
        final LanguageResult<Long> result = Calculator.evaluate("1 2");

        assertAll(
                () -> assertEquals(1L, result.value()),
                () -> assertEquals(List.of("AN0203"), codes(result)),
                () -> assertEquals(InputStatus.INVALID, result.status()));
    }

    @Test
    @DisplayName("lexer diagnostics precede the parser's trailing-input diagnostic")
    void unknownCharacterThenTrailing() {
        final LanguageResult<Long> result = Calculator.evaluate("1 $ 2");

        assertAll(
                () -> assertEquals(1L, result.value()),
                () -> assertEquals(List.of("AN0100", "AN0203"), codes(result)));
    }

    @Test
    @DisplayName("a non-breaking space is not pattern whitespace")
    void nonBreakingSpace() {
        final LanguageResult<Long> result = Calculator.evaluate("1 + 2");

        assertAll(
                () -> assertEquals(1L, result.value()),
                () -> assertEquals(List.of("AN0100", "AN0203"), codes(result)),
                () -> assertEquals(1, primary(result).start()),
                () -> assertEquals(2, primary(result).end()));
    }

    @Test
    @DisplayName("an unexpected supplementary code point occupies two UTF-16 units")
    void surrogatePair() {
        final LanguageResult<Long> result = Calculator.evaluate("1 + 😀");

        assertAll(
                () -> assertEquals(1L, result.value()),
                () -> assertEquals(List.of("AN0100", "AN0200"), codes(result)),
                () -> assertEquals(4, primary(result).start()),
                () -> assertEquals(6, primary(result).end()));
    }

    @Test
    @DisplayName("balanced nesting beyond the configured limit reports AN0202 once without throwing")
    void deepBalancedNestingReportsAn0202Once() {
        final String input = "(".repeat(600) + "1" + ")".repeat(600);
        final LanguageResult<Long> result = Calculator.evaluate(input);

        assertAll(
                () -> assertEquals(List.of("AN0202"), codes(result)),
                () -> assertTrue(result.hasErrors()));
    }

    @Test
    @DisplayName("valueOrThrow converts malformed input diagnostics to DiagnosticException")
    void valueOrThrowThrowsDiagnosticException() {
        final LanguageResult<Long> result = Calculator.evaluate("1 +");

        assertThrows(DiagnosticException.class, result::valueOrThrow);
    }

    @Test
    @DisplayName("evaluate rejects null text")
    void nullTextIsRejected() {
        @Nullable final String text = null;

        final NullPointerException failure = assertThrows(
                NullPointerException.class, () -> Calculator.evaluate(text));
        assertEquals("text", failure.getMessage());
    }

    /**
     * Returns diagnostic ids in stable result order.
     *
     * @param result the finished language result
     * @return diagnostic ids in order
     */
    @NotNull
    private static List<String> codes(@NotNull final LanguageResult<?> result) {
        return result.diagnostics().stream()
                .map(Diagnostic::code)
                .map(Objects::requireNonNull)
                .map(code -> code.id())
                .toList();
    }

    /**
     * Returns the first diagnostic's primary span.
     *
     * @param result the finished result with at least one labelled diagnostic
     * @return the first label span
     */
    @NotNull
    private static Span primary(@NotNull final LanguageResult<?> result) {
        return result.diagnostics().get(0).labels().getFirst().span();
    }
}
