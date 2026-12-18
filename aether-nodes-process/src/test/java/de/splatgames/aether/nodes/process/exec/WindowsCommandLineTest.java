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

package de.splatgames.aether.nodes.process.exec;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies Microsoft C runtime quoting, parsing, round trips, and response-file thresholds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WindowsCommandLineTest {

    /**
     * Characters covering JDK whitespace, shell punctuation, quotes, and surrogate handling.
     */
    @NotNull
    private static final char[] ROUND_TRIP_ALPHABET = {
            'a', '\\', '"', '*', '?', '%', '^', '&', ' ', '\t', '\n', '\u000B', '\f', '\u001C', '\u001D',
            '\u001E', '\u001F', '\u00A0', '\u2007', '\u202F', '\u2028', '\u3000', '\uD83D', '\uDE00'
    };

    @Test
    @DisplayName("quoteArgument produces the seventeen pinned literal forms")
    void quotesLiteralArguments() {
        assertAll(
                () -> assertThat(WindowsCommandLine.quoteArgument("a\"b c")).isEqualTo("\"a\\\"b c\""),
                () -> assertThat(WindowsCommandLine.quoteArgument("C:\\dir\\")).isEqualTo("C:\\dir\\"),
                () -> assertThat(WindowsCommandLine.quoteArgument("C:\\my dir\\"))
                        .isEqualTo("\"C:\\my dir\\\\\""),
                () -> assertThat(WindowsCommandLine.quoteArgument("")).isEqualTo("\"\""),
                () -> assertThat(WindowsCommandLine.quoteArgument("%PATH%")).isEqualTo("%PATH%"),
                () -> assertThat(WindowsCommandLine.quoteArgument("^&")).isEqualTo("^&"),
                () -> assertThat(WindowsCommandLine.quoteArgument("*.java")).isEqualTo("\"*.java\""),
                () -> assertThat(WindowsCommandLine.quoteArgument("a\\\"b")).isEqualTo("\"a\\\\\\\"b\""),
                () -> assertThat(WindowsCommandLine.quoteArgument("\"")).isEqualTo("\"\\\"\""),
                () -> assertThat(WindowsCommandLine.quoteArgument("\\")).isEqualTo("\\"),
                () -> assertThat(WindowsCommandLine.quoteArgument("a b\\\\")).isEqualTo("\"a b\\\\\\\\\""),
                () -> assertThat(WindowsCommandLine.quoteArgument("\t")).isEqualTo("\"\t\""),
                () -> assertThat(WindowsCommandLine.quoteArgument("a\u00A0b")).isEqualTo("\"a\u00A0b\""),
                () -> assertThat(WindowsCommandLine.quoteArgument("x\ny")).isEqualTo("\"x\ny\""),
                () -> assertThat(WindowsCommandLine.quoteArgument("?")).isEqualTo("\"?\""),
                () -> assertThat(WindowsCommandLine.quoteArgument("\"x\"")).isEqualTo("\"\\\"x\\\"\""),
                () -> assertThat(WindowsCommandLine.quoteArgument("a\\\\\"b"))
                        .isEqualTo("\"a\\\\\\\\\\\"b\""));
    }

    @Test
    @DisplayName("parse reproduces the six Microsoft command-line examples")
    void parsesMicrosoftExamples() {
        assertAll(
                () -> assertThat(WindowsCommandLine.parse("prog \"a b c\" d e"))
                        .containsExactly("prog", "a b c", "d", "e"),
                () -> assertThat(WindowsCommandLine.parse("prog \"ab\\\"c\" \"\\\\\" d"))
                        .containsExactly("prog", "ab\"c", "\\", "d"),
                () -> assertThat(WindowsCommandLine.parse("prog a\\\\\\b d\"e f\"g h"))
                        .containsExactly("prog", "a\\\\\\b", "de fg", "h"),
                () -> assertThat(WindowsCommandLine.parse("prog a\\\\\\\"b c d"))
                        .containsExactly("prog", "a\\\"b", "c", "d"),
                () -> assertThat(WindowsCommandLine.parse("prog a\\\\\\\\\"b c\" d e"))
                        .containsExactly("prog", "a\\\\b c", "d", "e"),
                () -> assertThat(WindowsCommandLine.parse("prog a\"b\"\" c d"))
                        .containsExactly("prog", "ab\" c d"));
    }

    @Test
    @DisplayName("commandLine applies the separate program-token rule")
    void buildsLiteralCommandLines() {
        assertAll(
                () -> assertThat(WindowsCommandLine.commandLine(
                                "C:\\Program Files\\x.exe", List.of("a b", "")))
                        .isEqualTo("\"C:\\Program Files\\x.exe\" \"a b\" \"\""),
                () -> assertThat(WindowsCommandLine.commandLine("C:\\x.exe", List.of()))
                        .isEqualTo("C:\\x.exe"),
                () -> assertThat(WindowsCommandLine.commandLine("", List.of())).isEqualTo("\"\""),
                () -> assertThat(WindowsCommandLine.commandLine("C:\\a\tb.exe", List.of()))
                        .isEqualTo("\"C:\\a\tb.exe\""),
                () -> assertThat(WindowsCommandLine.commandLine("C:\\a\u00A0b.exe", List.of()))
                        .isEqualTo("\"C:\\a\u00A0b.exe\""));
    }

    @Test
    @DisplayName("public methods reject nulls, NUL, and a quoted program without exposing argument values")
    void rejectsInvalidInputs() {
        final List<String> nullElement = new ArrayList<>();
        nullElement.add(null);
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> WindowsCommandLine.quoteArgument(null))
                        .withMessage("argument"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> WindowsCommandLine.quoteArgument("secret\0value"))
                        .withMessage("argument contains NUL")
                        .withMessageNotContaining("secret"),
                () -> assertThatNullPointerException().isThrownBy(() -> WindowsCommandLine.quote(null))
                        .withMessage("arguments"),
                () -> assertThatNullPointerException().isThrownBy(() -> WindowsCommandLine.quote(nullElement))
                        .withMessage("arguments contains null"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> WindowsCommandLine.quote(List.of("ok", "secret\0value")))
                        .withMessage("argument 1 contains NUL")
                        .withMessageNotContaining("secret"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WindowsCommandLine.commandLine(null, List.of()))
                        .withMessage("program"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WindowsCommandLine.commandLine("p", null))
                        .withMessage("arguments"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WindowsCommandLine.commandLine("p", nullElement))
                        .withMessage("arguments contains null"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> WindowsCommandLine.commandLine("p\0x", List.of()))
                        .withMessageContaining("program").withMessageContaining("NUL"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> WindowsCommandLine.commandLine("p\"x", List.of()))
                        .withMessageContaining("program").withMessageContaining("quote"),
                () -> assertThatNullPointerException().isThrownBy(() -> WindowsCommandLine.parse(null))
                        .withMessage("commandLine"),
                () -> assertThatNullPointerException().isThrownBy(() -> WindowsCommandLine.needsResponseFile(null))
                        .withMessage("arguments"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WindowsCommandLine.needsResponseFile(nullElement))
                        .withMessage("arguments contains null"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> WindowsCommandLine.needsResponseFile(List.of("secret\0value")))
                        .withMessage("argument 0 contains NUL")
                        .withMessageNotContaining("secret"));
    }

    @Test
    @DisplayName("parse accepts empty, unterminated, adjacent-quote, and backslash edge cases")
    void parsesEdgeCases() {
        assertAll(
                () -> assertThat(WindowsCommandLine.parse("")).containsExactly(""),
                () -> assertThat(WindowsCommandLine.parse("  p a")).containsExactly("", "p", "a"),
                () -> assertThat(WindowsCommandLine.parse("p\ta\tb")).containsExactly("p", "a", "b"),
                () -> assertThat(WindowsCommandLine.parse("p \"abc\"")).containsExactly("p", "abc"),
                () -> assertThat(WindowsCommandLine.parse("p \"\"")).containsExactly("p", ""),
                () -> assertThat(WindowsCommandLine.parse("p a\"")).containsExactly("p", "a"),
                () -> assertThat(WindowsCommandLine.parse("p a ")).containsExactly("p", "a"),
                () -> assertThat(WindowsCommandLine.parse("p")).containsExactly("p"),
                () -> assertThat(WindowsCommandLine.parse("p \"a\"\"b\"")).containsExactly("p", "a\"b"),
                () -> assertThat(WindowsCommandLine.parse("p a\\\\")).containsExactly("p", "a\\\\"),
                () -> assertThat(WindowsCommandLine.parse("p a\\\"")).containsExactly("p", "a\""),
                () -> assertThat(WindowsCommandLine.parse("p a\\\\\"")).containsExactly("p", "a\\"),
                () -> assertThat(WindowsCommandLine.parse("\"C:\\a b\"\\x y"))
                        .containsExactly("C:\\a b\\x", "y"));
    }

    @Test
    @DisplayName("commandLine round-trips ten thousand deterministic argument lists")
    void roundTripsSeededArguments() {
        final Random random = new Random(0xA37E_2026L);
        for (int iteration = 0; iteration < 10_000; iteration++) {
            final List<String> arguments = randomArguments(random);
            for (final String program : List.of("C:\\x.exe", "C:\\Program Files\\x.exe")) {
                final String line = WindowsCommandLine.commandLine(program, arguments);
                final List<String> expected = new ArrayList<>(arguments.size() + 1);
                expected.add(program);
                expected.addAll(arguments);
                assertThat(WindowsCommandLine.parse(line))
                        .as("iteration %s, program %s", iteration, program)
                        .isEqualTo(expected);
            }
        }
    }

    @Test
    @DisplayName("response-file thresholds include separators and UTF-8 surrogate-pair widths")
    void checksResponseFileBoundaries() {
        assertAll(
                () -> assertThat(WindowsCommandLine.needsResponseFile(List.of("a".repeat(8_000)))).isFalse(),
                () -> assertThat(WindowsCommandLine.needsResponseFile(List.of("a".repeat(8_001)))).isTrue(),
                () -> assertThat(WindowsCommandLine.needsResponseFile(List.of("a".repeat(4_000), "a".repeat(4_000))))
                        .isTrue(),
                () -> assertThat(WindowsCommandLine.RESPONSE_FILE_ARGUMENT_BYTES).isEqualTo(32_000));
    }

    @Test
    @DisplayName("UTF-8 counting treats a valid surrogate pair as four bytes")
    void countsValidSurrogatePairAsFourUtf8Bytes() {
        final String argument = new String(ROUND_TRIP_ALPHABET, ROUND_TRIP_ALPHABET.length - 2, 2);
        assertThat(WindowsCommandLine.utf8Length(argument)).isEqualTo(4L);
    }

    @Test
    @DisplayName("CreateProcessW limit constant excludes the terminating NUL")
    void exposesCreateProcessLimit() {
        assertThat(WindowsCommandLine.MAX_COMMAND_LINE_LENGTH).isEqualTo(32_766);
    }

    @Test
    @DisplayName("generated lines parse identically under the pre-2008 adjacent-quote rule")
    void remainsIndependentOfRuntimeQuoteDialect() {
        final Random random = new Random(0x0D1A_1EC7L);
        for (int iteration = 0; iteration < 10_000; iteration++) {
            final List<String> arguments = randomArguments(random);
            final String line = WindowsCommandLine.commandLine("C:\\Program Files\\x.exe", arguments);
            assertThat(parseOldDialect(line)).as("iteration %s", iteration)
                    .isEqualTo(WindowsCommandLine.parse(line));
        }
    }

    @Test
    @DisplayName("generated lines contain adjacent unescaped quotes only as whole empty tokens")
    void emitsNoAdjacentQuotesInsideQuotedRegions() {
        final Random random = new Random(0xC0FF_EE12L);
        for (int iteration = 0; iteration < 10_000; iteration++) {
            final String line = WindowsCommandLine.commandLine("C:\\Program Files\\x.exe", randomArguments(random));
            assertAdjacentQuotesAreEmptyTokens(line, iteration);
        }
    }

    /**
     * Generates one bounded deterministic argument list from the edge-case alphabet.
     *
     * @param random seeded source
     * @return mutable argument list without NUL
     */
    @NotNull
    private static List<String> randomArguments(@NotNull final Random random) {
        final int count = random.nextInt(7);
        final List<String> arguments = new ArrayList<>(count);
        for (int argumentIndex = 0; argumentIndex < count; argumentIndex++) {
            final int length = random.nextInt(9);
            final StringBuilder argument = new StringBuilder(length);
            for (int offset = 0; offset < length; offset++) {
                argument.append(ROUND_TRIP_ALPHABET[random.nextInt(ROUND_TRIP_ALPHABET.length)]);
            }
            arguments.add(argument.toString());
        }
        return arguments;
    }

    /**
     * Parses with the Microsoft runtime rule used before 2008, where an adjacent quote emits a quote and leaves
     * quoting.
     *
     * @param commandLine generated command line
     * @return immutable argument vector
     */
    @NotNull
    private static List<String> parseOldDialect(@NotNull final String commandLine) {
        final List<String> result = new ArrayList<>();
        final StringBuilder program = new StringBuilder();
        int index = 0;
        boolean inQuotes = false;
        while (index < commandLine.length()) {
            final char character = commandLine.charAt(index);
            if (character == '"') {
                inQuotes = !inQuotes;
                index++;
            } else if (!inQuotes && separator(character)) {
                break;
            } else {
                program.append(character);
                index++;
            }
        }
        result.add(program.toString());
        index = skipSeparators(commandLine, index);
        while (index < commandLine.length()) {
            final StringBuilder argument = new StringBuilder();
            inQuotes = false;
            while (index < commandLine.length()) {
                final char character = commandLine.charAt(index);
                if (!inQuotes && separator(character)) {
                    break;
                }
                if (character == '\\') {
                    final int runStart = index;
                    while (index < commandLine.length() && commandLine.charAt(index) == '\\') {
                        index++;
                    }
                    final int count = index - runStart;
                    if (index >= commandLine.length() || commandLine.charAt(index) != '"') {
                        argument.append("\\".repeat(count));
                        continue;
                    }
                    argument.append("\\".repeat(count / 2));
                    if ((count & 1) != 0) {
                        argument.append('"');
                        index++;
                        continue;
                    }
                }
                if (commandLine.charAt(index) == '"') {
                    if (inQuotes && index + 1 < commandLine.length() && commandLine.charAt(index + 1) == '"') {
                        argument.append('"');
                        inQuotes = false;
                        index += 2;
                    } else if (inQuotes && index + 1 == commandLine.length()) {
                        index++;
                        break;
                    } else {
                        inQuotes = !inQuotes;
                        index++;
                    }
                } else {
                    argument.append(commandLine.charAt(index++));
                }
            }
            result.add(argument.toString());
            index = skipSeparators(commandLine, index);
        }
        return List.copyOf(result);
    }

    /**
     * Asserts that every unescaped adjacent quote pair is delimited as one empty token.
     *
     * @param line generated command line
     * @param iteration random iteration for assertion context
     */
    private static void assertAdjacentQuotesAreEmptyTokens(@NotNull final String line, final int iteration) {
        for (int index = 0; index + 1 < line.length(); index++) {
            if (line.charAt(index) != '"' || line.charAt(index + 1) != '"') {
                continue;
            }
            int backslashes = 0;
            int offset = index;
            while (offset > 0 && line.charAt(offset - 1) == '\\') {
                backslashes++;
                offset--;
            }
            if ((backslashes & 1) == 0) {
                final boolean leftBoundary = index == 0 || line.charAt(index - 1) == ' ';
                final boolean rightBoundary = index + 2 == line.length() || line.charAt(index + 2) == ' ';
                assertThat(leftBoundary && rightBoundary)
                        .as("adjacent quotes at %s in iteration %s: %s", index, iteration, line)
                        .isTrue();
            }
        }
    }

    /**
     * Reports whether one unit is a command-line separator.
     *
     * @param character candidate unit
     * @return {@code true} for space or tab
     */
    private static boolean separator(final char character) {
        return character == ' ' || character == '\t';
    }

    /**
     * Skips a command-line separator run.
     *
     * @param text command line
     * @param start candidate start
     * @return first non-separator offset
     */
    private static int skipSeparators(@NotNull final String text, final int start) {
        int index = start;
        while (index < text.length() && separator(text.charAt(index))) {
            index++;
        }
        return index;
    }
}
