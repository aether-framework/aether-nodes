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

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.lsp.convert.DiskFileLoader;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspReferenceParams;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that places in closed files fit the text on disk, also when nobody reported a change.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class ReferencesClosedFilesTest {

    /**
     * Open document of the tests without a real disk.
     */
    @NotNull
    private static final String URI = "file:///ws/a.tiny";

    /**
     * Closed file of the tests without a real disk.
     */
    @NotNull
    private static final VfsPath CLOSED = VfsPath.of("file:///ws/b.tiny");

    @Test
    @DisplayName("references in a closed file that changed on disk without a report are those of the new text")
    void answersFromChangedFile(@TempDir @NotNull final Path folder) throws IOException {
        final Path file = Files.writeString(folder.resolve("b.tiny"), "a key");
        final String uri = folder.resolve("a.tiny").toUri().toString();
        final VfsPath closed = DocumentUris.toPath(file.toUri().toString());
        try (LspTestClient client = start(server(List.of(closed), DiskFileLoader.strict()))) {
            client.open(uri, "tiny", "key");
            assertThat(places(references(client, uri))).containsExactly("a.tiny:0", "b.tiny:2");

            Files.writeString(file, "long key key");
            assertThat(places(references(client, uri))).containsExactly("a.tiny:0", "b.tiny:5", "b.tiny:9");
            Files.writeString(file, "key long");
            assertThat(places(references(client, uri))).containsExactly("a.tiny:0", "b.tiny:0");
            Files.delete(file);
            assertThat(places(references(client, uri))).containsExactly("a.tiny:0");
            assertThat(client.notifications()).extracting(RpcNotification::method)
                    .doesNotContain("window/logMessage", "window/showMessage");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("only the closed files of the answer are loaded again, each once")
    void loadsOnlyFilesOfAnswer() {
        final Map<VfsPath, AtomicInteger> loads = new ConcurrentHashMap<>();
        final List<VfsPath> closed = new ArrayList<>();
        for (int number = 0; number < 6; number++) {
            closed.add(VfsPath.of("file:///ws/b" + number + ".tiny"));
        }
        try (LspTestClient client = start(server(closed, (path, cancellation) -> {
            loads.computeIfAbsent(path, ignored -> new AtomicInteger()).incrementAndGet();
            return loaded(path, closed.indexOf(path) < 2 ? "key key" : "other");
        }))) {
            client.open(URI, "tiny", "key");
            assertThat(places(references(client, URI))).hasSize(5);
            loads.clear();

            assertThat(places(references(client, URI))).hasSize(5);
            assertThat(loads.keySet()).containsExactlyInAnyOrder(closed.get(0), closed.get(1));
            assertThat(loads.values()).allSatisfy(count -> assertThat(count).hasValue(1));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an open document is not compared with the disk, also when its version at the client is unknown")
    void leavesOutDivergedDocument() {
        final Set<VfsPath> loads = ConcurrentHashMap.newKeySet();
        final String other = "file:///ws/c.tiny";
        final VfsPath path = DocumentUris.toPath(URI);
        final LanguageServer.Builder server = server(List.of(CLOSED, path), (file, cancellation) -> {
            loads.add(file);
            return loaded(file, "key on the disk");
        });
        server.request("test/reloaded", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
            context.documentVersionDiverged(Objects.requireNonNull(context.fileOf(URI)));
            return null;
        });
        try (LspTestClient client = start(server)) {
            client.open(other, "tiny", "key");
            assertThat(places(references(client, other))).containsExactly("a.tiny:0", "b.tiny:0", "c.tiny:0");
            assertThat(loads).as("both were read while they were closed").containsExactlyInAnyOrder(CLOSED, path);
            client.open(URI, "tiny", "a key in the editor");
            client.request("test/reloaded", null);
            loads.clear();

            assertThat(places(references(client, other))).containsExactly("a.tiny:2", "b.tiny:0", "c.tiny:0");
            assertThat(loads).containsExactly(CLOSED);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a file that changes all the time ends the request instead of repeating it for ever")
    void givesUpOnRestlessFile() {
        final AtomicInteger edition = new AtomicInteger();
        try (LspTestClient client = start(server(List.of(CLOSED), (path, cancellation) ->
                loaded(path, " ".repeat(edition.incrementAndGet()) + "key")))) {
            client.open(URI, "tiny", "key");

            final RpcResponse response = references(client, URI);

            assertThat(response.error()).isNotNull();
            assertThat(response.error().code()).isEqualTo(RpcErrorCodes.CONTENT_MODIFIED);
            assertThat(edition).hasValueLessThan(20);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a request about a closed document that changed itself ends, because its position meant the old text")
    void endsRequestAboutChangedDocument() {
        final Map<VfsPath, String> disk = new ConcurrentHashMap<>(Map.of(CLOSED, "key"));
        try (LspTestClient client = start(server(List.of(CLOSED),
                (path, cancellation) -> loaded(path, disk.get(path))))) {
            final String uri = DocumentUris.toUri(CLOSED);
            client.open(uri, "tiny", "key");
            client.close(uri);
            assertThat(places(references(client, uri))).containsExactly("b.tiny:0");

            disk.put(CLOSED, "key key");
            final RpcResponse response = references(client, uri);
            assertThat(response.error()).isNotNull();
            assertThat(response.error().code()).isEqualTo(RpcErrorCodes.CONTENT_MODIFIED);
            assertThat(places(references(client, uri))).containsExactly("b.tiny:0", "b.tiny:4");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a request of the server learns which of its files changed, and the next one sees their new texts")
    void tellsOwnRequest() {
        final VfsPath other = VfsPath.of("file:///ws/c.tiny");
        final Map<VfsPath, String> disk = new ConcurrentHashMap<>(Map.of(CLOSED, "one", other, "one"));
        final LanguageServer.Builder server = server(List.of(CLOSED, other),
                (path, cancellation) -> loaded(path, disk.get(path)));
        server.request("test/changed", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
            final FileId first = Objects.requireNonNull(context.fileOf(DocumentUris.toUri(CLOSED)));
            final FileId second = Objects.requireNonNull(context.fileOf(DocumentUris.toUri(other)));
            final FileId open = Objects.requireNonNull(context.fileOf(URI));
            final String text = Objects.requireNonNull(context.positions(first)).text().asString();
            final List<FileId> changed = context.changedOnDisk(List.of(open, second, first, second));
            return Json.parse("\"" + text + changed.stream().map(context::uriOf).toList() + "\"");
        });
        try (LspTestClient client = start(server)) {
            client.open(URI, "tiny", "key");
            assertThat(places(references(client, URI))).containsExactly("a.tiny:0");
            assertThat(ask(client, "test/changed")).isEqualTo("\"one[]\"");

            disk.put(CLOSED, "two");
            disk.put(other, "two");
            assertThat(ask(client, "test/changed")).isEqualTo("\"one[file:///ws/c.tiny, file:///ws/b.tiny]\"");
            assertThat(ask(client, "test/changed")).isEqualTo("\"two[]\"");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a comparison inside an action of inFile fails and leaves the change for the next request to find")
    void rejectsComparisonInsideAction() {
        final Map<VfsPath, String> disk = new ConcurrentHashMap<>(Map.of(CLOSED, "one"));
        final LanguageServer.Builder server = server(List.of(CLOSED),
                (path, cancellation) -> loaded(path, disk.get(path)));
        server.request("test/inside", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
            final FileId closed = Objects.requireNonNull(context.fileOf(DocumentUris.toUri(CLOSED)));
            return context.inFile(Objects.requireNonNull(context.fileOf(URI)), features -> {
                try {
                    return Json.parse("\"" + context.changedOnDisk(List.of(closed)).size() + "\"");
                } catch (final IllegalStateException failure) {
                    return Json.parse("\"rejected\"");
                }
            });
        });
        server.request("test/outside", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
            final FileId closed = Objects.requireNonNull(context.fileOf(DocumentUris.toUri(CLOSED)));
            return Json.parse("\"" + context.changedOnDisk(List.of(closed)).size() + "\"");
        });
        try (LspTestClient client = start(server)) {
            client.open(URI, "tiny", "key !");
            client.awaitDiagnostics(URI);
            references(client, URI);
            disk.put(CLOSED, "two");

            assertThat(ask(client, "test/inside")).isEqualTo("\"rejected\"");
            assertThat(ask(client, "test/outside")).isEqualTo("\"1\"");
            assertThat(ask(client, "test/outside")).isEqualTo("\"0\"");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Sends a request without parameters.
     *
     * @param client initialized client
     * @param method request method
     * @return result as JSON text
     */
    @NotNull
    private static String ask(@NotNull final LspTestClient client, @NotNull final String method) {
        return Json.write(client.request(method, null));
    }

    /**
     * Asks for the references of the name at the start of a document.
     *
     * @param client initialized client
     * @param uri document
     * @return the response
     */
    @NotNull
    private static RpcResponse references(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.requestRaw("textDocument/references", LspReferenceParams.CODEC.encode(new LspReferenceParams(
                new LspTextDocumentIdentifier(uri), new LspPosition(0, 0), true)));
    }

    /**
     * Describes the places of an answer.
     *
     * @param response successful response
     * @return file name and first character of each place
     */
    @NotNull
    private static List<String> places(@NotNull final RpcResponse response) {
        assertThat(response.error()).isNull();
        final JsonValue result = Objects.requireNonNull(response.result());
        return JsonCodecs.listOf(LspLocation.CODEC).decode(result).stream()
                .map(place -> place.uri().substring(place.uri().lastIndexOf('/') + 1) + ":"
                        + place.range().start().character())
                .toList();
    }

    /**
     * Finds the word at the caret in the open files and in some closed ones.
     *
     * @param closed closed files to search
     * @param context file context
     * @param offset caret at the start of a word
     * @return every place of the word
     */
    @NotNull
    private static List<FileRange> find(@NotNull final List<VfsPath> closed, @NotNull final FeatureContext context,
                                        final int offset) {
        final String word = context.text().asString().substring(offset).split("[^a-z]", 2)[0];
        final Set<FileId> files = new LinkedHashSet<>(context.analysis().openFiles());
        for (final VfsPath path : closed) {
            if (context.resolver().load(path.resource(), context.cancellation()) instanceof LoadResult.Loaded) {
                files.add(Objects.requireNonNull(context.analysis().fileId(path)));
            }
        }
        final List<FileRange> result = new ArrayList<>();
        for (final FileId file : files) {
            final String text = Objects.requireNonNull(context.syntax(file)).text().asString();
            for (int at = text.indexOf(word); at >= 0; at = text.indexOf(word, at + 1)) {
                result.add(new FileRange(file, TextRange.of(at, at + word.length())));
            }
        }
        return result;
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
     * Configures a server whose references also search closed files.
     *
     * @param closed closed files to search
     * @param loader loader of closed files
     * @return server builder
     */
    @NotNull
    private static LanguageServer.Builder server(@NotNull final List<VfsPath> closed,
                                                 @NotNull final FileLoader loader) {
        return LanguageServer.builder(LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .references((context, offset, includeDeclaration) -> find(closed, context, offset))
                .build()).fileLoader(loader);
    }

    /**
     * Starts and initializes a server.
     *
     * @param server configured server
     * @return initialized client owned by the caller
     */
    @NotNull
    private static LspTestClient start(@NotNull final LanguageServer.Builder server) {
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
