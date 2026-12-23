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
import de.splatgames.aether.nodes.ide.IdeLimits;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.ide.hints.InlayHintProvider;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeWatchedFilesParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspFileEvent;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies inlay hints and their late tooltips through in-memory language-server sessions.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class InlayHintServerTest {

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

    /**
     * Request that makes the client load all hints again.
     */
    @NotNull
    private static final String REFRESH = "workspace/inlayHint/refresh";

    /**
     * Milliseconds after which a refresh would have been sent.
     */
    private static final long LONGER_THAN_QUIET = 1_000;

    @Test
    @DisplayName("a capable client gets hints with data, and the tooltip when it asks for one of them")
    void answersCapableClient() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.hintFeatures()))) {
            final JsonObject result = client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "tiny", "a b");

            assertThat(Json.write(((JsonObject) result.require("capabilities")).require("inlayHintProvider")))
                    .isEqualTo("{\"resolveProvider\":true}");
            assertThat(Json.write(client.request("textDocument/inlayHint", all(URI)))).isEqualTo("""
                    [{"position":{"line":0,"character":1},"label":": 1","kind":1,\
                    "data":{"an":1,"uri":"file:///ws/a.tiny","text":94307,"length":3,"data":"0"}},\
                    {"position":{"line":0,"character":3},"label":": 1","kind":1,\
                    "data":{"an":1,"uri":"file:///ws/a.tiny","text":94307,"length":3,"data":"2"}}]""");
            assertThat(Json.write(client.request("inlayHint/resolve", hint(client, 1)))).isEqualTo("""
                    {"position":{"line":0,"character":3},"label":": 1","kind":1,\
                    "data":{"an":1,"uri":"file:///ws/a.tiny","text":94307,"length":3,"data":"2"},\
                    "tooltip":{"kind":"markdown","value":"**b**"}}""");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a client that resolves nothing gets complete tooltips as plain text and no data")
    void answersPlainClient() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.hintFeatures()))) {
            final JsonObject result = client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "a now both");

            assertThat(Json.write(((JsonObject) result.require("capabilities")).require("inlayHintProvider")))
                    .isEqualTo("{\"resolveProvider\":false}");
            assertThat(Json.write(client.request("textDocument/inlayHint", all(URI)))).isEqualTo("""
                    [{"position":{"line":0,"character":1},"label":": 1","kind":1},\
                    {"position":{"line":0,"character":5},"label":": 1","kind":1,"tooltip":"at once"},\
                    {"position":{"line":0,"character":10},"label":": 1","kind":1,"tooltip":"*at once*"}]""");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("only the visible part counts, clamped to the text, and an empty range asks for one offset")
    void answersRange() {
        try (LspTestClient client = start(LspTestLanguage.hintFeatures())) {
            client.open(URI, "tiny", "a b\r\nc d");

            assertThat(places(client, range(URI, 0, 1, 0, 3))).as("both ends belong to it").isEqualTo("0:1 0:3");
            assertThat(places(client, range(URI, 0, 2, 1, 1))).isEqualTo("0:3 1:1");
            assertThat(places(client, range(URI, 1, 3, 1, 3))).as("empty").isEqualTo("1:3");
            assertThat(places(client, range(URI, 1, 2, 1, 2))).as("empty, no hint").isEmpty();
            assertThat(places(client, range(URI, 1, 2, 99, 99))).as("behind the text").isEqualTo("1:3");
            assertThat(places(client, range(URI, 99, 0, 99, 1))).as("far behind the text").isEqualTo("1:3");
            assertThat(places(client, range(URI, 0, 3, 0, 0))).as("reversed").isEqualTo("0:3");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a hint between the characters of a line break shows at the end of the line, in every range")
    void answersInsideLineBreak() {
        try (LspTestClient client = start(features((context, range) -> List.of(InlayHint.of(3, "x"))))) {
            client.open(URI, "tiny", "ab\r\nc");

            assertThat(places(client, all(URI))).isEqualTo("0:2");
            assertThat(places(client, range(URI, 0, 0, 0, 2))).isEqualTo("0:2");
            assertThat(places(client, range(URI, 1, 0, 1, 1))).isEmpty();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("documents without text give null, too long ones no hints, broken parameters an error")
    void answersUnusableDocuments() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.hintFeatures())
                .limits(IdeLimits.defaults().withMaxDocumentLength(5));
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            assertThat(client.request("textDocument/inlayHint", all(URI))).isEqualTo(JsonNull.INSTANCE);
            client.open(URI, "tiny", "a");
            client.close(URI);
            assertThat(client.request("textDocument/inlayHint", all(URI))).isEqualTo(JsonNull.INSTANCE);
            client.open(URI, "tiny", "longer");
            assertThat(places(client, all(URI))).isEmpty();
            client.change(URI, List.of(new LspContentChange(null, "")));
            assertThat(places(client, all(URI))).isEmpty();

            for (final String broken : List.of("{}", "{\"textDocument\":{\"uri\":\"file:///ws/a.tiny\"}}",
                    "{\"textDocument\":{\"uri\":\"file:///ws/a.tiny\"},\"range\":7}",
                    Json.write(all("file:///a b")))) {
                assertThat(client.requestRaw("textDocument/inlayHint", Json.parse(broken)).error().code())
                        .as(broken).isEqualTo(-32602);
            }
            assertThat(client.requestRaw("inlayHint/resolve", Json.parse("[]")).error().code()).isEqualTo(-32602);
            client.change(URI, List.of(new LspContentChange(null, "a")));
            assertThat(places(client, all(URI))).as("the server lives on").isEqualTo("0:1");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a late tooltip keeps every other member, and only a hint of the present text reaches the provider")
    void resolve() {
        final Counting provider = new Counting();
        try (LspTestClient client = start(features(provider))) {
            client.open(URI, "tiny", "ab both none");
            final JsonObject hint = hint(client, 0);
            final String data = Json.write(hint.require("data"));

            final String unusual = "{\"later\":[1.50,null],\"tooltip\":\"old\",\"data\":" + data + ",\"label\":\"x\"}";
            assertThat(resolved(client, unusual)).isEqualTo("{\"later\":[1.50,null],\"tooltip\":"
                    + "{\"kind\":\"markdown\",\"value\":\"**ab**\"},\"data\":" + data + ",\"label\":\"x\"}");
            assertThat(tooltip(client, hint(client, 1))).as("replaces the complete one").isEqualTo("**both**");
            assertThat(provider.resolved.getAndSet(0)).isEqualTo(2);
            assertThat(client.request("inlayHint/resolve", hint(client, 2))).isEqualTo(hint(client, 2));
            assertThat(provider.resolved.getAndSet(0)).as("asked, but it has none").isEqualTo(1);

            for (final String foreign : List.of("{}", "{\"label\":\"x\"}", "{\"data\":null}", "{\"data\":\"0\"}",
                    "{\"data\":{\"an\":2,\"uri\":\"file:///ws/a.tiny\",\"text\":0,\"length\":0,\"data\":\"0\"}}",
                    "{\"data\":" + data.replace("a.tiny", "unknown.tiny") + "}",
                    "{\"data\":" + data.replace("file:///ws/a.tiny", "file:///a b") + "}",
                    "{\"data\":" + data.replace("\"length\":12", "\"length\":13") + "}")) {
                assertThat(resolved(client, foreign)).as(foreign).isEqualTo(foreign);
            }
            client.change(URI, List.of(new LspContentChange(null, "cd both none")));
            assertThat(client.request("inlayHint/resolve", hint)).as("same length, other text").isEqualTo(hint);
            client.close(URI);
            assertThat(client.request("inlayHint/resolve", hint)).as("closed and gone").isEqualTo(hint);
            assertThat(provider.resolved).hasValue(0);

            client.open(URI, "tiny", "ab both none");
            client.open(OTHER_URI, "tiny", "ab");
            assertThat(tooltip(client, hint)).as("the same text again, another file changed").isEqualTo("**ab**");
            assertThat(client.notifications()).extracting(RpcNotification::method)
                    .as("an invalid URI in foreign data is no problem to report").doesNotContain("window/logMessage");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a setting that switches the hints off counts from the next answer on")
    void followsSettings() {
        try (LspTestClient client = start(LspTestLanguage.hintFeatures())) {
            client.open(URI, "tiny", "a");
            assertThat(places(client, all(URI))).isEqualTo("0:1");
            settings(client, "false");
            assertThat(places(client, all(URI))).isEmpty();
            settings(client, "true");
            assertThat(places(client, all(URI))).isEqualTo("0:1");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a burst of changes in one document asks once to load the hints of the other again")
    void refresh() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.hintFeatures())
                .diagnosticsDebounce(Duration.ofSeconds(2));
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "tiny", "a");
            client.open(OTHER_URI, "tiny", "b");
            assertThat(label(client)).isEqualTo("\": 1\"");
            client.request("textDocument/inlayHint", all(OTHER_URI));

            for (int change = 1; change <= 20; change++) {
                client.change(OTHER_URI, List.of(new LspContentChange(null, "a ".repeat(change))));
            }

            client.awaitServerRequest(REFRESH);
            assertThat(label(client)).isEqualTo("\": 21\"");
            assertThat(refreshes(client)).isEqualTo(1);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("changes of the only document with hints, empty changes and a stopped server ask for nothing")
    void refreshesNothingNeedless() throws Exception {
        try (LspTestClient client = start(LspTestLanguage.hintFeatures())) {
            client.open(URI, "tiny", "a");
            client.open(OTHER_URI, "tiny", "b");
            client.request("textDocument/inlayHint", all(URI));
            for (int change = 1; change <= 20; change++) {
                client.change(URI, List.of(new LspContentChange(null, "a ".repeat(change))));
            }
            client.change(OTHER_URI, List.of());
            client.request("textDocument/inlayHint", all(URI));
            Thread.sleep(LONGER_THAN_QUIET);
            assertThat(places(client, range(URI, 0, 0, 0, 1))).isEqualTo("0:1");
            assertThat(refreshes(client)).isZero();

            client.change(OTHER_URI, List.of(new LspContentChange(null, "a")));
            assertThat(client.requestRaw("shutdown", null).error()).isNull();
            Thread.sleep(LONGER_THAN_QUIET);
            assertThat(refreshes(client)).as("dropped by the shutdown").isZero();
        }
    }

    @Test
    @DisplayName("opening and closing another document asks to load the hints again")
    void refreshesAfterOpenAndClose() {
        try (LspTestClient client = start(LspTestLanguage.hintFeatures())) {
            client.open(URI, "tiny", "a");
            client.request("textDocument/inlayHint", all(URI));
            client.open(OTHER_URI, "tiny", "a");
            client.awaitServerRequest(REFRESH);
            assertThat(label(client)).isEqualTo("\": 2\"");
            client.close(OTHER_URI);
            client.awaitServerRequest(REFRESH);
            assertThat(label(client)).isEqualTo("\": 1\"");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("new settings, folders and files on disk ask at once, and only a client that knows the request")
    void refreshesEverything() {
        try (LspTestClient client = start(LspTestLanguage.hintFeatures())) {
            settings(client, "true");
            client.awaitServerRequest(REFRESH);
            changedOnDisk(client);
            client.awaitServerRequest(REFRESH);
            addFolder(client);
            client.awaitServerRequest(REFRESH);
            assertThat(client.shutdownAndExit()).isZero();
        }
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.hintFeatures()))) {
            client.initialize(ClientCapabilityPresets.minimal());
            settings(client, "true");
            changedOnDisk(client);
            addFolder(client);
            client.request("textDocument/inlayHint", all(URI));
            assertThat(client.serverRequests()).isEmpty();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a request that changes elsewhere end again and again is made good by a refresh")
    void refreshesLostAnswer() throws Exception {
        final Waiting waiting = new Waiting(false);
        try (LspTestClient client = start(features(waiting))) {
            client.open(URI, "tiny", "a");
            final OutgoingRequest lost = waiting.send(client, JsonObject.empty());
            for (int change = 1; change <= 4; change++) {
                final CountDownLatch repeated = new CountDownLatch(1);
                waiting.entered.set(repeated);
                client.open("file:///ws/tab" + change + ".tiny", "tiny", "a");
                if (change < 4) {
                    assertThat(repeated.await(30, TimeUnit.SECONDS)).as("run after change " + change).isTrue();
                }
            }

            assertThat(lost.finalResponse().get(60, TimeUnit.SECONDS).error().code()).isEqualTo(-32801);
            waiting.active.set(false);
            client.awaitServerRequest(REFRESH);
            assertThat(label(client)).isEqualTo("\": 5\"");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest(name = "in resolve: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("client, change of the document and end of the connection each stop a running call")
    void stopsRunningCalls(final boolean inResolve) throws Exception {
        final Waiting waiting = new Waiting(inResolve);
        try (LspTestClient client = start(features(waiting))) {
            client.open(URI, "tiny", "a");
            waiting.active.set(false);
            final JsonObject hint = hint(client, 0);
            waiting.active.set(true);
            final OutgoingRequest cancelled = waiting.send(client, hint);
            cancelled.cancel();
            assertThat(cancelled.finalResponse().get(60, TimeUnit.SECONDS).error().code()).isEqualTo(-32800);

            final OutgoingRequest outdated = waiting.send(client, hint);
            client.change(URI, List.of(new LspContentChange(null, "b")));
            assertThat(outdated.finalResponse().get(60, TimeUnit.SECONDS).error().code()).isEqualTo(-32801);

            waiting.active.set(false);
            assertThat(places(client, all(URI))).as("the next request works").isEqualTo("0:1");
            client.change(URI, List.of(new LspContentChange(null, "a")));
            assertThat(tooltip(client, hint)).isEqualTo("**a**");
            waiting.active.set(true);
            waiting.send(client, hint);
        }
        assertThat(waiting.stopped.await(30, TimeUnit.SECONDS)).as("all three calls saw their end").isTrue();
    }

    @ParameterizedTest(name = "in resolve: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("the deadline stops a running call, and the next request works")
    void obeysDeadline(final boolean inResolve) throws Exception {
        final Waiting waiting = new Waiting(inResolve);
        final LanguageServer.Builder server = LanguageServer.builder(features(waiting))
                .requestDeadline(Duration.ofSeconds(2));
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "tiny", "a");
            waiting.active.set(false);
            final JsonObject hint = hint(client, 0);
            waiting.active.set(true);

            assertThat(waiting.send(client, hint).finalResponse().get(60, TimeUnit.SECONDS).error().code())
                    .isEqualTo(-32803);
            waiting.active.set(false);
            assertThat(places(client, all(URI))).isEqualTo("0:1");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a failing provider is an internal error without its text, and the next request works")
    void survivesFailingProvider() {
        final AtomicBoolean fails = new AtomicBoolean(true);
        try (LspTestClient client = start(features((context, range) -> {
            if (fails.get()) {
                throw new IllegalStateException("provider broke at key");
            }
            return List.of(InlayHint.of(0, "x"));
        }))) {
            client.open(URI, "tiny", "key");

            final RpcResponse response = client.requestRaw("textDocument/inlayHint", all(URI));

            assertThat(response.error().code()).isEqualTo(-32603);
            assertThat(response.error().message()).isEqualTo("request textDocument/inlayHint failed");
            fails.set(false);
            assertThat(places(client, all(URI))).isEqualTo("0:0");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Creates features with one inlay hint provider.
     *
     * @param provider the provider
     * @return language features
     */
    @NotNull
    private static LanguageFeatures features(@NotNull final InlayHintProvider provider) {
        return LanguageFeatures.builder("tiny").syntax(LspTestLanguage.SYNTAX).inlayHints(provider).build();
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
     * Creates parameters for a whole document.
     *
     * @param uri asked document
     * @return parameters
     */
    @NotNull
    private static JsonObject all(@NotNull final String uri) {
        return range(uri, 0, 0, 9_999, 0);
    }

    /**
     * Creates parameters for a part of a document.
     *
     * @param uri asked document
     * @param startLine first line from zero
     * @param startCharacter first character from zero
     * @param endLine last line from zero
     * @param endCharacter character behind the last one
     * @return parameters
     */
    @NotNull
    private static JsonObject range(@NotNull final String uri, final int startLine, final int startCharacter,
                                    final int endLine, final int endCharacter) {
        return JsonObject.builder()
                .put("textDocument", JsonObject.builder().put("uri", uri).build())
                .put("range", JsonObject.builder()
                        .put("start", JsonObject.builder()
                                .put("line", startLine).put("character", startCharacter).build())
                        .put("end", JsonObject.builder()
                                .put("line", endLine).put("character", endCharacter).build())
                        .build())
                .build();
    }

    /**
     * Asks for hints and returns their positions.
     *
     * @param client initialized client
     * @param params parameters of the request
     * @return positions such as {@code 0:1 0:3} in the order of the answer
     */
    @NotNull
    private static String places(@NotNull final LspTestClient client, @NotNull final JsonObject params) {
        final StringBuilder result = new StringBuilder();
        ((JsonArray) client.request("textDocument/inlayHint", params)).elements().forEach(hint -> {
            final JsonObject position = (JsonObject) ((JsonObject) hint).require("position");
            result.append(result.isEmpty() ? "" : " ").append(Json.write(position.require("line")))
                    .append(':').append(Json.write(position.require("character")));
        });
        return result.toString();
    }

    /**
     * Asks for all hints of the primary document and returns one.
     *
     * @param client initialized client with the document open
     * @param index index of the hint
     * @return raw hint
     */
    @NotNull
    private static JsonObject hint(@NotNull final LspTestClient client, final int index) {
        return (JsonObject) ((JsonArray) client.request("textDocument/inlayHint", all(URI))).elements().get(index);
    }

    /**
     * Reads the label of the first hint of the primary document.
     *
     * @param client initialized client with the document open
     * @return label as JSON
     */
    @NotNull
    private static String label(@NotNull final LspTestClient client) {
        return Json.write(hint(client, 0).require("label"));
    }

    /**
     * Counts the refreshes the server has asked for.
     *
     * @param client initialized client
     * @return number of requests, consumed or not
     */
    private static long refreshes(@NotNull final LspTestClient client) {
        return client.serverRequests().stream().filter(request -> request.method().equals(REFRESH)).count();
    }

    /**
     * Adds a workspace folder.
     *
     * @param client initialized client
     */
    private static void addFolder(@NotNull final LspTestClient client) {
        client.notify("workspace/didChangeWorkspaceFolders", Json.parse("""
                {"event":{"added":[{"uri":"file:///more","name":"more"}],"removed":[]}}"""));
    }

    /**
     * Reports a changed file.
     *
     * @param client initialized client
     */
    private static void changedOnDisk(@NotNull final LspTestClient client) {
        client.notify("workspace/didChangeWatchedFiles", LspDidChangeWatchedFilesParams.CODEC.encode(
                new LspDidChangeWatchedFilesParams(List.of(
                        new LspFileEvent("file:///ws/disk.tiny", LspFileEvent.CHANGED)))));
    }

    /**
     * Resolves a hint.
     *
     * @param client initialized client
     * @param hint raw hint as JSON
     * @return answer as JSON
     */
    @NotNull
    private static String resolved(@NotNull final LspTestClient client, @NotNull final String hint) {
        return Json.write(client.request("inlayHint/resolve", Json.parse(hint)));
    }

    /**
     * Resolves a hint and reads its Markdown tooltip.
     *
     * @param client initialized client
     * @param hint raw hint
     * @return text of the tooltip
     */
    @NotNull
    private static String tooltip(@NotNull final LspTestClient client, @NotNull final JsonObject hint) {
        final JsonObject result = (JsonObject) client.request("inlayHint/resolve", hint);
        return result.require("tooltip") instanceof JsonObject markup
                ? Json.write(markup.require("value")).replace("\"", "") : "";
    }

    /**
     * Sends new settings.
     *
     * @param client initialized client
     * @param hints value of the setting that switches the hints
     */
    private static void settings(@NotNull final LspTestClient client, @NotNull final String hints) {
        client.notify("workspace/didChangeConfiguration", JsonObject.builder()
                .put("settings", JsonObject.builder()
                        .put("tiny", JsonObject.builder().put("hints", hints).build()).build())
                .build());
    }

    /**
     * Counts the tooltips asked from {@link WordHints}.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Counting implements InlayHintProvider {

        /**
         * Provider that answers.
         */
        @NotNull
        private final InlayHintProvider words = new WordHints();

        /**
         * Number of asked tooltips.
         */
        @NotNull
        private final AtomicInteger resolved = new AtomicInteger();

        /**
         * Answers with the hints of the words.
         *
         * @param context file context
         * @param range visible part
         * @return hints
         */
        @NotNull
        @Override
        public List<InlayHint> hints(@NotNull final FeatureContext context, @NotNull final TextRange range) {
            return this.words.hints(context, range);
        }

        /**
         * Counts and answers.
         *
         * @param context file context
         * @param data data of the hint
         * @return tooltip, or {@code null}
         */
        @Nullable
        @Override
        public Markup resolve(@NotNull final FeatureContext context, @NotNull final String data) {
            this.resolved.incrementAndGet();
            return this.words.resolve(context, data);
        }
    }

    /**
     * Holds a call until its request ends.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Waiting implements InlayHintProvider {

        /**
         * Provider that answers when nothing waits.
         */
        @NotNull
        private final InlayHintProvider words = new WordHints();

        /**
         * Whether the tooltip waits; otherwise the hints do.
         */
        private final boolean inResolve;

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
         * @param inResolve whether the tooltip waits
         */
        private Waiting(final boolean inResolve) {
            this.inResolve = inResolve;
        }

        /**
         * Waits or answers.
         *
         * @param context file context
         * @param range visible part
         * @return hints
         */
        @NotNull
        @Override
        public List<InlayHint> hints(@NotNull final FeatureContext context, @NotNull final TextRange range) {
            this.enter(context, false);
            return this.words.hints(context, range);
        }

        /**
         * Waits or answers.
         *
         * @param context file context
         * @param data data of the hint
         * @return tooltip, or {@code null}
         */
        @Nullable
        @Override
        public Markup resolve(@NotNull final FeatureContext context, @NotNull final String data) {
            this.enter(context, true);
            return this.words.resolve(context, data);
        }

        /**
         * Sends the request that waits and returns once its call does.
         *
         * @param client initialized client with the primary document open
         * @param hint hint to resolve
         * @return the running request
         * @throws InterruptedException if waiting is interrupted
         */
        @NotNull
        private OutgoingRequest send(@NotNull final LspTestClient client, @NotNull final JsonObject hint)
                throws InterruptedException {
            final CountDownLatch latch = new CountDownLatch(1);
            this.entered.set(latch);
            final OutgoingRequest request = this.inResolve ? client.send("inlayHint/resolve", hint)
                    : client.send("textDocument/inlayHint", all(URI));
            assertThat(latch.await(30, TimeUnit.SECONDS)).as("the call started").isTrue();
            return request;
        }

        /**
         * Waits in the chosen call until its request ends.
         *
         * @param context file context
         * @param resolving whether the tooltip is computed
         */
        private void enter(@NotNull final FeatureContext context, final boolean resolving) {
            if (resolving != this.inResolve || !this.active.get()) {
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
