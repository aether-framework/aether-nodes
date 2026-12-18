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

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import de.splatgames.aether.nodes.lsp.internal.ServerSession;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Tests language-server builder validation and registration ownership.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class LanguageServerBuilderTest {

    @Test
    @DisplayName("every required builder argument rejects null")
    void rejectsNullArguments() {
        final LanguageServer.Builder builder = LanguageServer.builder(LspTestLanguage.features());

        assertThatNullPointerException().isThrownBy(() -> LanguageServer.builder(null)).withMessage("features");
        assertThatNullPointerException().isThrownBy(() -> builder.serverInfo(null, null)).withMessage("name");
        assertThatNullPointerException().isThrownBy(() -> builder.fileLoader(null)).withMessage("loader");
        assertThatNullPointerException().isThrownBy(() -> builder.limits(null)).withMessage("limits");
        assertThatNullPointerException().isThrownBy(() -> builder.transportLimits(null))
                .withMessage("transportLimits");
        assertThatNullPointerException().isThrownBy(() -> builder.diagnosticsDebounce(null))
                .withMessage("delay");
        assertThatNullPointerException().isThrownBy(() -> builder.diagnosticSource(null))
                .withMessage("source");
        assertThatNullPointerException().isThrownBy(() -> builder.trace(null)).withMessage("listener");
        assertThatNullPointerException().isThrownBy(() -> builder.onInitialize(null)).withMessage("hook");
        assertThatNullPointerException().isThrownBy(() -> builder.request(
                null, JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> JsonNull.INSTANCE))
                .withMessage("method");
        assertThatNullPointerException().isThrownBy(() -> builder.request(
                "test/null-params", null, JsonCodecs.RAW, (params, context) -> JsonNull.INSTANCE))
                .withMessage("params");
        assertThatNullPointerException().isThrownBy(() -> builder.request(
                "test/null-result", JsonCodecs.RAW, null, (params, context) -> JsonNull.INSTANCE))
                .withMessage("result");
        assertThatNullPointerException().isThrownBy(() -> builder.request(
                "test/null-handler", JsonCodecs.RAW, JsonCodecs.RAW, null))
                .withMessage("handler");
        assertThatNullPointerException().isThrownBy(() -> builder.rawRequest(null,
                request -> RpcWork.result(JsonNull.INSTANCE))).withMessage("method");
        assertThatNullPointerException().isThrownBy(() -> builder.rawRequest("test/null-raw", null))
                .withMessage("handler");
        assertThatNullPointerException().isThrownBy(() -> builder.notification(null, notification -> {
        })).withMessage("method");
        assertThatNullPointerException().isThrownBy(() -> builder.notification("test/null-notification", null))
                .withMessage("handler");
        assertThatNullPointerException().isThrownBy(() -> builder.capabilities(null)).withMessage("customizer");
    }

    @Test
    @DisplayName("concurrency and deadline bounds reject values outside their contracts")
    void validatesBounds() {
        final LanguageServer.Builder builder = LanguageServer.builder(LspTestLanguage.features());

        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.maxConcurrentRequests(0))
                .withMessage("maxConcurrentRequests must be in [1, 1024]: 0");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.maxConcurrentRequests(1_025))
                .withMessage("maxConcurrentRequests must be in [1, 1024]: 1025");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.requestDeadline(Duration.ZERO))
                .withMessage("requestDeadline must be positive: PT0S");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.requestDeadline(Duration.ofNanos(-1)))
                .withMessage("requestDeadline must be positive: PT-0.000000001S");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.diagnosticsDebounce(Duration.ofNanos(-1)))
                .withMessage("diagnosticsDebounce must not be negative: PT-0.000000001S");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.diagnosticSource(" \t"))
                .withMessage("diagnosticSource must not be blank");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.maxDiagnosticsPerDocument(0))
                .withMessage("maxDiagnosticsPerDocument must be in [1, 1000000]: 0");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.maxDiagnosticsPerDocument(1_000_001))
                .withMessage("maxDiagnosticsPerDocument must be in [1, 1000000]: 1000001");
        assertThatCode(() -> builder.maxConcurrentRequests(1)
                .maxConcurrentRequests(1_024)
                .requestDeadline(Duration.ofNanos(1))
                .requestDeadline(null)
                .diagnosticsDebounce(Duration.ZERO)
                .maxDiagnosticsPerDocument(1)
                .maxDiagnosticsPerDocument(1_000_000)
                .mirrorIncludeErrors(false)
                .mirrorIncludeErrors(true)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("every built-in method is reserved for every registration kind")
    void rejectsReservedMethods() {
        final LanguageServer.Builder builder = LanguageServer.builder(LspTestLanguage.features());

        for (final String method : ServerSession.RESERVED_METHODS) {
            final String message = "method " + method + " is handled by the language server";
            assertThatIllegalArgumentException().isThrownBy(() -> builder.request(
                    method, JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> JsonNull.INSTANCE))
                    .withMessage(message);
            assertThatIllegalArgumentException().isThrownBy(() -> builder.rawRequest(
                    method, request -> RpcWork.result(JsonNull.INSTANCE))).withMessage(message);
            assertThatIllegalArgumentException().isThrownBy(() -> builder.notification(method, notification -> {
            })).withMessage(message);
        }
    }

    @Test
    @DisplayName("empty methods and duplicate routes are rejected")
    void rejectsEmptyAndDuplicateMethods() {
        final LanguageServer.Builder builder = LanguageServer.builder(LspTestLanguage.features());

        assertThatIllegalArgumentException().isThrownBy(() -> builder.request(
                "", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> JsonNull.INSTANCE))
                .withMessage("method must not be empty");
        assertThatIllegalArgumentException().isThrownBy(() -> builder.rawRequest(
                "", request -> RpcWork.result(JsonNull.INSTANCE))).withMessage("method must not be empty");
        assertThatIllegalArgumentException().isThrownBy(() -> builder.notification("", notification -> {
        })).withMessage("method must not be empty");

        builder.request("test/typed", JsonCodecs.RAW, JsonCodecs.RAW,
                (params, context) -> JsonNull.INSTANCE);
        assertThatIllegalArgumentException().isThrownBy(() -> builder.request(
                "test/typed", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> JsonNull.INSTANCE))
                .withMessage("request method test/typed is already registered");
        assertThatIllegalArgumentException().isThrownBy(() -> builder.rawRequest(
                "test/typed", request -> RpcWork.result(JsonNull.INSTANCE)))
                .withMessage("request method test/typed is already registered");

        builder.rawRequest("test/raw", request -> RpcWork.result(JsonNull.INSTANCE));
        assertThatIllegalArgumentException().isThrownBy(() -> builder.rawRequest(
                "test/raw", request -> RpcWork.result(JsonNull.INSTANCE)))
                .withMessage("request method test/raw is already registered");
        assertThatIllegalArgumentException().isThrownBy(() -> builder.request(
                "test/raw", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> JsonNull.INSTANCE))
                .withMessage("request method test/raw is already registered");

        builder.notification("test/note", notification -> {
        });
        assertThatIllegalArgumentException().isThrownBy(() -> builder.notification(
                "test/note", notification -> {
                })).withMessage("notification method test/note is already registered");
    }

    @Test
    @DisplayName("build snapshots routes before later reusable-builder changes")
    void snapshotsReusableBuilder() throws Exception {
        final LanguageServer.Builder builder = LanguageServer.builder(LspTestLanguage.features());
        final LanguageServer before = builder.build();
        builder.request("test/late", JsonCodecs.RAW, JsonCodecs.RAW,
                (params, context) -> new JsonString("late"));
        final LanguageServer after = builder.build();

        final RpcResponse absent = exercise(before, "test/late");
        final RpcResponse present = exercise(after, "test/late");
        assertThat(absent.error().code()).isEqualTo(-32601);
        assertThat(present.result()).isEqualTo(new JsonString("late"));
    }

    @Test
    @DisplayName("a failed null registration does not reserve its method")
    void nullRegistrationDoesNotMutateBuilder() {
        final LanguageServer.Builder builder = LanguageServer.builder(LspTestLanguage.features());

        assertThatNullPointerException()
                .isThrownBy(() -> builder.request("test/x", null, JsonCodecs.RAW,
                        (params, context) -> JsonNull.INSTANCE))
                .withMessage("params");
        builder.request("test/x", JsonCodecs.RAW, JsonCodecs.RAW,
                (params, context) -> JsonNull.INSTANCE);
    }

    /**
     * Runs one built server through a complete in-memory session and invokes a target method.
     *
     * @param server immutable built server
     * @param method target request method
     * @return target response
     * @throws Exception if a bounded endpoint operation fails
     */
    @NotNull
    private static RpcResponse exercise(@NotNull final LanguageServer server,
                                        @NotNull final String method) throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final CompletableFuture<Integer> status = new CompletableFuture<>();
        Thread.ofVirtual().start(() -> {
            try {
                status.complete(server.run(pair.left()));
            } catch (final Throwable failure) {
                status.completeExceptionally(failure);
            }
        });
        try (JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right())
                .fallbackRequest(ignored -> RpcWork.result(JsonNull.INSTANCE))
                .fallbackNotification(ignored -> {
                })
                .build()) {
            client.start();
            final LspInitializeParams initialize = new LspInitializeParams(
                    null, null, null, null, ClientCapabilityPresets.minimal(), null, null, null);
            client.request("initialize", LspInitializeParams.CODEC.encode(initialize))
                    .finalResponse().get(60, TimeUnit.SECONDS);
            client.notify("initialized", JsonObject.empty());
            final RpcResponse result = client.request(method, JsonObject.empty())
                    .finalResponse().get(60, TimeUnit.SECONDS);
            client.request("shutdown", null).finalResponse().get(60, TimeUnit.SECONDS);
            client.notify("exit", null);
            assertThat(status.get(60, TimeUnit.SECONDS)).isZero();
            return result;
        }
    }
}
