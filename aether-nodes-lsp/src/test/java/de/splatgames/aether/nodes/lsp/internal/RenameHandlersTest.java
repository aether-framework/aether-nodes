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
package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspTestLanguage;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidCloseParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidOpenParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentItem;
import de.splatgames.aether.nodes.lsp.protocol.rename.LspRenameParams;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies that no rename leaves the server for a text that is gone.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class RenameHandlersTest {

    /**
     * Fixture document.
     */
    @NotNull
    private static final String URI = "file:///ws/a.tiny";

    @ParameterizedTest(name = "the client reads versions: {0}, the document closes: {1}")
    @CsvSource({"false, false", "false, true", "true, false", "true, true"})
    @DisplayName("a change or close after the edit was converted ends the rename, whatever the client")
    void endsRequestAfterLateChange(final boolean versioned, final boolean closes) {
        try (AnalysisHost host = AnalysisHost.builder(LspTestLanguage.renameFeatures()).build()) {
            final DocumentStore documents = new DocumentStore((code, args) -> {
            });
            open(host, documents, "key");
            final RenameHandlers handlers = new RenameHandlers(new ClosedFileCheck(
                    new RecordingLoader(FileLoader.none()), host::revision, paths -> { }));
            final LspRenameParams params = LspRenameParams.CODEC.decode(Json.parse("""
                    {"textDocument":{"uri":"%s"},"position":{"line":0,"character":0},"newName":"name"}"""
                    .formatted(URI)));
            final RequestScope scope = new RequestScope(host.snapshot(), ClientCapabilities.of(
                    versioned ? ClientCapabilityPresets.vscodeLike() : ClientCapabilityPresets.minimal()),
                    new ClientChannel(new LifecycleGate()), documents, List.of());
            assertThat(handlers.rename(params, scope)).isNotNull();

            assertThatThrownBy(() -> handlers.rename(params, new ChangingContext(scope, () -> {
                if (!closes) {
                    open(host, documents, "longer key");
                } else if (documents.openCount() > 0) {
                    host.apply(Objects.requireNonNull(documents.close(
                            new LspDidCloseParams(new LspTextDocumentIdentifier(URI)))));
                }
            }))).isInstanceOfSatisfying(QueryCancelledException.class, failure ->
                    assertThat(failure.reason()).isEqualTo(CancelReason.NEW_REVISION));
        }
    }

    /**
     * Opens the document or replaces its text.
     *
     * @param host analysis host
     * @param documents open documents
     * @param text the new text
     */
    private static void open(@NotNull final AnalysisHost host, @NotNull final DocumentStore documents,
                             @NotNull final String text) {
        host.apply(Objects.requireNonNull(documents.open(
                new LspDidOpenParams(new LspTextDocumentItem(URI, "tiny", 1, text)))));
    }
}
