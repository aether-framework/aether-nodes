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
package de.splatgames.aether.nodes.lsp.testing;

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.lsp.LanguageServer;
import de.splatgames.aether.nodes.lsp.LspTestLanguage;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests in-memory client timeout, recording, closure and lifecycle behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class LspTestClientTest {

    @Test
    @DisplayName("notification waits fail with bounded literal timeout text")
    void boundsNotificationWait() {
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.features()), Duration.ofMillis(100))) {
            assertThatThrownBy(() -> client.awaitNotification("test/missing"))
                    .isInstanceOf(AssertionError.class)
                    .hasMessage("no test/missing notification within 100ms");
        }
    }

    @Test
    @DisplayName("request errors use literal method, code and message text")
    void describesRequestErrors() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.features()))) {
            client.initialize(ClientCapabilityPresets.minimal());

            assertThatThrownBy(() -> client.request("test/missing", JsonObject.empty()))
                    .isInstanceOf(AssertionError.class)
                    .hasMessage("request test/missing failed with -32601: method not found: \"test/missing\"");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("shutdown and exit publish status zero and close remains idempotent")
    void shutsDownAndClosesIdempotently() {
        final LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.features()));
        client.initialize(ClientCapabilityPresets.minimal());

        assertThat(client.shutdownAndExit()).isZero();
        assertThat(client.exitCode()).isZero();
        client.close();
        client.close();
        assertThatIllegalStateException()
                .isThrownBy(() -> client.notify("x", null))
                .withMessage("the LSP test client is closed");
    }

    @Test
    @DisplayName("close preserves a queued exit after an independently sent shutdown")
    void preservesQueuedExitOnClose() {
        final LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.features()));
        client.initialize(ClientCapabilityPresets.minimal());
        assertThat(client.request("shutdown", null)).isSameAs(JsonNull.INSTANCE);
        client.notify("exit", null);

        client.close();

        assertThat(client.exitCode()).isZero();
    }

    @Test
    @DisplayName("close without shutdown records status one")
    void closesWithoutShutdown() {
        final LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.features()));
        client.initialize(ClientCapabilityPresets.minimal());

        client.close();

        assertThat(client.exitCode()).isOne();
    }

    @Test
    @DisplayName("diagnostic waits filter by URI and notification history retains wire order")
    void recordsAndFiltersNotifications() {
        try (LspTestClient client = LspTestClient.start(messageServer())) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.request("test/messages", JsonObject.empty());

            assertThat(client.awaitDiagnostics("file:///two.tiny").version()).isEqualTo(2);
            assertThat(client.awaitDiagnostics("file:///one.tiny").version()).isEqualTo(1);
            assertThat(client.notifications()).extracting(notification -> notification.method())
                    .containsSequence("test/one", "textDocument/publishDiagnostics",
                            "test/two", "textDocument/publishDiagnostics");
            assertThat(client.notifications()).isUnmodifiable();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("startup replaces a caller diagnostics delay with zero")
    void forcesZeroDiagnosticsDebounce() {
        final LanguageServer.Builder builder = LanguageServer.builder(LspTestLanguage.features())
                .diagnosticsDebounce(Duration.ofHours(1));
        try (LspTestClient client = LspTestClient.start(builder)) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open("file:///delayed.tiny", "tiny", "!");

            assertThat(client.awaitDiagnostics("file:///delayed.tiny").diagnostics()).isNotEmpty();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("server requests are recorded before their automatic null response")
    void recordsServerRequests() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.features()))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());

            assertThat(client.awaitServerRequest("client/registerCapability").method())
                    .isEqualTo("client/registerCapability");
            assertThat(client.serverRequests()).hasSize(1).isUnmodifiable();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Creates a server route that emits two diagnostics among ordered custom notifications.
     *
     * @return configured reusable server builder
     */
    @NotNull
    private static LanguageServer.Builder messageServer() {
        return LanguageServer.builder(LspTestLanguage.features())
                .request("test/messages", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
                    context.clientChannel().notify("test/one", JsonObject.empty());
                    context.clientChannel().notify("textDocument/publishDiagnostics",
                            LspPublishDiagnosticsParams.CODEC.encode(new LspPublishDiagnosticsParams(
                                    "file:///one.tiny", 1, List.of())));
                    context.clientChannel().notify("test/two", JsonObject.empty());
                    context.clientChannel().notify("textDocument/publishDiagnostics",
                            LspPublishDiagnosticsParams.CODEC.encode(new LspPublishDiagnosticsParams(
                                    "file:///two.tiny", 2, List.of())));
                    return JsonNull.INSTANCE;
                });
    }
}
