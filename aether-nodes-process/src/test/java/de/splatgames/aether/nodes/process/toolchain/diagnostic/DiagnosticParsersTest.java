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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import de.splatgames.aether.nodes.process.toolchain.ToolFeature;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallations;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolVendor;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies parser selection and the matching compiler diagnostic arguments.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticParsersTest {

    @Test
    @DisplayName("uses byte-column text for clang even when SARIF was probed")
    void selectsClangText() {
        final ToolInstallation clang = ToolInstallations.of(
                ToolKind.CLANG,
                ToolVendor.UPSTREAM_LLVM,
                Path.of("clang"),
                ToolFeature.SARIF_DIAGNOSTICS);
        final ToolInstallation appleCc = ToolInstallations.of(
                ToolKind.CC,
                ToolVendor.APPLE,
                Path.of("cc"),
                ToolFeature.SARIF_DIAGNOSTICS);

        assertThat(columnKind(DiagnosticParsers.bestFor(clang))).isEqualTo(ToolLocation.ColumnKind.BYTE);
        assertThat(columnKind(DiagnosticParsers.bestFor(appleCc))).isEqualTo(ToolLocation.ColumnKind.BYTE);
        assertThat(DiagnosticParsers.diagnosticArguments(clang))
                .containsExactly("-fno-color-diagnostics", "-fno-caret-diagnostics");
    }

    @Test
    @DisplayName("prefers GCC JSON, then SARIF, then display-column text")
    void selectsGccFormats() {
        final ToolInstallation json = ToolInstallations.of(
                ToolKind.GCC,
                ToolVendor.GNU,
                Path.of("gcc-json"),
                ToolFeature.GCC_JSON_DIAGNOSTICS,
                ToolFeature.SARIF_DIAGNOSTICS);
        final ToolInstallation sarif = ToolInstallations.of(
                ToolKind.GCC,
                ToolVendor.GNU,
                Path.of("gcc-sarif"),
                ToolFeature.SARIF_DIAGNOSTICS);
        final ToolInstallation text = ToolInstallations.of(
                ToolKind.GCC,
                ToolVendor.GNU,
                Path.of("gcc-text"));

        assertThat(DiagnosticParsers.bestFor(json).parse(
                "[{\"kind\":\"error\",\"message\":\"x\",\"locations\":[]}]", null).diagnostics())
                .hasSize(1);
        assertThat(DiagnosticParsers.bestFor(sarif).parse(
                "{\"runs\":[{\"results\":[{\"message\":{\"text\":\"x\"}}]}]}", null).diagnostics())
                .hasSize(1);
        assertThat(columnKind(DiagnosticParsers.bestFor(text))).isEqualTo(ToolLocation.ColumnKind.DISPLAY);
        assertThat(DiagnosticParsers.diagnosticArguments(json)).containsExactly("-fdiagnostics-format=json");
        assertThat(DiagnosticParsers.diagnosticArguments(sarif))
                .containsExactly("-fdiagnostics-format=sarif-stderr");
        assertThat(DiagnosticParsers.diagnosticArguments(text))
                .containsExactly("-fdiagnostics-color=never", "-fno-diagnostics-show-caret");
    }

    @Test
    @DisplayName("uses unknown-column text and no extra arguments for other tools")
    void selectsGenericText() {
        final ToolInstallation llc = ToolInstallations.of(
                ToolKind.LLC,
                ToolVendor.UPSTREAM_LLVM,
                Path.of("llc"));
        final ToolInstallation clangCl = ToolInstallations.of(
                ToolKind.CLANG_CL,
                ToolVendor.UPSTREAM_LLVM,
                Path.of("clang-cl"));

        assertThat(columnKind(DiagnosticParsers.bestFor(llc))).isEqualTo(ToolLocation.ColumnKind.UNKNOWN);
        assertThat(DiagnosticParsers.diagnosticArguments(llc)).isEmpty();
        assertThat(DiagnosticParsers.diagnosticArguments(clangCl)).isEmpty();
    }

    @Test
    @DisplayName("returns one shared parser per text column kind")
    void returnsSharedParsers() {
        assertThat(DiagnosticParsers.gnuText()).isSameAs(DiagnosticParsers.gnuText());
        for (final ToolLocation.ColumnKind kind : ToolLocation.ColumnKind.values()) {
            assertThat(DiagnosticParsers.gnuText(kind)).isSameAs(DiagnosticParsers.gnuText(kind));
        }
        assertThat(DiagnosticParsers.gccJson()).isSameAs(DiagnosticParsers.gccJson());
        assertThat(DiagnosticParsers.sarif()).isSameAs(DiagnosticParsers.sarif());
    }

    @Test
    @DisplayName("rejects null parser-selection inputs")
    void rejectsNullInputs() {
        assertThatNullPointerException().isThrownBy(() -> DiagnosticParsers.gnuText(null));
        assertThatNullPointerException().isThrownBy(() -> DiagnosticParsers.bestFor(null));
        assertThatNullPointerException().isThrownBy(() -> DiagnosticParsers.diagnosticArguments(null));
    }

    /**
     * Parses one located text diagnostic and returns the parser's configured column kind.
     *
     * @param parser parser under test
     * @return configured location column kind
     */
    @NotNull
    private static ToolLocation.ColumnKind columnKind(@NotNull final DiagnosticParser parser) {
        return parser.parse("x.c:1:2: error: x", null).diagnostics().get(0).location().columnKind();
    }
}
