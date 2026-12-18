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

package de.splatgames.aether.nodes.diagnostic.report;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins reporting-code metadata, allocation and explanation coverage literally.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReportingCodesTest {

    @Test
    @DisplayName("constants retain exact ids severities summaries and templates")
    void pinsDeclarations() {
        assertAll(
                () -> assertCode(ReportingCodes.ERROR_LIMIT_REACHED, "AN1101", Severity.ERROR,
                        "the configured error limit was reached",
                        "too many errors (limit {limit}); further errors are counted but not shown"),
                () -> assertCode(ReportingCodes.WARNING_LIMIT_REACHED, "AN1102", Severity.WARNING,
                        "the configured warning limit was reached",
                        "too many warnings (limit {limit}); further warnings are counted but not shown"),
                () -> assertCode(ReportingCodes.UNEMITTED_BUILDERS, "AN1110", Severity.BUG,
                        "diagnostic builders were created but never emitted",
                        "{count} diagnostic builders were created but never emitted or cancelled"),
                () -> assertCode(ReportingCodes.UNCLOSED_SPECULATION, "AN1111", Severity.BUG,
                        "a diagnostic speculation was never closed",
                        "a diagnostic speculation was never closed; {count} buffered diagnostics were discarded"),
                () -> assertCode(ReportingCodes.DELAYED_BUG, "AN1112", Severity.BUG,
                        "a delayed bug was recorded without a reported error", "delayed bug: {reason}"),
                () -> assertCode(ReportingCodes.INTERNAL_ERROR, "AN1113", Severity.BUG,
                        "an unexpected exception was reported as a diagnostic",
                        "unexpected exception {type}: {message}"),
                () -> assertCode(ReportingCodes.UNJOINED_FORKS, "AN1114", Severity.BUG,
                        "forked diagnostic contexts were never joined",
                        "{count} forked diagnostic contexts were never joined"),
                () -> assertCode(ReportingCodes.RENDER_FAILURE, "AN1120", Severity.BUG,
                        "rendering one diagnostic failed", "failed to render a diagnostic: {type}: {message}"));
    }

    @Test
    @DisplayName("all constants belong uniquely to the diagnostics infrastructure allocation")
    void validatesAllocation() {
        final Set<String> ids = new HashSet<>();
        final Set<String> names = new HashSet<>();
        for (final ReportingCodes code : ReportingCodes.values()) {
            assertThat(ids.add(code.id())).isTrue();
            assertThat(names.add(code.name())).isTrue();
            assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK);
            assertThat(code.id()).matches("AN11[0-9]{2}");
            assertThat(CodeSpace.FRAMEWORK.accepts(code.id())).isTrue();
            assertThat(code.toString()).isEqualTo(code.id());
            assertThat(code.lint()).isNull();
            assertThat(code.retired()).isFalse();
            final CodeRange range = CodeSpace.FRAMEWORK.rangeOf(code);
            assertThat(range).isNotNull();
            assertThat(range.category()).isEqualTo("diagnostics infrastructure");
        }
    }

    @Test
    @DisplayName("error and warning constants have explanations while bug constants do not")
    void suppliesRequiredExplanations() {
        final String error = CodeSpace.FRAMEWORK.explanation(ReportingCodes.ERROR_LIMIT_REACHED);
        final String warning = CodeSpace.FRAMEWORK.explanation(ReportingCodes.WARNING_LIMIT_REACHED);

        assertAll(
                () -> assertThat(error).startsWith("# AN1101\n\n"),
                () -> assertThat(warning).startsWith("# AN1102\n\n"),
                () -> assertThat(CodeSpace.FRAMEWORK.explanation(ReportingCodes.UNEMITTED_BUILDERS)).isNull(),
                () -> assertThat(CodeSpace.FRAMEWORK.explanation(ReportingCodes.UNCLOSED_SPECULATION)).isNull(),
                () -> assertThat(CodeSpace.FRAMEWORK.explanation(ReportingCodes.DELAYED_BUG)).isNull(),
                () -> assertThat(CodeSpace.FRAMEWORK.explanation(ReportingCodes.INTERNAL_ERROR)).isNull(),
                () -> assertThat(CodeSpace.FRAMEWORK.explanation(ReportingCodes.UNJOINED_FORKS)).isNull(),
                () -> assertThat(CodeSpace.FRAMEWORK.explanation(ReportingCodes.RENDER_FAILURE)).isNull());
    }

    /**
     * Asserts every literal declaration field for one code.
     *
     * @param code the reporting code
     * @param id the expected id
     * @param severity the expected severity
     * @param summary the expected summary
     * @param template the expected template pattern
     */
    private static void assertCode(@org.jetbrains.annotations.NotNull final ReportingCodes code,
                                   @org.jetbrains.annotations.NotNull final String id,
                                   @org.jetbrains.annotations.NotNull final Severity severity,
                                   @org.jetbrains.annotations.NotNull final String summary,
                                   @org.jetbrains.annotations.NotNull final String template) {
        assertAll(
                () -> assertThat(code.id()).isEqualTo(id),
                () -> assertThat(code.defaultSeverity()).isEqualTo(severity),
                () -> assertThat(code.summary()).isEqualTo(summary),
                () -> assertThat(code.template().pattern()).isEqualTo(template));
    }
}
