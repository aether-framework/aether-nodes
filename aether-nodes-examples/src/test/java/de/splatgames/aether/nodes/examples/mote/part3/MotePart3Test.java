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

package de.splatgames.aether.nodes.examples.mote.part3;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.testkit.Golden;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the statement-and-control-flow checkpoint of the Mote tutorial.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Mote tutorial part three")
final class MotePart3Test {

    /**
     * Directory containing the part-three source corpus and goldens.
     */
    @NotNull
    private static final Path CORPUS = Path.of("src/test/resources/examples/mote/part3");

    @Test
    @DisplayName("the statement sample is lossless and matches its tree golden")
    void matchesStatementGolden() throws IOException {
        final String input = Files.readString(CORPUS.resolve("stmt.mote"), StandardCharsets.UTF_8);
        final LanguageResult<SyntaxTree> result = Mote.parse("stmt.mote", input);
        final SyntaxTree tree = Objects.requireNonNull(result.value());

        assertFalse(result.hasErrors());
        assertEquals(input, tree.text());
        Golden.assertMatches(CORPUS.resolve("stmt.sexpr"), SyntaxDump.sexpr(tree.root()));
    }

    @Test
    @DisplayName("a final bare expression remains the value-bearing child of a block")
    void keepsBareBlockValue() {
        final SyntaxTree tree = Objects.requireNonNull(Mote.parse("value.mote", "{ 1 }").value());

        assertEquals("""
                (FILE
                  (BLOCK
                    (L_BRACE "{")
                    (LITERAL (INT "1"))
                    (R_BRACE "}")))
                """.stripTrailing(), SyntaxDump.sexpr(tree.root()));
    }

    @Test
    @DisplayName("a semicolon wraps a block expression in an expression statement")
    void wrapsTerminatedBlockExpression() {
        final SyntaxTree tree = Objects.requireNonNull(Mote.parse("unit.mote", "{ 1; }").value());

        assertTrue(SyntaxDump.sexpr(tree.root()).contains("(EXPR_STMT\n      (LITERAL"));
    }

    @Test
    @DisplayName("control expressions need no semicolon before a following statement")
    void acceptsControlExpressionWithoutSemicolon() {
        final LanguageResult<SyntaxTree> result = Mote.parse("control.mote", "if a { } b;");
        final String dump = SyntaxDump.sexpr(Objects.requireNonNull(result.value()).root());

        assertFalse(result.hasErrors());
        assertTrue(dump.contains("(IF_EXPR"));
        assertTrue(dump.contains("(EXPR_STMT"));
    }

    @Test
    @DisplayName("an ordinary expression without a semicolon reports an expected-token error")
    void reportsMissingSemicolon() {
        final LanguageResult<SyntaxTree> result = Mote.parse("missing.mote", "1 2");

        assertTrue(result.render().contains("error[AN0200]: expected `;`, found `2`"));
        assertEquals("1 2", Objects.requireNonNull(result.value()).text());
    }

    @Test
    @Timeout(60)
    @DisplayName("127 nested blocks fit the Mote nesting limit")
    void acceptsBlocksAtMoteNestingBoundary() {
        final String input = "{".repeat(127) + "1" + "}".repeat(127);
        final LanguageResult<SyntaxTree> result = Mote.parse("blocks.mote", input);

        assertFalse(result.hasErrors(), result::render);
        assertEquals(input, Objects.requireNonNull(result.value()).text());
    }

    @Test
    @Timeout(60)
    @DisplayName("128 nested blocks report AN0202 with the Mote limit without losing source text")
    void reportsBlocksOverMoteNestingBoundary() {
        final String input = "{".repeat(128) + "1" + "}".repeat(128);
        final LanguageResult<SyntaxTree> result = Mote.parse("blocks.mote", input);

        assertTrue(result.render().contains("error[AN0202]: nesting too deep (limit 128)"));
        assertEquals(input, Objects.requireNonNull(result.value()).text());
    }

    @Test
    @Timeout(60)
    @DisplayName("an over-deep conditional reports only the nesting diagnostic")
    void recoversOverdeepConditionalsWithoutCascades() {
        final String input = "{".repeat(127) + "if ready { 1 }" + "}".repeat(127);
        final LanguageResult<SyntaxTree> result = Mote.parse("deep-conditional.mote", input);

        assertEquals(1, result.diagnostics().all().size());
        assertEquals("AN0202", Objects.requireNonNull(result.diagnostics().all().getFirst().code()).id());
        assertEquals(input, Objects.requireNonNull(result.value()).text());
    }
}
