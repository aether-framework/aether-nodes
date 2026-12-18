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

package de.splatgames.aether.nodes.preprocess.directive.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.UnknownDirectivePolicy;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies unknown-directive policy reporting, proof behavior, messages, and anchors.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DirectiveReportingTest {

    @Test
    @DisplayName("error policy emits AN0420 and returns its proof")
    void errorPolicyReportsUnknownDirective() {
        final DirectiveLine line = line();
        final Diagnostics diagnostics = Diagnostics.create();

        final ErrorReported proof = DirectiveReporting.unknownDirective(
                diagnostics, UnknownDirectivePolicy.ERROR, line);
        final DiagnosticList reported = diagnostics.finish();
        final Diagnostic diagnostic = reported.get(0);

        assertAll(
                () -> assertThat(proof).isNotNull(),
                () -> assertThat(reported.size()).isEqualTo(1),
                () -> assertThat(diagnostic.code()).isSameAs(PreprocessCodes.UNKNOWN_DIRECTIVE),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.ERROR),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo("unknown directive `bogus`"),
                () -> assertThat(diagnostic.anchor()).isNotNull(),
                () -> assertThat(diagnostic.anchor().span()).isEqualTo(line.nameSpan()));
    }

    @Test
    @DisplayName("warning policy emits AN0436 without an error proof")
    void warningPolicyReportsIgnoredDirective() {
        final DirectiveLine line = line();
        final Diagnostics diagnostics = Diagnostics.create();

        final ErrorReported proof = DirectiveReporting.unknownDirective(
                diagnostics, UnknownDirectivePolicy.WARNING, line);
        final DiagnosticList reported = diagnostics.finish();
        final Diagnostic diagnostic = reported.get(0);

        assertAll(
                () -> assertThat(proof).isNull(),
                () -> assertThat(reported.size()).isEqualTo(1),
                () -> assertThat(diagnostic.code()).isSameAs(PreprocessCodes.UNKNOWN_DIRECTIVE_IGNORED),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.WARNING),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("unknown directive `bogus` (ignored)"),
                () -> assertThat(diagnostic.anchor()).isNotNull(),
                () -> assertThat(diagnostic.anchor().span()).isEqualTo(line.nameSpan()));
    }

    @Test
    @DisplayName("ignore and pass-through policies emit nothing")
    void silentPoliciesEmitNothing() {
        final DirectiveLine line = line();
        final Diagnostics ignored = Diagnostics.create();
        final Diagnostics passed = Diagnostics.create();

        final ErrorReported ignoredProof = DirectiveReporting.unknownDirective(
                ignored, UnknownDirectivePolicy.IGNORE, line);
        final ErrorReported passedProof = DirectiveReporting.unknownDirective(
                passed, UnknownDirectivePolicy.PASS_THROUGH, line);

        assertAll(
                () -> assertThat(ignoredProof).isNull(),
                () -> assertThat(passedProof).isNull(),
                () -> assertThat(ignored.finish()).isEmpty(),
                () -> assertThat(passed.finish()).isEmpty());
    }

    @Test
    @DisplayName("the reporter rejects every required null argument")
    void rejectsNullArguments() {
        final DirectiveLine line = line();
        final Diagnostics diagnostics = Diagnostics.create();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DirectiveReporting.unknownDirective(
                                null, UnknownDirectivePolicy.ERROR, line))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DirectiveReporting.unknownDirective(diagnostics, null, line))
                        .withMessage("policy"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DirectiveReporting.unknownDirective(
                                diagnostics, UnknownDirectivePolicy.ERROR, null))
                        .withMessage("line"));
        diagnostics.finish();
    }

    /**
     * Creates one isolated unknown directive line.
     *
     * @return a line whose name is {@code bogus}
     */
    @NotNull
    private static DirectiveLine line() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("test", "#bogus"));
        return DirectiveLine.of(unit, unit.span(0, 6), unit.span(1, 6));
    }
}
