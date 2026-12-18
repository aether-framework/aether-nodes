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

import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlight;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlightKind;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeWatchedFilesParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspDocumentFormattingParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspDocumentRangeFormattingParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspFileEvent;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspFoldingRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspFormattingOptions;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspReferenceParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies navigation and formatting requests through in-memory language-server sessions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class LanguageServerNavigationTest {

    /**
     * Primary fixture document URI.
     */
    @NotNull
    private static final String URI = "file:///ws/a.tiny";

    /**
     * Definition-target fixture document URI.
     */
    @NotNull
    private static final String TARGET_URI = "file:///ws/target.tiny";

    @Test
    @DisplayName("navigation requests preserve links and Markdown for a VS Code-like client")
    void servesNavigationToVsCodeLikeClient() {
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.navigationFeatures()))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "tiny", "ab\ncd\n");
            client.open(TARGET_URI, "tiny", "xyz");

            final JsonValue hover = hover(client, URI, new LspPosition(1, 1));
            final JsonValue definition = definition(client, URI, new LspPosition(0, 0));
            final JsonValue withDeclaration = references(client, true);
            final JsonValue withoutDeclaration = references(client, false);

            assertAll(
                    () -> assertThat(Json.write(hover)).isEqualTo("{\"contents\":{\"kind\":\"markdown\","
                            + "\"value\":\"offset 4\"},\"range\":{\"start\":{\"line\":1,\"character\":1},"
                            + "\"end\":{\"line\":1,\"character\":1}}}"),
                    () -> assertThat(Json.write(definition)).isEqualTo("[{\"targetUri\":"
                            + "\"file:///ws/target.tiny\",\"targetRange\":{\"start\":{\"line\":0,"
                            + "\"character\":0},\"end\":{\"line\":0,\"character\":2}},"
                            + "\"targetSelectionRange\":{\"start\":{\"line\":0,\"character\":0},\"end\":{"
                            + "\"line\":0,\"character\":1}}}]"),
                    () -> assertThat(Json.write(withDeclaration)).isEqualTo("[{\"uri\":\"file:///ws/a.tiny\","
                            + "\"range\":{\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":0,"
                            + "\"character\":1}}},{\"uri\":\"file:///ws/a.tiny\",\"range\":{\"start\":{"
                            + "\"line\":1,\"character\":0},\"end\":{\"line\":1,\"character\":0}}}]"),
                    () -> assertThat(Json.write(withoutDeclaration)).isEqualTo("[{\"uri\":"
                            + "\"file:///ws/a.tiny\",\"range\":{\"start\":{\"line\":1,\"character\":0},"
                            + "\"end\":{\"line\":1,\"character\":0}}}]"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("navigation requests provide plaintext and location fallbacks to a minimal client")
    void servesNavigationToMinimalClient() {
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.navigationFeatures()))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "ab\ncd\n");
            client.open(TARGET_URI, "tiny", "xyz");

            final JsonValue hover = hover(client, URI, new LspPosition(1, 1));
            final JsonValue definition = definition(client, URI, new LspPosition(0, 0));

            assertAll(
                    () -> assertThat(Json.write(hover)).isEqualTo("{\"contents\":{\"kind\":\"plaintext\","
                            + "\"value\":\"offset 4\"},\"range\":{\"start\":{\"line\":1,\"character\":1},"
                            + "\"end\":{\"line\":1,\"character\":1}}}"),
                    () -> assertThat(Json.write(definition)).isEqualTo("[{\"uri\":\"file:///ws/target.tiny\","
                            + "\"range\":{\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":0,"
                            + "\"character\":1}}}]"));
            assertThat(client.shutdownAndExit()).isZero();
        }

        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.navigationFeatures()))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "ab\ncd\n");

            assertThat(Json.write(definition(client, URI, new LspPosition(0, 0)))).isEqualTo("[]");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("document highlights derived from references round trip over the protocol")
    void servesDerivedDocumentHighlights() {
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.navigationFeatures()))) {
            final JsonObject initialized = client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "tiny", "ab\ncd\n");

            final JsonValue highlights = client.request("textDocument/documentHighlight", Json.parse(
                    "{\"textDocument\":{\"uri\":\"file:///ws/a.tiny\"},\"position\":{\"line\":1,"
                            + "\"character\":0},\"workDoneToken\":\"progress\"}"));
            final JsonValue unknown = documentHighlight(client, "file:///ws/unopened.tiny", new LspPosition(0, 0));

            assertAll(
                    () -> assertThat(Json.write(JsonObject.class.cast(initialized.require("capabilities"))
                            .require("documentHighlightProvider"))).isEqualTo("true"),
                    () -> assertThat(Json.write(highlights)).isEqualTo("[{\"range\":{\"start\":{\"line\":0,"
                            + "\"character\":0},\"end\":{\"line\":0,\"character\":1}},\"kind\":1},"
                            + "{\"range\":{\"start\":{\"line\":1,\"character\":0},\"end\":{\"line\":1,"
                            + "\"character\":0}},\"kind\":1}]"),
                    () -> assertThat(Json.write(unknown)).isEqualTo("null"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a registered highlight provider answers in UTF-16 coordinates across surrogate pairs")
    void servesRegisteredDocumentHighlights() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .documentHighlights((context, offset) -> offset != 10 ? List.of() : List.of(
                        new DocumentHighlight(TextRange.of(8, 11), DocumentHighlightKind.READ),
                        new DocumentHighlight(TextRange.of(4, 7), DocumentHighlightKind.READ),
                        new DocumentHighlight(TextRange.of(0, 3), DocumentHighlightKind.WRITE)))
                .build();
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
            final JsonObject initialized = client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "\uD801\uDC00x \uD801\uDC00x\n\uD801\uDC00x");

            final JsonValue afterPair = documentHighlight(client, URI, new LspPosition(1, 2));
            final JsonValue insidePair = documentHighlight(client, URI, new LspPosition(1, 1));

            assertAll(
                    () -> assertThat(Json.write(JsonObject.class.cast(initialized.require("capabilities"))
                            .require("documentHighlightProvider"))).isEqualTo("true"),
                    () -> assertThat(Json.write(afterPair)).isEqualTo("[{\"range\":{\"start\":{\"line\":0,"
                            + "\"character\":0},\"end\":{\"line\":0,\"character\":3}},\"kind\":3},"
                            + "{\"range\":{\"start\":{\"line\":0,\"character\":4},\"end\":{\"line\":0,"
                            + "\"character\":7}},\"kind\":2},{\"range\":{\"start\":{\"line\":1,"
                            + "\"character\":0},\"end\":{\"line\":1,\"character\":3}},\"kind\":2}]"),
                    () -> assertThat(Json.write(insidePair)).isEqualTo("[]"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a language without references or highlights does not advertise them and answers empty")
    void omitsDocumentHighlights() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.features()))) {
            final JsonObject initialized = client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "ab");

            assertThat(JsonObject.class.cast(initialized.require("capabilities")).find("documentHighlightProvider"))
                    .isNull();
            assertThat(Json.write(documentHighlight(client, URI, new LspPosition(0, 0)))).isEqualTo("[]");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("client cancellation stops a running document-highlight request")
    void cancelsDocumentHighlights() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .documentHighlights((context, offset) -> {
                    started.countDown();
                    final long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
                    while (System.nanoTime() < limit) {
                        context.cancellation().checkCancelled();
                        Thread.onSpinWait();
                    }
                    throw new AssertionError("cancellation was not observed");
                })
                .build();
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "ab");
            final OutgoingRequest request = client.send("textDocument/documentHighlight",
                    LspTextDocumentPositionParams.CODEC.encode(new LspTextDocumentPositionParams(
                            new LspTextDocumentIdentifier(URI), new LspPosition(0, 0))));
            assertThat(started.await(60, TimeUnit.SECONDS)).as("highlight provider did not start").isTrue();

            request.cancel();
            final RpcResponse response = request.finalResponse().get(60, TimeUnit.SECONDS);

            assertThat(response.error().code()).isEqualTo(-32800);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("definition resolves registered unopened target files through loader text")
    void resolvesUnopenedDefinitionTarget() {
        final FileLoader loader = (path, cancellation) -> path.value().equals(TARGET_URI)
                ? new LoadedFile(SourceText.of(path.value(), "xyz"), List.of()) : null;
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(
                LspTestLanguage.navigationFeatures()).fileLoader(loader))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "ab\ncd\n");
            client.notify("workspace/didChangeWatchedFiles", LspDidChangeWatchedFilesParams.CODEC.encode(
                    new LspDidChangeWatchedFilesParams(List.of(new LspFileEvent(TARGET_URI, LspFileEvent.CHANGED)))));

            final JsonValue definition = definition(client, URI, new LspPosition(0, 0));

            assertThat(Json.write(definition)).isEqualTo("[{\"uri\":\"file:///ws/target.tiny\",\"range\":{"
                    + "\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":0,\"character\":1}}}]");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("hover positions clamp to the current document and never split surrogate pairs")
    void clampsPositions() {
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.navigationFeatures()))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "ab\ncd\n");

            final JsonValue pastEnd = hover(client, URI, new LspPosition(99, 99));
            client.close(URI);
            client.open(URI, "tiny", "a𐐀b");
            final JsonValue insidePair = hover(client, URI, new LspPosition(0, 2));

            assertAll(
                    () -> assertThat(Json.write(pastEnd))
                            .isEqualTo("{\"contents\":{\"kind\":\"plaintext\",\"value\":\"offset 6\"},"
                                    + "\"range\":{\"start\":{\"line\":2,\"character\":0},\"end\":{\"line\":2,"
                                    + "\"character\":0}}}"),
                    () -> assertThat(Json.write(insidePair))
                            .isEqualTo("{\"contents\":{\"kind\":\"plaintext\",\"value\":\"offset 1\"},"
                                    + "\"range\":{\"start\":{\"line\":0,\"character\":1},\"end\":{\"line\":0,"
                                    + "\"character\":1}}}"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("full and range formatting return line-aligned edits in original coordinates")
    void formatsDocumentsAndRanges() {
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.navigationFeatures()))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "\ta\nx\n\tb\n");
            final LspFormattingOptions twoSpaces = options(2);
            final JsonValue full = formatting(client, URI, twoSpaces);
            final JsonValue range = rangeFormatting(client, URI,
                    new LspRange(new LspPosition(2, 0), new LspPosition(2, 1)), twoSpaces);
            final JsonValue clampedTab = formatting(client, URI, options(0));
            final JsonValue reversed = rangeFormatting(client, URI,
                    new LspRange(new LspPosition(2, 1), new LspPosition(0, 0)), twoSpaces);
            client.close(URI);
            client.open(URI, "tiny", "a\nx\nb\n");
            final JsonValue unchanged = formatting(client, URI, twoSpaces);

            final String firstEdit = "{\"range\":{\"start\":{\"line\":0,\"character\":0},\"end\":{"
                    + "\"line\":1,\"character\":0}},\"newText\":\"  a\\n\"}";
            final String secondEdit = "{\"range\":{\"start\":{\"line\":2,\"character\":0},\"end\":{"
                    + "\"line\":3,\"character\":0}},\"newText\":\"  b\\n\"}";
            assertAll(
                    () -> assertThat(Json.write(full)).isEqualTo("[" + firstEdit + "," + secondEdit + "]"),
                    () -> assertThat(Json.write(range)).isEqualTo("[" + secondEdit + "]"),
                    () -> assertThat(Json.write(clampedTab)).isEqualTo(
                            Json.write(full).replace("  a", " a").replace("  b", " b")),
                    () -> assertThat(Json.write(reversed)).isEqualTo("[" + secondEdit + "]"),
                    () -> assertThat(Json.write(unchanged)).isEqualTo("[]"));
            assertThat(client.shutdownAndExit()).isZero();
        }

        final LanguageFeatures lineEndingFeatures = LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .formatting((context, options) -> context.text().asString().equals("null")
                        ? null : context.text().asString().replace("\r\n", "\n"))
                .build();
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(lineEndingFeatures))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "a\r\nb\r\n");
            final JsonValue lineEndings = formatting(client, URI, options(4));
            client.close(URI);
            client.open(URI, "tiny", "null");
            final JsonValue absent = formatting(client, URI, options(4));

            assertAll(
                    () -> assertThat(Json.write(lineEndings)).isEqualTo("[{\"range\":{\"start\":{\"line\":0,"
                            + "\"character\":0},\"end\":{\"line\":2,\"character\":0}},"
                            + "\"newText\":\"a\\nb\\n\"}]"),
                    () -> assertThat(Json.write(absent)).isEqualTo("[]"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("invalid URIs and provider failures map to protocol errors without stopping the server")
    void reportsInvalidUriAndProviderFailure() {
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.navigationFeatures()))) {
            client.initialize(ClientCapabilityPresets.minimal());
            final RpcResponse response = client.requestRaw("textDocument/hover",
                    LspTextDocumentPositionParams.CODEC.encode(new LspTextDocumentPositionParams(
                            new LspTextDocumentIdentifier("file:///a b"), new LspPosition(0, 0))));
            assertThat(response.error().code()).isEqualTo(-32602);
            assertThat(Json.write(client.awaitNotification("window/logMessage").params())).contains("AN0976");
            assertThat(client.shutdownAndExit()).isZero();
        }

        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .hover((context, offset) -> {
                    throw new IllegalStateException("boom");
                })
                .build();
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "ab");
            final RpcResponse response = client.requestRaw("textDocument/hover",
                    LspTextDocumentPositionParams.CODEC.encode(new LspTextDocumentPositionParams(
                            new LspTextDocumentIdentifier(URI), new LspPosition(0, 0))));
            final String log = Json.write(client.awaitNotification("window/logMessage").params());
            final JsonValue following = client.request("textDocument/foldingRange",
                    LspFoldingRangeParams.CODEC.encode(
                            new LspFoldingRangeParams(new LspTextDocumentIdentifier(URI))));

            assertAll(
                    () -> assertThat(response.error().code()).isEqualTo(-32603),
                    () -> assertThat(log).contains("AN0975", "textDocument/hover"),
                    () -> assertThat(Json.write(following)).isEqualTo("[]"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Sends one hover request.
     *
     * @param client test client
     * @param uri document URI
     * @param position protocol position
     * @return raw hover result
     */
    @NotNull
    private static JsonValue hover(@NotNull final LspTestClient client,
            @NotNull final String uri,
            @NotNull final LspPosition position) {
        return client.request("textDocument/hover", LspTextDocumentPositionParams.CODEC.encode(
                new LspTextDocumentPositionParams(new LspTextDocumentIdentifier(uri), position)));
    }

    /**
     * Sends one definition request.
     *
     * @param client test client
     * @param uri document URI
     * @param position protocol position
     * @return raw definition result
     */
    @NotNull
    private static JsonValue definition(@NotNull final LspTestClient client,
            @NotNull final String uri,
            @NotNull final LspPosition position) {
        return client.request("textDocument/definition", LspTextDocumentPositionParams.CODEC.encode(
                new LspTextDocumentPositionParams(new LspTextDocumentIdentifier(uri), position)));
    }

    /**
     * Sends one document-highlight request.
     *
     * @param client test client
     * @param uri document URI
     * @param position protocol position
     * @return raw document-highlight result
     */
    @NotNull
    private static JsonValue documentHighlight(@NotNull final LspTestClient client,
            @NotNull final String uri,
            @NotNull final LspPosition position) {
        return client.request("textDocument/documentHighlight", LspTextDocumentPositionParams.CODEC.encode(
                new LspTextDocumentPositionParams(new LspTextDocumentIdentifier(uri), position)));
    }

    /**
     * Sends one references request at line one, column zero.
     *
     * @param client test client
     * @param includeDeclaration whether the declaration is requested
     * @return raw references result
     */
    @NotNull
    private static JsonValue references(@NotNull final LspTestClient client, final boolean includeDeclaration) {
        return client.request("textDocument/references", LspReferenceParams.CODEC.encode(
                new LspReferenceParams(
                        new LspTextDocumentIdentifier(URI), new LspPosition(1, 0), includeDeclaration)));
    }

    /**
     * Sends one document-formatting request.
     *
     * @param client test client
     * @param uri document URI
     * @param options formatting options
     * @return raw formatting result
     */
    @NotNull
    private static JsonValue formatting(@NotNull final LspTestClient client,
            @NotNull final String uri,
            @NotNull final LspFormattingOptions options) {
        return client.request("textDocument/formatting", LspDocumentFormattingParams.CODEC.encode(
                new LspDocumentFormattingParams(new LspTextDocumentIdentifier(uri), options)));
    }

    /**
     * Sends one range-formatting request.
     *
     * @param client test client
     * @param uri document URI
     * @param range requested range
     * @param options formatting options
     * @return raw range-formatting result
     */
    @NotNull
    private static JsonValue rangeFormatting(@NotNull final LspTestClient client,
            @NotNull final String uri,
            @NotNull final LspRange range,
            @NotNull final LspFormattingOptions options) {
        return client.request("textDocument/rangeFormatting", LspDocumentRangeFormattingParams.CODEC.encode(
                new LspDocumentRangeFormattingParams(new LspTextDocumentIdentifier(uri), range, options)));
    }

    /**
     * Creates insert-spaces protocol options.
     *
     * @param tabSize requested tab size
     * @return immutable protocol options
     */
    @NotNull
    private static LspFormattingOptions options(final int tabSize) {
        return new LspFormattingOptions(tabSize, true, null, null, null, JsonObject.empty());
    }
}
