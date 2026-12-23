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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.FatalDiagnosticException;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.IdeQueries;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionProvider;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.lsp.convert.DiskFileLoader;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeAction;
import de.splatgames.aether.nodes.lsp.protocol.action.LspTextDocumentEdit;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies which files the edits of code actions may reach, and that a closed file is compared with the disk first.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class CodeActionTargetsTest {

    /**
     * Open document.
     */
    @NotNull
    private static final String URI = "file:///ws/a.tiny";

    /**
     * Included file that is not open.
     */
    @NotNull
    private static final String CLOSED_URI = "file:///ws/b.tiny";

    /**
     * Further member of a request that wants quick fixes only.
     */
    @NotNull
    private static final String QUICK_FIXES = ",\"only\":[\"quickfix\"]";

    /**
     * Client that reads action literals and cannot resolve an edit later.
     */
    @NotNull
    private static final JsonObject LITERALS_ONLY = (JsonObject) Json.parse("""
            {"textDocument":{"codeAction":{"codeActionLiteralSupport":{"codeActionKind":{"valueSet":[""]}}}}}""");

    @Test
    @DisplayName("a closed file that changed on disk without a report gets no edit, and the next answer fits its text")
    void comparesClosedFile() {
        final Disk disk = new Disk();
        disk.texts.put(CLOSED_URI, "x+y");
        try (LspTestClient client = start(including(null), disk, ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", CLOSED_URI);
            assertClosedEdit(CodeActionServerTest.ask(client, URI, "0,0,0,0", ""), "x+y", "xy");

            disk.texts.put(CLOSED_URI, "KEEP x+y");
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).isEmpty();
            assertClosedEdit(CodeActionServerTest.ask(client, URI, "0,0,0,0", ""), "KEEP x+y", "KEEP xy");

            disk.texts.put(CLOSED_URI, "KEEP+x y");
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).as("equal length").isEmpty();
            assertClosedEdit(CodeActionServerTest.ask(client, URI, "0,0,0,0", ""), "KEEP+x y", "KEEPx y");

            disk.texts.remove(CLOSED_URI);
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).as("deleted").isEmpty();
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).as("no text, no fix").isEmpty();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("picking an action whose closed file changed on disk is refused, and the next one works")
    void comparesClosedFileOnResolve() {
        final Disk disk = new Disk();
        disk.texts.put(CLOSED_URI, "xy");
        try (LspTestClient client = start(including(new LateDeletion(CLOSED_URI)), disk,
                ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", CLOSED_URI);
            final JsonObject offered = CodeActionServerTest.measure(client);
            assertThat(((JsonObject) client.request("codeAction/resolve", offered)).has("edit")).isTrue();

            disk.texts.put(CLOSED_URI, "KEEP xy");
            CodeActionServerTest.assertRefused(client, offered);

            final JsonObject again = (JsonObject) client.request(
                    "codeAction/resolve", CodeActionServerTest.measure(client));
            assertThat(LspCodeAction.CODEC.decode(again).edit().documentChanges()).singleElement()
                    .satisfies(edit -> assertThat(CodeActionServerTest.applied("KEEP xy", edit.edits()))
                            .isEqualTo("KEEP y"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a client that cannot resolve gets no edit of a changed closed file either")
    void comparesClosedFileForPlainClient() {
        final Disk disk = new Disk();
        disk.texts.put(CLOSED_URI, "xy");
        try (LspTestClient client = start(including(new LateDeletion(CLOSED_URI)), disk, LITERALS_ONLY)) {
            client.open(URI, "tiny", CLOSED_URI);
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).hasSize(1);

            disk.texts.put(CLOSED_URI, "KEEP xy");

            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).isEmpty();
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).singleElement().satisfies(action ->
                    assertThat(CodeActionServerTest.applied("KEEP xy", action.edit().changes().get(CLOSED_URI)))
                            .isEqualTo("KEEP y"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("the disk is read once for each closed file of an answer, and never when no edit reaches one")
    void readsDiskOnlyForClosedTargets() {
        final Disk disk = new Disk();
        disk.texts.put(CLOSED_URI, "x+y+z");
        try (LspTestClient client = start(including(null), disk, ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", CLOSED_URI + "\n+");
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).as("two fixes").hasSize(2);
            final int before = disk.loads.get();

            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).hasSize(2);
            assertThat(disk.loads).hasValue(before + 1);
            for (int move = 0; move < 5; move++) {
                assertThat(CodeActionServerTest.ask(client, URI, "1,0,1,1", "")).hasSize(1);
            }
            assertThat(disk.loads).hasValue(before + 1);

            client.open(CLOSED_URI, "tiny", "x+y+z");
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).hasSize(2);
            assertThat(disk.loads).as("an open document is never read").hasValue(before + 1);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("without a late resolve, only the files that the sent actions depend on are read on each caret move")
    void readsDiskOnlyForSourcesOfLateEdits() {
        final Disk disk = new Disk();
        disk.texts.put(CLOSED_URI, "xy");
        try (LspTestClient client = start(including(new LateDeletion(CLOSED_URI)), disk, LITERALS_ONLY)) {
            for (int index = 0; index < 10; index++) {
                final String unrelated = "file:///ws/unrelated" + index + ".tiny";
                disk.texts.put(unrelated, "z");
                client.open("file:///ws/open" + index + ".tiny", "tiny", unrelated);
                client.awaitDiagnostics("file:///ws/open" + index + ".tiny");
            }
            client.open(URI, "tiny", "a");
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).hasSize(1);
            final int before = disk.loads.get();

            for (int move = 1; move <= 5; move++) {
                assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).hasSize(1);
                assertThat(disk.loads).hasValue(before + move);
            }
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an action that is not sent costs no look at the disk")
    void readsNoDiskForDroppedLateEdits() {
        final String library = "virtual:std";
        final Disk disk = new Disk();
        disk.texts.put(library, "xy");
        try (LspTestClient client = start(including(new LateDeletion(library)), disk, LITERALS_ONLY)) {
            client.open(URI, "tiny", "a");
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).isEmpty();
            final int before = disk.loads.get();

            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).isEmpty();
            assertThat(disk.loads).hasValue(before);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest
    @EnumSource(Reading.class)
    @DisplayName("a late edit is not sent when a file changed that the language read for it, however it was read")
    void comparesEveryReadFile(@NotNull final Reading reading) {
        final Disk disk = new Disk();
        disk.texts.put(CLOSED_URI, "a");
        try (LspTestClient client = start(including(reading.provider()), disk, LITERALS_ONLY)) {
            client.open(URI, "tiny", CLOSED_URI);
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).singleElement().satisfies(action ->
                    assertThat(action.edit().changes().get(URI).getFirst().newText()).isEqualTo("a"));

            disk.texts.put(CLOSED_URI, "b");

            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).isEmpty();
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).singleElement().satisfies(action ->
                    assertThat(action.edit().changes().get(URI).getFirst().newText()).isEqualTo("b"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("the actions of an answer that cannot be sent are reported once, without their titles")
    void reportsDroppedActions() {
        final String library = "virtual:std";
        final Disk disk = new Disk();
        disk.texts.put(library, "xy");
        final CodeActionProvider provider = (context, request, diagnostics) -> {
            assertThat(context.resolver().load(VfsPath.of(library).resource(), Cancellation.NONE))
                    .isInstanceOf(LoadResult.Loaded.class);
            final FileId file = Objects.requireNonNull(context.analysis().fileId(VfsPath.of(library)));
            return List.of(
                    CodeAction.of("private title", CodeActionKind.REFACTOR,
                            WorkspaceEdit.of(file, List.of(new TextReplacement(TextRange.of(0, 1), "")))),
                    CodeAction.of("kept", CodeActionKind.REFACTOR,
                            WorkspaceEdit.of(context.file(), List.of(new TextReplacement(TextRange.of(0, 1), "")))),
                    CodeAction.of("private title", CodeActionKind.SOURCE,
                            WorkspaceEdit.of(file, List.of(new TextReplacement(TextRange.of(1, 2), "")))));
        };
        try (LspTestClient client = start(including(provider), disk, ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", "a");
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).extracting(LspCodeAction::title)
                    .containsExactly("kept");

            assertThat(client.notifications().stream()
                    .filter(notification -> notification.method().equals("window/logMessage"))
                    .map(notification -> Json.write(Objects.requireNonNull(notification.params()))))
                    .singleElement().asString()
                    .contains("AN0975", "textDocument/codeAction", "2 code actions left out",
                            "the `refactor` action cannot change `std`", "neither open nor a file of the workspace")
                    .doesNotContain("private title");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest(name = "the client resolves edits: {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("a late edit is computed again when a file changed on disk that was read and has no place in it")
    void comparesFilesWithoutEdit(final boolean resolves) {
        final Disk disk = new Disk();
        disk.texts.put(CLOSED_URI, "y");
        try (LspTestClient client = start(including(new DeletionEverywhere(CLOSED_URI)), disk,
                resolves ? ClientCapabilityPresets.vscodeLike() : LITERALS_ONLY)) {
            client.open(URI, "tiny", CLOSED_URI + "\nx");
            assertThat(editedFiles(client, resolves)).containsExactly(URI);

            disk.texts.put(CLOSED_URI, "xy");
            if (resolves) {
                CodeActionServerTest.assertRefused(client, CodeActionServerTest.measure(client));
            } else {
                assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).isEmpty();
            }

            assertThat(editedFiles(client, resolves)).containsExactly(URI, CLOSED_URI);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest(name = "the client resolves edits: {0}, the language: {1}")
    @CsvSource({"true,FAILS", "true,NOTHING", "true,NOTHING_FOR_OFFER",
            "false,FAILS", "false,NOTHING", "false,NOTHING_FOR_OFFER"})
    @DisplayName("a late edit that an old text of a closed file prevented is there after the next request")
    void comparesFilesBehindMissingEdit(final boolean resolves, @NotNull final MissingEdit missing) {
        final Disk disk = new Disk();
        disk.texts.put(CLOSED_URI, "y");
        try (LspTestClient client = start(including(new DeletionIfPresent(CLOSED_URI, missing)), disk,
                resolves ? ClientCapabilityPresets.vscodeLike() : LITERALS_ONLY)) {
            client.open(URI, "tiny", CLOSED_URI);
            if (resolves) {
                final JsonObject offered = CodeActionServerTest.measure(client);
                final RpcResponse response = client.requestRaw("codeAction/resolve", offered);
                if (missing == MissingEdit.FAILS) {
                    assertThat(response.error()).isNotNull();
                    assertThat(response.error().code()).as("the disk is unchanged").isEqualTo(-32603);
                } else {
                    assertThat(response.result()).as("the disk is unchanged").isEqualTo(offered);
                }
            } else {
                assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).isEmpty();
            }

            disk.texts.put(CLOSED_URI, "xy");
            if (resolves) {
                CodeActionServerTest.assertRefused(client, CodeActionServerTest.measure(client));
            } else {
                assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).isEmpty();
            }

            assertThat(editedFiles(client, resolves)).containsExactly(CLOSED_URI);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a provider that goes on after a fatal diagnostic of a query can offer a late edit to every client")
    void toleratesFatalDiagnosticOfQuery() {
        final QueryDef<String, String> fatal = QueryDef.of("test.fatal", (context, key) -> {
            throw Diagnostics.create().fatal(Diagnostic.builder(Severity.ERROR, Message.text("fatal")).build());
        });
        final LateDeletion deletion = new LateDeletion(CLOSED_URI);
        final CodeActionProvider provider = new CodeActionProvider() {

            @NotNull
            @Override
            public List<CodeAction> actions(@NotNull final FeatureContext context,
                                            @NotNull final CodeActionRequest request,
                                            @NotNull final List<FileDiagnostic> diagnostics) {
                try {
                    context.query(fatal, "");
                    throw new AssertionError("the query did not fail");
                } catch (final FatalDiagnosticException _) {
                    return deletion.actions(context, request, diagnostics);
                }
            }

            @NotNull
            @Override
            public WorkspaceEdit resolve(@NotNull final FeatureContext context, @NotNull final String data) {
                return deletion.resolve(context, data);
            }
        };
        final Disk disk = new Disk();
        disk.texts.put(CLOSED_URI, "xy");
        try (LspTestClient client = start(including(provider), disk, LITERALS_ONLY)) {
            client.open(URI, "tiny", CLOSED_URI);

            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).extracting(LspCodeAction::title)
                    .containsExactly("Delete");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a closed file that is an open document under another name gets no edit until that document closes")
    void leavesOutOtherNamesOfOpenDocuments(@TempDir @NotNull final Path folder) throws IOException {
        final Path file = Files.writeString(folder.resolve("b.tiny"), "x+y");
        final String link = link(folder.resolve("link.tiny"), file).toUri().toString();
        final String open = file.toUri().toString();
        try (LspTestClient client = start(including(new LateDeletion(DocumentUris.toPath(link).value())),
                DiskFileLoader.strict(), ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", DocumentUris.toPath(link).value());
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", QUICK_FIXES)).hasSize(1);

            client.open(open, "tiny", "unsaved x+y");
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", QUICK_FIXES)).isEmpty();
            final RpcResponse response = client.requestRaw(
                    "codeAction/resolve", CodeActionServerTest.measure(client));
            assertThat(response.error()).isNotNull();
            assertThat(response.error().code()).isEqualTo(-32803);

            client.notify("textDocument/didClose",
                    Json.parse("{\"textDocument\":{\"uri\":\"" + open + "\"}}"));
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", QUICK_FIXES)).hasSize(1);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"virtual:std", "jar:file:/x/lib.jar!/std.tiny", "mem:///ws/b.tiny"})
    @DisplayName("a closed target that is no file gets no edit, neither from a fix nor from the language")
    void leavesOutTargetsThatAreNoFiles(@NotNull final String target) {
        final Disk disk = new Disk();
        disk.texts.put(target, "x+y");
        try (LspTestClient client = start(including(new LateDeletion(target)), disk,
                ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", target);
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", QUICK_FIXES)).isEmpty();
            final RpcResponse response = client.requestRaw(
                    "codeAction/resolve", CodeActionServerTest.measure(client));
            assertThat(response.error()).isNotNull();
            assertThat(response.error().code()).isEqualTo(-32803);
            assertThat(response.error().message())
                    .isEqualTo("the edit of the code action cannot be sent to the client");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an open document gets edits whatever its URI says")
    void editsOpenTargets() {
        final String target = "untitled:Untitled-1";
        try (LspTestClient client = start(including(new LateDeletion(target)), new Disk(),
                ClientCapabilityPresets.vscodeLike())) {
            client.open(target, "tiny", "x+y");
            client.open(URI, "tiny", target);
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", QUICK_FIXES)).singleElement()
                    .satisfies(action -> assertThat(action.edit().documentChanges()).singleElement()
                            .satisfies(edit -> assertThat(edit.textDocument().uri()).isEqualTo(target)));
            assertThat(((JsonObject) client.request("codeAction/resolve", CodeActionServerTest.measure(client)))
                    .has("edit")).isTrue();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a closed file outside of all workspace folders gets no edit until its folder is added or it opens")
    void staysInsideWorkspaceFolders() {
        final String library = "file:///lib/b.tiny";
        final String folder = "{\"uri\":\"file:///lib\",\"name\":\"lib\"}";
        final Disk disk = new Disk();
        disk.texts.put(library, "x+y");
        final LspTestClient client = LspTestClient.start(LanguageServer.builder(including(null)).fileLoader(disk));
        try (client) {
            client.initialize(new LspInitializeParams(null, null, null, null, ClientCapabilityPresets.vscodeLike(),
                    null, null, List.of(new LspWorkspaceFolder("file:///ws", "ws"))));
            client.open(URI, "tiny", library);
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).isEmpty();

            changeFolders(client, "[" + folder + "]", "[]");
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).hasSize(1);
            changeFolders(client, "[]", "[" + folder + "]");
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).isEmpty();

            client.open(library, "tiny", "x+y");
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).hasSize(1);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("typing while closed files change on disk blocks nothing, and the last answer fits both texts")
    void survivesTypingWhileDiskChanges() throws Exception {
        final Disk disk = new Disk();
        disk.texts.put(CLOSED_URI, "+");
        try (LspTestClient client = start(including(null), disk, ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", CLOSED_URI);
            final List<OutgoingRequest> requests = new ArrayList<>();
            for (int index = 1; index <= 200; index++) {
                disk.texts.put(CLOSED_URI, "x".repeat(index % 7) + "+");
                if (index % 3 == 0) {
                    client.change(URI, List.of(new LspContentChange(null, CLOSED_URI + "\n" + index)));
                }
                requests.add(client.send("textDocument/codeAction", CodeActionServerTest.params(
                        URI, "0,0,0,0", "{\"diagnostics\":[]}")));
            }
            for (final OutgoingRequest request : requests) {
                final RpcResponse response = request.finalResponse().get(60, TimeUnit.SECONDS);
                assertThat(response.error() == null ? -32801 : response.error().code()).isEqualTo(-32801);
            }

            disk.texts.put(CLOSED_URI, "last+");
            // The host may still keep an older text, so only the second answer is certain.
            CodeActionServerTest.ask(client, URI, "0,0,0,0", "");
            assertClosedEdit(CodeActionServerTest.ask(client, URI, "0,0,0,0", ""), "last+", "last");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a request that runs while another one finds a changed closed file is answered from the new state")
    void repeatsRequestsAfterFoundDiskChange() throws Exception {
        final Disk disk = new Disk();
        disk.texts.put(CLOSED_URI, "x+y");
        final AtomicInteger runs = new AtomicInteger();
        final CountDownLatch running = new CountDownLatch(1);
        final LanguageFeatures features = LanguageFeatures.builder("tiny").syntax(LspTestLanguage.SYNTAX)
                .diagnostics(CodeActionTargetsTest::reportPlusSigns)
                .folding(context -> {
                    if (runs.incrementAndGet() == 1) {
                        running.countDown();
                        awaitCancellation(context.cancellation());
                    }
                    return List.of();
                })
                .build();
        try (LspTestClient client = start(features, disk, ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", CLOSED_URI);
            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).hasSize(1);
            disk.texts.put(CLOSED_URI, "KEEP x+y");
            final OutgoingRequest folding = client.send("textDocument/foldingRange",
                    Json.parse("{\"textDocument\":{\"uri\":\"" + URI + "\"}}"));
            assertThat(running.await(30, TimeUnit.SECONDS)).isTrue();

            assertThat(CodeActionServerTest.ask(client, URI, "0,0,0,0", "")).isEmpty();

            final RpcResponse response = folding.finalResponse().get(30, TimeUnit.SECONDS);
            assertThat(response.error()).isNull();
            assertThat(Json.write(response.result())).isEqualTo("[]");
            assertThat(runs).hasValue(2);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Keeps a computation running until a change of the workspace ends it.
     *
     * @param cancellation token of the computation
     */
    private static void awaitCancellation(@NotNull final Cancellation cancellation) {
        final long start = System.nanoTime();
        while (System.nanoTime() - start < TimeUnit.SECONDS.toNanos(30)) {
            cancellation.checkCancelled();
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
        throw new AssertionError("no change ended the computation");
    }

    /**
     * Tells the server about added and removed workspace folders.
     *
     * @param client initialized client
     * @param added raw array of the added folders
     * @param removed raw array of the removed folders
     */
    private static void changeFolders(@NotNull final LspTestClient client, @NotNull final String added,
                                      @NotNull final String removed) {
        client.notify("workspace/didChangeWorkspaceFolders",
                Json.parse("{\"event\":{\"added\":" + added + ",\"removed\":" + removed + "}}"));
    }

    /**
     * Requires one action that edits only the closed file.
     *
     * @param actions offered actions
     * @param before text of the closed file on disk
     * @param after expected text after the edit
     */
    private static void assertClosedEdit(@NotNull final List<LspCodeAction> actions, @NotNull final String before,
                                         @NotNull final String after) {
        assertThat(actions).singleElement().satisfies(action -> {
            final LspTextDocumentEdit edit = action.edit().documentChanges().getFirst();
            assertThat(edit.textDocument().uri()).isEqualTo(CLOSED_URI);
            assertThat(edit.textDocument().version()).isNull();
            assertThat(CodeActionServerTest.applied(before, edit.edits())).isEqualTo(after);
        });
    }

    /**
     * Asks for the action with a late edit and names the files that it changes.
     *
     * @param client initialized client that understands versioned edits exactly when it resolves
     * @param resolves whether the client asks for the edit when the user picks the action
     * @return URIs of the changed files in order
     */
    @NotNull
    private static List<String> editedFiles(@NotNull final LspTestClient client, final boolean resolves) {
        if (!resolves) {
            return List.copyOf(CodeActionServerTest.ask(client, URI, "0,0,0,0", "").getFirst()
                    .edit().changes().keySet());
        }
        return LspCodeAction.CODEC.decode(client.request("codeAction/resolve", CodeActionServerTest.measure(client)))
                .edit().documentChanges().stream().map(edit -> edit.textDocument().uri()).toList();
    }

    /**
     * Creates a second name for a file, or ends the test where the system allows none.
     *
     * @param link the new name
     * @param file the file
     * @return the new name
     */
    @NotNull
    static Path link(@NotNull final Path link, @NotNull final Path file) {
        try {
            return Files.createSymbolicLink(link, file);
        } catch (final IOException | UnsupportedOperationException | SecurityException _) {
            return Assumptions.abort("symbolic links are unavailable");
        }
    }

    /**
     * Starts a server that reads closed files from a given disk.
     *
     * @param features language features
     * @param disk the disk
     * @param client client capabilities
     * @return initialized client owned by the caller
     */
    @NotNull
    private static LspTestClient start(@NotNull final LanguageFeatures features, @NotNull final FileLoader disk,
                                       @NotNull final JsonObject client) {
        final LspTestClient result = LspTestClient.start(LanguageServer.builder(features).fileLoader(disk));
        try {
            result.initialize(client);
            return result;
        } catch (final RuntimeException | AssertionError failure) {
            result.close();
            throw failure;
        }
    }

    /**
     * Creates features that include the file named in the first line and offer to remove every plus sign.
     *
     * @param provider code action provider, or {@code null} for none
     * @return language features
     */
    @NotNull
    private static LanguageFeatures including(@Nullable final CodeActionProvider provider) {
        final LanguageFeatures.Builder builder = LanguageFeatures.builder("tiny").syntax(LspTestLanguage.SYNTAX)
                .diagnostics(CodeActionTargetsTest::reportPlusSigns);
        return (provider == null ? builder : builder.codeActions(provider, Set.of())).build();
    }

    /**
     * Reports the plus signs of the included file at the first line, and those of the file itself where they are.
     *
     * @param context file context
     * @param diagnostics receiver of the diagnostics
     */
    private static void reportPlusSigns(@NotNull final FeatureContext context,
                                        @NotNull final Diagnostics diagnostics) {
        LspTestLanguage.reportPlusSigns(context, diagnostics);
        final String target = context.text().asString().lines().findFirst().orElse("");
        if (target.indexOf(':') < 0) {
            return;
        }
        final VfsPath path = VfsPath.of(target);
        if (context.resolver().load(path.resource(), Cancellation.NONE) instanceof LoadResult.Loaded loaded) {
            final SourceUnit included = context.unit().map().addIncluded(
                    context.unit().span(0, target.length()), loaded.text(), path.resource());
            final String text = loaded.text().asString();
            for (int at = text.indexOf('+'); at >= 0; at = text.indexOf('+', at + 1)) {
                diagnostics.emit(Diagnostic.builder(Severity.WARNING, Message.text("stray plus " + at))
                        .primary(context.unit().span(0, target.length()), null).build()
                        .withSuggestions(LspTestLanguage.plusSign(included, at).suggestions()));
            }
        }
    }

    /**
     * Holds the texts of closed files and counts how often one is read.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Disk implements FileLoader {

        /**
         * Texts by URI.
         */
        @NotNull
        private final Map<String, String> texts = new ConcurrentHashMap<>();

        /**
         * Number of loads.
         */
        @NotNull
        private final AtomicInteger loads = new AtomicInteger();

        /**
         * Creates an empty disk.
         */
        private Disk() {
        }

        /**
         * Reads one file.
         *
         * @param path canonical path
         * @param cancellation ignored token
         * @return its text, or {@code null} when there is no such file
         */
        @Nullable
        @Override
        public LoadedFile load(@NotNull final VfsPath path, @NotNull final Cancellation cancellation) {
            this.loads.incrementAndGet();
            final String text = this.texts.get(path.value());
            return text == null ? null : new LoadedFile(SourceText.of(path.value(), text), List.of());
        }
    }

    /**
     * Ways in which a provider of late edits reads the closed file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private enum Reading {

        /**
         * Loads it as a resource when the edit is computed.
         */
        RESOURCE,

        /**
         * Asks for its tree when the edit is computed.
         */
        SYNTAX,

        /**
         * Asks a query of the language that reads it, when the edit is computed.
         */
        QUERY,

        /**
         * Reads it when the action is offered, and puts what it found into the data.
         */
        OFFER;

        /**
         * A query of the language that reads the closed file on the way to its result.
         */
        @NotNull
        private static final QueryDef<FileId, String> FIRST_TOKEN = QueryDef.of("test.firstToken",
                (context, file) -> context.get(IdeQueries.PARSE, file).tree().root().firstToken().text());

        /**
         * Creates the provider of an action that inserts the text of the closed file into the asked one.
         *
         * @return the provider
         */
        @NotNull
        private CodeActionProvider provider() {
            return new CodeActionProvider() {

                @NotNull
                @Override
                public List<CodeAction> actions(@NotNull final FeatureContext context,
                                                @NotNull final CodeActionRequest request,
                                                @NotNull final List<FileDiagnostic> diagnostics) {
                    return List.of(CodeAction.lazy("Copy", CodeActionKind.REFACTOR,
                            Reading.this == OFFER ? Reading.this.read(context) : ""));
                }

                @NotNull
                @Override
                public WorkspaceEdit resolve(@NotNull final FeatureContext context, @NotNull final String data) {
                    return WorkspaceEdit.of(context.file(), List.of(new TextReplacement(TextRange.of(0, 0),
                            Reading.this == OFFER ? data : Reading.this.read(context))));
                }
            };
        }

        /**
         * Reads the closed file in this way.
         *
         * @param context file context
         * @return its text
         */
        @NotNull
        private String read(@NotNull final FeatureContext context) {
            final VfsPath path = VfsPath.of(CLOSED_URI);
            final FileId file = Objects.requireNonNull(context.analysis().fileId(path));
            return switch (this) {
                case RESOURCE, OFFER -> ((LoadResult.Loaded) context.resolver().load(
                        path.resource(), Cancellation.NONE)).text().asString();
                case SYNTAX -> Objects.requireNonNull(context.syntax(file)).text().asString();
                case QUERY -> context.query(FIRST_TOKEN, file);
            };
        }
    }

    /**
     * Offers one action that deletes the {@code x} of a file, with an edit computed when it is picked.
     *
     * @param target URI of the file
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record LateDeletion(@NotNull String target) implements CodeActionProvider {

        /**
         * Offers the action for every range.
         *
         * @param context file context
         * @param request ignored request
         * @param diagnostics ignored diagnostics
         * @return the action
         */
        @NotNull
        @Override
        public List<CodeAction> actions(@NotNull final FeatureContext context,
                                        @NotNull final CodeActionRequest request,
                                        @NotNull final List<FileDiagnostic> diagnostics) {
            return List.of(CodeAction.lazy("Delete", CodeActionKind.REFACTOR, "x"));
        }

        /**
         * Computes the deletion.
         *
         * @param context file context
         * @param data the letter to delete
         * @return the edit
         */
        @NotNull
        @Override
        public WorkspaceEdit resolve(@NotNull final FeatureContext context, @NotNull final String data) {
            final VfsPath path = VfsPath.of(this.target);
            final LoadResult.Loaded loaded =
                    (LoadResult.Loaded) context.resolver().load(path.resource(), Cancellation.NONE);
            final int at = loaded.text().asString().indexOf(data);
            final FileId file = Objects.requireNonNull(context.analysis().fileId(path));
            return WorkspaceEdit.of(file, List.of(new TextReplacement(TextRange.of(at, at + 1), "")));
        }
    }

    /**
     * Offers one action that deletes the {@code x} of the asked document and of a closed file, wherever there is one.
     *
     * @param target path of the closed file
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record DeletionEverywhere(@NotNull String target) implements CodeActionProvider {

        /**
         * Offers the action for every range.
         *
         * @param context file context
         * @param request ignored request
         * @param diagnostics ignored diagnostics
         * @return the action
         */
        @NotNull
        @Override
        public List<CodeAction> actions(@NotNull final FeatureContext context,
                                        @NotNull final CodeActionRequest request,
                                        @NotNull final List<FileDiagnostic> diagnostics) {
            return List.of(CodeAction.lazy("Delete", CodeActionKind.REFACTOR, "x"));
        }

        /**
         * Computes the deletions.
         *
         * @param context file context
         * @param data the letter to delete
         * @return the edit
         */
        @NotNull
        @Override
        public WorkspaceEdit resolve(@NotNull final FeatureContext context, @NotNull final String data) {
            final VfsPath path = VfsPath.of(this.target);
            final LoadResult.Loaded loaded =
                    (LoadResult.Loaded) context.resolver().load(path.resource(), Cancellation.NONE);
            final int here = context.text().asString().indexOf(data);
            final WorkspaceEdit.Builder edit = WorkspaceEdit.builder()
                    .replace(context.file(), TextRange.of(here, here + 1), "");
            final int there = loaded.text().asString().indexOf(data);
            if (there >= 0) {
                edit.replace(Objects.requireNonNull(context.analysis().fileId(path)),
                        TextRange.of(there, there + 1), "");
            }
            return edit.build();
        }
    }

    /**
     * Reasons for which a late edit is missing while the closed file has nothing to delete.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private enum MissingEdit {

        /**
         * The provider throws.
         */
        FAILS,

        /**
         * The provider reads the file for the edit and has none.
         */
        NOTHING,

        /**
         * The provider reads the file for the offer alone and has no edit for what it found there.
         */
        NOTHING_FOR_OFFER
    }

    /**
     * Always offers to delete the {@code x} of a closed file, and has an edit only when there is one.
     *
     * @param target path of the closed file
     * @param missing what happens without an {@code x}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record DeletionIfPresent(@NotNull String target,
                                     @NotNull MissingEdit missing) implements CodeActionProvider {

        /**
         * Offers the action for every range.
         *
         * @param context file context
         * @param request ignored request
         * @param diagnostics ignored diagnostics
         * @return the action
         */
        @NotNull
        @Override
        public List<CodeAction> actions(@NotNull final FeatureContext context,
                                        @NotNull final CodeActionRequest request,
                                        @NotNull final List<FileDiagnostic> diagnostics) {
            return List.of(CodeAction.lazy("Delete", CodeActionKind.REFACTOR,
                    this.missing == MissingEdit.NOTHING_FOR_OFFER ? this.read(context) : ""));
        }

        /**
         * Computes the deletion.
         *
         * @param context file context
         * @param data text of the closed file, or nothing when it is read here
         * @return the edit, or {@code null} without an {@code x}
         */
        @Nullable
        @Override
        public WorkspaceEdit resolve(@NotNull final FeatureContext context, @NotNull final String data) {
            final int at = (data.isEmpty() ? this.read(context) : data).indexOf('x');
            if (at < 0 && this.missing == MissingEdit.FAILS) {
                throw new IllegalStateException("nothing to delete");
            }
            return at < 0 ? null : WorkspaceEdit.of(
                    Objects.requireNonNull(context.analysis().fileId(VfsPath.of(this.target))),
                    List.of(new TextReplacement(TextRange.of(at, at + 1), "")));
        }

        /**
         * Reads the closed file.
         *
         * @param context file context
         * @return its text
         */
        @NotNull
        private String read(@NotNull final FeatureContext context) {
            return ((LoadResult.Loaded) context.resolver().load(
                    VfsPath.of(this.target).resource(), Cancellation.NONE)).text().asString();
        }
    }
}
