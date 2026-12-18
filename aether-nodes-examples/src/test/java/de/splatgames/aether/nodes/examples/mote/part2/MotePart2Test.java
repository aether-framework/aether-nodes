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

package de.splatgames.aether.nodes.examples.mote.part2;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.testkit.Golden;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the expression-parser checkpoint of the Mote tutorial.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Mote tutorial part two")
final class MotePart2Test {

    /**
     * Directory containing the part-two source corpus and goldens.
     */
    @NotNull
    private static final Path CORPUS = Path.of("src/test/resources/examples/mote/part2");

    @Test
    @DisplayName("the expression sample matches its S-expression golden")
    void matchesExpressionGolden() throws IOException {
        final String input = Files.readString(CORPUS.resolve("expr.mote"), StandardCharsets.UTF_8);
        final SyntaxTree tree = Objects.requireNonNull(Mote.parse("expr.mote", input).value());

        Golden.assertMatches(CORPUS.resolve("expr.sexpr"), SyntaxDump.sexpr(tree.root()));
    }

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource({
            "trailing, INVALID",
            "empty, INCOMPLETE",
            "unclosed, INCOMPLETE",
            "chain, INVALID"
    })
    @DisplayName("malformed expression samples match rendered goldens and statuses")
    void matchesErrorGoldens(@NotNull final String stem, @NotNull final InputStatus status) throws IOException {
        final Path inputPath = CORPUS.resolve("err").resolve(stem + ".mote");
        final String input = Files.readString(inputPath, StandardCharsets.UTF_8);
        final LanguageResult<SyntaxTree> result = Mote.parse(stem + ".mote", input);

        assertEquals(status, result.status());
        Golden.assertMatches(CORPUS.resolve("err").resolve(stem + ".out"), result.render());
    }

    @Test
    @DisplayName("the precedence table produces the documented tree shapes")
    void respectsPrecedence() {
        assertTree("1 + 2 * 3", """
                (FILE
                  (BINARY
                    (LITERAL (INT "1"))
                    (PLUS "+")
                    (BINARY
                      (LITERAL (INT "2"))
                      (STAR "*")
                      (LITERAL (INT "3")))))
                """);
        assertTree("1 - 2 - 3", """
                (FILE
                  (BINARY
                    (BINARY
                      (LITERAL (INT "1"))
                      (MINUS "-")
                      (LITERAL (INT "2")))
                    (MINUS "-")
                    (LITERAL (INT "3"))))
                """);
        assertTree("!a && b || c", """
                (FILE
                  (BINARY
                    (BINARY
                      (PREFIX
                        (BANG "!")
                        (NAME (IDENT "a")))
                      (AMP_AMP "&&")
                      (NAME (IDENT "b")))
                    (PIPE_PIPE "||")
                    (NAME (IDENT "c"))))
                """);
        assertTree("-1 * 2", """
                (FILE
                  (BINARY
                    (PREFIX
                      (MINUS "-")
                      (LITERAL (INT "1")))
                    (STAR "*")
                    (LITERAL (INT "2"))))
                """);
    }

    /**
     * Asserts the complete S-expression for one precedence case.
     */
    private static void assertTree(@NotNull final String input, @NotNull final String expected) {
        final SyntaxTree tree = Objects.requireNonNull(Mote.parse("precedence.mote", input).value());
        assertEquals(expected.stripTrailing(), SyntaxDump.sexpr(tree.root()));
    }

    @Test
    @DisplayName("every prefix produces a lossless recovered tree without throwing")
    void everyPrefixIsTotalAndLossless() {
        final String text = "1 + 2 * (3 - 4) < 5 && !done";
        for (int end = 0; end <= text.length(); end++) {
            final String prefix = text.substring(0, end);
            assertDoesNotThrow(() -> {
                final SyntaxTree tree = Objects.requireNonNull(Mote.parse("prefix.mote", prefix).value());
                assertEquals(prefix, tree.text());
            });
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("an over-deep parenthesized operand reports only the nesting diagnostic")
    void recoversOverdeepParenthesizedOperandsWithoutCascades() {
        final String input = "(".repeat(128) + "1 + 2" + ")".repeat(128);
        final LanguageResult<SyntaxTree> result = Mote.parse("deep-expression.mote", input);

        assertEquals(1, result.diagnostics().all().size());
        assertEquals("AN0202", Objects.requireNonNull(result.diagnostics().all().getFirst().code()).id());
        assertEquals(input, Objects.requireNonNull(result.value()).text());
    }
}
