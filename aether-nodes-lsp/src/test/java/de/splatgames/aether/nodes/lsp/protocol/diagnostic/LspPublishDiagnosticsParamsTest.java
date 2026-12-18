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
package de.splatgames.aether.nodes.lsp.protocol.diagnostic;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies diagnostic publication replacement semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspPublishDiagnosticsParamsTest {

    @Test
    @DisplayName("empty diagnostics encode as the required clearing array")
    void encodesEmptyClearingArray() {
        final LspPublishDiagnosticsParams value = new LspPublishDiagnosticsParams("file:///x", null, List.of());
        final String json = "{\"uri\":\"file:///x\",\"diagnostics\":[]}";
        assertAll(
                () -> assertThat(Json.write(LspPublishDiagnosticsParams.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspPublishDiagnosticsParams.CODEC.decode(Json.parse(json))).isEqualTo(value));
    }

    @Test
    @DisplayName("diagnostic publications copy, preserve, and bound their list")
    void copiesAndBoundsDiagnostics() {
        final List<LspDiagnostic> source = new ArrayList<>();
        source.add(diagnostic("a"));
        final LspPublishDiagnosticsParams value = new LspPublishDiagnosticsParams("file:///x", -1, source);
        source.add(diagnostic("b"));
        assertAll(
                () -> assertThat(value.diagnostics()).hasSize(1),
                () -> assertThatThrownBy(() -> value.diagnostics().add(diagnostic("c")))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(LspPublishDiagnosticsParams.CODEC.decode(
                        LspPublishDiagnosticsParams.CODEC.encode(value))).isEqualTo(value),
                () -> assertThat(new LspPublishDiagnosticsParams(
                        "file:///" + "x".repeat(1_000), null,
                        Collections.nCopies(10_000, diagnostic("bounded"))).toString())
                        .hasSizeLessThan(1_500).contains("...(10000 items)"));
    }


    @Test
    @DisplayName("diagnostic publications reject null required components")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspPublishDiagnosticsParams(null, null, List.of()))
                        .withMessage("uri"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspPublishDiagnosticsParams("", null, null))
                        .withMessage("diagnostics"));
    }

    /**
     * Creates a minimal diagnostic.
     *
     * @param message message text
     * @return diagnostic
     */
    @org.jetbrains.annotations.NotNull
    private static LspDiagnostic diagnostic(@org.jetbrains.annotations.NotNull final String message) {
        return new LspDiagnostic(
                new LspRange(new LspPosition(0, 0), new LspPosition(0, 0)),
                null, null, null, null, message, List.of(), List.of(), null);
    }
}
