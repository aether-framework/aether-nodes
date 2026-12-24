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

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeAction;
import de.splatgames.aether.nodes.lsp.protocol.action.LspTextDocumentEdit;
import de.splatgames.aether.nodes.lsp.protocol.action.LspWorkspaceEdit;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that edits name no version of a document once the client counts another one than the server.
 *
 * <p>A client refuses an edit that names another version than its own, so a fix after a reload would do nothing.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class DivergedVersionEditsTest {

    /**
     * Document that the client reloads.
     */
    @NotNull
    private static final String URI = "file:///ws/a.tiny";

    /**
     * Document that keeps its version.
     */
    @NotNull
    private static final String OTHER_URI = "file:///ws/b.tiny";

    @Test
    @DisplayName("a rename names the version of every document but the reloaded one, until that one changes")
    void renamesWithoutDivergedVersion() {
        try (LspTestClient client = start(LspTestLanguage.renameFeatures())) {
            client.open(URI, "tiny", "key");
            client.open(OTHER_URI, "tiny", "a key");
            assertThat(renamed(client)).containsExactly(URI + " 1", OTHER_URI + " 1");

            client.request("test/reloaded", null);
            assertThat(renamed(client)).containsExactly(URI + " null", OTHER_URI + " 1");
            client.change(OTHER_URI, List.of(new LspContentChange(null, "key")));
            assertThat(renamed(client)).containsExactly(URI + " null", OTHER_URI + " 2");

            client.change(URI, List.of(new LspContentChange(null, "key a")));
            assertThat(renamed(client)).containsExactly(URI + " 2", OTHER_URI + " 2");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("fixes and actions of a reloaded document name no version, also when their edit is computed late")
    void fixesWithoutDivergedVersion() {
        try (LspTestClient client = start(LspTestLanguage.codeActionFeatures())) {
            client.open(URI, "tiny", "a+b+");
            client.awaitDiagnostics(URI);
            client.request("test/reloaded", null);
            assertThat(client.awaitDiagnostics(URI).version()).isNull();

            final List<LspCodeAction> actions = CodeActionServerTest.ask(client, URI, "0,2,0,2", "");
            assertThat(actions.stream().filter(action -> action.edit() != null).toList()).isNotEmpty()
                    .allSatisfy(action -> assertThat(versions(action.edit())).containsExactly(URI + " null"));
            final JsonObject late = CodeActionServerTest.measure(client);
            final LspCodeAction resolved = LspCodeAction.CODEC.decode(client.request("codeAction/resolve", late));
            assertThat(versions(Objects.requireNonNull(resolved.edit()))).containsExactly(URI + " null");

            client.close(URI);
            client.open(URI, "tiny", "a+b+");
            assertThat(versions(Objects.requireNonNull(
                    CodeActionServerTest.ask(client, URI, "0,2,0,2", "").getFirst().edit())))
                    .containsExactly(URI + " 1");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a request of the server sees no version after its own report, but the document is still open")
    void tellsOwnRequest() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.features());
        server.request("test/version", JsonCodecs.RAW, JsonCodecs.STRING, (params, context) -> {
            final FileId file = Objects.requireNonNull(context.fileOf(URI));
            final Integer before = context.documentVersion(file);
            context.documentVersionDiverged(file);
            return before + " " + context.documentVersion(file) + " " + context.analysis().openFiles().contains(file);
        });
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "tiny", "a");

            assertThat(JsonCodecs.STRING.decode(client.request("test/version", null))).isEqualTo("1 null true");
            assertThat(JsonCodecs.STRING.decode(client.request("test/version", null))).isEqualTo("null null true");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Renames the name at the start of the reloaded document.
     *
     * @param client initialized client
     * @return URI and version of each changed document
     */
    @NotNull
    private static List<String> renamed(@NotNull final LspTestClient client) {
        return versions(RenameServerTest.edit(client.requestRaw(
                "textDocument/rename", RenameServerTest.to(URI, 0, 0, "name"))));
    }

    /**
     * Describes the documents of an edit.
     *
     * @param edit edit with versions
     * @return URI and version of each changed document
     */
    @NotNull
    private static List<String> versions(@NotNull final LspWorkspaceEdit edit) {
        return Objects.requireNonNull(edit.documentChanges()).stream().map(LspTextDocumentEdit::textDocument)
                .map(document -> document.uri() + " " + document.version()).toList();
    }

    /**
     * Starts a server that takes the report of a reload, and initializes it.
     *
     * @param features language features
     * @return initialized client owned by the caller
     */
    @NotNull
    private static LspTestClient start(@NotNull final LanguageFeatures features) {
        final LanguageServer.Builder server = LanguageServer.builder(features);
        server.request("test/reloaded", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
            context.documentVersionDiverged(Objects.requireNonNull(context.fileOf(URI)));
            return null;
        });
        final LspTestClient result = LspTestClient.start(server);
        try {
            result.initialize(ClientCapabilityPresets.vscodeLike());
            return result;
        } catch (final RuntimeException | AssertionError failure) {
            result.close();
            throw failure;
        }
    }
}
