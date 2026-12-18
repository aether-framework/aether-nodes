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

package de.splatgames.aether.nodes.examples.mote.part4;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.testkit.Golden;
import de.splatgames.aether.nodes.testkit.dump.Dumps;
import de.splatgames.aether.nodes.testkit.dump.TreeDumpOptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Verifies the function-and-call checkpoint of the Mote tutorial.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Mote tutorial part four")
final class MotePart4Test {

    /**
     * Directory containing the shared Mote source corpus.
     */
    @NotNull
    private static final Path CORPUS = Path.of("src/test/resources/examples/mote");

    @Test
    @DisplayName("the Fibonacci sample is lossless and matches its readable tree golden")
    void matchesFibonacciTreeGolden() throws IOException {
        final String input = Files.readString(CORPUS.resolve("ok/fib.mote"), StandardCharsets.UTF_8);
        final LanguageResult<SyntaxTree> result = Mote.parse("fib.mote", input);
        final SyntaxTree tree = Objects.requireNonNull(result.value());

        assertFalse(result.hasErrors(), result::render);
        assertEquals(input, tree.text());
        Golden.assertMatches(CORPUS.resolve("part4/fib.tree"),
                Dumps.tree(tree, TreeDumpOptions.defaults().withTrivia(false).withRanges(false)));
    }

    @Test
    @DisplayName("parameter and argument lists accept trailing commas")
    void acceptsTrailingCommas() {
        final String input = "fn twice(n: Int,): Int { n * 2 }\ntwice(3,)";
        final LanguageResult<SyntaxTree> result = Mote.parse("trailing.mote", input);

        assertFalse(result.hasErrors(), result::render);
        assertEquals(input, Objects.requireNonNull(result.value()).text());
    }

    @Test
    @DisplayName("the unscoped checkpoint exposes the four-error broken-program cascade")
    void retainsRecoveryCascadeBeforePartFive() throws IOException {
        final String input = Files.readString(CORPUS.resolve("err/broken.mote"), StandardCharsets.UTF_8);
        final LanguageResult<SyntaxTree> result = Mote.parse("broken.mote", input);

        assertEquals(4, result.diagnostics().all().size());
        assertEquals(input, Objects.requireNonNull(result.value()).text());
        Golden.assertMatches(CORPUS.resolve("part4/broken.out"), result.render());
    }

    @Test
    @DisplayName("nested function declarations stop at the parser nesting limit without exhausting the host stack")
    void boundsNestedFunctionDeclarations() {
        final String input = "fn f(){".repeat(2_000);

        final LanguageResult<SyntaxTree> result = assertDoesNotThrow(() -> Mote.parse("deep-functions.mote", input));
        assertEquals("AN0202", Objects.requireNonNull(result.diagnostics().all().getFirst().code()).id());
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
