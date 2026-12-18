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

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.parse.ParseCodes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies explanation lookup, fallbacks, diagnostics, newline normalization and collector lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExplainCommandTest {

    @Test
    @DisplayName("lower-case numeric id resolves its packaged explanation")
    void resolvesLowerCaseNumericId() throws IOException {
        final CodeRegistry registry = CodeRegistry.builder().addAll(List.of(ParseCodes.values())).build();
        final Diagnostics diagnostics = Diagnostics.builder().build();
        final StringBuilder out = new StringBuilder();

        final int result = ExplainCommand.run("an0203", registry, out, diagnostics);
        final DiagnosticList reported = diagnostics.finish();

        assertAll(
                () -> assertThat(result).isZero(),
                () -> assertThat(out.toString()).startsWith("# AN0203\n\n"),
                () -> assertThat(out.toString()).endsWith("\n"),
                () -> assertThat(reported).isEmpty());
    }

    @Test
    @DisplayName("unknown id reports AN0891 writes nothing and returns two")
    void reportsUnknownCode() throws IOException {
        final Diagnostics diagnostics = Diagnostics.builder().build();
        final StringBuilder out = new StringBuilder();

        final int result = ExplainCommand.run("XX9999", CodeRegistry.empty(), out, diagnostics);
        final DiagnosticList reported = diagnostics.finish();

        assertAll(
                () -> assertThat(result).isEqualTo(2),
                () -> assertThat(out).isEmpty(),
                () -> assertThat(reported.codeIds()).containsExactly("AN0891"),
                () -> assertThat(reported.all().getFirst().message().toPlainString())
                        .isEqualTo("unknown diagnostic code `XX9999`"));
    }

    @Test
    @DisplayName("missing explanation reports AN0892 writes a summary and returns one")
    void reportsMissingExplanation() throws IOException {
        final CodeSpace space = CodeSpace.numeric("MC").build();
        final DiagnosticCode code = space.declare("MC0001", Severity.WARNING, "missing detail");
        final CodeRegistry registry = CodeRegistry.builder().addAll(List.of(code)).build();
        final Diagnostics diagnostics = Diagnostics.builder().build();
        final StringBuilder out = new StringBuilder();

        final int result = ExplainCommand.run("MC0001", registry, out, diagnostics);
        final DiagnosticList reported = diagnostics.finish();

        assertAll(
                () -> assertThat(result).isEqualTo(1),
                () -> assertThat(out.toString()).isEqualTo("MC0001: missing detail\n"),
                () -> assertThat(reported.codeIds()).containsExactly("AN0892"),
                () -> assertThat(reported.all().getFirst().message().toPlainString())
                        .isEqualTo("diagnostic code `MC0001` has no detailed explanation"));
    }

    @Test
    @DisplayName("explanation without final LF receives exactly one")
    void appendsMissingFinalLf() throws IOException {
        final CodeSpace space = CodeSpace.numeric("MC")
                .explanations(code -> "# " + code.id() + "\n\nDetails.")
                .build();
        final DiagnosticCode code = space.declare("MC0001", Severity.INFO, "details");
        final CodeRegistry registry = CodeRegistry.builder().addAll(List.of(code)).build();
        final Diagnostics diagnostics = Diagnostics.builder().build();
        final StringBuilder out = new StringBuilder();

        final int result = ExplainCommand.run("MC0001", registry, out, diagnostics);
        final DiagnosticList reported = diagnostics.finish();

        assertAll(
                () -> assertThat(result).isZero(),
                () -> assertThat(out.toString()).isEqualTo("# MC0001\n\nDetails.\n"),
                () -> assertThat(reported).isEmpty());
    }

    @Test
    @DisplayName("closed diagnostics collector rejects a required report")
    void propagatesClosedCollectorFailure() {
        final Diagnostics diagnostics = Diagnostics.builder().build();
        final DiagnosticList ignored = diagnostics.finish();
        assertThat(ignored).isEmpty();

        assertThatIllegalStateException()
                .isThrownBy(() -> ExplainCommand.run(
                        "XX9999", CodeRegistry.empty(), new StringBuilder(), diagnostics))
                .withMessageContaining("collector is not open");
    }

    @Test
    @DisplayName("all reference arguments are required")
    void validatesArguments() {
        final Diagnostics diagnostics = Diagnostics.builder().build();
        final CodeRegistry registry = CodeRegistry.empty();
        final StringBuilder out = new StringBuilder();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ExplainCommand.run(null, registry, out, diagnostics))
                        .withMessage("id"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ExplainCommand.run("AN0001", null, out, diagnostics))
                        .withMessage("registry"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ExplainCommand.run("AN0001", registry, null, diagnostics))
                        .withMessage("out"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ExplainCommand.run("AN0001", registry, out, null))
                        .withMessage("diagnostics"));
        final DiagnosticList ignored = diagnostics.finish();
        assertThat(ignored).isEmpty();
    }
}
