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
package de.splatgames.aether.nodes.lsp;

import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeWatchedFilesParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspFileEvent;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokensParams;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokensRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies semantic-token capability, request and refresh wiring through an in-memory LSP session.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class LanguageServerHighlightingTest {

    /**
     * Fixture document URI.
     */
    @NotNull
    private static final String URI = "file:///ws/highlight.tiny";

    @Test
    @DisplayName("highlighting is advertised and full and range requests return relative tuples")
    void servesSyntacticSemanticTokens() {
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.highlightingFeatures()))) {
            final JsonObject initialized = client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "ab+c");

            final JsonValue full = client.request("textDocument/semanticTokens/full",
                    LspSemanticTokensParams.CODEC.encode(new LspSemanticTokensParams(
                            new LspTextDocumentIdentifier(URI))));
            final JsonValue range = client.request("textDocument/semanticTokens/range",
                    LspSemanticTokensRangeParams.CODEC.encode(new LspSemanticTokensRangeParams(
                            new LspTextDocumentIdentifier(URI),
                            new LspRange(new LspPosition(0, 2), new LspPosition(0, 4)))));
            final JsonValue reversed = client.request("textDocument/semanticTokens/range",
                    LspSemanticTokensRangeParams.CODEC.encode(new LspSemanticTokensRangeParams(
                            new LspTextDocumentIdentifier(URI),
                            new LspRange(new LspPosition(0, 4), new LspPosition(0, 1)))));
            final JsonValue pastEnd = client.request("textDocument/semanticTokens/range",
                    LspSemanticTokensRangeParams.CODEC.encode(new LspSemanticTokensRangeParams(
                            new LspTextDocumentIdentifier(URI),
                            new LspRange(new LspPosition(99, 99), new LspPosition(100, 100)))));

            assertThat(Json.write(initialized)).contains("\"semanticTokensProvider\"");
            assertThat(Json.write(full)).isEqualTo("{\"data\":[0,0,2,8,0,0,2,1,21,0,0,1,1,8,0]}");
            assertThat(Json.write(range)).isEqualTo("{\"data\":[0,2,1,21,0,0,1,1,8,0]}");
            assertThat(Json.write(reversed)).isEqualTo("{\"data\":[]}");
            assertThat(Json.write(pastEnd)).isEqualTo("{\"data\":[]}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("unknown documents return null and a language without highlighting returns empty data")
    void handlesUnavailableAndUnsupportedHighlighting() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.features()))) {
            final JsonObject initialized = client.initialize(ClientCapabilityPresets.minimal());
            final LspSemanticTokensParams missing = new LspSemanticTokensParams(
                    new LspTextDocumentIdentifier("file:///ws/missing.tiny"));
            client.open(URI, "tiny", "ab+c");
            final LspSemanticTokensParams present = new LspSemanticTokensParams(
                    new LspTextDocumentIdentifier(URI));

            assertThat(client.request("textDocument/semanticTokens/full",
                    LspSemanticTokensParams.CODEC.encode(missing))).isSameAs(JsonNull.INSTANCE);
            assertThat(Json.write(client.request("textDocument/semanticTokens/full",
                    LspSemanticTokensParams.CODEC.encode(present)))).isEqualTo("{\"data\":[]}");
            assertThat(Json.write(initialized)).doesNotContain("semanticTokensProvider");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("multiline semantic tokens split at line terminators")
    void splitsSemanticProviderTokens() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .semanticHighlighting((context, range, sink) ->
                        sink.token(0, 5, HighlightKind.COMMENT, 0))
                .build();
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "ab\ncd");

            final JsonValue result = client.request("textDocument/semanticTokens/full",
                    LspSemanticTokensParams.CODEC.encode(new LspSemanticTokensParams(
                            new LspTextDocumentIdentifier(URI))));

            assertThat(Json.write(result)).isEqualTo("{\"data\":[0,0,2,17,0,1,0,2,17,0]}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("configuration changes request semantic-token refresh only from supporting clients")
    void refreshesSemanticTokensWhenSupported() {
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.highlightingFeatures()))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.notify("workspace/didChangeConfiguration",
                    JsonObject.builder().put("settings", JsonObject.empty()).build());

            assertThat(client.awaitServerRequest("workspace/semanticTokens/refresh").method())
                    .isEqualTo("workspace/semanticTokens/refresh");
            client.notify("workspace/didChangeWatchedFiles", LspDidChangeWatchedFilesParams.CODEC.encode(
                    new LspDidChangeWatchedFilesParams(List.of(
                            new LspFileEvent("file:///ws/disk.tiny", LspFileEvent.CHANGED)))));
            assertThat(client.awaitServerRequest("workspace/semanticTokens/refresh").method())
                    .isEqualTo("workspace/semanticTokens/refresh");
            assertThat(client.shutdownAndExit()).isZero();
        }

        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.highlightingFeatures()))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.notify("workspace/didChangeConfiguration",
                    JsonObject.builder().put("settings", JsonObject.empty()).build());
            client.request("textDocument/semanticTokens/full",
                    LspSemanticTokensParams.CODEC.encode(new LspSemanticTokensParams(
                            new LspTextDocumentIdentifier("file:///ws/barrier.tiny"))));

            assertThat(client.serverRequests()).isEmpty();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }
}
