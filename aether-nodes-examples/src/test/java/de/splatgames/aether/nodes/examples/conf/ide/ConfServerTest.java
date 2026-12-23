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

package de.splatgames.aether.nodes.examples.conf.ide;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspRelatedInformation;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.testkit.Golden;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies complete in-memory Language Server Protocol sessions for the configuration language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ConfServerTest {

    /**
     * Main fixture URI.
     */
    private static final String APP_URI = "file:///ws/app.conf";

    /**
     * Included defaults fixture URI.
     */
    private static final String DEFAULTS_URI = "file:///ws/defaults.conf";

    @Test
    @DisplayName("advertises exactly the served configuration features")
    void advertisesTheServedFeatures() {
        try (LspTestClient client = LspTestClient.start(ConfServer.server())) {
            final JsonObject initialized = client.initialize(ClientCapabilityPresets.vscodeLike());
            final JsonObject capabilities = (JsonObject) initialized.require("capabilities");

            assertAll(
                    () -> assertEquals(List.of(
                            "positionEncoding",
                            "textDocumentSync",
                            "completionProvider",
                            "hoverProvider",
                            "definitionProvider",
                            "documentSymbolProvider",
                            "codeActionProvider",
                            "documentLinkProvider",
                            "documentFormattingProvider",
                            "documentRangeFormattingProvider",
                            "renameProvider",
                            "foldingRangeProvider",
                            "selectionRangeProvider",
                            "semanticTokensProvider",
                            "inlayHintProvider",
                            "workspace"), List.copyOf(capabilities.members().keySet())),
                    () -> assertFalse(capabilities.members().containsKey("referencesProvider")),
                    () -> assertEquals(
                            "{\"name\":\"conf-ls\",\"version\":\"0.1.0\"}",
                            Json.write(initialized.require("serverInfo"))));
            assertEquals(0, client.shutdownAndExit());
        }
    }

    @Test
    @DisplayName("publishes the unknown key with mapped range and source")
    void publishesTheUnknownKey() {
        try (LspTestClient client = configuredClient(ClientCapabilityPresets.vscodeLike())) {
            final LspPublishDiagnosticsParams published = client.awaitDiagnostics(APP_URI);
            final LspDiagnostic diagnostic = published.diagnostics().getFirst();
            final String pretty = Json.writePretty(LspPublishDiagnosticsParams.CODEC.encode(published));

            assertAll(
                    () -> Golden.assertMatches(
                            Path.of("src/test/resources/examples/conf-ide/app.diagnostics.json"), pretty),
                    () -> assertFalse(pretty.endsWith("\n")),
                    () -> assertEquals(1, published.version()),
                    () -> assertEquals(1, published.diagnostics().size()),
                    () -> assertEquals(range(4, 0, 4, 4), diagnostic.range()),
                    () -> assertEquals(1, diagnostic.severity()),
                    () -> assertEquals("AN1040", diagnostic.code()),
                    () -> assertEquals("Aether Nodes", diagnostic.source()),
                    () -> assertEquals("unknown key `hots` in `server`", diagnostic.message()),
                    () -> assertTrue(diagnostic.relatedInformation().isEmpty()));
            assertEquals(0, client.shutdownAndExit());
        }
    }

    @Test
    @DisplayName("answers symbols, folding, highlighting, links and formatting")
    void answersStructureRequests() {
        try (LspTestClient client = configuredClient(ClientCapabilityPresets.vscodeLike())) {
            client.awaitDiagnostics(APP_URI);

            final JsonValue symbols = client.request("textDocument/documentSymbol", documentParams(APP_URI));
            final String prettySymbols = Json.writePretty(symbols);
            final String sampleUri = "file:///ws/symbols.conf";
            client.open(sampleUri, "conf", "[server]\nhost = a\n");
            final String sampleSymbols = Json.writePretty(
                    client.request("textDocument/documentSymbol", documentParams(sampleUri)));
            assertAll(
                    () -> assertEquals(
                            "[{\"name\":\"server\",\"kind\":3,\"range\":{\"start\":{\"line\":2,"
                                    + "\"character\":0},\"end\":{\"line\":4,\"character\":25}},"
                                    + "\"selectionRange\":{\"start\":{\"line\":2,\"character\":1},"
                                    + "\"end\":{\"line\":2,\"character\":7}},\"children\":[{"
                                    + "\"name\":\"port\",\"detail\":\"${PORT}\",\"kind\":20,\"range\":{"
                                    + "\"start\":{\"line\":3,\"character\":0},\"end\":{\"line\":3,"
                                    + "\"character\":14}},\"selectionRange\":{\"start\":{\"line\":3,"
                                    + "\"character\":0},\"end\":{\"line\":3,\"character\":4}}},{"
                                    + "\"name\":\"hots\",\"detail\":\"backup.example.org\",\"kind\":20,"
                                    + "\"range\":{\"start\":{\"line\":4,\"character\":0},\"end\":{"
                                    + "\"line\":4,\"character\":25}},\"selectionRange\":{\"start\":{"
                                    + "\"line\":4,\"character\":0},\"end\":{\"line\":4,"
                                    + "\"character\":4}}}]}]",
                            Json.write(symbols)),
                    () -> Golden.assertMatches(
                            Path.of("src/test/resources/examples/conf-ide/app.symbols.json"), sampleSymbols),
                    () -> assertFalse(sampleSymbols.endsWith("\n")),
                    () -> assertJson(client, "textDocument/foldingRange", documentParams(APP_URI),
                            "[{\"startLine\":2,\"endLine\":4,\"kind\":\"region\"}]"),
                    () -> assertJson(client, "textDocument/semanticTokens/full", documentParams(APP_URI),
                            "{\"data\":[0,0,17,14,0,1,0,24,14,0,1,1,6,9,0,1,0,4,9,0,0,7,7,18,0,1,0,4,9,0,"
                                    + "0,7,18,18,0]}"),
                    () -> assertJson(client, "textDocument/documentLink", documentParams(APP_URI),
                            "[{\"range\":{\"start\":{\"line\":1,\"character\":0},\"end\":{\"line\":1,"
                                    + "\"character\":24}},\"target\":\"file:///ws/defaults.conf\","
                                    + "\"tooltip\":\"open defaults.conf\"}]"),
                    () -> assertJson(client, "textDocument/formatting", formattingParams(APP_URI), "[]"));
            assertEquals(0, client.shutdownAndExit());
        }
    }

    @Test
    @DisplayName("answers hover and definition navigation requests")
    void answersNavigationRequests() {
        try (LspTestClient client = configuredClient(ClientCapabilityPresets.vscodeLike())) {
            client.awaitDiagnostics(APP_URI);

            final JsonValue hover = client.request(
                    "textDocument/hover", positionParams(APP_URI, 3, 1));
            final String prettyHover = Json.writePretty(hover);
            assertAll(
                    () -> assertEquals(
                            "{\"contents\":{\"kind\":\"plaintext\",\"value\":\"set at "
                                    + "file:///ws/app.conf:4:1 (layer default, priority NORMAL(0))\\n"
                                    + "overrides (layer schema defaults, priority DEFAULT): schema default\"},"
                                    + "\"range\":{\"start\":{\"line\":3,\"character\":0},\"end\":{"
                                    + "\"line\":3,\"character\":4}}}",
                            Json.write(hover)),
                    () -> assertFalse(prettyHover.endsWith("\n")),
                    () -> assertJson(client, "textDocument/definition", positionParams(APP_URI, 3, 9),
                            "[{\"targetUri\":\"file:///ws/app.conf\",\"targetRange\":{\"start\":{"
                                    + "\"line\":0,\"character\":0},\"end\":{\"line\":0,\"character\":17}},"
                                    + "\"targetSelectionRange\":{\"start\":{\"line\":0,\"character\":0},"
                                    + "\"end\":{\"line\":0,\"character\":17}}}]"),
                    () -> assertJson(client, "textDocument/hover", positionParams(APP_URI, 3, 9), "null"),
                    () -> assertJson(client, "textDocument/definition", positionParams(APP_URI, 3, 1), "[]"));
            assertEquals(0, client.shutdownAndExit());
        }
    }

    @Test
    @DisplayName("renders a compact hover sample for one direct setting")
    void rendersCompactHoverSample() {
        try (LspTestClient client = LspTestClient.start(ConfServer.server())) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(APP_URI, "conf", "[server]\nhost = a\n");

            final JsonValue hover = client.request(
                    "textDocument/hover", positionParams(APP_URI, 1, 1));
            final String prettyHover = Json.writePretty(hover);
            assertAll(
                    () -> Golden.assertMatches(
                            Path.of("src/test/resources/examples/conf-ide/app.hover.json"), prettyHover),
                    () -> assertFalse(prettyHover.endsWith("\n")));
            assertEquals(0, client.shutdownAndExit());
        }
    }

    @Test
    @DisplayName("completes, repairs, renames and annotates through the protocol")
    void answersAssistRequests() {
        try (LspTestClient client = configuredClient(ClientCapabilityPresets.vscodeLike())) {
            client.awaitDiagnostics(APP_URI);

            final String hints = Json.writePretty(client.request("textDocument/inlayHint", Json.parse(
                    "{\"textDocument\":{\"uri\":\"" + APP_URI + "\"},\"range\":{\"start\":{\"line\":0,"
                            + "\"character\":0},\"end\":{\"line\":5,\"character\":0}}}")));
            final String rename = Json.writePretty(client.request("textDocument/rename", Json.parse(
                    "{\"textDocument\":{\"uri\":\"" + APP_URI + "\"},\"position\":{\"line\":3,"
                            + "\"character\":10},\"newName\":\"HTTP_PORT\"}")));
            final String fixes = Json.writePretty(client.request("textDocument/codeAction", Json.parse(
                    "{\"textDocument\":{\"uri\":\"" + APP_URI + "\"},\"range\":{\"start\":{\"line\":4,"
                            + "\"character\":0},\"end\":{\"line\":4,\"character\":0}},"
                            + "\"context\":{\"diagnostics\":[]}}")));
            final String draftUri = "file:///ws/draft.conf";
            client.open(draftUri, "conf", "[server]\nhost = a\npo");
            final String completion = Json.writePretty(
                    client.request("textDocument/completion", positionParams(draftUri, 2, 2)));
            assertAll(
                    () -> Golden.assertMatches(
                            Path.of("src/test/resources/examples/conf-ide/app.inlay-hints.json"), hints),
                    () -> Golden.assertMatches(
                            Path.of("src/test/resources/examples/conf-ide/app.rename.json"), rename),
                    () -> Golden.assertMatches(
                            Path.of("src/test/resources/examples/conf-ide/app.code-actions.json"), fixes),
                    () -> Golden.assertMatches(
                            Path.of("src/test/resources/examples/conf-ide/draft.completion.json"), completion));
            assertEquals(0, client.shutdownAndExit());
        }
    }

    @Test
    @DisplayName("falls back to flat symbols, character folds and locations for a minimal client")
    void fallsBackForAMinimalClient() {
        try (LspTestClient client = LspTestClient.start(ConfServer.server())) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(APP_URI, "conf", ConfIdeFixtures.M);

            assertAll(
                    () -> assertJson(client, "textDocument/documentSymbol", documentParams(APP_URI),
                            "[{\"name\":\"server\",\"kind\":3,\"location\":{\"uri\":"
                                    + "\"file:///ws/app.conf\",\"range\":{\"start\":{\"line\":1,"
                                    + "\"character\":0},\"end\":{\"line\":3,\"character\":14}}}},{"
                                    + "\"name\":\"host\",\"kind\":7,\"containerName\":\"server\","
                                    + "\"location\":{\"uri\":\"file:///ws/app.conf\",\"range\":{\"start\":{"
                                    + "\"line\":2,\"character\":0},\"end\":{\"line\":2,"
                                    + "\"character\":8}}}},{\"name\":\"port\",\"kind\":7,"
                                    + "\"containerName\":\"server\",\"location\":{\"uri\":"
                                    + "\"file:///ws/app.conf\",\"range\":{\"start\":{\"line\":3,"
                                    + "\"character\":0},\"end\":{\"line\":3,\"character\":14}}}}]"),
                    () -> assertJson(client, "textDocument/foldingRange", documentParams(APP_URI),
                            "[{\"startLine\":1,\"startCharacter\":8,\"endLine\":3,"
                                    + "\"endCharacter\":14,\"kind\":\"region\"}]"),
                    () -> assertJson(client, "textDocument/definition", positionParams(APP_URI, 3, 9),
                            "[{\"uri\":\"file:///ws/app.conf\",\"range\":{\"start\":{\"line\":0,"
                                    + "\"character\":0},\"end\":{\"line\":0,\"character\":17}}}]"));
            assertEquals(0, client.shutdownAndExit());
        }
    }

    @Test
    @DisplayName("formats a document and a selected range")
    void formatsTheDocumentAndARange() {
        try (LspTestClient client = LspTestClient.start(ConfServer.server())) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(APP_URI, "conf", ConfIdeFixtures.U);

            assertAll(
                    () -> assertJson(client, "textDocument/formatting", formattingParams(APP_URI),
                            "[{\"range\":{\"start\":{\"line\":1,\"character\":0},\"end\":{\"line\":2,"
                                    + "\"character\":0}},\"newText\":\"[server] # main\\n\"},{\"range\":{"
                                    + "\"start\":{\"line\":3,\"character\":0},\"end\":{\"line\":7,"
                                    + "\"character\":15}},\"newText\":\"host = example.org\\nport = 8080\\n"
                                    + "# trailing note\\n\"}]"),
                    () -> assertJson(client, "textDocument/rangeFormatting", rangeFormattingParams(APP_URI),
                            "[{\"range\":{\"start\":{\"line\":1,\"character\":0},\"end\":{\"line\":2,"
                                    + "\"character\":0}},\"newText\":\"[server] # main\\n\"}]"));
            assertEquals(0, client.shutdownAndExit());
        }
    }

    @Test
    @DisplayName("mirrors included errors and clears them after the included file is fixed")
    void mirrorsIncludedErrorsAndClearsAfterTheFix() {
        final String brokenDefaults = "[server]\nhost = example.org\nprot = 9\n";
        final String including = "@include \"defaults.conf\"\n[server]\nport = 1\n";
        try (LspTestClient client = LspTestClient.start(ConfServer.server())) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(DEFAULTS_URI, "conf", brokenDefaults);
            client.open(APP_URI, "conf", including);

            final LspPublishDiagnosticsParams mirrored = client.awaitDiagnostics(APP_URI);
            final LspDiagnostic diagnostic = mirrored.diagnostics().getFirst();
            final LspRelatedInformation related = new LspRelatedInformation(
                    new LspLocation(DEFAULTS_URI, range(2, 0, 2, 4)),
                    "unknown key `prot` in `server`");
            assertAll(
                    () -> assertEquals(1, mirrored.diagnostics().size()),
                    () -> assertEquals("AN0991", diagnostic.code()),
                    () -> assertEquals(range(0, 0, 0, 24), diagnostic.range()),
                    () -> assertEquals(1, diagnostic.severity()),
                    () -> assertEquals("Aether Nodes", diagnostic.source()),
                    () -> assertEquals(
                            "included file file:///ws/defaults.conf has 1 error", diagnostic.message()),
                    () -> assertEquals(List.of(related), diagnostic.relatedInformation()));

            client.change(DEFAULTS_URI, List.of(new LspContentChange(null, ConfIdeFixtures.DEFAULTS)));
            assertTrue(client.awaitDiagnostics(APP_URI).diagnostics().isEmpty());
            assertEquals(0, client.shutdownAndExit());
        }

        try (LspTestClient client = LspTestClient.start(ConfServer.server())) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(APP_URI, "conf", "host = a\n[server] @define X 1\nhost=b\n   port   =   70000   \n");
            final LspDiagnostic language = client.awaitDiagnostics(APP_URI).diagnostics().getFirst();
            assertAll(
                    () -> assertEquals("CF0001", language.code()),
                    () -> assertEquals("conf", language.source()));
            assertEquals(0, client.shutdownAndExit());
        }
    }

    /**
     * Starts, initializes and opens the shared valid include plus main document.
     *
     * @param capabilities client capabilities to negotiate
     * @return the running client, owned by the caller
     */
    @NotNull
    private static LspTestClient configuredClient(@NotNull final JsonObject capabilities) {
        final LspTestClient client = LspTestClient.start(ConfServer.server());
        client.initialize(capabilities);
        client.open(DEFAULTS_URI, "conf", ConfIdeFixtures.DEFAULTS);
        client.open(APP_URI, "conf", ConfIdeFixtures.APP);
        return client;
    }

    /**
     * Builds ordinary text-document request parameters.
     *
     * @param uri document URI
     * @return immutable JSON parameters
     */
    @NotNull
    private static JsonValue documentParams(@NotNull final String uri) {
        return Json.parse("{\"textDocument\":{\"uri\":\"" + uri + "\"}}");
    }

    /**
     * Builds text-document-position request parameters.
     *
     * @param uri document URI
     * @param line zero-based line
     * @param character zero-based UTF-16 character
     * @return immutable JSON parameters
     */
    @NotNull
    private static JsonValue positionParams(@NotNull final String uri, final int line, final int character) {
        return Json.parse("{\"textDocument\":{\"uri\":\"" + uri + "\"},\"position\":{\"line\":"
                + line + ",\"character\":" + character + "}}");
    }

    /**
     * Builds whole-document formatting parameters.
     *
     * @param uri document URI
     * @return immutable JSON parameters with four-space insertion
     */
    @NotNull
    private static JsonValue formattingParams(@NotNull final String uri) {
        return Json.parse("{\"textDocument\":{\"uri\":\"" + uri
                + "\"},\"options\":{\"tabSize\":4,\"insertSpaces\":true}}");
    }

    /**
     * Builds range-formatting parameters selecting the first character of line one.
     *
     * @param uri document URI
     * @return immutable JSON parameters
     */
    @NotNull
    private static JsonValue rangeFormattingParams(@NotNull final String uri) {
        return Json.parse("{\"textDocument\":{\"uri\":\"" + uri
                + "\"},\"range\":{\"start\":{\"line\":1,\"character\":0},\"end\":{\"line\":1,"
                + "\"character\":1}},\"options\":{\"tabSize\":4,\"insertSpaces\":true}}");
    }

    /**
     * Asserts one request's exact compact JSON result.
     *
     * @param client running initialized client
     * @param method protocol method
     * @param params request parameters
     * @param expected exact compact JSON result
     */
    private static void assertJson(@NotNull final LspTestClient client,
            @NotNull final String method,
            @NotNull final JsonValue params,
            @NotNull final String expected) {
        assertEquals(expected, Json.write(client.request(method, params)));
    }

    /**
     * Creates a literal LSP range.
     *
     * @param startLine start line
     * @param startCharacter start UTF-16 character
     * @param endLine end line
     * @param endCharacter end UTF-16 character
     * @return a new range
     */
    @NotNull
    private static LspRange range(final int startLine,
            final int startCharacter,
            final int endLine,
            final int endCharacter) {
        return new LspRange(
                new LspPosition(startLine, startCharacter),
                new LspPosition(endLine, endCharacter));
    }
}
