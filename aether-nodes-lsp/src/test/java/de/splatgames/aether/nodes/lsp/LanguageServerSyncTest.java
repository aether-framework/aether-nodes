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
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.json.rpc.RpcRequest;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidChangeParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeWatchedFilesParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeWorkspaceFoldersParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspFileEvent;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspSetTraceParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspTraceValue;
import de.splatgames.aether.nodes.lsp.protocol.document.LspVersionedTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspHover;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFoldersChangeEvent;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.testkit.growth.CpuGrowth;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Tests document, settings and workspace synchronization end to end.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class LanguageServerSyncTest {

    @Test
    @DisplayName("separate and same-notification CR/LF insertions use intermediate line maps")
    void appliesIncrementalChangesInOrder() {
        try (LspTestClient client = initialized()) {
            final String first = "file:///ws/separate.tiny";
            client.open(first, "tiny", "ab");
            client.change(first, List.of(new LspContentChange(range(0, 1, 0, 1), "\r")));
            client.change(first, List.of(new LspContentChange(range(1, 0, 1, 0), "\n")));
            assertThat(requestText(client, first)).isEqualTo(new JsonString("a\r\nb"));

            final String second = "file:///ws/together.tiny";
            client.open(second, "tiny", "ab");
            client.change(second, List.of(
                    new LspContentChange(range(0, 1, 0, 1), "\r"),
                    new LspContentChange(range(1, 0, 1, 0), "\n")));
            assertThat(requestText(client, second)).isEqualTo(new JsonString("a\r\nb"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("one thousand rapid incremental changes retain dispatcher order")
    void appliesRapidChangesInOrder() {
        try (LspTestClient client = initialized()) {
            final String uri = "file:///ws/rapid.tiny";
            client.open(uri, "tiny", "");
            for (int index = 0; index < 1_000; index++) {
                client.change(uri, List.of(new LspContentChange(range(0, index, 0, index), "x")));
            }

            assertThat(requestText(client, uri)).isEqualTo(new JsonString("x".repeat(1_000)));
            assertThat(client.notifications()).noneMatch(notification -> notification.toString().contains("AN0972"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("non-increasing versions are reported exactly and remain applied")
    void reportsNonIncreasingVersion() {
        try (LspTestClient client = initialized()) {
            final String uri = "file:///ws/a.tiny";
            client.open(uri, "tiny", "a");
            final LspDidChangeParams params = new LspDidChangeParams(
                    new LspVersionedTextDocumentIdentifier(uri, 1),
                    List.of(new LspContentChange(null, "b")));
            client.notify("textDocument/didChange", LspDidChangeParams.CODEC.encode(params));
            client.request("test/barrier", JsonObject.empty());

            final RpcNotification log = client.awaitNotification("window/logMessage");
            assertThat(Json.write(log.params())).isEqualTo("{" +
                    "\"type\":2,\"message\":\"warning[AN0972]: version 1 of file:///ws/a.tiny " +
                    "is not newer than 1\"}");
            assertThat(requestText(client, uri)).isEqualTo(new JsonString("b"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("unknown, duplicate, equivalent and invalid document URIs are handled without failure")
    void handlesDocumentIdentityEdges() {
        try (LspTestClient client = initialized()) {
            client.change("file:///ws/unknown.tiny", List.of(new LspContentChange(null, "x")));
            client.close("file:///ws/also-unknown.tiny");
            client.request("test/barrier", JsonObject.empty());
            assertThat(Json.write(client.awaitNotification("window/logMessage").params()))
                    .contains("warning[AN0971]: change to file:///ws/unknown.tiny ignored " +
                            "because the document is not open");
            assertThat(Json.write(client.awaitNotification("window/logMessage").params()))
                    .contains("warning[AN0971]: change to file:///ws/also-unknown.tiny ignored " +
                            "because the document is not open");

            final String encoded = "file:///c%3A/w/a.tiny";
            final String plain = "file:///c:/w/a.tiny";
            client.open(encoded, "tiny", "first");
            client.change(plain, List.of(new LspContentChange(null, "second")));
            assertThat(requestText(client, encoded)).isEqualTo(new JsonString("second"));
            client.open(plain, "tiny", "third");
            assertThat(requestText(client, encoded)).isEqualTo(new JsonString("third"));

            client.open("file:///a b", "tiny", "ignored");
            client.open("file:///a%0Ab", "tiny", "ignored");
            client.request("test/barrier", JsonObject.empty());
            assertThat(Json.write(client.awaitNotification("window/logMessage").params()))
                    .contains("warning[AN0976]: file:///a b is not a valid document URI");
            assertThat(Json.write(client.awaitNotification("window/logMessage").params()))
                    .contains("warning[AN0976]: file:///a%0Ab is not a valid document URI");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("request contexts retain opened URI spelling and render unseen file URIs canonically")
    void resolvesRequestContextUris(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("disk.tiny");
        Files.writeString(file, "disk");
        final String spelled = file.toUri().toString();
        // The canonical form has a lower-case drive letter, which only Windows paths have.
        final String canonical = Pattern.compile("^file:///[A-Z]:").matcher(spelled)
                .replaceFirst(match -> match.group().toLowerCase(Locale.ROOT));
        final String retained = "file:///c%3A/w/open.tiny";
        try (LspTestClient client = initialized()) {
            client.open(retained, "tiny", "open");
            assertThat(client.request("test/uri", JsonObject.builder().put("uri", retained).build()))
                    .isEqualTo(new JsonString(retained));

            client.notify("workspace/didChangeWatchedFiles", LspDidChangeWatchedFilesParams.CODEC.encode(
                    new LspDidChangeWatchedFilesParams(List.of(new LspFileEvent(spelled, LspFileEvent.CHANGED)))));
            assertThat(requestText(client, spelled)).isEqualTo(new JsonString("disk"));
            assertThat(client.request("test/uri", JsonObject.builder().put("uri", spelled).build()))
                    .isEqualTo(new JsonString(canonical));

            final de.splatgames.aether.nodes.json.rpc.RpcResponse invalid = client.requestRaw(
                    "test/uri", JsonObject.builder().put("uri", "file:///bad uri").build());
            assertThat(invalid.error().code()).isEqualTo(-32_602);
            assertThat(Json.write(client.awaitNotification("window/logMessage").params()))
                    .contains("warning[AN0976]: file:///bad uri is not a valid document URI");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("closing an overlay invalidates previously memoized disk text")
    void invalidatesDiskMemoOnClose(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("a.tiny");
        Files.writeString(file, "old");
        final String uri = file.toUri().toString();
        try (LspTestClient client = initialized()) {
            client.open(uri, "tiny", "overlay");
            client.close(uri);
            assertThat(requestText(client, uri)).isEqualTo(new JsonString("old"));

            client.open(uri, "tiny", "overlay");
            Files.writeString(file, "saved");
            client.close(uri);
            assertThat(requestText(client, uri)).isEqualTo(new JsonString("saved"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("watched-file changes invalidate disk text while invalid events are skipped")
    void invalidatesWatchedFiles(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("a.tiny");
        Files.writeString(file, "old");
        final String uri = file.toUri().toString();
        try (LspTestClient client = initialized()) {
            watched(client, List.of(new LspFileEvent(uri, LspFileEvent.CREATED)));
            assertThat(requestText(client, uri)).isEqualTo(new JsonString("old"));
            Files.writeString(file, "new");
            watched(client, List.of(
                    new LspFileEvent("file:///bad uri", LspFileEvent.CHANGED),
                    new LspFileEvent(uri, LspFileEvent.CHANGED)));

            assertThat(requestText(client, uri)).isEqualTo(new JsonString("new"));
            assertThat(Json.write(client.awaitNotification("window/logMessage").params()))
                    .contains("warning[AN0976]: file:///bad uri is not a valid document URI");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("invalid built-in notification parameters report AN0944 without ending the session")
    void reportsInvalidBuiltInNotificationParameters() {
        try (LspTestClient client = initialized()) {
            client.notify("textDocument/didOpen", null);

            assertThat(Json.write(client.awaitNotification("window/logMessage").params()))
                    .contains("warning[AN0944]: invalid JSON-RPC message: invalid params of textDocument/didOpen:");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("pushed configuration flattens all supported leaves and drops invalid subtrees")
    void synchronizesSettings() {
        try (LspTestClient client = initialized()) {
            client.notify("workspace/didChangeConfiguration", Json.parse("""
                    {"settings":{"editor":{"tabSize":4,"enabled":true,"names":["a","b"],"skip":null},
                    "bad..key":{"x":1},"plain":"value"}}
                    """));

            final JsonValue settings = client.request("test/settings", JsonObject.empty());

            assertThat(Json.write(settings)).isEqualTo("{" +
                    "\"editor.enabled\":\"true\",\"editor.names\":\"[\\\"a\\\",\\\"b\\\"]\"," +
                    "\"editor.tabSize\":\"4\",\"plain\":\"value\"}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("workspace folder removals precede ordered additions")
    void synchronizesWorkspaceFolders() {
        final LanguageServer.Builder server = TestRoutes.addTo(LanguageServer.builder(LspTestLanguage.features()));
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(new LspInitializeParams(null, null, null, null,
                    ClientCapabilityPresets.minimal(), null, null,
                    List.of(new LspWorkspaceFolder("file:///a", "a"),
                            new LspWorkspaceFolder("file:///b", "b"))));
            final LspDidChangeWorkspaceFoldersParams params = new LspDidChangeWorkspaceFoldersParams(
                    new LspWorkspaceFoldersChangeEvent(
                            List.of(new LspWorkspaceFolder("file:///c", "c")),
                            List.of(new LspWorkspaceFolder("file:///a", "a"))));
            client.notify("workspace/didChangeWorkspaceFolders",
                    LspDidChangeWorkspaceFoldersParams.CODEC.encode(params));

            final JsonValue roots = client.request("test/roots", JsonObject.empty());

            assertThat(Json.write(roots)).isEqualTo("[\"file:///b\",\"file:///c\"]");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("workspace-folder batch work scales with the number of folders")
    void updatesLargeWorkspaceFolderBatchLinearly() {
        final int smallerCount = 5_000;
        final int largerCount = 80_000;
        runWorkspaceFolderBatches(smallerCount, 40);
        runWorkspaceFolderBatches(largerCount, 3);

        // The CPU clock of Windows advances in steps of about 16 ms, which is longer than a sample. There only the
        // folders themselves are checked, which the batches above did.
        assumeTrue(cpuClockStepNanos() < 100_000L, "the CPU clock is too coarse to compare the batches");

        // The least of several alternating samples: collector and compiler interruptions only ever add CPU time.
        long smallerCpuNanos = Long.MAX_VALUE;
        long largerCpuNanos = Long.MAX_VALUE;
        for (int sample = 0; sample < 5; sample++) {
            smallerCpuNanos = Math.min(smallerCpuNanos, runWorkspaceFolderBatches(smallerCount, 10));
            largerCpuNanos = Math.min(largerCpuNanos, runWorkspaceFolderBatches(largerCount, 1));
        }
        final CpuGrowth growth = new CpuGrowth(smallerCpuNanos, largerCpuNanos);

        assertThat(growth.ratio())
                .as("dispatcher CPU work for sixteen times as many workspace folders: %s", growth)
                .isBetween(4.0, 64.0);
    }

    @Test
    @DisplayName("providers see the folders of initialize and of every change, without duplicates and invalid ones")
    void handsFoldersToProviders() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny").fileExtensions("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .hover((context, offset) -> new Hover(
                        TextRange.of(0, 1), Markup.plaintext(folders(context))))
                .build();
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
            client.initialize(new LspInitializeParams(null, null, null, "file:///ignored",
                    ClientCapabilityPresets.minimal(), null, null,
                    List.of(new LspWorkspaceFolder("file:///a%20b", "a"),
                            new LspWorkspaceFolder("file:///bad uri", "x"),
                            new LspWorkspaceFolder("file:///a%20b/", "again"))));
            client.open("file:///a%20b/f.tiny", "tiny", "a");
            assertThat(hoverText(client)).isEqualTo("[file:///a b/]");
            assertThat(Json.write(client.awaitNotification("window/logMessage").params()))
                    .contains("warning[AN0976]: file:///bad uri is not a valid document URI");

            client.notify("workspace/didChangeWorkspaceFolders", LspDidChangeWorkspaceFoldersParams.CODEC.encode(
                    new LspDidChangeWorkspaceFoldersParams(new LspWorkspaceFoldersChangeEvent(
                            List.of(new LspWorkspaceFolder("file:///c", "c")),
                            List.of(new LspWorkspaceFolder("file:///a%20b/", "again"))))));
            assertThat(hoverText(client)).isEqualTo("[file:///a b/, file:///c/]");
            assertThat(client.notifications()).filteredOn(sent -> sent.method().equals("window/logMessage"))
                    .as("the invalid folder is reported once").hasSize(1);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("without folders the root URI is the folder, and without both there is none")
    void handsRootToProviders() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny").fileExtensions("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .hover((context, offset) -> new Hover(
                        TextRange.of(0, 1), Markup.plaintext(folders(context))))
                .build();
        for (final String root : new String[]{"file:///root", null}) {
            try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
                client.initialize(new LspInitializeParams(null, null, null, root,
                        ClientCapabilityPresets.minimal(), null, null, null));
                client.open("file:///a%20b/f.tiny", "tiny", "a");

                assertThat(hoverText(client)).isEqualTo(root == null ? "[]" : "[file:///root/]");
                assertThat(client.shutdownAndExit()).isZero();
            }
        }
    }

    @Test
    @DisplayName("a folder change publishes diagnostics that depend on the folders again")
    void republishesDiagnosticsAfterFolderChange() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny").fileExtensions("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    if (context.folders().isEmpty()) {
                        throw new IllegalStateException("no folders");
                    }
                })
                .build();
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open("file:///f.tiny", "tiny", "a");
            assertThat(client.awaitDiagnostics("file:///f.tiny").diagnostics()).hasSize(1);
            client.notify("workspace/didChangeWorkspaceFolders", LspDidChangeWorkspaceFoldersParams.CODEC.encode(
                    new LspDidChangeWorkspaceFoldersParams(new LspWorkspaceFoldersChangeEvent(
                            List.of(new LspWorkspaceFolder("file:///c", "c")), List.of()))));

            assertThat(client.awaitDiagnostics("file:///f.tiny").diagnostics()).isEmpty();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("empty workspace-folder events preserve duplicate initialize roots")
    void preservesDuplicateWorkspaceRoots() {
        final LanguageServer.Builder server = TestRoutes.addTo(LanguageServer.builder(LspTestLanguage.features()));
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(new LspInitializeParams(null, null, null, null,
                    ClientCapabilityPresets.minimal(), null, null,
                    List.of(new LspWorkspaceFolder("file:///a", "a"),
                            new LspWorkspaceFolder("file:///a", "again"))));
            final LspDidChangeWorkspaceFoldersParams params = new LspDidChangeWorkspaceFoldersParams(
                    new LspWorkspaceFoldersChangeEvent(List.of(), List.of()));
            client.notify("workspace/didChangeWorkspaceFolders",
                    LspDidChangeWorkspaceFoldersParams.CODEC.encode(params));

            assertThat(Json.write(client.request("test/roots", JsonObject.empty())))
                    .isEqualTo("[\"file:///a\",\"file:///a\"]");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("trace changes gate messages and verbose details")
    void changesTraceLevel() {
        try (LspTestClient client = initialized()) {
            client.request("test/log", JsonObject.empty());
            assertThat(traceNotifications(client)).isEmpty();

            setTrace(client, LspTraceValue.MESSAGES);
            client.request("test/log", JsonObject.empty());
            assertThat(traceNotifications(client)).extracting(notification -> Json.write(notification.params()))
                    .containsExactly("{\"message\":\"trace\"}");

            setTrace(client, LspTraceValue.VERBOSE);
            client.request("test/log", JsonObject.empty());
            assertThat(traceNotifications(client)).extracting(notification -> Json.write(notification.params()))
                    .containsExactly("{\"message\":\"trace\"}",
                            "{\"message\":\"trace\",\"verbose\":\"verbose trace\"}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("watched-file registration is capability and safe-extension gated")
    void registersWatchedFilesDynamically() {
        try (LspTestClient client = LspTestClient.start(
                TestRoutes.addTo(LanguageServer.builder(LspTestLanguage.features())))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            final RpcRequest request = client.awaitServerRequest("client/registerCapability");
            assertThat(Json.write(request.params())).isEqualTo("{" +
                    "\"registrations\":[{\"id\":\"aether-nodes/watched-files\"," +
                    "\"method\":\"workspace/didChangeWatchedFiles\"," +
                    "\"registerOptions\":{\"watchers\":[{\"globPattern\":\"**/*.tiny\"}]}}]}");
            assertThat(client.shutdownAndExit()).isZero();
        }

        try (LspTestClient client = initialized()) {
            client.request("test/barrier", JsonObject.empty());
            assertThat(client.serverRequests()).isEmpty();
            assertThat(client.shutdownAndExit()).isZero();
        }

        final LanguageFeatures unsafe = LanguageFeatures.builder("unsafe")
                .fileExtensions("bad*")
                .syntax(LspTestLanguage.SYNTAX)
                .build();
        try (LspTestClient client = LspTestClient.start(
                TestRoutes.addTo(LanguageServer.builder(unsafe)))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.request("test/barrier", JsonObject.empty());
            assertThat(client.serverRequests()).isEmpty();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Starts and initializes one shared-route server.
     *
     * @return open initialized client
     */
    @NotNull
    private static LspTestClient initialized() {
        final LspTestClient client = LspTestClient.start(
                TestRoutes.addTo(LanguageServer.builder(LspTestLanguage.features())));
        client.initialize(ClientCapabilityPresets.minimal());
        return client;
    }

    /**
     * Lists the paths of the workspace folders.
     *
     * @param context active context
     * @return the paths in order
     */
    @NotNull
    private static String folders(@NotNull final FeatureContext context) {
        return context.folders().stream().map(VfsPath::value).toList().toString();
    }

    /**
     * Requests the hover text at the start of the folder test document.
     *
     * @param client running client
     * @return the plain text of the hover
     */
    @NotNull
    private static String hoverText(@NotNull final LspTestClient client) {
        return LspHover.CODEC.decode(client.request("textDocument/hover", Json.parse(
                "{\"textDocument\":{\"uri\":\"file:///a%20b/f.tiny\"},\"position\":{\"line\":0,\"character\":0}}")))
                .contents().value();
    }

    /**
     * Requests the current text for a URI after prior notifications have been dispatched.
     *
     * @param client running client
     * @param uri document URI
     * @return JSON string or JSON null
     */
    @NotNull
    private static JsonValue requestText(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.request("test/text", JsonObject.builder().put("uri", uri).build());
    }

    /**
     * Sends one watched-file notification.
     *
     * @param client running client
     * @param events ordered file events
     */
    private static void watched(@NotNull final LspTestClient client,
                                @NotNull final List<LspFileEvent> events) {
        final LspDidChangeWatchedFilesParams params = new LspDidChangeWatchedFilesParams(events);
        client.notify("workspace/didChangeWatchedFiles", LspDidChangeWatchedFilesParams.CODEC.encode(params));
    }

    /**
     * Sets the server trace level in dispatcher order.
     *
     * @param client running client
     * @param value new trace level
     */
    private static void setTrace(@NotNull final LspTestClient client, @NotNull final LspTraceValue value) {
        client.notify("$/setTrace", LspSetTraceParams.CODEC.encode(new LspSetTraceParams(value)));
    }

    /**
     * Returns all trace notifications observed so far.
     *
     * @param client running client
     * @return ordered trace notifications
     */
    @NotNull
    private static List<RpcNotification> traceNotifications(@NotNull final LspTestClient client) {
        return client.notifications().stream()
                .filter(notification -> notification.method().equals("$/logTrace"))
                .toList();
    }

    /**
     * Replaces all folders several times and measures only dispatcher CPU work through ordered barrier routes.
     *
     * @param count number of folders that each batch removes and adds
     * @param batches number of batches, large enough for a sample of several milliseconds
     * @return dispatcher CPU nanoseconds per batch, from the barrier before the first to the barrier after the last
     */
    private static long runWorkspaceFolderBatches(final int count, final int batches) {
        final ThreadMXBean bean = cpuBean();
        final AtomicLong before = new AtomicLong();
        final AtomicLong beforeThread = new AtomicLong();
        final AtomicLong after = new AtomicLong();
        final AtomicLong afterThread = new AtomicLong();
        final List<LspWorkspaceFolder> folders = IntStream.range(0, count)
                .mapToObj(index -> new LspWorkspaceFolder("file:///workspace/" + index, "folder" + index))
                .toList();
        final JsonValue params = LspDidChangeWorkspaceFoldersParams.CODEC.encode(
                new LspDidChangeWorkspaceFoldersParams(
                        new LspWorkspaceFoldersChangeEvent(folders, folders)));
        final LanguageServer.Builder server = TestRoutes.addTo(LanguageServer.builder(LspTestLanguage.features()));
        server.rawRequest("test/cpu-before", ignored -> {
            beforeThread.set(Thread.currentThread().threadId());
            before.set(bean.getCurrentThreadCpuTime());
            return RpcWork.result(JsonNull.INSTANCE);
        });
        server.rawRequest("test/cpu-after", ignored -> {
            afterThread.set(Thread.currentThread().threadId());
            after.set(bean.getCurrentThreadCpuTime());
            return RpcWork.result(JsonNull.INSTANCE);
        });
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.request("test/cpu-before", JsonObject.empty());
            for (int batch = 0; batch < batches; batch++) {
                client.notify("workspace/didChangeWorkspaceFolders", params);
            }
            final JsonValue roots = client.request("test/roots", JsonObject.empty());
            client.request("test/cpu-after", JsonObject.empty());

            assertThat(roots).isInstanceOf(JsonArray.class);
            final JsonArray uris = (JsonArray) roots;
            assertThat(uris.elements()).hasSize(count)
                    .first().isEqualTo(new JsonString("file:///workspace/0"));
            assertThat(uris.elements()).last()
                    .isEqualTo(new JsonString("file:///workspace/" + (count - 1)));
            assertThat(afterThread).hasValue(beforeThread.get());
            assertThat(after.get()).isGreaterThanOrEqualTo(before.get());
            assertThat(client.shutdownAndExit()).isZero();
            return (after.get() - before.get()) / batches;
        }
    }

    /**
     * Measures the smallest step of the CPU clock.
     *
     * @return nanoseconds between two different readings, at least one
     */
    private static long cpuClockStepNanos() {
        final ThreadMXBean bean = cpuBean();
        final long first = bean.getCurrentThreadCpuTime();
        long next = first;
        while (next == first) {
            next = bean.getCurrentThreadCpuTime();
        }
        return next - first;
    }

    /**
     * Returns enabled JVM CPU accounting for the endpoint dispatcher route.
     *
     * @return platform CPU-time bean
     * @throws AssertionError if current-thread CPU accounting is unavailable
     */
    @NotNull
    private static ThreadMXBean cpuBean() {
        final ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        if (!bean.isCurrentThreadCpuTimeSupported()) {
            throw new AssertionError("current-thread CPU accounting is unavailable");
        }
        if (!bean.isThreadCpuTimeEnabled()) {
            bean.setThreadCpuTimeEnabled(true);
        }
        return bean;
    }

    /**
     * Creates a protocol range.
     *
     * @param startLine start line
     * @param startCharacter start character
     * @param endLine end line
     * @param endCharacter end character
     * @return range value
     */
    @NotNull
    private static LspRange range(final int startLine, final int startCharacter,
                                  final int endLine, final int endCharacter) {
        return new LspRange(new LspPosition(startLine, startCharacter),
                new LspPosition(endLine, endCharacter));
    }
}
