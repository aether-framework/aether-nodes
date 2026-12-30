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
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.IdeLimits;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests typed request result and failure mapping end to end.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class LanguageServerRequestTest {

    /**
     * Result codec that deliberately fails while encoding.
     */
    @NotNull
    private static final JsonCodec<JsonValue> FAILING_RESULT_CODEC = new JsonCodec<>() {
        @NotNull
        @Override
        public JsonValue encode(@NotNull final JsonValue value) {
            throw new IllegalStateException("encode");
        }

        @NotNull
        @Override
        public JsonValue decode(@NotNull final JsonValue json) {
            return Objects.requireNonNull(json, "json");
        }
    };

    @Test
    @DisplayName("typed parameters and results round-trip and invalid parameters remain InvalidParams")
    void routesTypedRequests() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.features())
                .request("tiny/position", LspPosition.CODEC, LspPosition.CODEC,
                        (params, context) -> params);
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());
            final LspPosition position = new LspPosition(2, 3);

            assertThat(client.request("tiny/position", LspPosition.CODEC.encode(position)))
                    .isEqualTo(LspPosition.CODEC.encode(position));
            final RpcResponse invalid = client.requestRaw("tiny/position", JsonObject.empty());
            assertThat(invalid.error().code()).isEqualTo(-32602);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("typed null results become JSON null")
    void mapsNullResult() {
        try (LspTestClient client = initialized()) {
            assertThat(client.request("test/barrier", JsonObject.empty())).isSameAs(JsonNull.INSTANCE);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("unexpected handler failures become internal error and literal AN0975")
    void mapsUnexpectedFailure() {
        try (LspTestClient client = initialized()) {
            final RpcResponse response = client.requestRaw("tiny/boom", JsonObject.empty());
            final RpcNotification log = client.awaitNotification("window/logMessage");

            assertThat(response.error().code()).isEqualTo(-32603);
            assertThat(response.error().message()).isEqualTo("request tiny/boom failed");
            assertThat(Json.write(log.params())).isEqualTo("{" +
                    "\"type\":1,\"message\":\"internal error[AN0975]: request `tiny/boom` failed: " +
                    "java.lang.IllegalStateException: boom\"}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("handler JSON decoding failures become internal errors and AN0975")
    void mapsHandlerDecodeFailure() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.features())
                .request("tiny/handler-decode", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) ->
                        JsonFields.require(JsonObject.empty(), "setting", JsonCodecs.RAW));
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());

            final RpcResponse response = client.requestRaw("tiny/handler-decode", JsonObject.empty());

            assertThat(response.error().code()).isEqualTo(-32603);
            assertThat(response.error().message()).isEqualTo("request tiny/handler-decode failed");
            assertThat(Json.write(client.awaitNotification("window/logMessage").params())).isEqualTo("{"
                    + "\"type\":1,\"message\":\"internal error[AN0975]: request `tiny/handler-decode` failed: "
                    + "de.splatgames.aether.nodes.json.codec.JsonDecodeException: "
                    + "missing required member at /setting\"}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("client cancellation maps a running typed request to RequestCancelled")
    void mapsClientCancellation() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.features())
                .request("tiny/cancel", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
                    started.countDown();
                    final long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
                    while (System.nanoTime() < limit) {
                        context.cancellation().checkCancelled();
                        Thread.sleep(1);
                    }
                    throw new AssertionError("cancellation was not observed");
                });
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());
            final OutgoingRequest request = client.send("tiny/cancel", JsonObject.empty());
            assertThat(started.await(60, TimeUnit.SECONDS)).isTrue();

            request.cancel();
            final RpcResponse response = request.finalResponse().get(60, TimeUnit.SECONDS);

            assertThat(response.error().code()).isEqualTo(-32800);
            assertThat(response.error().message()).isEqualTo("request cancelled");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("typed request deadlines map to RequestFailed and AN0974")
    void mapsDeadline() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.features())
                .requestDeadline(Duration.ofMillis(50))
                .request("tiny/slow", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
                    final long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
                    while (System.nanoTime() < limit) {
                        context.cancellation().checkCancelled();
                        Thread.sleep(1);
                    }
                    throw new AssertionError("deadline was not observed");
                });
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());

            final RpcResponse response = client.requestRaw("tiny/slow", JsonObject.empty());
            final RpcNotification log = client.awaitNotification("window/logMessage");

            assertThat(response.error().code()).isEqualTo(-32803);
            assertThat(response.error().message())
                    .isEqualTo("request tiny/slow exceeded the deadline of 50ms");
            assertThat(Json.write(log.params())).contains(
                    "warning[AN0974]: request `tiny/slow` exceeded the deadline of 50ms");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("direct query cancellation reasons map to LSP cancellation codes")
    void mapsDirectQueryCancellation() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.features())
                .request("tiny/new-revision", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
                    throw QueryCancelledException.of(CancelReason.NEW_REVISION);
                })
                .request("tiny/closed", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
                    throw QueryCancelledException.of(CancelReason.CLOSED);
                });
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());

            final RpcResponse modified = client.requestRaw("tiny/new-revision", JsonObject.empty());
            final RpcResponse closed = client.requestRaw("tiny/closed", JsonObject.empty());
            assertThat(modified.error().code()).isEqualTo(-32801);
            assertThat(modified.error().message()).isEqualTo("content modified");
            assertThat(closed.error().code()).isEqualTo(-32800);
            assertThat(closed.error().message()).isEqualTo("the language server is shutting down");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("unexplained cancellation and result-codec failure become internal errors")
    void mapsUnexplainedAndCodecFailures() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.features())
                .request("tiny/unexplained", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
                    throw CancelledException.shared();
                })
                .request("tiny/encode", JsonCodecs.RAW, FAILING_RESULT_CODEC,
                        (params, context) -> JsonNull.INSTANCE);
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());

            final RpcResponse unexplained = client.requestRaw("tiny/unexplained", JsonObject.empty());
            final RpcResponse encode = client.requestRaw("tiny/encode", JsonObject.empty());
            assertThat(unexplained.error().code()).isEqualTo(-32603);
            assertThat(encode.error().code()).isEqualTo(-32603);
            assertThat(Json.write(client.awaitNotification("window/logMessage").params()))
                    .contains("internal error[AN0975]: request `tiny/unexplained` failed");
            assertThat(Json.write(client.awaitNotification("window/logMessage").params()))
                    .contains("internal error[AN0975]: request `tiny/encode` failed: " +
                            "java.lang.IllegalStateException: encode");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("raw request query cancellation maps through the session error mapper")
    void mapsRawQueryCancellation() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.features())
                .rawRequest("tiny/raw", request -> {
                    throw QueryCancelledException.of(CancelReason.NEW_REVISION);
                });
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());

            final RpcResponse response = client.requestRaw("tiny/raw", JsonObject.empty());
            assertThat(response.error().code()).isEqualTo(-32801);
            assertThat(response.error().message()).isEqualTo("content modified");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("snapshot computation after an ordered document change maps to ContentModified")
    void mapsSupersededComputation() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final LanguageServer.Builder server = TestRoutes.addTo(LanguageServer.builder(LspTestLanguage.features()))
                .request("tiny/stale", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
                    started.countDown();
                    if (!release.await(60, TimeUnit.SECONDS)) {
                        throw new AssertionError("stale route was not released");
                    }
                    final FileId file = context.fileOf("file:///ws/a.tiny");
                    return new JsonString(context.analysis().text(file, context.cancellation()).asString());
                });
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open("file:///ws/a.tiny", "tiny", "a");
            client.request("test/barrier", JsonObject.empty());
            final OutgoingRequest request = client.send("tiny/stale", JsonObject.empty());
            assertThat(started.await(60, TimeUnit.SECONDS)).isTrue();
            client.change("file:///ws/a.tiny", List.of(new LspContentChange(null, "b")));
            client.request("test/barrier", JsonObject.empty());

            release.countDown();
            final RpcResponse response = request.finalResponse().get(60, TimeUnit.SECONDS);

            assertThat(response.error().code()).isEqualTo(-32801);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("data computed before a revision change remains deliverable")
    void deliversPreviouslyComputedSnapshotData() throws Exception {
        final CountDownLatch computed = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final LanguageServer.Builder server = TestRoutes.addTo(LanguageServer.builder(LspTestLanguage.features()))
                .request("tiny/captured", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
                    final FileId file = context.fileOf("file:///ws/a.tiny");
                    final String text = context.analysis().text(file, context.cancellation()).asString();
                    computed.countDown();
                    if (!release.await(60, TimeUnit.SECONDS)) {
                        throw new AssertionError("captured route was not released");
                    }
                    return new JsonString(text);
                });
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open("file:///ws/a.tiny", "tiny", "a");
            client.request("test/barrier", JsonObject.empty());
            final OutgoingRequest request = client.send("tiny/captured", JsonObject.empty());
            assertThat(computed.await(60, TimeUnit.SECONDS)).isTrue();
            client.change("file:///ws/a.tiny", List.of(new LspContentChange(null, "b")));
            client.request("test/barrier", JsonObject.empty());

            release.countDown();
            final RpcResponse response = request.finalResponse().get(60, TimeUnit.SECONDS);
            assertThat(response.result()).isEqualTo(new JsonString("a"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a handler works with the feature context and the limits of its file")
    void runsActionInFile() {
        final IdeLimits limits = IdeLimits.defaults().withMaxDocumentLength(100);
        final AtomicReference<IdeLimits> seen = new AtomicReference<>();
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.features())
                .limits(limits)
                .request("tiny/in-file", JsonCodecs.RAW, JsonCodecs.STRING, (params, context) ->
                        context.inFile(context.fileOf("file:///ws/a.tiny"), features -> {
                            seen.set(features.limits());
                            return features.syntax().tree().root().firstToken().text()
                                    + " of " + features.path().value();
                        }));
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open("file:///ws/a.tiny", "tiny", "abc + d");

            assertThat(client.request("tiny/in-file", JsonObject.empty()))
                    .isEqualTo(new JsonString("abc of file:///ws/a.tiny"));
            assertThat(seen.get()).isSameAs(limits);

            client.change("file:///ws/a.tiny", List.of(new LspContentChange(null, "a".repeat(101))));
            assertThat(client.request("tiny/in-file", JsonObject.empty())).isSameAs(JsonNull.INSTANCE);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a handler failure is logged with exception classes and frames but without any exception message")
    void logsFailureWithoutMessages() {
        final IllegalStateException failure = new IllegalStateException(
                "marker-7f3a", new IllegalArgumentException("marker-7f3a cause"));
        failure.addSuppressed(new UnsupportedOperationException("marker-7f3a suppressed"));
        final LanguageServer.Builder server = TestRoutes.addTo(LanguageServer.builder(LspTestLanguage.features()))
                .request("tiny/marker", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
                    throw failure;
                });
        final PrintStream original = System.err;
        final ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());

            final RpcResponse response = client.requestRaw("tiny/marker", JsonObject.empty());

            assertThat(response.error().code()).isEqualTo(-32603);
            assertThat(Json.write(client.awaitNotification("window/logMessage").params()))
                    .contains("java.lang.IllegalStateException: marker-7f3a");
            assertThat(client.shutdownAndExit()).isZero();
        } finally {
            System.setErr(original);
        }
        final String log = captured.toString(StandardCharsets.UTF_8);
        assertThat(log)
                .contains("internal error[AN0975]: request `tiny/marker` failed: java.lang.IllegalStateException")
                .contains("\tat ")
                .contains("caused by java.lang.IllegalArgumentException")
                .contains("suppressed java.lang.UnsupportedOperationException")
                .doesNotContain("marker-7f3a");
    }

    @Test
    @DisplayName("a failing action becomes an internal error with AN0975 and the connection stays alive")
    void mapsActionFailure() {
        final LanguageServer.Builder server = TestRoutes.addTo(LanguageServer.builder(LspTestLanguage.features()))
                .request("tiny/in-file-boom", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) ->
                        context.inFile(context.fileOf("file:///ws/a.tiny"), features -> {
                            throw new IllegalStateException("boom");
                        }));
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open("file:///ws/a.tiny", "tiny", "a");

            final RpcResponse response = client.requestRaw("tiny/in-file-boom", JsonObject.empty());

            assertThat(response.error().code()).isEqualTo(-32603);
            assertThat(response.error().message()).isEqualTo("request tiny/in-file-boom failed");
            assertThat(Json.write(client.awaitNotification("window/logMessage").params()))
                    .contains("internal error[AN0975]: request `tiny/in-file-boom` failed: ")
                    .contains("ide.request of file:///ws/a.tiny");
            assertThat(client.request("test/barrier", JsonObject.empty())).isSameAs(JsonNull.INSTANCE);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a client cancellation inside an action maps to RequestCancelled")
    void mapsClientCancellationInAction() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        try (LspTestClient client = LspTestClient.start(pollingServer(started, new CompletableFuture<>()))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open("file:///ws/a.tiny", "tiny", "a");
            final OutgoingRequest request = client.send("tiny/polling", JsonObject.empty());
            assertThat(started.await(60, TimeUnit.SECONDS)).isTrue();

            request.cancel();
            final RpcResponse response = request.finalResponse().get(60, TimeUnit.SECONDS);

            assertThat(response.error().code()).isEqualTo(-32800);
            assertThat(response.error().message()).isEqualTo("request cancelled");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a deadline inside an action maps to RequestFailed and AN0974")
    void mapsDeadlineInAction() {
        final LanguageServer.Builder server = pollingServer(new CountDownLatch(1), new CompletableFuture<>())
                .requestDeadline(Duration.ofMillis(50));
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open("file:///ws/a.tiny", "tiny", "a");

            final RpcResponse response = client.requestRaw("tiny/polling", JsonObject.empty());

            assertThat(response.error().code()).isEqualTo(-32803);
            assertThat(response.error().message())
                    .isEqualTo("request tiny/polling exceeded the deadline of 50ms");
            assertThat(Json.write(client.awaitNotification("window/logMessage").params())).contains(
                    "warning[AN0974]: request `tiny/polling` exceeded the deadline of 50ms");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a document change during an action maps to ContentModified")
    void mapsRevisionInAction() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        try (LspTestClient client = LspTestClient.start(pollingServer(started, new CompletableFuture<>()))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open("file:///ws/a.tiny", "tiny", "a");
            final OutgoingRequest request = client.send("tiny/polling", JsonObject.empty());
            assertThat(started.await(60, TimeUnit.SECONDS)).isTrue();

            client.change("file:///ws/a.tiny", List.of(new LspContentChange(null, "b")));
            final RpcResponse response = request.finalResponse().get(60, TimeUnit.SECONDS);

            assertThat(response.error().code()).isEqualTo(-32801);
            assertThat(response.error().message()).isEqualTo("content modified");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("closing the connection ends a running action by cancellation")
    void endsActionOnClose() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final CompletableFuture<Throwable> ended = new CompletableFuture<>();
        final LspTestClient client = LspTestClient.start(pollingServer(started, ended));
        try (client) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open("file:///ws/a.tiny", "tiny", "a");
            client.send("tiny/polling", JsonObject.empty());
            assertThat(started.await(60, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(ended.get(60, TimeUnit.SECONDS)).isInstanceOfSatisfying(QueryCancelledException.class,
                exception -> assertThat(exception.reason()).isIn(CancelReason.REQUESTED, CancelReason.CLOSED));
    }

    @Test
    @DisplayName("client notifications are dropped and requests fail after endpoint closure")
    void handlesClientChannelAfterClose() {
        final AtomicReference<LspClient> captured = new AtomicReference<>();
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.features())
                .request("tiny/channel", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
                    captured.set(context.clientChannel());
                    return JsonNull.INSTANCE;
                });
        final LspTestClient client = LspTestClient.start(server);
        client.initialize(ClientCapabilityPresets.minimal());
        client.request("tiny/channel", JsonObject.empty());
        final LspClient channel = captured.get();
        client.close();

        assertThatCode(() -> {
            channel.logMessage(MessageType.INFO, "after");
            channel.showMessage(MessageType.WARNING, "after");
            channel.notify("test/after", JsonObject.empty());
        }).doesNotThrowAnyException();
        assertThatThrownBy(() -> channel.request("test/after", JsonObject.empty()).get(60, TimeUnit.SECONDS))
                .hasCauseInstanceOf(IllegalStateException.class)
                .hasRootCauseMessage("the language server is not running");
    }

    /**
     * Configures a server whose {@code tiny/polling} route waits for cancellation inside an action.
     *
     * @param started counted down once the action runs
     * @param ended completed with the exception that ended the action
     * @return configured server builder
     */
    @NotNull
    private static LanguageServer.Builder pollingServer(@NotNull final CountDownLatch started,
                                                        @NotNull final CompletableFuture<Throwable> ended) {
        return LanguageServer.builder(LspTestLanguage.features())
                .request("tiny/polling", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
                    try {
                        return context.inFile(context.fileOf("file:///ws/a.tiny"), features -> {
                            started.countDown();
                            final long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
                            while (System.nanoTime() < limit) {
                                features.cancellation().checkCancelled();
                                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
                            }
                            throw new AssertionError("cancellation was not observed within 30 seconds");
                        });
                    } catch (final Throwable failure) {
                        ended.complete(failure);
                        throw failure;
                    }
                });
    }

    /**
     * Starts one initialized shared-route client.
     *
     * @return open client
     */
    @NotNull
    private static LspTestClient initialized() {
        final LspTestClient client = LspTestClient.start(
                TestRoutes.addTo(LanguageServer.builder(LspTestLanguage.features())));
        client.initialize(ClientCapabilityPresets.minimal());
        return client;
    }
}
