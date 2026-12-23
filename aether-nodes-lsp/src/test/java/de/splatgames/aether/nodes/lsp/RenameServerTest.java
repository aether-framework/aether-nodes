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
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.IdeLimits;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.rename.RenamePreparation;
import de.splatgames.aether.nodes.ide.rename.RenameProvider;
import de.splatgames.aether.nodes.ide.rename.RenameRefusal;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.action.LspTextDocumentEdit;
import de.splatgames.aether.nodes.lsp.protocol.action.LspWorkspaceEdit;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies rename and the check before it through in-memory language-server sessions.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class RenameServerTest {

    /**
     * Primary document.
     */
    @NotNull
    private static final String URI = "file:///ws/a.tiny";

    /**
     * Second document.
     */
    @NotNull
    private static final String OTHER_URI = "file:///ws/b.tiny";

    @Test
    @DisplayName("a capable client gets range and placeholder, and an edit with the version of every document")
    void answersCapableClient() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.renameFeatures()))) {
            final JsonObject result = client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "tiny", "key\n+ key x");
            client.open(OTHER_URI, "tiny", "x");
            client.change(OTHER_URI, List.of(new LspContentChange(null, "keys key")));

            assertThat(Json.write(((JsonObject) result.require("capabilities")).require("renameProvider")))
                    .isEqualTo("{\"prepareProvider\":true}");
            assertThat(Json.write(client.request("textDocument/prepareRename", at(URI, 1, 5)))).isEqualTo("""
                    {"range":{"start":{"line":1,"character":2},"end":{"line":1,"character":5}},"placeholder":"key"}""");
            assertThat(Json.write(client.request("textDocument/rename", to(URI, 1, 2, "name")))).isEqualTo("""
                    {"documentChanges":[{"textDocument":{"uri":"file:///ws/a.tiny","version":1},"edits":[\
                    {"range":{"start":{"line":0,"character":0},"end":{"line":0,"character":3}},"newText":"name"},\
                    {"range":{"start":{"line":1,"character":2},"end":{"line":1,"character":5}},"newText":"name"}]},\
                    {"textDocument":{"uri":"file:///ws/b.tiny","version":2},"edits":[\
                    {"range":{"start":{"line":0,"character":5},"end":{"line":0,"character":8}},"newText":"name"}\
                    ]}]}""");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a client without the check and without versions gets a plain capability and edits by URI")
    void answersPlainClient() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.renameFeatures()))) {
            final JsonObject result = client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "key");
            client.open(OTHER_URI, "tiny", "a key");

            assertThat(Json.write(((JsonObject) result.require("capabilities")).require("renameProvider")))
                    .isEqualTo("true");
            assertThat(Json.write(client.request("textDocument/rename", to(URI, 0, 0, "b")))).isEqualTo("""
                    {"changes":{"file:///ws/a.tiny":[\
                    {"range":{"start":{"line":0,"character":0},"end":{"line":0,"character":3}},"newText":"b"}],\
                    "file:///ws/b.tiny":[\
                    {"range":{"start":{"line":0,"character":2},"end":{"line":0,"character":5}},"newText":"b"}]}}""");
            assertThat(Json.write(client.request("textDocument/rename", to(URI, 0, 0, "key"))))
                    .isEqualTo("{\"changes\":{}}");
            assertThat(((JsonObject) client.request("textDocument/prepareRename", at(URI, 0, 0))).has("range"))
                    .as("the route answers although the client did not announce it").isTrue();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("the old name as the new one is an edit without changes, not a missing result")
    void answersSameName() {
        try (LspTestClient client = start(LspTestLanguage.renameFeatures())) {
            client.open(URI, "tiny", "key");
            assertThat(Json.write(client.request("textDocument/rename", to(URI, 0, 1, "key"))))
                    .isEqualTo("{\"documentChanges\":[]}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("unknown, closed and too long documents give null, broken parameters an error, the server lives on")
    void answersUnusableDocuments() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.renameFeatures())
                .limits(IdeLimits.defaults().withMaxDocumentLength(5));
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            assertNothing(client);
            client.open(URI, "tiny", "key");
            client.close(URI);
            assertNothing(client);
            client.open(URI, "tiny", "longer");
            assertNothing(client);

            for (final String broken : List.of("{}", "{\"newName\":\"x\"}",
                    "{\"textDocument\":{\"uri\":\"file:///ws/a.tiny\"},\"position\":{\"line\":0,\"character\":0}}",
                    "{\"textDocument\":{\"uri\":\"file:///ws/a.tiny\"},\"position\":{\"line\":0,\"character\":0},"
                            + "\"newName\":7}",
                    Json.write(to("file:///a b", 0, 0, "x")))) {
                assertThat(client.requestRaw("textDocument/rename", Json.parse(broken)).error().code())
                        .as(broken).isEqualTo(-32602);
            }
            client.change(URI, List.of(new LspContentChange(null, "a\r\nb")));
            assertThat(renamed("a\r\nb", client, to(URI, 0, 99, "x"))).as("behind the line").isEqualTo("x\r\nb");
            assertThat(renamed("a\r\nb", client, to(URI, 99, 0, "x"))).as("behind the text").isEqualTo("a\r\nx");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a refusal is an error with reason and at most three places, and nothing is logged")
    void refusal() {
        final PrintStream original = System.err;
        final ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try (LspTestClient client = start(LspTestLanguage.renameFeatures())) {
            client.open(URI, "tiny", "key + builtin");
            client.open(OTHER_URI, "tiny", "\uD83D\uDE00 used\nused used");

            assertRefused(client.requestRaw("textDocument/rename", to(URI, 0, 4, "x")),
                    "there is nothing to rename here");
            assertThat(client.requestRaw("textDocument/prepareRename", at(URI, 0, 5)).result())
                    .isEqualTo(JsonNull.INSTANCE);
            assertRefused(client.requestRaw("textDocument/prepareRename", at(URI, 0, 8)), "`builtin` is built in");
            assertRefused(client.requestRaw("textDocument/rename", to(URI, 0, 8, "x")), "`builtin` is built in");
            assertRefused(client.requestRaw("textDocument/rename", to(URI, 0, 0, "")), "the new name is empty");
            assertRefused(client.requestRaw("textDocument/rename", to(URI, 0, 0, "builtin")),
                    "the name `builtin` is already used (a.tiny:1:7)");
            assertRefused(client.requestRaw("textDocument/rename", to(URI, 0, 0, "used")),
                    "the name `used` is already used (b.tiny:1:4, b.tiny:2:1, b.tiny:2:6)");
            client.change(URI, List.of(new LspContentChange(null, "key used\n\nused")));
            assertRefused(client.requestRaw("textDocument/rename", to(URI, 0, 0, "used")),
                    "the name `used` is already used (a.tiny:1:5, a.tiny:3:1, b.tiny:1:4 and 2 more)");

            client.request("textDocument/prepareRename", at(URI, 0, 0));
            assertThat(client.notifications()).extracting(RpcNotification::method)
                    .doesNotContain("window/logMessage", "window/showMessage");
            assertThat(client.shutdownAndExit()).isZero();
        } finally {
            System.setErr(original);
        }
        assertThat(captured.toString(StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    @DisplayName("the reason of a language is sent as it is")
    void sendsReasonVerbatim() {
        final LanguageFeatures features = features((context, offset) -> RenameRefusal.of("`\uD83D\uDE00\"` stays")
                .withPlace(new FileRange(context.file(), TextRange.of(2, 3))), null);
        try (LspTestClient client = start(features)) {
            client.open(URI, "tiny", "\uD83D\uDE00a");
            assertRefused(client.requestRaw("textDocument/prepareRename", at(URI, 0, 0)),
                    "`\uD83D\uDE00\"` stays (a.tiny:1:3)");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an edit that starts between carriage return and line feed is refused as a whole")
    void refusesInexactPositions() {
        final LanguageFeatures features = features((context, offset) -> RenameTarget.of(TextRange.of(0, 1)),
                (context, target, name) -> RenameResult.of(WorkspaceEdit.of(context.file(), List.of(
                        new TextReplacement(TextRange.of(0, 1), name),
                        new TextReplacement(TextRange.of(2, 3), name)))));
        try (LspTestClient client = start(features)) {
            client.open(URI, "tiny", "a\r\nb");
            assertRefused(client.requestRaw("textDocument/rename", to(URI, 0, 0, "x")),
                    "the edit of the rename has no exact positions");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("the notice of a rename is shown to the user once, and a refusal or an unchanged name shows none")
    void showsNotice() {
        final LanguageFeatures features = features((context, offset) -> RenameTarget.of(TextRange.of(0, 3)),
                (context, target, name) -> name.equals("bad") ? RenameRefusal.of("no")
                        : RenameResult.of(WorkspaceEdit.of(context.file(),
                                List.of(new TextReplacement(target.range(), name)))).withNotice("look at the code"));
        try (LspTestClient client = start(features)) {
            client.open(URI, "tiny", "key");
            assertRefused(client.requestRaw("textDocument/rename", to(URI, 0, 0, "bad")), "no");
            client.request("textDocument/rename", to(URI, 0, 0, "key"));

            assertThat(edit(client.requestRaw("textDocument/rename", to(URI, 0, 0, "new"))).documentChanges())
                    .hasSize(1);

            assertThat(Json.write(client.awaitNotification("window/showMessage").params()))
                    .isEqualTo("{\"type\":3,\"message\":\"look at the code\"}");
            assertThat(client.notifications()).filteredOn(notification ->
                    notification.method().equals("window/showMessage")).hasSize(1);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("while the user types in another document, every edit fits the text of the version it names")
    void versionBelongsToText() throws Exception {
        try (LspTestClient client = start(LspTestLanguage.renameFeatures())) {
            final List<String> texts = new ArrayList<>(List.of("", "key"));
            client.open(URI, "tiny", "a key");
            client.open(OTHER_URI, "tiny", "key");
            final List<OutgoingRequest> requests = new ArrayList<>();
            for (int version = 2; version <= 400; version++) {
                final String text = "ab ".repeat(version % 11) + "key " + version + " key";
                texts.add(text);
                client.change(OTHER_URI, List.of(new LspContentChange(null, text)));
                requests.add(client.send("textDocument/rename", to(URI, 0, 3, "name")));
            }

            int answers = 0;
            for (final OutgoingRequest request : requests) {
                final RpcResponse response = request.finalResponse().get(60, TimeUnit.SECONDS);
                if (response.error() != null) {
                    assertThat(response.error().code()).isEqualTo(-32801);
                    continue;
                }
                answers++;
                final List<LspTextDocumentEdit> changes = edit(response).documentChanges();
                assertThat(changes).hasSize(2);
                assertThat(applied("a key", changes.getFirst().edits())).isEqualTo("a name");
                final String text = texts.get(changes.getLast().textDocument().version());
                assertThat(applied(text, changes.getLast().edits())).isEqualTo(text.replace("key", "name"));
            }
            assertThat(answers).as("nothing changes after the last request, so it is answered").isPositive();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a change of the second document while the edit is computed gives the edit of its new text")
    void repeatsAfterChangeOfOtherDocument() throws Exception {
        final Waiting waiting = new Waiting(false);
        final WordRename words = new WordRename(List.of());
        final LanguageFeatures features = features(words::prepare, (context, target, name) -> {
            waiting.enter(context, false);
            return words.rename(context, target, name);
        });
        try (LspTestClient client = start(features)) {
            client.open(URI, "tiny", "key");
            client.open(OTHER_URI, "tiny", "key");
            final OutgoingRequest request = waiting.send(client);
            waiting.active.set(false);

            client.change(OTHER_URI, List.of(new LspContentChange(null, "a key")));

            final List<LspTextDocumentEdit> changes =
                    edit(request.finalResponse().get(60, TimeUnit.SECONDS)).documentChanges();
            assertThat(changes).extracting(change -> change.textDocument().uri()).containsExactly(URI, OTHER_URI);
            assertThat(changes.getLast().textDocument().version()).isEqualTo(2);
            assertThat(applied("key", changes.getFirst().edits())).isEqualTo("x");
            assertThat(applied("a key", changes.getLast().edits())).isEqualTo("a x");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("while a rename reads, other requests are answered, and a change and all that follows it wait")
    void changeWaitsForRunningRename() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch cancelled = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final LanguageFeatures features = features((context, offset) -> RenameTarget.of(TextRange.of(0, 3)),
                (context, target, name) -> {
                    started.countDown();
                    readSlowly(context, cancelled, release);
                    context.cancellation().checkCancelled();
                    throw new AssertionError("the change did not cancel the rename");
                });
        try (LspTestClient client = start(features)) {
            client.open(URI, "tiny", "key");
            final OutgoingRequest rename = client.send("textDocument/rename", to(URI, 0, 0, "x"));
            try {
                assertThat(started.await(30, TimeUnit.SECONDS)).as("the rename started").isTrue();
                assertThat(client.requestRaw("textDocument/prepareRename", at(URI, 0, 0)).error()).isNull();

                client.change(URI, List.of(new LspContentChange(null, "keys")));
                final OutgoingRequest later = client.send("textDocument/prepareRename", at(URI, 0, 0));

                assertThat(cancelled.await(30, TimeUnit.SECONDS)).as("the change cancels the rename").isTrue();
                assertThat(later.finalResponse()).as("the change waits for the end of the call")
                        .failsWithin(Duration.ofMillis(300)).withThrowableOfType(TimeoutException.class);
                release.countDown();
                assertThat(later.finalResponse().get(60, TimeUnit.SECONDS).error()).isNull();
                assertThat(rename.finalResponse().get(60, TimeUnit.SECONDS).error().code()).isEqualTo(-32801);
            } finally {
                release.countDown();
            }
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest(name = "in the check: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("client, new revision and end of the connection each stop a running check and rename")
    void stopsRunningCallbacks(final boolean inCheck) throws Exception {
        final Waiting waiting = new Waiting(inCheck);
        try (LspTestClient client = start(waiting.features())) {
            client.open(URI, "tiny", "key");
            final OutgoingRequest cancelled = waiting.send(client);
            cancelled.cancel();
            assertThat(cancelled.finalResponse().get(60, TimeUnit.SECONDS).error().code()).isEqualTo(-32800);

            final OutgoingRequest outdated = waiting.send(client);
            client.change(URI, List.of(new LspContentChange(null, "keys")));
            assertThat(outdated.finalResponse().get(60, TimeUnit.SECONDS).error().code()).isEqualTo(-32801);

            waiting.active.set(false);
            assertThat(renamed("keys", client, to(URI, 0, 0, "x"))).as("the next request works").isEqualTo("x");
            waiting.active.set(true);
            waiting.send(client);
        }
        assertThat(waiting.stopped.await(30, TimeUnit.SECONDS)).as("all three calls saw their end").isTrue();
    }

    @ParameterizedTest(name = "in the check: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("the deadline stops a running check and rename, and the next request works")
    void obeysDeadline(final boolean inCheck) {
        final Waiting waiting = new Waiting(inCheck);
        final LanguageServer.Builder server = LanguageServer.builder(waiting.features())
                .requestDeadline(Duration.ofSeconds(2));
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "tiny", "key");

            assertThat(client.requestRaw("textDocument/rename", to(URI, 0, 0, "x")).error().code())
                    .isEqualTo(-32803);
            waiting.active.set(false);
            assertThat(renamed("key", client, to(URI, 0, 0, "x"))).isEqualTo("x");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a failing provider is an internal error without its text, and the next request works")
    void survivesFailingProvider() {
        final AtomicBoolean fails = new AtomicBoolean(true);
        final LanguageFeatures features = features((context, offset) -> RenameTarget.of(TextRange.of(0, 3)),
                (context, target, name) -> {
                    if (fails.get()) {
                        throw new IllegalStateException("provider broke at key");
                    }
                    return RenameResult.of(WorkspaceEdit.of(context.file(), List.of(
                            new TextReplacement(TextRange.of(0, 3), name))));
                });
        try (LspTestClient client = start(features)) {
            client.open(URI, "tiny", "key");

            final RpcResponse response = client.requestRaw("textDocument/rename", to(URI, 0, 0, "x"));

            assertThat(response.error().code()).isEqualTo(-32603);
            assertThat(response.error().message()).isEqualTo("request textDocument/rename failed");
            fails.set(false);
            assertThat(renamed("key", client, to(URI, 0, 0, "x"))).isEqualTo("x");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Holds a provider as a slow file does: it goes on only when it is released, although it is cancelled before.
     *
     * @param context file context
     * @param cancelled opened when the call is cancelled
     * @param release opened when the provider may go on
     */
    private static void readSlowly(@NotNull final FeatureContext context, @NotNull final CountDownLatch cancelled,
                                   @NotNull final CountDownLatch release) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (release.getCount() > 0) {
            if (context.cancellation().isCancelled()) {
                cancelled.countDown();
            }
            assertThat(System.nanoTime()).as("the test released the provider in time").isLessThan(deadline);
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
    }

    /**
     * Requires both requests to answer {@code null} for the primary document.
     *
     * @param client initialized client
     */
    private static void assertNothing(@NotNull final LspTestClient client) {
        assertThat(client.request("textDocument/prepareRename", at(URI, 0, 0))).isEqualTo(JsonNull.INSTANCE);
        assertThat(client.request("textDocument/rename", to(URI, 0, 0, "x"))).isEqualTo(JsonNull.INSTANCE);
    }

    /**
     * Requires a request to be refused with a message.
     *
     * @param response response of the request
     * @param message exact message
     */
    static void assertRefused(@NotNull final RpcResponse response, @NotNull final String message) {
        assertThat(response.error()).isNotNull();
        assertThat(response.error().code()).isEqualTo(-32803);
        assertThat(response.error().message()).isEqualTo(message);
    }

    /**
     * Starts a server and initializes it with a broad client.
     *
     * @param features language features
     * @return initialized client owned by the caller
     */
    @NotNull
    private static LspTestClient start(@NotNull final LanguageFeatures features) {
        final LspTestClient result = LspTestClient.start(LanguageServer.builder(features));
        try {
            result.initialize(ClientCapabilityPresets.vscodeLike());
            return result;
        } catch (final RuntimeException | AssertionError failure) {
            result.close();
            throw failure;
        }
    }

    /**
     * Creates parameters of the check.
     *
     * @param uri asked document
     * @param line line from zero
     * @param character character from zero
     * @return parameters
     */
    @NotNull
    private static JsonObject at(@NotNull final String uri, final int line, final int character) {
        return JsonObject.builder()
                .put("textDocument", JsonObject.builder().put("uri", uri).build())
                .put("position", JsonObject.builder().put("line", line).put("character", character).build())
                .build();
    }

    /**
     * Creates parameters of a rename.
     *
     * @param uri asked document
     * @param line line from zero
     * @param character character from zero
     * @param newName new name
     * @return parameters
     */
    @NotNull
    static JsonObject to(@NotNull final String uri, final int line, final int character,
                         @NotNull final String newName) {
        final JsonObject.Builder result = JsonObject.builder();
        for (final Map.Entry<String, JsonValue> member : at(uri, line, character).members().entrySet()) {
            result.put(member.getKey(), member.getValue());
        }
        return result.put("newName", newName).build();
    }

    /**
     * Renames in the primary document and applies the edits to its text.
     *
     * @param text text of the primary document
     * @param client initialized client that uses document versions
     * @param params parameters of the rename
     * @return changed text
     */
    @NotNull
    private static String renamed(@NotNull final String text, @NotNull final LspTestClient client,
                                  @NotNull final JsonObject params) {
        return applied(text, edit(client.requestRaw("textDocument/rename", params))
                .documentChanges().getFirst().edits());
    }

    /**
     * Decodes the edit of a response.
     *
     * @param response response without an error
     * @return decoded edit
     */
    @NotNull
    static LspWorkspaceEdit edit(@NotNull final RpcResponse response) {
        assertThat(response.error()).isNull();
        return LspWorkspaceEdit.CODEC.decode(Objects.requireNonNull(response.result()));
    }

    /**
     * Applies edits as a client does.
     *
     * @param text text of the document
     * @param edits edits in ascending order
     * @return changed text
     */
    @NotNull
    static String applied(@NotNull final String text, @NotNull final List<LspTextEdit> edits) {
        final PositionConverter positions = PositionConverter.of(SourceText.of("text", text));
        final StringBuilder result = new StringBuilder(text);
        for (final LspTextEdit edit : edits.reversed()) {
            result.replace(positions.toOffset(edit.range().start()), positions.toOffset(edit.range().end()),
                    edit.newText());
        }
        return result.toString();
    }

    /**
     * Creates features with one rename provider.
     *
     * @param check check of the provider
     * @param change rename of the provider, or {@code null} when it is not reached
     * @return language features
     */
    @NotNull
    private static LanguageFeatures features(@NotNull final Check check, @Nullable final Change change) {
        return LanguageFeatures.builder("tiny").syntax(LspTestLanguage.SYNTAX).rename(new RenameProvider() {
            @Nullable
            @Override
            public RenamePreparation prepare(@NotNull final FeatureContext context, final int offset) {
                return check.prepare(context, offset);
            }

            @NotNull
            @Override
            public RenameResult rename(@NotNull final FeatureContext context, @NotNull final RenameTarget target,
                                       @NotNull final String newName) {
                return Objects.requireNonNull(change).rename(context, target, newName);
            }
        }).build();
    }

    /**
     * Checks a place.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    private interface Check {

        /**
         * Answers the check.
         *
         * @param context file context
         * @param offset caret
         * @return the answer
         */
        @Nullable
        RenamePreparation prepare(@NotNull final FeatureContext context, final int offset);
    }

    /**
     * Computes a rename.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    private interface Change {

        /**
         * Answers the rename.
         *
         * @param context file context
         * @param target name to replace
         * @param newName new name
         * @return the answer
         */
        @NotNull
        RenameResult rename(@NotNull final FeatureContext context, @NotNull final RenameTarget target,
                            @NotNull final String newName);
    }

    /**
     * Holds a check or a rename until its request ends.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Waiting {

        /**
         * Whether the check waits; otherwise the rename does.
         */
        private final boolean inCheck;

        /**
         * Whether a call waits at all.
         */
        @NotNull
        private final AtomicBoolean active = new AtomicBoolean(true);

        /**
         * Counted down when a call starts to wait; replaced for every request.
         */
        @NotNull
        private final AtomicReference<CountDownLatch> entered = new AtomicReference<>(new CountDownLatch(1));

        /**
         * Counted down when a waiting call ended; a session with three requests opens it.
         */
        @NotNull
        private final CountDownLatch stopped = new CountDownLatch(3);

        /**
         * Creates the state of one session.
         *
         * @param inCheck whether the check waits
         */
        private Waiting(final boolean inCheck) {
            this.inCheck = inCheck;
        }

        /**
         * Creates features that rename the whole text of the requested document.
         *
         * @return language features
         */
        @NotNull
        private LanguageFeatures features() {
            return RenameServerTest.features((context, offset) -> {
                this.enter(context, true);
                return RenameTarget.of(whole(context));
            }, (context, target, name) -> {
                this.enter(context, false);
                return RenameResult.of(WorkspaceEdit.of(context.file(), List.of(
                        new TextReplacement(whole(context), name))));
            });
        }

        /**
         * Returns the range of the requested text.
         *
         * @param context file context
         * @return the whole range
         */
        @NotNull
        private static TextRange whole(@NotNull final FeatureContext context) {
            return TextRange.of(0, context.text().length());
        }

        /**
         * Sends a rename and returns once its call waits.
         *
         * @param client initialized client with the primary document open
         * @return the running request
         * @throws InterruptedException if waiting is interrupted
         */
        @NotNull
        private OutgoingRequest send(@NotNull final LspTestClient client) throws InterruptedException {
            final CountDownLatch latch = new CountDownLatch(1);
            this.entered.set(latch);
            final OutgoingRequest request = client.send("textDocument/rename", to(URI, 0, 0, "x"));
            assertThat(latch.await(30, TimeUnit.SECONDS)).as("the call started").isTrue();
            return request;
        }

        /**
         * Waits in the chosen callback until its request ends.
         *
         * @param context file context
         * @param check whether the check calls
         */
        private void enter(@NotNull final FeatureContext context, final boolean check) {
            if (check != this.inCheck || !this.active.get()) {
                return;
            }
            this.entered.get().countDown();
            try {
                final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
                while (System.nanoTime() < deadline) {
                    context.cancellation().checkCancelled();
                    LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
                }
                throw new AssertionError("cancellation was not observed within 30 seconds");
            } finally {
                this.stopped.countDown();
            }
        }
    }
}
