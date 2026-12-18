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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies parser code metadata, ordering and explanation coverage.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParseCodesTest {

    @Test
    @DisplayName("declares ten parser codes with literal metadata in ascending id order")
    void declaresMetadata() {
        final List<String> ids = List.of(
                "AN0200", "AN0201", "AN0202", "AN0203", "AN0204", "AN0206",
                "AN0290", "AN0291", "AN0292", "AN0293");
        final List<Severity> severities = List.of(
                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                Severity.BUG, Severity.BUG, Severity.BUG, Severity.BUG);
        final List<String> summaries = List.of(
                "expected a different token", "unexpected token", "nesting too deep",
                "unexpected input after the end", "operator cannot be chained", "input is too large to parse",
                "grammar made no progress",
                "grammar ran out of fuel", "grammar contract violated", "repeated errors at one position");
        final List<String> patterns = List.of(
                "expected {expected}, found {found}",
                "{message}",
                "nesting too deep (limit {limit})",
                "unexpected {found} after the end of the input",
                "operator {operator} cannot be chained",
                "input is too large to parse (limit {limit} events)",
                "grammar made no progress at {token}: {detail}",
                "grammar ran out of fuel at {token} after {fuel} non-consuming lookups",
                "grammar contract violated: {detail}",
                "grammar reported {count} errors at the same position");
        final ParseCodes[] codes = ParseCodes.values();

        assertThat(codes).hasSize(10);
        for (int index = 0; index < codes.length; index++) {
            final int item = index;
            final ParseCodes code = codes[index];
            assertAll(
                    () -> assertThat(code.id()).isEqualTo(ids.get(item)),
                    () -> assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK),
                    () -> assertThat(code.defaultSeverity()).isEqualTo(severities.get(item)),
                    () -> assertThat(code.summary()).isEqualTo(summaries.get(item)),
                    () -> assertThat(code.template().pattern()).isEqualTo(patterns.get(item)),
                    () -> assertThat(code.toString()).isEqualTo(ids.get(item)));
        }
    }

    @Test
    @DisplayName("only parser error codes have bounded classpath explanations")
    void hasRequiredExplanations() {
        for (final ParseCodes code : ParseCodes.values()) {
            final String explanation = CodeSpace.FRAMEWORK.explanation(code);
            if (code.defaultSeverity() == Severity.BUG) {
                assertThat(explanation).isNull();
            } else {
                assertExplanation(code, explanation);
            }
        }
    }

    /**
     * Checks one explanation resource's framing and byte bound.
     *
     * @param code the parser code
     * @param explanation the loaded explanation text
     */
    private static void assertExplanation(@NotNull final ParseCodes code, @NotNull final String explanation) {
        final String[] lines = explanation.split("\\R", -1);
        assertAll(
                () -> assertThat(lines[0]).isEqualTo("# " + code.id()),
                () -> assertThat(lines[1]).isEmpty(),
                () -> assertThat(explanation.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(65_536));
    }
}
