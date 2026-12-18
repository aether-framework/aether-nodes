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

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspClientInfo;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Tests language-server initialization, shutdown and exit end to end.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class LanguageServerLifecycleTest {

    /**
     * Request parameters naming one document URI.
     */
    @NotNull
    private static final JsonObject TEXT_PARAMS = JsonObject.builder().put("uri", "file:///before.tiny").build();

    @Test
    @DisplayName("requests and document notifications before initialize are gated")
    void gatesBeforeInitialize() {
        final LspTestClient client = LspTestClient.start(builder());
        final RpcResponse response = client.requestRaw("test/barrier", JsonObject.empty());
        client.open("file:///before.tiny", "tiny", "ignored");

        assertThat(response.error().code()).isEqualTo(-32002);
        assertThat(response.error().message()).isEqualTo("server not initialized");
        client.initialize(ClientCapabilityPresets.minimal());
        assertThat(client.request("test/text", TEXT_PARAMS)).isSameAs(JsonNull.INSTANCE);

        client.notify("exit", null);
        client.close();
        assertThat(client.exitCode()).isOne();
    }

    @Test
    @DisplayName("initialize result advertises literal core capabilities and customized server info")
    void initializesWithCapabilities() {
        final AtomicReference<InitializeContext> captured = new AtomicReference<>();
        final LanguageServer.Builder server = builder()
                .serverInfo("tiny-ls", "1.0")
                .onInitialize(captured::set)
                .capabilities(value -> {
                    final JsonObject.Builder customized = JsonObject.builder();
                    for (final java.util.Map.Entry<String, de.splatgames.aether.nodes.json.JsonValue> entry
                            : value.members().entrySet()) {
                        customized.put(entry.getKey(), entry.getValue());
                    }
                    return customized.put("experimental", JsonObject.builder().put("x", true).build()).build();
                });
        try (LspTestClient client = LspTestClient.start(server)) {
            final LspInitializeParams params = new LspInitializeParams(
                    null, null, null, "file:///root", ClientCapabilityPresets.minimal(),
                    JsonObject.builder().put("x", true).build(), null, null);

            final JsonObject result = client.initialize(params);

            assertThat(Json.write(result)).isEqualTo("""
                    {"capabilities":{"positionEncoding":"utf-16","textDocumentSync":{"openClose":true,"change":2},\
                    "selectionRangeProvider":true,"workspace":{"workspaceFolders":{"supported":true,\
                    "changeNotifications":true}},\
                    "experimental":{"x":true}},"serverInfo":{"name":"tiny-ls","version":"1.0"}}"""
                    .replace("\\\n", ""));
            assertThat(captured.get().workspaceRoots()).containsExactly("file:///root");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("default initialize result omits server info")
    void omitsAbsentServerInfo() {
        try (LspTestClient client = LspTestClient.start(builder())) {
            final JsonObject result = client.initialize(ClientCapabilityPresets.minimal());

            assertThat(Json.write(result)).isEqualTo("""
                    {"capabilities":{"positionEncoding":"utf-16","textDocumentSync":{"openClose":true,"change":2},\
                    "selectionRangeProvider":true,"workspace":{"workspaceFolders":{"supported":true,\
                    "changeNotifications":true}}}}"""
                    .replace("\\\n", ""));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("invalid initialize leaves the server uninitialized for a later valid request")
    void recoversFromInvalidInitialize() {
        try (LspTestClient client = LspTestClient.start(builder())) {
            final RpcResponse invalid = client.requestRaw("initialize", JsonObject.empty());
            final RpcResponse stillGated = client.requestRaw("test/barrier", JsonObject.empty());

            assertThat(invalid.error().code()).isEqualTo(-32602);
            assertThat(stillGated.error().code()).isEqualTo(-32002);
            client.initialize(ClientCapabilityPresets.minimal());
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a second initialize is rejected and shutdown gates later traffic")
    void gatesAfterInitializationAndShutdown() {
        final LspTestClient client = LspTestClient.start(builder());
        client.initialize(ClientCapabilityPresets.minimal());

        final RpcResponse repeated = client.requestRaw("initialize", JsonObject.empty());
        assertThat(repeated.error().code()).isEqualTo(-32600);
        assertThat(repeated.error().message()).isEqualTo("initialize may only be sent once");
        assertThat(client.request("shutdown", null)).isSameAs(JsonNull.INSTANCE);

        final RpcResponse afterShutdown = client.requestRaw("test/barrier", JsonObject.empty());
        final RpcResponse secondShutdown = client.requestRaw("shutdown", null);
        assertThat(afterShutdown.error().code()).isEqualTo(-32600);
        assertThat(afterShutdown.error().message()).isEqualTo("server is shutting down");
        assertThat(secondShutdown.error().code()).isEqualTo(-32600);

        client.notify("exit", null);
        client.close();
        assertThat(client.exitCode()).isZero();
    }

    @Test
    @DisplayName("unknown methods and disabled heartbeat answering return method not found")
    void rejectsUnknownMethods() {
        try (LspTestClient client = LspTestClient.start(builder())) {
            client.initialize(ClientCapabilityPresets.minimal());

            client.notify("$/foo", JsonObject.empty());
            assertThat(client.requestRaw("$/foo", null).error().code()).isEqualTo(-32601);
            assertThat(client.requestRaw("$/heartbeat", null).error().code()).isEqualTo(-32601);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("initialize hook receives options, identity and workspace-folder roots")
    void suppliesCompleteHookContext() {
        final AtomicReference<InitializeContext> captured = new AtomicReference<>();
        final JsonObject options = JsonObject.builder().put("flag", true).build();
        try (LspTestClient client = LspTestClient.start(builder().onInitialize(captured::set))) {
            client.initialize(new LspInitializeParams(
                    null,
                    new LspClientInfo("editor", "2.0"),
                    null,
                    "file:///fallback",
                    ClientCapabilityPresets.minimal(),
                    options,
                    null,
                    List.of(new LspWorkspaceFolder("file:///a", "a"),
                            new LspWorkspaceFolder("file:///b", "b"))));

            final InitializeContext context = captured.get();
            assertThat(context.initializationOptions()).isEqualTo(options);
            assertThat(context.workspaceRoots()).containsExactly("file:///a", "file:///b");
            assertThat(context.client()).isEqualTo(ClientCapabilities.empty());
            assertThat(context.clientName()).isEqualTo("editor");
            assertThat(context.clientVersion()).isEqualTo("2.0");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("initialize hook falls back to rootUri and otherwise receives no roots")
    void suppliesFallbackAndEmptyRoots() {
        final AtomicReference<InitializeContext> rooted = new AtomicReference<>();
        try (LspTestClient client = LspTestClient.start(builder().onInitialize(rooted::set))) {
            client.initialize(new LspInitializeParams(
                    null, null, null, "file:///root", ClientCapabilityPresets.minimal(), null, null, null));
            assertThat(rooted.get().workspaceRoots()).containsExactly("file:///root");
            assertThat(client.shutdownAndExit()).isZero();
        }

        final AtomicReference<InitializeContext> empty = new AtomicReference<>();
        try (LspTestClient client = LspTestClient.start(builder().onInitialize(empty::set))) {
            client.initialize(ClientCapabilityPresets.minimal());
            assertThat(empty.get().workspaceRoots()).isEmpty();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("hook and capability failures keep initialization unsuccessful")
    void mapsInitializeFailures() {
        try (LspTestClient client = LspTestClient.start(builder().onInitialize(context -> {
            throw new IllegalStateException("hook");
        }))) {
            final RpcResponse response = initializeRaw(client);
            assertThat(response.error().code()).isEqualTo(-32603);
            assertThat(response.error().message()).isEqualTo("request initialize failed");
            assertThat(client.requestRaw("test/barrier", null).error().code()).isEqualTo(-32002);
        }

        try (LspTestClient client = LspTestClient.start(builder().onInitialize(context -> {
            throw new RpcException(-32099, "hook rejected");
        }))) {
            final RpcResponse response = initializeRaw(client);
            assertThat(response.error().code()).isEqualTo(-32099);
            assertThat(response.error().message()).isEqualTo("hook rejected");
        }

        try (LspTestClient client = LspTestClient.start(builder().capabilities(value -> null))) {
            final RpcResponse response = initializeRaw(client);
            assertThat(response.error().code()).isEqualTo(-32603);
            assertThat(response.error().message()).isEqualTo("request initialize failed");
        }
    }

    @Test
    @DisplayName("end of stream and exit without shutdown both select status one")
    void handlesUnorderlyTermination() {
        final LspTestClient endOfStream = LspTestClient.start(builder());
        endOfStream.initialize(ClientCapabilityPresets.minimal());
        endOfStream.close();
        assertThat(endOfStream.exitCode()).isOne();

        final LspTestClient exit = LspTestClient.start(builder());
        exit.initialize(ClientCapabilityPresets.minimal());
        exit.notify("exit", null);
        exit.close();
        assertThat(exit.exitCode()).isOne();
    }

    @Test
    @DisplayName("a second run is rejected after closing the supplied transport")
    void rejectsSecondRun() {
        final LanguageServer server = builder().build();
        final EndTransport first = new EndTransport();
        final EndTransport second = new EndTransport();

        assertThat(server.run(first)).isOne();
        assertThat(first.closed).isTrue();
        assertThatIllegalStateException().isThrownBy(() -> server.run(second))
                .withMessage("the language server has already run");
        assertThat(second.closed).isTrue();
    }

    /**
     * Sends valid initialize parameters without the test client's automatic initialized notification.
     *
     * @param client running client
     * @return initialize response
     */
    @NotNull
    private static RpcResponse initializeRaw(@NotNull final LspTestClient client) {
        final LspInitializeParams params = new LspInitializeParams(
                null, null, null, null, ClientCapabilityPresets.minimal(), null, null, null);
        return client.requestRaw("initialize", LspInitializeParams.CODEC.encode(params));
    }

    /**
     * Creates a server builder with shared test routes.
     *
     * @return fresh builder
     */
    @NotNull
    private static LanguageServer.Builder builder() {
        return TestRoutes.addTo(LanguageServer.builder(LspTestLanguage.features()));
    }

    /**
     * Ends input immediately and records ownership closure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EndTransport implements MessageTransport {
        /**
         * Whether close has run.
         */
        private boolean closed;

        /**
         * Reports immediate end of input.
         *
         * @return always {@code null}
         */
        @Override
        public byte @Nullable [] receive() {
            return null;
        }

        /**
         * Accepts an unused server payload.
         *
         * @param payload non-null payload
         */
        @Override
        public void send(@NotNull final byte @NotNull [] payload) {
            // No peer exists for this end-of-stream transport.
        }

        /**
         * Marks the transport closed.
         */
        @Override
        public void close() throws IOException {
            this.closed = true;
        }
    }
}
