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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.completion.CompletionDetails;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionProvider;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Tests completion and the details of an item through in-memory language-server sessions.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class CompletionServerTest {

    /**
     * Document URI of every session.
     */
    private static final String URI = "file:///ws/a.tiny";

    /**
     * Data member of an item of this server.
     */
    private static final String DATA = "\"data\":{\"an\":1,\"uri\":\"file:///ws/a.tiny\",\"data\":\"alpha\"}";

    @Test
    @DisplayName("a rich client gets separate ranges, tags, Markdown and resolve data")
    void servesVsCodeLikeClient() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.completionFeatures()))) {
            final JsonObject result = client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "tiny", "x\nalpine");

            assertThat(Json.write(((JsonObject) result.require("capabilities")).require("completionProvider")))
                    .isEqualTo("{\"triggerCharacters\":[\"#\",\".\",\"[\"],\"resolveProvider\":true}");
            assertThat(Json.write(client.request("textDocument/completion", at(1, 2, null)))).isEqualTo("{"
                    + "\"isIncomplete\":false,\"items\":[{\"label\":\"alpha\",\"kind\":14,\"detail\":\"word\","
                    + "\"preselect\":true,\"sortText\":\"00000\",\"textEdit\":{\"newText\":\"alpha\","
                    + "\"insert\":{\"start\":{\"line\":1,\"character\":0},\"end\":{\"line\":1,\"character\":2}},"
                    + "\"replace\":{\"start\":{\"line\":1,\"character\":0},\"end\":{\"line\":1,\"character\":6}}},"
                    + DATA + "},{\"label\":\"beta\",\"kind\":25,\"tags\":[1],"
                    + "\"documentation\":{\"kind\":\"markdown\",\"value\":\"**old**\"},\"sortText\":\"00001\","
                    + "\"filterText\":\"b\",\"textEdit\":{\"newText\":\"beta()\","
                    + "\"insert\":{\"start\":{\"line\":1,\"character\":0},\"end\":{\"line\":1,\"character\":2}},"
                    + "\"replace\":{\"start\":{\"line\":1,\"character\":0},\"end\":{\"line\":1,\"character\":6}}}}]}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a minimal client gets one range, no later kinds and plain text")
    void servesMinimalClient() {
        try (LspTestClient client = started(LspTestLanguage.completionFeatures(), "x\nalpine")) {
            final String range = "{\"start\":{\"line\":1,\"character\":0},\"end\":{\"line\":1,\"character\":6}}";

            assertThat(Json.write(client.request("textDocument/completion", at(1, 2, null)))).isEqualTo("{"
                    + "\"isIncomplete\":false,\"items\":[{\"label\":\"alpha\",\"kind\":14,\"detail\":\"word\","
                    + "\"sortText\":\"00000\",\"textEdit\":{\"range\":" + range + ",\"newText\":\"alpha\"},"
                    + DATA + "},{\"label\":\"beta\","
                    + "\"documentation\":{\"kind\":\"plaintext\",\"value\":\"**old**\"},\"sortText\":\"00001\","
                    + "\"filterText\":\"b\",\"textEdit\":{\"range\":" + range + ",\"newText\":\"beta()\"}}]}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a language without trigger characters announces none")
    void leavesOutMissingTriggers() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny").syntax(LspTestLanguage.SYNTAX)
                .completion((context, offset, trigger) -> CompletionList.empty(offset)).build();
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
            final JsonObject result = client.initialize(ClientCapabilityPresets.minimal());

            assertThat(Json.write(((JsonObject) result.require("capabilities")).require("completionProvider")))
                    .isEqualTo("{\"resolveProvider\":true}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            ab|cd,      0, 0, 0
            ab|cd,      0, 3, 2
            ab|cd,      1, 0, 4
            ab|cd,      1, 9, 6
            ab|cd|,     2, 0, 8
            ab|cd,      7, 0, 6
            a😀b,       0, 2, 1
            a😀b,       0, 3, 3
            '',         0, 0, 0
            '',         0, 5, 0
            """)
    @DisplayName("a position inside a line break, a character or beyond the text moves to a valid offset")
    void clampsPosition(@NotNull final String text, final int line, final int character, final int offset) {
        final BlockingQueue<Integer> offsets = new LinkedBlockingQueue<>();
        final LanguageFeatures features = features((context, caret, trigger) -> {
            offsets.add(caret);
            return CompletionList.empty(caret);
        });
        try (LspTestClient client = started(features, text.replace("|", "\r\n"))) {
            assertThat(Json.write(client.request("textDocument/completion", at(line, character, null))))
                    .isEqualTo("{\"isIncomplete\":false,\"items\":[]}");
            assertThat(offsets).containsExactly(offset);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("the provider learns how the request came about, and a broken context is an invocation")
    void passesTrigger() {
        final BlockingQueue<CompletionTrigger> triggers = new LinkedBlockingQueue<>();
        final LanguageFeatures features = features((context, caret, trigger) -> {
            triggers.add(trigger);
            return CompletionList.empty(caret);
        });
        try (LspTestClient client = started(features, "a")) {
            for (final String context : List.of("{\"triggerKind\":1}", "{\"triggerKind\":2,\"triggerCharacter\":\".\"}",
                    "{\"triggerKind\":3}", "{\"triggerKind\":2}", "{\"triggerKind\":99}")) {
                client.request("textDocument/completion", at(0, 0, context));
            }

            assertThat(triggers).containsExactly(CompletionTrigger.invoked(), CompletionTrigger.character('.'),
                    CompletionTrigger.incomplete(), CompletionTrigger.invoked(), CompletionTrigger.invoked());
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an unknown document has no answer")
    void answersNullForUnknownDocument() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.completionFeatures()))) {
            client.initialize(ClientCapabilityPresets.minimal());

            assertThat(client.request("textDocument/completion", at(0, 0, null))).isSameAs(JsonNull.INSTANCE);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a list with a wrong range or a failing provider is an internal error, and the server lives on")
    void survivesBrokenProviders() {
        final AtomicInteger calls = new AtomicInteger();
        final LanguageFeatures features = features((context, caret, trigger) -> switch (calls.getAndIncrement()) {
            case 0 -> CompletionList.of(TextRange.of(0, 99), List.of());
            case 1 -> null;
            case 2 -> throw new IllegalStateException("broken");
            default -> CompletionList.empty(caret);
        });
        try (LspTestClient client = started(features, "a")) {
            for (int call = 0; call < 3; call++) {
                final RpcResponse response = client.requestRaw("textDocument/completion", at(0, 0, null));
                assertThat(response.error().code()).as("call " + call).isEqualTo(-32603);
                assertThat(Json.write(client.awaitNotification("window/logMessage").params()))
                        .contains("ide.completion of file:///ws/a.tiny");
            }
            assertThat(Json.write(client.request("textDocument/completion", at(0, 0, null))))
                    .isEqualTo("{\"isIncomplete\":false,\"items\":[]}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"cancel", "change", "deadline"})
    @DisplayName("a running provider ends when its answer is no longer wanted, and the next request is answered")
    void cancelsRunningProvider(@NotNull final String cause) throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final LanguageServer.Builder server = LanguageServer.builder(
                features(blockingOnce(started, new CountDownLatch(1))));
        if (cause.equals("deadline")) {
            server.requestDeadline(Duration.ofMillis(500));
        }
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "a");
            final OutgoingRequest request = client.send("textDocument/completion", at(0, 0, null));
            assertThat(started.await(30, TimeUnit.SECONDS)).isTrue();
            if (cause.equals("cancel")) {
                request.cancel();
            } else if (cause.equals("change")) {
                client.change(URI, List.of(new LspContentChange(null, "ab")));
            }

            assertThat(request.finalResponse().get(30, TimeUnit.SECONDS).error().code()).isEqualTo(switch (cause) {
                case "cancel" -> -32800;
                case "change" -> -32801;
                default -> -32803;
            });
            assertThat(Json.write(client.request("textDocument/completion", at(0, 0, null))))
                    .isEqualTo("{\"isIncomplete\":false,\"items\":[]}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("closing the server ends a running provider")
    void closeEndsRunningProvider() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch ended = new CountDownLatch(1);
        try (LspTestClient client = started(features(blockingOnce(started, ended)), "a")) {
            client.send("textDocument/completion", at(0, 0, null));
            assertThat(started.await(30, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(ended.await(30, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    @DisplayName("details replace or join the item and leave every other member in its place")
    void resolvesDetails() {
        try (LspTestClient client = started(LspTestLanguage.completionFeatures(), "abc")) {
            assertThat(resolve(client, "{\"label\":\"alpha\",\"detail\":\"word\",\"x-unknown\":[1,null],"
                    + "\"sortText\":\"00000\"," + DATA + ",\"last\":true}"))
                    .isEqualTo("{\"label\":\"alpha\",\"detail\":\"alpha in abc\",\"x-unknown\":[1,null],"
                            + "\"sortText\":\"00000\"," + DATA + ",\"last\":true,"
                            + "\"documentation\":{\"kind\":\"plaintext\",\"value\":\"*alpha*\"}}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a missing part leaves the member of the item as it is")
    void keepsMissingParts() {
        final LanguageFeatures features = features(resolving(CompletionDetails.of().withDetail("new")));
        try (LspTestClient client = started(features, "")) {
            assertThat(resolve(client, "{\"documentation\":\"old\",\"label\":\"a\"," + DATA + '}'))
                    .isEqualTo("{\"documentation\":\"old\",\"label\":\"a\"," + DATA + ",\"detail\":\"new\"}");
            assertThat(client.shutdownAndExit()).isZero();
        }
        try (LspTestClient client = started(features(resolving(null)), "")) {
            assertThat(resolve(client, "{\"label\":\"a\",\"detail\":\"old\"," + DATA + '}'))
                    .isEqualTo("{\"label\":\"a\",\"detail\":\"old\"," + DATA + '}');
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"label\":\"a\"}",
            "{}",
            "{\"label\":\"a\",\"data\":null}",
            "{\"label\":\"a\",\"data\":\"alpha\"}",
            "{\"label\":\"a\",\"data\":{\"an\":2,\"uri\":\"file:///ws/a.tiny\",\"data\":\"alpha\"}}",
            "{\"label\":\"a\",\"data\":{\"an\":1,\"uri\":\"file:///ws/other.tiny\",\"data\":\"alpha\"}}",
            "{\"label\":\"a\",\"data\":{\"an\":1,\"uri\":\"not a uri\",\"data\":\"alpha\"}}",
            "{\"label\":\"a\",\"data\":{\"an\":1,\"uri\":\"file:///ws/a.tiny\",\"data\":7}}"})
    @DisplayName("an item that is complete or not from this server comes back unchanged without asking the provider")
    void leavesForeignItems(@NotNull final String item) {
        final AtomicBoolean called = new AtomicBoolean();
        final LanguageFeatures features = features(new Resolving((context, data) -> {
            called.set(true);
            return CompletionDetails.of().withDetail("wrong");
        }));
        try (LspTestClient client = started(features, "")) {
            assertThat(resolve(client, item)).isEqualTo(item);
            assertThat(called).isFalse();
            assertThat(client.notifications()).noneMatch(message -> message.method().equals("window/logMessage"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("details of a list from before a change are computed in the text of now")
    void resolvesAfterChange() {
        try (LspTestClient client = started(LspTestLanguage.completionFeatures(), "abc")) {
            final JsonObject list = (JsonObject) client.request("textDocument/completion", at(0, 0, null));
            final JsonValue item = ((JsonArray) list.require("items")).get(0);
            client.change(URI, List.of(new LspContentChange(null, "now")));

            assertThat(resolve(client, Json.write(item))).contains("\"detail\":\"alpha in now\"");
            client.close(URI);
            assertThat(resolve(client, Json.write(item))).isEqualTo(Json.write(item));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a change while details are computed is reported as modified content")
    void changeCancelsResolve() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final LanguageFeatures features = features(new Resolving((context, data) -> {
            started.countDown();
            await(context);
            return null;
        }));
        try (LspTestClient client = started(features, "a")) {
            final OutgoingRequest request = client.send("completionItem/resolve", Json.parse('{' + DATA + '}'));
            assertThat(started.await(30, TimeUnit.SECONDS)).isTrue();
            client.change(URI, List.of(new LspContentChange(null, "b")));

            assertThat(request.finalResponse().get(30, TimeUnit.SECONDS).error().code()).isEqualTo(-32801);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("malformed parameters are refused and never end the connection")
    void refusesMalformedParameters() {
        try (LspTestClient client = started(LspTestLanguage.completionFeatures(), "a")) {
            for (final JsonValue params : List.of(JsonObject.empty(), Json.parse("[]"),
                    Json.parse("{\"textDocument\":{\"uri\":\"file:///ws/a.tiny\"},\"position\":{\"line\":-1}}"),
                    at(0, 0, "7"), at(0, 0, "{\"triggerKind\":\"x\"}"))) {
                assertThat(client.requestRaw("textDocument/completion", params).error().code())
                        .as(Json.write(params)).isEqualTo(-32602);
            }
            assertThat(client.requestRaw("completionItem/resolve", Json.parse("[]")).error().code())
                    .isEqualTo(-32602);
            assertThat(client.request("textDocument/completion", at(0, 0, null))).isInstanceOf(JsonObject.class);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an own route next to a completion provider is refused at once")
    void refusesOwnRoute() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.completionFeatures());
        for (final String method : List.of("textDocument/completion", "completionItem/resolve")) {
            assertThatIllegalArgumentException().isThrownBy(() -> server.rawRequest(method, request -> null))
                    .withMessageContaining(method);
        }
    }

    /**
     * Builds the parameters of a completion request.
     *
     * @param line zero-based line
     * @param character UTF-16 character
     * @param context context as JSON text, or {@code null} for none
     * @return request parameters
     */
    @NotNull
    private static JsonValue at(final int line, final int character, @Nullable final String context) {
        return Json.parse("{\"textDocument\":{\"uri\":\"" + URI + "\"},\"position\":{\"line\":" + line
                + ",\"character\":" + character + '}' + (context == null ? "" : ",\"context\":" + context) + '}');
    }

    /**
     * Resolves an item.
     *
     * @param client connected client
     * @param item item as JSON text
     * @return the resolved item as JSON text
     */
    @NotNull
    private static String resolve(@NotNull final LspTestClient client, @NotNull final String item) {
        return Json.write(client.request("completionItem/resolve", Json.parse(item)));
    }

    /**
     * Starts a session of a minimal client with one open document.
     *
     * @param features language features
     * @param text document text
     * @return the connected client
     */
    @NotNull
    private static LspTestClient started(@NotNull final LanguageFeatures features, @NotNull final String text) {
        final LspTestClient client = LspTestClient.start(LanguageServer.builder(features));
        client.initialize(ClientCapabilityPresets.minimal());
        client.open(URI, "tiny", text);
        return client;
    }

    /**
     * Creates a language with one completion provider.
     *
     * @param provider the provider
     * @return language features
     */
    @NotNull
    private static LanguageFeatures features(@NotNull final CompletionProvider provider) {
        return LanguageFeatures.builder("tiny").fileExtensions("tiny").syntax(LspTestLanguage.SYNTAX)
                .completion(provider).build();
    }

    /**
     * Creates a provider with fixed details.
     *
     * @param details details of every item, or {@code null}
     * @return the provider
     */
    @NotNull
    private static CompletionProvider resolving(@Nullable final CompletionDetails details) {
        return new Resolving((context, data) -> details);
    }

    /**
     * Creates a provider whose first call runs until it is cancelled.
     *
     * @param started opened when the first call runs
     * @param ended opened when the first call observed its cancellation
     * @return the provider
     */
    @NotNull
    private static CompletionProvider blockingOnce(@NotNull final CountDownLatch started,
                                                   @NotNull final CountDownLatch ended) {
        final AtomicBoolean first = new AtomicBoolean(true);
        return (context, offset, trigger) -> {
            if (first.getAndSet(false)) {
                started.countDown();
                try {
                    await(context);
                } catch (final CancelledException cancelled) {
                    ended.countDown();
                    throw cancelled;
                }
            }
            return CompletionList.empty(offset);
        };
    }

    /**
     * Runs until the request is cancelled, at most half a minute.
     *
     * @param context active context
     */
    private static void await(@NotNull final FeatureContext context) {
        final long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < limit) {
            context.cancellation().checkCancelled();
            Thread.onSpinWait();
        }
        throw new AssertionError("cancellation was not observed");
    }

    /**
     * Loads the details of one item.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    private interface Resolver {

        /**
         * Loads details.
         *
         * @param context active context
         * @param data item data
         * @return the details, or {@code null}
         */
        @Nullable
        CompletionDetails resolve(@NotNull final FeatureContext context, @NotNull final String data);
    }

    /**
     * Offers nothing and loads details with the given code.
     *
     * @param resolver code that loads details
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Resolving(@NotNull Resolver resolver) implements CompletionProvider {

        /**
         * Offers nothing.
         *
         * @param context active context
         * @param offset caret offset
         * @param trigger trigger of the request
         * @return an empty list
         */
        @NotNull
        @Override
        public CompletionList complete(@NotNull final FeatureContext context, final int offset,
                                       @NotNull final CompletionTrigger trigger) {
            return CompletionList.empty(offset);
        }

        /**
         * Loads details with the given code.
         *
         * @param context active context
         * @param data item data
         * @return the details, or {@code null}
         */
        @Nullable
        @Override
        public CompletionDetails resolve(@NotNull final FeatureContext context, @NotNull final String data) {
            return this.resolver.resolve(context, data);
        }
    }
}
