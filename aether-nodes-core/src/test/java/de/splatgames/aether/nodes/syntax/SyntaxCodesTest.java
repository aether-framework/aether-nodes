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

package de.splatgames.aether.nodes.syntax;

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
 * Verifies syntax code metadata, ordering and explanation coverage.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxCodesTest {

    @Test
    @DisplayName("declares four syntax codes with literal metadata in ascending id order")
    void declaresMetadata() {
        final List<String> ids = List.of("AN0301", "AN0302", "AN0303", "AN0304");
        final List<Severity> severities = List.of(Severity.BUG, Severity.BUG, Severity.ERROR, Severity.BUG);
        final List<String> summaries = List.of(
                "tree text differs from the source text",
                "token boundary differs from the token buffer",
                "edited tree differs from a fresh parse",
                "token boundary splits a surrogate pair");
        final List<String> patterns = List.of(
                "tree text differs from the source text at offset {offset}: expected {expected}, found {found}",
                "token {index} ({kind}) spans {treeRange} in the tree but {bufferRange} in the token buffer",
                "edited tree differs from a fresh parse at {path}: expected {expected}, found {found}",
                "token boundary at offset {offset} splits a surrogate pair");
        final SyntaxCodes[] codes = SyntaxCodes.values();

        assertThat(codes).hasSize(4);
        for (int index = 0; index < codes.length; index++) {
            final int item = index;
            final SyntaxCodes code = codes[index];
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
    @DisplayName("only AN0303 has a bounded classpath explanation")
    void hasRequiredExplanation() {
        for (final SyntaxCodes code : SyntaxCodes.values()) {
            final String explanation = CodeSpace.FRAMEWORK.explanation(code);
            if (code == SyntaxCodes.REPARSE_MISMATCH) {
                assertExplanation(code, explanation);
            } else {
                assertThat(explanation).isNull();
            }
        }
    }

    /**
     * Checks one explanation resource's framing, line endings and byte bound.
     *
     * @param code the syntax code
     * @param explanation the loaded explanation text
     */
    private static void assertExplanation(@NotNull final SyntaxCodes code, @NotNull final String explanation) {
        final String[] lines = explanation.split("\\n", -1);
        assertAll(
                () -> assertThat(lines[0]).isEqualTo("# " + code.id()),
                () -> assertThat(lines[1]).isEmpty(),
                () -> assertThat(explanation).doesNotContain("\r"),
                () -> assertThat(explanation.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(65_536));
    }
}
