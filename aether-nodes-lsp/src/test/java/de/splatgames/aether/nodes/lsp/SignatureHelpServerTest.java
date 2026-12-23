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

import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.ide.signature.Signature;
import de.splatgames.aether.nodes.ide.signature.SignatureHelp;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpProvider;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpTrigger;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Tests signature help through in-memory language-server sessions.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class SignatureHelpServerTest {

    /**
     * Document URI of every session.
     */
    private static final String URI = "file:///ws/a.tiny";

    /**
     * Signature whose two parameters have the same text.
     */
    @NotNull
    private static final Signature SAME = Signature.builder()
            .text("same(").parameter("int").text(", ").parameter("int", Markup.markdown("**second**")).text(")")
            .documentation(Markup.markdown("*doc*"))
            .build();

    @Test
    @DisplayName("a rich client gets the place of each parameter, so equal texts stay apart")
    void servesVsCodeLikeClient() {
        final LanguageFeatures features = features(
                (context, offset, trigger) -> SignatureHelp.of(List.of(SAME), 0).withActiveParameter(1));
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
            final JsonObject result = client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "tiny", "same(1, ");

            assertThat(Json.write(((JsonObject) result.require("capabilities")).require("signatureHelpProvider")))
                    .isEqualTo("{\"triggerCharacters\":[\"(\",\",\"],\"retriggerCharacters\":[\")\"]}");
            assertThat(Json.write(client.request("textDocument/signatureHelp", at(null)))).isEqualTo("{"
                    + "\"signatures\":[{\"label\":\"same(int, int)\","
                    + "\"documentation\":{\"kind\":\"markdown\",\"value\":\"*doc*\"},"
                    + "\"parameters\":[{\"label\":[5,8]},{\"label\":[10,13],"
                    + "\"documentation\":{\"kind\":\"markdown\",\"value\":\"**second**\"}}]}],"
                    + "\"activeSignature\":0,\"activeParameter\":1}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a minimal client gets the text of each parameter and plain documentation")
    void servesMinimalClient() {
        try (LspTestClient client = started(features(
                (context, offset, trigger) -> SignatureHelp.of(List.of(SAME), 0).withActiveParameter(1)))) {
            assertThat(Json.write(client.request("textDocument/signatureHelp", at(null)))).isEqualTo("{"
                    + "\"signatures\":[{\"label\":\"same(int, int)\","
                    + "\"documentation\":{\"kind\":\"plaintext\",\"value\":\"*doc*\"},"
                    + "\"parameters\":[{\"label\":\"int\"},{\"label\":\"int\","
                    + "\"documentation\":{\"kind\":\"plaintext\",\"value\":\"**second**\"}}]}],"
                    + "\"activeSignature\":0,\"activeParameter\":1}");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', textBlock = """
            {}                                                    ; 2 ; "activeParameter":2}
            {}                                                    ; 0 ; "activeSignature":0}
            {"noActiveParameterSupport":true}                     ; 2 ; "activeParameter":null}
            {"noActiveParameterSupport":true}                     ; 0 ; "activeParameter":null}
            """)
    @DisplayName("no active parameter is null for a client that knows it, else the number behind the last one")
    void sendsMissingParameter(@NotNull final String support, final int parameters, @NotNull final String end) {
        final Signature signature = parameters == 0 ? Signature.builder().text("f()").build() : SAME;
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features(
                (context, offset, trigger) -> SignatureHelp.of(List.of(signature), 0))))) {
            client.initialize((JsonObject) Json.parse(
                    "{\"textDocument\":{\"signatureHelp\":{\"signatureInformation\":" + support + "}}}"));
            client.open(URI, "tiny", "a");

            assertThat(Json.write(client.request("textDocument/signatureHelp", at(null)))).endsWith(end);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("outside a call and for an unknown document the answer is null")
    void answersNull() {
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(features((context, offset, trigger) -> null)))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());

            assertThat(client.request("textDocument/signatureHelp", at(null))).isSameAs(JsonNull.INSTANCE);
            client.open(URI, "tiny", "a");
            assertThat(client.request("textDocument/signatureHelp", at(null))).isSameAs(JsonNull.INSTANCE);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("the provider learns the trigger and the overload the client shows")
    void passesTrigger() {
        final BlockingQueue<SignatureHelpTrigger> triggers = new LinkedBlockingQueue<>();
        try (LspTestClient client = started(features((context, offset, trigger) -> {
            triggers.add(trigger);
            return null;
        }))) {
            final String shown = ",\"activeSignatureHelp\":{\"signatures\":[{\"label\":\"f(a)\"},{\"label\":\"f(b)\"}]";
            for (final String context : List.of(
                    "{\"triggerKind\":1,\"isRetrigger\":false}",
                    "{\"triggerKind\":2,\"triggerCharacter\":\"(\",\"isRetrigger\":false}",
                    "{\"triggerKind\":3,\"isRetrigger\":true" + shown + ",\"activeSignature\":1}}",
                    "{\"triggerKind\":3,\"isRetrigger\":true" + shown + "}}",
                    "{\"triggerKind\":2,\"triggerCharacter\":\"ab\",\"isRetrigger\":true}",
                    "{\"triggerKind\":77}")) {
                client.request("textDocument/signatureHelp", at(context));
            }

            assertThat(triggers).containsExactly(
                    SignatureHelpTrigger.invoked(),
                    SignatureHelpTrigger.character('('),
                    SignatureHelpTrigger.contentChange().withRetrigger(true).withActiveSignature("f(b)"),
                    SignatureHelpTrigger.contentChange().withRetrigger(true).withActiveSignature("f(a)"),
                    SignatureHelpTrigger.invoked().withRetrigger(true),
                    SignatureHelpTrigger.invoked());
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "7", "{}", "{\"signatures\":7}", "{\"signatures\":[]}",
            "{\"signatures\":[],\"activeSignature\":0}", "{\"signatures\":[7]}", "{\"signatures\":[{}]}",
            "{\"signatures\":[{\"label\":1}]}", "{\"signatures\":[{\"label\":\"f\"}],\"activeSignature\":1}",
            "{\"signatures\":[{\"label\":\"f\"}],\"activeSignature\":-1}",
            "{\"signatures\":[{\"label\":\"f\"}],\"activeSignature\":\"0\"}"})
    @DisplayName("malformed help from the client means that no overload is known")
    void ignoresMalformedActiveHelp(@NotNull final String shown) {
        final BlockingQueue<SignatureHelpTrigger> triggers = new LinkedBlockingQueue<>();
        try (LspTestClient client = started(features((context, offset, trigger) -> {
            triggers.add(trigger);
            return null;
        }))) {
            assertThat(client.request("textDocument/signatureHelp",
                    at("{\"triggerKind\":3,\"isRetrigger\":true,\"activeSignatureHelp\":" + shown + '}')))
                    .isSameAs(JsonNull.INSTANCE);
            assertThat(triggers).containsExactly(SignatureHelpTrigger.contentChange().withRetrigger(true));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a cancelled request and malformed parameters are errors, and the next request is answered")
    void survivesCancellationAndGarbage() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        try (LspTestClient client = started(features((context, offset, trigger) -> {
            if (started.getCount() == 0) {
                return null;
            }
            started.countDown();
            final long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
            while (System.nanoTime() < limit) {
                context.cancellation().checkCancelled();
                Thread.onSpinWait();
            }
            throw new AssertionError("cancellation was not observed");
        }))) {
            final OutgoingRequest request = client.send("textDocument/signatureHelp", at(null));
            assertThat(started.await(30, TimeUnit.SECONDS)).isTrue();
            request.cancel();

            assertThat(request.finalResponse().get(30, TimeUnit.SECONDS).error().code()).isEqualTo(-32800);
            assertThat(client.requestRaw("textDocument/signatureHelp", JsonObject.empty()).error().code())
                    .isEqualTo(-32602);
            assertThat(client.requestRaw("textDocument/signatureHelp", at("{}")).error().code()).isEqualTo(-32602);
            assertThat(client.request("textDocument/signatureHelp", at(null))).isSameAs(JsonNull.INSTANCE);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an own route next to a signature help provider is refused at once")
    void refusesOwnRoute() {
        final LanguageServer.Builder server =
                LanguageServer.builder(features((context, offset, trigger) -> null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> server.rawRequest("textDocument/signatureHelp", request -> null))
                .withMessage("method textDocument/signatureHelp is handled by the language server");
    }

    /**
     * Builds the parameters of a request at the start of the document.
     *
     * @param context context as JSON text, or {@code null} for none
     * @return request parameters
     */
    @NotNull
    private static JsonValue at(@Nullable final String context) {
        return Json.parse("{\"textDocument\":{\"uri\":\"" + URI + "\"},\"position\":{\"line\":0,\"character\":0}"
                + (context == null ? "" : ",\"context\":" + context) + '}');
    }

    /**
     * Creates a language with one signature help provider.
     *
     * @param provider the provider
     * @return language features
     */
    @NotNull
    private static LanguageFeatures features(@NotNull final SignatureHelpProvider provider) {
        return LanguageFeatures.builder("tiny").fileExtensions("tiny").syntax(LspTestLanguage.SYNTAX)
                .signatureHelp(provider, Set.of(',', '('), Set.of(')')).build();
    }

    /**
     * Starts a session of a minimal client with one open document.
     *
     * @param features language features
     * @return the connected client
     */
    @NotNull
    private static LspTestClient started(@NotNull final LanguageFeatures features) {
        final LspTestClient client = LspTestClient.start(LanguageServer.builder(features));
        client.initialize(ClientCapabilityPresets.minimal());
        client.open(URI, "tiny", "a");
        return client;
    }
}
