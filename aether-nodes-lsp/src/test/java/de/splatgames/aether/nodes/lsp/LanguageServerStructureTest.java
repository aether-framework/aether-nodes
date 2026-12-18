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

import de.splatgames.aether.nodes.ide.IdeLimits;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeWatchedFilesParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspDocumentFormattingParams;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentLinkParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspDocumentRangeFormattingParams;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspDocumentSymbolParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspFileEvent;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspFoldingRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspFormattingOptions;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspReferenceParams;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspSelectionRange;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspSelectionRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies structure requests, selection ranges and folding refresh through in-memory language-server sessions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class LanguageServerStructureTest {

    /**
     * Fixture document URI.
     */
    @NotNull
    private static final String URI = "file:///ws/a.tiny";

    /**
     * URI spelling used when opening the document-link target.
     */
    @NotNull
    private static final String LINK_TARGET_URI = "file://localhost/ws/other.tiny";

    /**
     * Unknown fixture document URI.
     */
    @NotNull
    private static final String MISSING_URI = "file:///ws/missing.tiny";

    @Test
    @DisplayName("structure requests preserve rich information for a VS Code-like client")
    void servesStructureToVsCodeLikeClient() {
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.structureFeatures()))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "tiny", "ab\ncd\n");

            final JsonValue folds = folding(client, URI);
            final JsonValue symbols = symbols(client, URI);
            final JsonValue links = links(client, URI);
            client.open(LINK_TARGET_URI, "tiny", "other");
            final JsonValue knownTargetLinks = links(client, URI);

            assertAll(
                    () -> assertThat(Json.write(folds)).isEqualTo(
                            "[{\"startLine\":0,\"endLine\":1,\"kind\":\"region\",\"collapsedText\":\"...\"}]"),
                    () -> assertThat(Json.write(symbols)).isEqualTo("[{\"name\":\"doc\",\"kind\":20,"
                            + "\"tags\":[1],\"range\":{\"start\":{\"line\":0,\"character\":0},\"end\":{"
                            + "\"line\":2,\"character\":0}},\"selectionRange\":{\"start\":{\"line\":0,"
                            + "\"character\":0},\"end\":{\"line\":0,\"character\":1}}}]"),
                    () -> assertThat(Json.write(links)).isEqualTo("[{\"range\":{\"start\":{\"line\":0,"
                            + "\"character\":0},\"end\":{\"line\":0,\"character\":1}},"
                            + "\"target\":\"file:///ws/other.tiny\",\"tooltip\":\"open other\"}]"),
                    () -> assertThat(Json.write(knownTargetLinks)).isEqualTo("[{\"range\":{\"start\":{\"line\":0,"
                            + "\"character\":0},\"end\":{\"line\":0,\"character\":1}},"
                            + "\"target\":\"file://localhost/ws/other.tiny\",\"tooltip\":\"open other\"}]"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("structure requests provide protocol fallbacks for a minimal client")
    void servesStructureToMinimalClient() {
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.structureFeatures()))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "ab\ncd\n");

            final JsonValue folds = folding(client, URI);
            final JsonValue symbols = symbols(client, URI);
            final JsonValue links = links(client, URI);

            assertAll(
                    () -> assertThat(Json.write(folds)).isEqualTo("[{\"startLine\":0,\"startCharacter\":0,"
                            + "\"endLine\":1,\"endCharacter\":2,\"kind\":\"region\"}]"),
                    () -> assertThat(Json.write(symbols)).isEqualTo("[{\"name\":\"doc\",\"kind\":7,"
                            + "\"deprecated\":true,\"location\":{\"uri\":\"file:///ws/a.tiny\",\"range\":{"
                            + "\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":2,"
                            + "\"character\":0}}}}]"),
                    () -> assertThat(Json.write(links)).isEqualTo("[{\"range\":{\"start\":{\"line\":0,"
                            + "\"character\":0},\"end\":{\"line\":0,\"character\":1}},"
                            + "\"target\":\"file:///ws/other.tiny\"}]"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("selection ranges are served for every language and clamp positions")
    void servesSelectionRangesForEveryLanguage() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.features()))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "ab+c");
            final LspSelectionRangeParams params = new LspSelectionRangeParams(
                    new LspTextDocumentIdentifier(URI),
                    List.of(new LspPosition(0, 1), new LspPosition(9, 9)));
            final JsonValue value = client.request(
                    "textDocument/selectionRange", LspSelectionRangeParams.CODEC.encode(params));
            final List<LspSelectionRange> ranges = de.splatgames.aether.nodes.json.codec.JsonCodecs
                    .listOf(LspSelectionRange.CODEC).decode(value);
            final JsonValue empty = client.request(
                    "textDocument/selectionRange", LspSelectionRangeParams.CODEC.encode(
                            new LspSelectionRangeParams(new LspTextDocumentIdentifier(URI), List.of())));

            assertAll(
                    () -> assertThat(Json.write(LspSelectionRange.CODEC.encode(ranges.getFirst())))
                            .isEqualTo("{\"range\":{\"start\":{\"line\":0,\"character\":0},\"end\":{"
                                    + "\"line\":0,\"character\":2}},\"parent\":{\"range\":{\"start\":{"
                                    + "\"line\":0,\"character\":0},\"end\":{\"line\":0,"
                                    + "\"character\":4}}}}"),
                    () -> assertThat(ranges).hasSize(2),
                    () -> assertThat(ranges.get(1).range().start().line()).isZero(),
                    () -> assertThat(ranges.get(1).range().start().character()).isLessThanOrEqualTo(4),
                    () -> assertThat(ranges.get(1).range().end().line()).isZero(),
                    () -> assertThat(ranges.get(1).range().end().character()).isGreaterThanOrEqualTo(4),
                    () -> assertThat(Json.write(empty)).isEqualTo("[]"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("missing providers answer empty results and unknown documents answer null")
    void answersEmptyWithoutProvidersAndNullForUnknownDocuments() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.features()))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "ab\ncd\n");

            assertAll(
                    () -> assertThat(Json.write(folding(client, URI))).isEqualTo("[]"),
                    () -> assertThat(Json.write(symbols(client, URI))).isEqualTo("[]"),
                    () -> assertThat(Json.write(links(client, URI))).isEqualTo("[]"),
                    () -> assertThat(hover(client, URI)).isSameAs(JsonNull.INSTANCE),
                    () -> assertThat(Json.write(definition(client, URI))).isEqualTo("[]"),
                    () -> assertThat(Json.write(references(client, URI))).isEqualTo("[]"),
                    () -> assertThat(Json.write(formatting(client, URI))).isEqualTo("[]"),
                    () -> assertThat(Json.write(rangeFormatting(client, URI))).isEqualTo("[]"));

            assertAll(
                    () -> assertThat(folding(client, MISSING_URI)).isSameAs(JsonNull.INSTANCE),
                    () -> assertThat(symbols(client, MISSING_URI)).isSameAs(JsonNull.INSTANCE),
                    () -> assertThat(selection(client, MISSING_URI)).isSameAs(JsonNull.INSTANCE),
                    () -> assertThat(links(client, MISSING_URI)).isSameAs(JsonNull.INSTANCE),
                    () -> assertThat(hover(client, MISSING_URI)).isSameAs(JsonNull.INSTANCE),
                    () -> assertThat(definition(client, MISSING_URI)).isSameAs(JsonNull.INSTANCE),
                    () -> assertThat(references(client, MISSING_URI)).isSameAs(JsonNull.INSTANCE),
                    () -> assertThat(formatting(client, MISSING_URI)).isSameAs(JsonNull.INSTANCE),
                    () -> assertThat(rangeFormatting(client, MISSING_URI)).isSameAs(JsonNull.INSTANCE));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an over-limit document has no selection ranges")
    void answersNullSelectionForOverLimitDocument() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.features())
                .limits(IdeLimits.defaults().withMaxDocumentLength(4)))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "abcde");

            assertAll(
                    () -> assertThat(selection(client, URI)).isSameAs(JsonNull.INSTANCE),
                    () -> assertThat(Json.write(folding(client, URI))).isEqualTo("[]"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("folding refresh requires both a folding provider and client support")
    void refreshesFoldingWhenSupported() {
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.structureFeatures()))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.notify("workspace/didChangeConfiguration",
                    JsonObject.builder().put("settings", JsonObject.empty()).build());
            assertThat(client.awaitServerRequest("workspace/foldingRange/refresh").method())
                    .isEqualTo("workspace/foldingRange/refresh");
            assertThat(foldingRefreshCount(client)).isEqualTo(1);
            client.notify("workspace/didChangeWatchedFiles", LspDidChangeWatchedFilesParams.CODEC.encode(
                    new LspDidChangeWatchedFilesParams(List.of(
                            new LspFileEvent("file:///ws/disk.tiny", LspFileEvent.CHANGED)))));
            assertThat(client.awaitServerRequest("workspace/foldingRange/refresh").method())
                    .isEqualTo("workspace/foldingRange/refresh");
            assertThat(foldingRefreshCount(client)).isEqualTo(2);
            client.notify("workspace/didChangeWatchedFiles", LspDidChangeWatchedFilesParams.CODEC.encode(
                    new LspDidChangeWatchedFilesParams(List.of(
                            new LspFileEvent("file:///a b", LspFileEvent.CHANGED)))));
            folding(client, MISSING_URI);
            assertThat(foldingRefreshCount(client)).isEqualTo(2);
            assertThat(client.shutdownAndExit()).isZero();
        }

        assertNoFoldingRefresh(LspTestLanguage.structureFeatures(), ClientCapabilityPresets.minimal());
        assertNoFoldingRefresh(LspTestLanguage.features(), ClientCapabilityPresets.vscodeLike());
    }

    @Test
    @DisplayName("initialization advertises every registered structure and navigation capability")
    void advertisesCapabilities() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.allFeatures()))) {
            final JsonObject result = client.initialize(ClientCapabilityPresets.minimal());
            final String capabilities = "{\"capabilities\":{\"positionEncoding\":\"utf-16\","
                    + "\"textDocumentSync\":{\"openClose\":true,\"change\":2},\"hoverProvider\":true,"
                    + "\"definitionProvider\":true,\"referencesProvider\":true,"
                    + "\"documentHighlightProvider\":true,"
                    + "\"documentSymbolProvider\":true,\"documentLinkProvider\":{\"resolveProvider\":false},"
                    + "\"documentFormattingProvider\":true,\"documentRangeFormattingProvider\":true,"
                    + "\"foldingRangeProvider\":true,\"selectionRangeProvider\":true,\"workspace\":{"
                    + "\"workspaceFolders\":{\"supported\":true,\"changeNotifications\":true}}}}";

            assertThat(Json.write(result)).isEqualTo(capabilities);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Counts recorded folding-refresh requests.
     *
     * @param client test client
     * @return recorded folding-refresh count
     */
    private static long foldingRefreshCount(@NotNull final LspTestClient client) {
        return client.serverRequests().stream()
                .filter(request -> request.method().equals("workspace/foldingRange/refresh"))
                .count();
    }

    /**
     * Verifies that one client/server feature combination sends no folding refresh.
     *
     * @param features language feature set
     * @param capabilities client capability object
     */
    private static void assertNoFoldingRefresh(@NotNull final LanguageFeatures features,
            @NotNull final JsonObject capabilities) {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
            client.initialize(capabilities);
            client.notify("workspace/didChangeConfiguration",
                    JsonObject.builder().put("settings", JsonObject.empty()).build());
            folding(client, MISSING_URI);
            assertThat(client.serverRequests())
                    .noneMatch(request -> request.method().equals("workspace/foldingRange/refresh"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Sends one folding-range request.
     *
     * @param client test client
     * @param uri document URI
     * @return folding-range response
     */
    @NotNull
    private static JsonValue folding(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.request("textDocument/foldingRange", LspFoldingRangeParams.CODEC.encode(
                new LspFoldingRangeParams(new LspTextDocumentIdentifier(uri))));
    }

    /**
     * Sends one document-symbol request.
     *
     * @param client test client
     * @param uri document URI
     * @return document-symbol response
     */
    @NotNull
    private static JsonValue symbols(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.request("textDocument/documentSymbol", LspDocumentSymbolParams.CODEC.encode(
                new LspDocumentSymbolParams(new LspTextDocumentIdentifier(uri))));
    }

    /**
     * Sends one document-link request.
     *
     * @param client test client
     * @param uri document URI
     * @return document-link response
     */
    @NotNull
    private static JsonValue links(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.request("textDocument/documentLink", LspDocumentLinkParams.CODEC.encode(
                new LspDocumentLinkParams(new LspTextDocumentIdentifier(uri))));
    }

    /**
     * Sends one selection-range request.
     *
     * @param client test client
     * @param uri document URI
     * @return selection-range response
     */
    @NotNull
    private static JsonValue selection(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.request("textDocument/selectionRange", LspSelectionRangeParams.CODEC.encode(
                new LspSelectionRangeParams(
                        new LspTextDocumentIdentifier(uri), List.of(new LspPosition(0, 0)))));
    }

    /**
     * Sends one hover request.
     *
     * @param client test client
     * @param uri document URI
     * @return hover response
     */
    @NotNull
    private static JsonValue hover(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.request("textDocument/hover", LspTextDocumentPositionParams.CODEC.encode(
                new LspTextDocumentPositionParams(
                        new LspTextDocumentIdentifier(uri), new LspPosition(0, 0))));
    }

    /**
     * Sends one definition request.
     *
     * @param client test client
     * @param uri document URI
     * @return definition response
     */
    @NotNull
    private static JsonValue definition(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.request("textDocument/definition", LspTextDocumentPositionParams.CODEC.encode(
                new LspTextDocumentPositionParams(
                        new LspTextDocumentIdentifier(uri), new LspPosition(0, 0))));
    }

    /**
     * Sends one references request.
     *
     * @param client test client
     * @param uri document URI
     * @return references response
     */
    @NotNull
    private static JsonValue references(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.request("textDocument/references", LspReferenceParams.CODEC.encode(
                new LspReferenceParams(
                        new LspTextDocumentIdentifier(uri), new LspPosition(0, 0), true)));
    }

    /**
     * Sends one formatting request.
     *
     * @param client test client
     * @param uri document URI
     * @return formatting response
     */
    @NotNull
    private static JsonValue formatting(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.request("textDocument/formatting", LspDocumentFormattingParams.CODEC.encode(
                new LspDocumentFormattingParams(new LspTextDocumentIdentifier(uri), options())));
    }

    /**
     * Sends one range-formatting request.
     *
     * @param client test client
     * @param uri document URI
     * @return range-formatting response
     */
    @NotNull
    private static JsonValue rangeFormatting(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.request("textDocument/rangeFormatting", LspDocumentRangeFormattingParams.CODEC.encode(
                new LspDocumentRangeFormattingParams(
                        new LspTextDocumentIdentifier(uri),
                        new LspRange(new LspPosition(0, 0), new LspPosition(0, 0)), options())));
    }

    /**
     * Creates default protocol formatting options.
     *
     * @return default protocol formatting options
     */
    @NotNull
    private static LspFormattingOptions options() {
        return new LspFormattingOptions(4, true, null, null, null, JsonObject.empty());
    }
}
