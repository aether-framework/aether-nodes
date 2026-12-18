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

package de.splatgames.aether.nodes.examples.mote.hello;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.testkit.Golden;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the value-mode Mote quickstart.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("HelloMote")
final class HelloMoteTest {

    @Test
    @DisplayName("multiplication binds more tightly than addition on either side")
    void respectsPrecedence() {
        assertEquals(7L, HelloMote.evaluate("1 + 2 * 3").value());
        assertEquals(7L, HelloMote.evaluate("2 * 3 + 1").value());
    }

    @Test
    @DisplayName("a missing operand renders the number label")
    void rendersMissingOperand() {
        final LanguageResult<Long> result = HelloMote.evaluate("1 + * 3");

        final String rendered = result.render();
        Golden.assertMatches(
                Path.of("src/test/resources/examples/mote/hello/error.out"), rendered);
        assertTrue(rendered.endsWith("\n"));
    }

    @Test
    @DisplayName("empty input is incomplete and expects a number")
    void reportsIncompleteEmptyInput() {
        final LanguageResult<Long> result = HelloMote.evaluate("");

        assertEquals(InputStatus.INCOMPLETE, result.status());
        assertEquals("expected number, found end of input",
                result.diagnostics().all().getFirst().message().toPlainString());
    }

    @Test
    @DisplayName("an overflowing integer reports AN0103")
    void reportsOverflowingInteger() {
        final LanguageResult<Long> result = HelloMote.evaluate("99999999999999999999");

        assertEquals(List.of("AN0103"), result.diagnostics().all().stream()
                .map(diagnostic -> Objects.requireNonNull(diagnostic.code()).id())
                .toList());
    }

    @Test
    @DisplayName("a malformed number preserves the lexer's single diagnostic")
    void preservesMalformedNumberDiagnostic() {
        final LanguageResult<Long> result = HelloMote.evaluate("12x");

        assertEquals(List.of("AN0104"), result.diagnostics().all().stream()
                .map(diagnostic -> Objects.requireNonNull(diagnostic.code()).id())
                .toList());
    }

    @Test
    @DisplayName("every prefix of a valid expression remains total")
    void parsesEveryPrefix() {
        final String text = "1 + 2 * 3";
        for (int end = 0; end <= text.length(); end++) {
            final int prefixEnd = end;
            assertDoesNotThrow(() -> HelloMote.evaluate(text.substring(0, prefixEnd)));
        }
    }
}
