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

package de.splatgames.aether.nodes.lex;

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
 * Verifies lexical code metadata, ordering and explanation coverage.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LexCodesTest {

    @Test
    @DisplayName("declares the thirteen lexical codes with literal metadata in ascending order")
    void declaresMetadata() {
        final List<String> ids = List.of(
                "AN0100", "AN0101", "AN0102", "AN0103", "AN0104", "AN0105", "AN0106",
                "AN0107", "AN0108", "AN0109", "AN0110", "AN0111", "AN0112");
        final List<Severity> severities = List.of(
                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                Severity.WARNING, Severity.ERROR, Severity.ERROR, Severity.BUG, Severity.WARNING,
                Severity.ERROR, Severity.ERROR, Severity.ERROR);
        final List<String> summaries = List.of(
                "unexpected character", "unterminated construct", "invalid escape sequence",
                "integer literal out of range", "malformed number literal", "text-flow control character",
                "too many tokens", "lexer modes nested too deeply", "lexer contract violated",
                "invisible character", "floating-point literal out of range", "invalid digit for the base",
                "misplaced digit separator");
        final List<String> patterns = List.of(
                "unexpected character {char}", "unterminated {construct}", "invalid escape sequence {escape}",
                "integer literal is too large for {type}", "malformed number literal",
                "text-flow control character {codepoint} in {construct}", "too many tokens (limit {limit})",
                "lexer modes nested too deeply (limit {limit})", "lexer contract violated: {detail}",
                "invisible character {codepoint} in source", "floating-point literal is out of range",
                "invalid digit {digit} for base {radix}", "misplaced digit separator");
        final LexCodes[] codes = LexCodes.values();

        assertThat(codes).hasSize(13);
        for (int index = 0; index < codes.length; index++) {
            final LexCodes code = codes[index];
            final int item = index;
            assertAll(
                    () -> assertThat(code.id()).isEqualTo(ids.get(item)),
                    () -> assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK),
                    () -> assertThat(code.defaultSeverity()).isEqualTo(severities.get(item)),
                    () -> assertThat(code.summary()).isEqualTo(summaries.get(item)),
                    () -> assertThat(code.template().pattern()).isEqualTo(patterns.get(item)),
                    () -> assertThat(code.toString()).isEqualTo(ids.get(item)),
                    () -> assertThat(CodeSpace.FRAMEWORK.accepts(ids.get(item))).isTrue());
        }
    }

    @Test
    @DisplayName("every error and warning has a bounded classpath explanation except the bug code")
    void hasRequiredExplanations() {
        for (final LexCodes code : LexCodes.values()) {
            final String explanation = CodeSpace.FRAMEWORK.explanation(code);
            if (code.defaultSeverity() == Severity.BUG) {
                assertThat(explanation).isNull();
            } else {
                assertExplanation(code, explanation);
            }
        }
    }

    /**
     * Checks the explanation resource framing and byte limit.
     *
     * @param code the code whose resource was loaded
     * @param explanation the loaded explanation text
     */
    private static void assertExplanation(@NotNull final LexCodes code, @NotNull final String explanation) {
        final String[] lines = explanation.split("\\R", -1);
        assertAll(
                () -> assertThat(lines[0]).isEqualTo("# " + code.id()),
                () -> assertThat(lines[1]).isEmpty(),
                () -> assertThat(explanation.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(65_536));
    }
}
