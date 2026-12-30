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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.lsp.convert.DiskFileLoader;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.protocol.action.LspTextDocumentEdit;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a rename reaches closed files completely, or refuses and says which file is in the way.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class RenameClosedFilesTest {

    /**
     * Open document of the tests without a real disk.
     */
    @NotNull
    private static final String URI = "file:///ws/a.tiny";

    @Test
    @DisplayName("a closed file that changed on disk without a report refuses the rename, and the next one is right")
    void comparesClosedFile(@TempDir @NotNull final Path folder) throws IOException {
        final Path file = Files.writeString(folder.resolve("b.tiny"), "a key");
        final String uri = folder.resolve("a.tiny").toUri().toString();
        final VfsPath closed = DocumentUris.toPath(file.toUri().toString());
        try (LspTestClient client = start(LspTestLanguage.renameFeatures(closed), DiskFileLoader.strict())) {
            client.open(uri, "tiny", "key");
            assertClosedEdit(rename(client, uri), closed, "a key", "a name");

            Files.writeString(file, "long key key");
            RenameServerTest.assertRefused(rename(client, uri), "`b.tiny` changed on disk, try again");
            assertClosedEdit(rename(client, uri), closed, "long key key", "long name name");

            Files.writeString(file, "key long key");
            RenameServerTest.assertRefused(rename(client, uri), "`b.tiny` changed on disk, try again");
            assertClosedEdit(rename(client, uri), closed, "key long key", "name long name");

            Files.delete(file);
            RenameServerTest.assertRefused(rename(client, uri), "`b.tiny` changed on disk, try again");
            assertThat(RenameServerTest.edit(rename(client, uri)).documentChanges()).singleElement()
                    .satisfies(edit -> assertThat(edit.textDocument().uri()).isEqualTo(uri));
            assertThat(client.notifications()).extracting(RpcNotification::method)
                    .doesNotContain("window/logMessage", "window/showMessage");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("all changed files are named in one refusal, so the second try works, and each is read once")
    void reportsAllChangedFilesAtOnce() {
        final List<VfsPath> closed = new ArrayList<>();
        for (int number = 0; number < 5; number++) {
            closed.add(VfsPath.of("file:///ws/b" + number + ".tiny"));
        }
        final AtomicInteger edition = new AtomicInteger();
        final AtomicInteger loads = new AtomicInteger();
        try (LspTestClient client = start(LspTestLanguage.renameFeatures(closed.toArray(VfsPath[]::new)),
                (path, cancellation) -> {
                    loads.incrementAndGet();
                    return loaded(path, "key" + " ".repeat(edition.get()));
                })) {
            client.open(URI, "tiny", "key");
            assertThat(RenameServerTest.edit(rename(client, URI)).documentChanges()).hasSize(6);

            edition.incrementAndGet();
            RenameServerTest.assertRefused(rename(client, URI),
                    "`b0.tiny`, `b1.tiny`, `b2.tiny` and 2 more changed on disk, try again");
            assertThat(RenameServerTest.edit(rename(client, URI)).documentChanges()).hasSize(6);

            final int before = loads.get();
            assertThat(RenameServerTest.edit(rename(client, URI)).documentChanges()).hasSize(6);
            assertThat(loads).hasValue(before + 5);
            client.request("textDocument/prepareRename", RenameServerTest.to(URI, 0, 0, "unused"));
            assertThat(loads).as("the check before a rename reads nothing").hasValue(before + 5);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a closed file without a use refuses the rename once it has one on disk, and the next edits it too")
    void comparesFilesWithoutUse(@TempDir @NotNull final Path folder) throws IOException {
        final Path file = Files.writeString(folder.resolve("b.tiny"), "other");
        final Path missing = folder.resolve("c.tiny");
        final String uri = folder.resolve("a.tiny").toUri().toString();
        final VfsPath closed = DocumentUris.toPath(file.toUri().toString());
        final VfsPath created = DocumentUris.toPath(missing.toUri().toString());
        try (LspTestClient client = start(LspTestLanguage.renameFeatures(closed, created), DiskFileLoader.strict())) {
            client.open(uri, "tiny", "key");
            assertThat(RenameServerTest.edit(rename(client, uri)).documentChanges()).hasSize(1);

            Files.writeString(file, "key key");
            RenameServerTest.assertRefused(rename(client, uri), "`b.tiny` changed on disk, try again");
            assertClosedEdit(rename(client, uri), closed, "key key", "name name");

            Files.writeString(file, "other");
            Files.writeString(missing, "a key");
            RenameServerTest.assertRefused(rename(client, uri), "`b.tiny`, `c.tiny` changed on disk, try again");
            assertClosedEdit(rename(client, uri), created, "a key", "a name");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a refusal is compared with the disk too, so it ends when the user removes its reason there")
    void comparesBeforeRefusal(@TempDir @NotNull final Path folder) throws IOException {
        final Path file = Files.writeString(folder.resolve("b.tiny"), "name");
        final String uri = folder.resolve("a.tiny").toUri().toString();
        final VfsPath closed = DocumentUris.toPath(file.toUri().toString());
        try (LspTestClient client = start(LspTestLanguage.renameFeatures(closed), DiskFileLoader.strict())) {
            client.open(uri, "tiny", "key builtin");
            RenameServerTest.assertRefused(rename(client, uri), "the name `name` is already used (b.tiny:1:1)");

            Files.writeString(file, "key");
            RenameServerTest.assertRefused(rename(client, uri), "`b.tiny` changed on disk, try again");
            assertClosedEdit(rename(client, uri), closed, "key", "name");

            Files.writeString(file, "key key");
            RenameServerTest.assertRefused(
                    client.requestRaw("textDocument/prepareRename", RenameServerTest.to(uri, 0, 5, "unused")),
                    "`b.tiny` changed on disk, try again");
            RenameServerTest.assertRefused(
                    client.requestRaw("textDocument/prepareRename", RenameServerTest.to(uri, 0, 5, "unused")),
                    "`builtin` is built in");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a closed file that is an open document or another target under a second name refuses the rename")
    void refusesOtherNames(@TempDir @NotNull final Path folder) throws IOException {
        final Path file = Files.writeString(folder.resolve("b.tiny"), "key");
        final Path link = CodeActionTargetsTest.link(folder.resolve("link.tiny"), file);
        final String uri = folder.resolve("a.tiny").toUri().toString();
        final String refusal = "the rename cannot change `link.tiny`: "
                + "the same file is open or part of the rename under another name";
        try (LspTestClient client = start(LspTestLanguage.renameFeatures(
                DocumentUris.toPath(file.toUri().toString()), DocumentUris.toPath(link.toUri().toString())),
                DiskFileLoader.strict())) {
            client.open(uri, "tiny", "key");
            RenameServerTest.assertRefused(rename(client, uri), refusal);
            client.open(file.toUri().toString(), "tiny", "unsaved key");
            RenameServerTest.assertRefused(rename(client, uri), refusal);

            client.open(link.toUri().toString(), "tiny", "key");
            assertThat(RenameServerTest.edit(rename(client, uri)).documentChanges())
                    .as("the user has both buffers open and sees both edits").hasSize(3);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest
    @CsvSource({"virtual:std, std", "jar:file:/x/lib.jar!/std.tiny, std.tiny", "mem:///ws/b.tiny, b.tiny"})
    @DisplayName("a closed target that is no file refuses the whole rename until it is open")
    void refusesTargetsThatAreNoFiles(@NotNull final String target, @NotNull final String name) {
        try (LspTestClient client = start(LspTestLanguage.renameFeatures(VfsPath.of(target)),
                (path, cancellation) -> loaded(path, "key"))) {
            client.open(URI, "tiny", "key");
            RenameServerTest.assertRefused(rename(client, URI),
                    "the rename cannot change `" + name + "`: neither open nor a file of the workspace");

            client.open(target, "tiny", "key");
            assertThat(RenameServerTest.edit(rename(client, URI)).documentChanges()).hasSize(2);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a closed file outside of all workspace folders refuses the whole rename until it is open")
    void staysInsideWorkspaceFolders() {
        final VfsPath inside = VfsPath.of("file:///ws/b.tiny");
        final VfsPath outside = VfsPath.of("file:///lib/c.tiny");
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.renameFeatures(inside, outside))
                        .fileLoader((path, cancellation) -> loaded(path, "key")))) {
            client.initialize(new LspInitializeParams(null, null, null, null, ClientCapabilityPresets.vscodeLike(),
                    null, null, List.of(new LspWorkspaceFolder("file:///ws", "ws"))));
            client.open(URI, "tiny", "key");
            RenameServerTest.assertRefused(rename(client, URI),
                    "the rename cannot change `c.tiny`: neither open nor a file of the workspace");

            client.open(outside.value(), "tiny", "key");
            assertThat(RenameServerTest.edit(rename(client, URI)).documentChanges()).hasSize(3);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("while renames report disk changes and the user types, all diagnostics fit the version they name")
    void keepsDiagnosticsWithDiskChanges() throws Exception {
        final AtomicInteger edition = new AtomicInteger();
        final LanguageFeatures features = LanguageFeatures.builder("tiny").syntax(LspTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> diagnostics.emit(Diagnostic.builder(
                        Severity.WARNING, Message.text(context.text().asString())).build()))
                .rename(new WordRename(List.of(VfsPath.of("file:///ws/b.tiny"))))
                .build();
        final LanguageServer.Builder server = LanguageServer.builder(features)
                .diagnosticsDebounce(Duration.ZERO)
                .fileLoader((path, cancellation) -> loaded(path, "key " + edition.incrementAndGet()));
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            final int rounds = 1_500;
            final List<OutgoingRequest> requests = new ArrayList<>();
            client.open(URI, "tiny", "key 1");
            for (int version = 2; version <= rounds; version++) {
                requests.add(client.send("textDocument/rename", RenameServerTest.to(URI, 0, 0, "name")));
                if (version % 100 == 0) {
                    reopen(client, version - 1);
                }
                client.change(URI, List.of(new LspContentChange(null, "key " + version)));
            }
            requests.add(client.send("textDocument/rename", RenameServerTest.to(URI, 0, 0, "name")));
            int refused = 0;
            for (final OutgoingRequest request : requests) {
                final RpcResponse response = request.finalResponse().get(60, TimeUnit.SECONDS);
                assertThat(response.error()).as("the disk never holds the known text").isNotNull();
                assertThat(response.error().code()).isIn(-32801, -32803);
                refused += response.error().code() == -32803 ? 1 : 0;
            }
            assertThat(refused).as("renames that reported a disk change").isPositive();

            LspPublishDiagnosticsParams last = client.awaitDiagnostics(URI);
            while (last.diagnostics().isEmpty() || last.version() == null || last.version() != rounds) {
                last = client.awaitDiagnostics(URI);
            }
            assertThat(client.notifications().stream()
                    .filter(notification -> notification.method().equals("textDocument/publishDiagnostics"))
                    .map(notification -> LspPublishDiagnosticsParams.CODEC.decode(notification.params()))
                    .filter(published -> !published.diagnostics().isEmpty()))
                    .isNotEmpty()
                    .allSatisfy(published -> assertThat(published.diagnostics().getFirst().message())
                            .isEqualTo("key " + published.version()));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Closes the document and opens it again without a gap in its versions.
     *
     * @param client initialized client
     * @param version version that the document has, and has again afterwards
     */
    private static void reopen(@NotNull final LspTestClient client, final int version) {
        client.notify("textDocument/didClose", Json.parse("{\"textDocument\":{\"uri\":\"" + URI + "\"}}"));
        client.notify("textDocument/didOpen", Json.parse("{\"textDocument\":{\"uri\":\"" + URI
                + "\",\"languageId\":\"tiny\",\"version\":" + version + ",\"text\":\"key " + version + "\"}}"));
    }

    /**
     * Asks to rename the name at the start of a document to {@code name}.
     *
     * @param client initialized client
     * @param uri open document
     * @return the response
     */
    @NotNull
    private static RpcResponse rename(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.requestRaw("textDocument/rename", RenameServerTest.to(uri, 0, 0, "name"));
    }

    /**
     * Requires an edit whose second document is the closed file.
     *
     * @param response response of the rename
     * @param closed the closed file
     * @param before its text on disk
     * @param after expected text after the edit
     */
    private static void assertClosedEdit(@NotNull final RpcResponse response, @NotNull final VfsPath closed,
                                         @NotNull final String before, @NotNull final String after) {
        final List<LspTextDocumentEdit> changes = RenameServerTest.edit(response).documentChanges();
        assertThat(changes).hasSize(2);
        assertThat(changes.getLast().textDocument().uri()).isEqualTo(DocumentUris.toUri(closed));
        assertThat(changes.getLast().textDocument().version()).isNull();
        assertThat(RenameServerTest.applied(before, changes.getLast().edits())).isEqualTo(after);
    }

    /**
     * Creates the answer of a loader.
     *
     * @param path loaded path
     * @param text its text
     * @return the text without problems
     */
    @NotNull
    private static LoadedFile loaded(@NotNull final VfsPath path, @NotNull final String text) {
        return new LoadedFile(SourceText.of(path.value(), text), List.of());
    }

    /**
     * Starts a server without workspace folders.
     *
     * @param features language features
     * @param loader loader of closed files
     * @return initialized client owned by the caller
     */
    @NotNull
    private static LspTestClient start(@NotNull final LanguageFeatures features, @NotNull final FileLoader loader) {
        final LspTestClient result = LspTestClient.start(LanguageServer.builder(features).fileLoader(loader));
        try {
            result.initialize(ClientCapabilityPresets.vscodeLike());
            return result;
        } catch (final RuntimeException | AssertionError failure) {
            result.close();
            throw failure;
        }
    }
}
