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

package de.splatgames.aether.nodes.examples.mote;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.testkit.Golden;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies final Mote parsing, recovery and language-owned parser diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Mote parser")
final class MoteParserTest {

    /**
     * Directory containing complete-language Mote error samples.
     */
    @NotNull
    private static final Path ERRORS = Path.of("src/test/resources/examples/mote/err");

    @ParameterizedTest(name = "{0}.mote")
    @ValueSource(strings = {"broken", "nested", "lexical"})
    @DisplayName("malformed samples are invalid, lossless and match rendered goldens")
    void matchesErrorGoldens(@NotNull final String stem) throws IOException {
        final String input = Files.readString(ERRORS.resolve(stem + ".mote"), StandardCharsets.UTF_8);
        final LanguageResult<SyntaxTree> result = Mote.parse(stem + ".mote", input);

        assertEquals(InputStatus.INVALID, result.status());
        assertEquals(input, Objects.requireNonNull(result.value()).text());
        Golden.assertMatches(ERRORS.resolve(stem + ".diagnostics"), result.render());
    }

    @Test
    @DisplayName("statement-scoped recovery reduces the broken-program cascade to three errors")
    void scopesBrokenStatementRecovery() throws IOException {
        final String input = Files.readString(ERRORS.resolve("broken.mote"), StandardCharsets.UTF_8);
        final LanguageResult<SyntaxTree> result = Mote.parse("broken.mote", input);

        assertEquals(3, result.diagnostics().all().size());
        assertEquals(List.of("AN0200", "AN0200", "AN0200"), codeIds(result));
    }

    @Test
    @DisplayName("a nested function reports MT0001 once and remains a function node")
    void retainsNestedFunctionNode() throws IOException {
        final String input = Files.readString(ERRORS.resolve("nested.mote"), StandardCharsets.UTF_8);
        final LanguageResult<SyntaxTree> result = Mote.parse("nested.mote", input);
        final String dump = SyntaxDump.sexpr(Objects.requireNonNull(result.value()).root());

        assertEquals(List.of("MT0001"), codeIds(result));
        assertEquals(2, dump.split("\\(FUNCTION", -1).length - 1);
    }

    @Test
    @DisplayName("tokenization diagnostics precede parser diagnostics in the final result")
    void ordersLexicalBeforeParserDiagnostics() throws IOException {
        final String input = Files.readString(ERRORS.resolve("lexical.mote"), StandardCharsets.UTF_8);
        final LanguageResult<SyntaxTree> result = Mote.parse("lexical.mote", input);

        assertEquals(List.of(
                "AN0100", "AN0101", "AN0200", "AN0200", "AN0204", "AN0200", "AN0103", "AN0200"),
                codeIds(result));
    }

    @Test
    @DisplayName("an unmatched top-level closer is consumed before later statements")
    void recoversAfterUnmatchedCloser() {
        final String input = "} let answer = 42;";
        final LanguageResult<SyntaxTree> result = Mote.parse("closer.mote", input);
        final SyntaxTree tree = Objects.requireNonNull(result.value());

        assertTrue(result.render().contains("error[AN0201]: unmatched `}`"));
        assertTrue(SyntaxDump.sexpr(tree.root()).contains("(LET_STMT"));
        assertEquals(input, tree.text());
    }

    @Test
    @DisplayName("nested function declarations stop at the parser nesting limit without exhausting the host stack")
    void boundsNestedFunctionDeclarations() {
        final String input = "fn f(){".repeat(1_000);

        final LanguageResult<SyntaxTree> result = assertDoesNotThrow(() -> Mote.parse("deep-functions.mote", input));
        assertTrue(codeIds(result).contains("AN0202"));
        assertTrue(!codeIds(result).contains("AN0293"));
    }

    @Test
    @DisplayName("an over-deep else-if chain reports only the nesting diagnostic")
    void boundsElseIfChainsWithoutCascades() {
        final LanguageResult<SyntaxTree> accepted = Mote.parse("chain.mote", elseIfChain(125));
        final LanguageResult<SyntaxTree> boundary = Mote.parse("chain.mote", elseIfChain(126));
        final LanguageResult<SyntaxTree> overflowed = Mote.parse("chain.mote", elseIfChain(127));

        assertTrue(!accepted.hasErrors(), accepted::render);
        assertEquals(List.of("AN0202"), codeIds(boundary), boundary::render);
        assertEquals(List.of("AN0202"), codeIds(overflowed), overflowed::render);
    }

    @Test
    @Timeout(60)
    @DisplayName("overflowed conditionals and operands report only the nesting diagnostic")
    void recoversOverdeepConstructsWithoutCascades() {
        assertOnlyNestingDiagnostic("{".repeat(127) + "if ready { 1 }" + "}".repeat(127));
        assertOnlyNestingDiagnostic("{".repeat(127)
                + "let value = if ready { 1 } else { 2 };" + "}".repeat(127));
        assertOnlyNestingDiagnostic("(".repeat(128) + "1 + 2" + ")".repeat(128));
        assertOnlyNestingDiagnostic("(1 + ".repeat(128) + "1" + ")".repeat(128));
        assertOnlyNestingDiagnostic("-(".repeat(129) + "1" + ")".repeat(129) + "; print(1);");
    }

    @Test
    @DisplayName("top-level recovery does not suggest a closing brace as a valid statement terminator")
    void omitsTopLevelClosingBraceFromExpectations() {
        final LanguageResult<SyntaxTree> result = Mote.parse("top-level.mote", "1 2");

        assertTrue(result.render().contains("expected `;`, found `2`"), result::render);
    }

    /**
     * Requires a lossless parse with exactly the nesting-overflow diagnostic.
     */
    private static void assertOnlyNestingDiagnostic(@NotNull final String input) {
        final LanguageResult<SyntaxTree> result = Mote.parse("deep-recovery.mote", input);

        assertEquals(List.of("AN0202"), codeIds(result), result::render);
        assertEquals(input, Objects.requireNonNull(result.value()).text());
    }

    /**
     * Builds one chain with the requested number of {@code else if} arms.
     */
    @NotNull
    private static String elseIfChain(final int arms) {
        return "if a { }" + " else if a { }".repeat(arms);
    }

    /**
     * Returns diagnostic identifiers in reporting order, including duplicates.
     */
    @NotNull
    private static List<String> codeIds(@NotNull final LanguageResult<SyntaxTree> result) {
        return result.diagnostics().all().stream()
                .map(Diagnostic::code)
                .map(Objects::requireNonNull)
                .map(code -> code.id())
                .toList();
    }
}
