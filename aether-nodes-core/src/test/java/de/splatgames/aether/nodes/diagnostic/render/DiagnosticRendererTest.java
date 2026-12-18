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

package de.splatgames.aether.nodes.diagnostic.render;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.SourceMap;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies diagnostic renderer default iteration and string-buffer exception conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticRendererTest {

    @Test
    @DisplayName("renderAll preserves list order and an empty list writes nothing")
    void renderAllPreservesOrder() throws IOException {
        final DiagnosticRenderer renderer = (diagnostic, sources, out) ->
                out.append(diagnostic.message().toPlainString()).append('\n');
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(
                Diagnostic.builder(Severity.INFO, Message.text("first")).build(),
                Diagnostic.builder(Severity.WARNING, Message.text("second")).build()));
        final StringBuilder output = new StringBuilder();
        renderer.renderAll(diagnostics, SourceMap.create(), output);
        final StringBuilder empty = new StringBuilder();
        renderer.renderAll(DiagnosticList.empty(), SourceMap.create(), empty);

        assertAll(
                () -> assertThat(output).hasToString("first\nsecond\n"),
                () -> assertThat(empty).isEmpty());
    }

    @Test
    @DisplayName("renderToString returns complete output and the empty string")
    void renderToStringBuffersOutput() {
        final DiagnosticRenderer renderer = (diagnostic, sources, out) ->
                out.append(diagnostic.message().toPlainString()).append('\n');
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(
                Diagnostic.builder(Severity.ERROR, Message.text("broken")).build()));

        assertAll(
                () -> assertThat(renderer.renderToString(diagnostics, SourceMap.create()))
                        .isEqualTo("broken\n"),
                () -> assertThat(renderer.renderToString(DiagnosticList.empty(), SourceMap.create()))
                        .isEmpty());
    }

    @Test
    @DisplayName("checked I/O remains checked from renderAll and becomes unchecked from renderToString")
    void convertsOnlyStringRenderingIoException() {
        final DiagnosticRenderer renderer = (diagnostic, sources, out) -> {
            throw new IOException("write failed");
        };
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(
                Diagnostic.builder(Severity.ERROR, Message.text("broken")).build()));

        assertAll(
                () -> assertThatIOException()
                        .isThrownBy(() -> renderer.renderAll(diagnostics, SourceMap.create(), new StringBuilder()))
                        .withMessage("write failed"),
                () -> assertThatThrownBy(() -> renderer.renderToString(diagnostics, SourceMap.create()))
                        .isInstanceOf(UncheckedIOException.class)
                        .hasMessageContaining("diagnostic renderer failed"));
    }

    @Test
    @DisplayName("default methods reject null arguments before iteration")
    void rejectsNullArguments() {
        final DiagnosticRenderer renderer = (diagnostic, sources, out) -> out.append('\n');

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> renderer.renderAll(null, SourceMap.create(), new StringBuilder()))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> renderer.renderAll(DiagnosticList.empty(), null, new StringBuilder()))
                        .withMessage("sources"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> renderer.renderAll(DiagnosticList.empty(), SourceMap.create(), null))
                        .withMessage("out"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> renderer.renderToString(null, SourceMap.create()))
                        .withMessage("diagnostics"));
    }
}
