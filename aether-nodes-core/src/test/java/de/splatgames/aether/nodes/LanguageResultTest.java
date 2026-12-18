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

package de.splatgames.aether.nodes;

import de.splatgames.aether.nodes.LanguageBuilderTest.LanguageTestSupport;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.render.DiagnosticRenderer;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies result identity, stable accessors and rendering destinations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LanguageResultTest {

    @Test
    @DisplayName("result uses identity equality and a bounded summary")
    void usesIdentityAndBoundedSummary() {
        final Language language = LanguageTestSupport.language();
        final LanguageResult<SyntaxTree> first = language.parse("a");
        final LanguageResult<SyntaxTree> second = language.parse("a");

        assertAll(
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first)
                        .hasToString("LanguageResult[status=COMPLETE, diagnostics=0, value=present]"),
                () -> assertThat(first.language()).isSameAs(language));
    }

    @Test
    @DisplayName("diagnostics accessor returns the captured list identity")
    void returnsSameDiagnosticList() {
        final LanguageResult<SyntaxTree> result = LanguageTestSupport.language().parse("?");

        assertThat(result.diagnostics()).isSameAs(result.diagnostics());
    }

    @Test
    @DisplayName("renderTo writes exactly the same output as render")
    void writesSameRendering() throws IOException {
        final LanguageResult<SyntaxTree> result = LanguageTestSupport.language().parse("?");
        final StringBuilder output = new StringBuilder();

        result.renderTo(output);

        assertThat(output.toString()).isEqualTo(result.render());
    }

    @Test
    @DisplayName("printDiagnostics applies the configured explain command to the console renderer")
    void printsWithConfiguredConsoleExplainCommand() {
        final Language language = LanguageTestSupport.builder()
                .explainCommand("tiny --explain")
                .build();
        final LanguageResult<SyntaxTree> result = language.parse("?");

        final String printed = captureStandardError(result::printDiagnostics);

        assertThat(printed).contains("tiny --explain AN0100");
    }

    @Test
    @DisplayName("custom renderer is used unchanged and ignores explain command")
    void printsWithCustomRenderer() {
        final DiagnosticRenderer renderer = (diagnostic, sources, out) -> out.append("custom\n");
        final Language language = LanguageTestSupport.builder()
                .explainCommand("ignored --explain")
                .renderer(renderer)
                .build();
        final LanguageResult<SyntaxTree> result = language.parse("?");

        final String printed = captureStandardError(result::printDiagnostics);

        assertAll(
                () -> assertThat(language.renderer()).isSameAs(renderer),
                () -> assertThat(language.printRenderer()).isSameAs(renderer),
                () -> assertThat(printed).isEqualTo("custom\n"));
    }

    @Test
    @DisplayName("custom renderer receives an empty list for both output destinations")
    void rendersEmptyDiagnosticsWithCustomRenderer() {
        final LanguageResult<SyntaxTree> result = LanguageTestSupport.builder()
                .renderer(new HeaderRenderer())
                .build()
                .parse("a");

        final String printed = captureStandardError(result::printDiagnostics);

        assertAll(
                () -> assertThat(result.render()).isEqualTo("HEADER\n"),
                () -> assertThat(printed).isEqualTo("HEADER\n"));
    }

    @Test
    @DisplayName("printDiagnostics writes nothing for an empty framework-renderer list")
    void printsNothingForEmptyFrameworkDiagnostics() {
        final LanguageResult<SyntaxTree> result = LanguageTestSupport.language().parse("a");

        final String printed = captureStandardError(result::printDiagnostics);

        assertThat(printed).isEmpty();
    }

    /**
     * Emits a fixed header even when the diagnostic list is empty.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class HeaderRenderer implements DiagnosticRenderer {

        /**
         * Writes one fixed complete diagnostic rendering.
         *
         * @param diagnostic the diagnostic being rendered
         * @param sources the source lineage
         * @param out the receiving output destination
         * @throws IOException if {@code out} rejects the rendering
         */
        @Override
        public void render(@NotNull final Diagnostic diagnostic, @NotNull final SourceMap sources,
                           @NotNull final Appendable out) throws IOException {
            out.append("DIAGNOSTIC\n");
        }

        /**
         * Writes the fixed list-level header.
         *
         * @param diagnostics the rendered diagnostic list
         * @param sources the source lineage
         * @param out the receiving output destination
         * @throws IOException if {@code out} rejects the header
         */
        @Override
        public void renderAll(@NotNull final DiagnosticList diagnostics, @NotNull final SourceMap sources,
                              @NotNull final Appendable out) throws IOException {
            out.append("HEADER\n");
        }
    }

    /**
     * Runs one action with standard error redirected to a UTF-8 byte buffer.
     *
     * @param action the synchronous action that writes standard error
     * @return the exact captured UTF-8 text
     */
    @org.jetbrains.annotations.NotNull
    private static String captureStandardError(@org.jetbrains.annotations.NotNull final Runnable action) {
        final PrintStream original = System.err;
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final PrintStream capture = new PrintStream(bytes, true, StandardCharsets.UTF_8);
        try {
            System.setErr(capture);
            action.run();
        } finally {
            System.setErr(original);
            capture.close();
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }
}
