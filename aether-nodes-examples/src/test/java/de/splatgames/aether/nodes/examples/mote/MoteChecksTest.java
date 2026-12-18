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

import de.splatgames.aether.nodes.testkit.Golden;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies Mote's source checks and their deterministic diagnostic order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Mote checks")
final class MoteChecksTest {

    /**
     * Directory containing complete-language Mote error samples.
     */
    @NotNull
    private static final Path ERRORS = Path.of("src/test/resources/examples/mote/err");

    @Test
    @DisplayName("duplicate functions precede invalid assignments in the checks golden")
    void matchesChecksGolden() throws IOException {
        final String input = Files.readString(ERRORS.resolve("checks.mote"), StandardCharsets.UTF_8);
        final String rendered = MoteChecks.report("checks.mote", input);

        assertTrue(rendered.indexOf("MT0003") < rendered.indexOf("MT0002"));
        Golden.assertMatches(ERRORS.resolve("checks.diagnostics"), rendered);
    }

    @Test
    @DisplayName("every later duplicate points back to the first declaration")
    void reportsEveryDuplicateAgainstFirst() {
        final String rendered = MoteChecks.report("duplicates.mote", """
                fn area(a: Int): Int { a }
                fn area(b: Int): Int { b }
                fn area(c: Int): Int { c }
                """);

        assertEquals(2, occurrences(rendered, "error[MT0003]"));
        assertEquals(2, occurrences(rendered, "first declared here"));
        assertTrue(rendered.contains("1 | fn area(a: Int): Int { a }"));
    }

    @Test
    @DisplayName("a parenthesized expression cannot be an assignment target")
    void reportsInvalidAssignmentTarget() {
        final String rendered = MoteChecks.report("assignment.mote", "(x) = 1;");

        assertTrue(rendered.contains("error[MT0002]: cannot assign to this expression"));
        assertTrue(rendered.contains("1 | (x) = 1;"));
    }

    @Test
    @DisplayName("a clean file produces no rendered diagnostics")
    void acceptsCleanFile() {
        assertEquals("", MoteChecks.report("clean.mote", "fn id(n: Int): Int { n }\nid(1)"));
    }

    /**
     * Counts non-overlapping appearances of one fixed substring.
     */
    private static int occurrences(@NotNull final String text, @NotNull final String needle) {
        return text.split(Pattern.quote(needle), -1).length - 1;
    }
}
