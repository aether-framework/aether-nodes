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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies report diagnostic declarations, explanations, and lock allocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReportCodesTest {

    @Test
    @DisplayName("the report code range and lock contain every active declaration")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                ReportCodes.class,
                Path.of("src/test/resources/aether-codes/AN/ReportCodes.codes"),
                new CodeRange(890, 899, "driver.report"));

        final String[] ids = {"AN0890", "AN0891", "AN0892", "AN0893", "AN0894"};
        final String[] summaries = {
            "diagnostics cannot be written",
            "an explained code is unknown",
            "a code has no detailed explanation",
            "a lint option names no lint",
            "a forbidden lint cannot be relaxed"
        };
        final Severity[] severities = {
            Severity.ERROR, Severity.ERROR, Severity.WARNING, Severity.ERROR, Severity.ERROR
        };
        final List<List<String>> parameters = List.of(
                List.of("path", "reason"),
                List.of("code"),
                List.of("code"),
                List.of("name"),
                List.of("name", "level"));
        final ReportCodes[] codes = ReportCodes.values();
        assertThat(codes).hasSize(5);
        for (int index = 0; index < codes.length; index++) {
            final ReportCodes code = codes[index];
            final int current = index;
            assertAll(
                    () -> assertThat(code.id()).isEqualTo(ids[current]),
                    () -> assertThat(code.toString()).isEqualTo(ids[current]),
                    () -> assertThat(code.summary()).isEqualTo(summaries[current]),
                    () -> assertThat(code.defaultSeverity()).isEqualTo(severities[current]),
                    () -> assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK),
                    () -> assertThat(code.template().parameterNames())
                            .containsExactlyElementsOf(parameters.get(current)));
        }
    }

    @Test
    @DisplayName("every explanation example is the rendered diagnostic message")
    void explanationExamplesMatchTemplates() {
        final String[] rendered = {
            ReportCodes.DIAGNOSTIC_OUTPUT_FAILED.template().bind(
                    Arg.path("path", "build/diagnostics.jsonl"),
                    Arg.text("reason", "permission denied")).toPlainString(),
            ReportCodes.UNKNOWN_CODE.template().bind(Arg.code("code", "XX9999")).toPlainString(),
            ReportCodes.MISSING_EXPLANATION.template().bind(Arg.code("code", "MC1000")).toPlainString(),
            ReportCodes.UNKNOWN_LINT.template().bind(Arg.code("name", "unused")).toPlainString(),
            ReportCodes.FORBIDDEN_LINT_LEVEL.template().bind(
                    Arg.code("name", "unused"), Arg.keyword("level", "allow")).toPlainString()
        };
        final ReportCodes[] codes = ReportCodes.values();
        for (int index = 0; index < codes.length; index++) {
            final String explanation = CodeSpace.FRAMEWORK.explanation(codes[index]);
            assertThat(explanation).isNotNull();
            assertThat(example(explanation)).isEqualTo(rendered[index]);
        }
    }

    /**
     * Extracts the single text-fenced example from an explanation resource.
     *
     * @param explanation Markdown explanation text
     * @return exact text inside its text fence
     */
    @NotNull
    private static String example(@NotNull final String explanation) {
        final String opening = "```text\n";
        final int start = explanation.indexOf(opening);
        final int end = explanation.indexOf("\n```", start + opening.length());
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        return explanation.substring(start + opening.length(), end);
    }
}
