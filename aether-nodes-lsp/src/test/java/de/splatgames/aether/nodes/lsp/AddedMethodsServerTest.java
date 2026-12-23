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
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.rpc.RpcRequest;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Tests servers that answer a request themselves which became a built-in one after 0.1.0.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class AddedMethodsServerTest {

    @Test
    @DisplayName("own routes and an own capability work as in 0.1.0 when the language has no such feature")
    void ownRoutesAnswer() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.allFeatures())
                .request("textDocument/completion", JsonCodecs.RAW, JsonCodecs.RAW,
                        (params, context) -> new JsonString("own completion"))
                .rawRequest("textDocument/signatureHelp",
                        request -> RpcWork.result(new JsonString("own signatures")))
                .capabilities(built -> with(with(built,
                        "completionProvider", JsonObject.empty()),
                        "signatureHelpProvider", JsonObject.empty()));
        try (LspTestClient client = LspTestClient.start(server)) {
            final JsonObject result = client.initialize(ClientCapabilityPresets.vscodeLike());

            assertThat(Json.write(((JsonObject) result.require("capabilities")).require("completionProvider")))
                    .isEqualTo("{}");
            assertThat(client.request("textDocument/completion", JsonObject.empty()))
                    .isEqualTo(new JsonString("own completion"));
            assertThat(client.request("textDocument/signatureHelp", JsonObject.empty()))
                    .isEqualTo(new JsonString("own signatures"));
            assertThat(client.requestRaw("completionItem/resolve", JsonObject.empty()).error().code())
                    .isEqualTo(-32601);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("without feature and own route the methods stay unknown and unannounced")
    void unknownWithoutFeature() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.allFeatures()))) {
            final JsonObject result = client.initialize(ClientCapabilityPresets.vscodeLike());
            final JsonObject capabilities = (JsonObject) result.require("capabilities");

            assertThat(capabilities.has("completionProvider")).isFalse();
            assertThat(capabilities.has("signatureHelpProvider")).isFalse();
            assertThat(capabilities.has("renameProvider")).isFalse();
            assertThat(capabilities.has("inlayHintProvider")).isFalse();
            assertThat(client.requestRaw("textDocument/completion", JsonObject.empty()).error().code())
                    .isEqualTo(-32601);
            assertThat(client.requestRaw("completionItem/resolve", JsonObject.empty()).error().code())
                    .isEqualTo(-32601);
            assertThat(client.requestRaw("textDocument/signatureHelp", JsonObject.empty()).error().code())
                    .isEqualTo(-32601);
            assertThat(client.requestRaw("textDocument/prepareRename", JsonObject.empty()).error().code())
                    .isEqualTo(-32601);
            assertThat(client.requestRaw("textDocument/rename", JsonObject.empty()).error().code())
                    .isEqualTo(-32601);
            assertThat(client.requestRaw("textDocument/inlayHint", JsonObject.empty()).error().code())
                    .isEqualTo(-32601);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a 0.1.0 server with its own code actions and capability keeps both")
    void ownCodeActionsAnswer() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.allFeatures())
                .request("textDocument/codeAction", JsonCodecs.RAW, JsonCodecs.RAW,
                        (params, context) -> new JsonString("own actions"))
                .capabilities(built -> with(built, "codeActionProvider", JsonBoolean.TRUE));
        try (LspTestClient client = LspTestClient.start(server)) {
            final JsonObject result = client.initialize(ClientCapabilityPresets.vscodeLike());

            assertThat(((JsonObject) result.require("capabilities")).require("codeActionProvider"))
                    .isEqualTo(JsonBoolean.TRUE);
            assertThat(client.request("textDocument/codeAction", JsonObject.empty()))
                    .isEqualTo(new JsonString("own actions"));
            assertThat(client.requestRaw("codeAction/resolve", JsonObject.empty()).error().code())
                    .isEqualTo(-32601);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a 0.1.0 server with its own rename and capability keeps both, and no built-in check comes before it")
    void ownRenameAnswers() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.allFeatures())
                .request("textDocument/rename", JsonCodecs.RAW, JsonCodecs.RAW,
                        (params, context) -> new JsonString("own rename"))
                .capabilities(built -> with(built, "renameProvider", JsonBoolean.TRUE));
        try (LspTestClient client = LspTestClient.start(server)) {
            final JsonObject result = client.initialize(ClientCapabilityPresets.vscodeLike());

            assertThat(((JsonObject) result.require("capabilities")).require("renameProvider"))
                    .isEqualTo(JsonBoolean.TRUE);
            assertThat(client.request("textDocument/rename", JsonObject.empty()))
                    .isEqualTo(new JsonString("own rename"));
            assertThat(client.requestRaw("textDocument/prepareRename", JsonObject.empty()).error().code())
                    .isEqualTo(-32601);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a 0.1.0 server with its own inlay hints and capability keeps both and sends no refresh")
    void ownInlayHintsAnswer() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.allFeatures())
                .request("textDocument/inlayHint", JsonCodecs.RAW, JsonCodecs.RAW,
                        (params, context) -> new JsonString("own hints"))
                .capabilities(built -> with(built, "inlayHintProvider", JsonBoolean.TRUE));
        try (LspTestClient client = LspTestClient.start(server)) {
            final JsonObject result = client.initialize(ClientCapabilityPresets.vscodeLike());

            assertThat(((JsonObject) result.require("capabilities")).require("inlayHintProvider"))
                    .isEqualTo(JsonBoolean.TRUE);
            client.notify("workspace/didChangeConfiguration",
                    JsonObject.builder().put("settings", JsonObject.empty()).build());
            assertThat(client.awaitServerRequest("workspace/foldingRange/refresh").method())
                    .isEqualTo("workspace/foldingRange/refresh");
            assertThat(client.request("textDocument/inlayHint", JsonObject.empty()))
                    .isEqualTo(new JsonString("own hints"));
            assertThat(client.requestRaw("inlayHint/resolve", JsonObject.empty()).error().code())
                    .isEqualTo(-32601);
            assertThat(client.serverRequests()).extracting(RpcRequest::method)
                    .doesNotContain("workspace/inlayHint/refresh");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an own route beside a registered provider is a contradiction the builder rejects")
    void rejectsContradictingRoute() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.codeActionFeatures());
        final LanguageServer.Builder rename = LanguageServer.builder(LspTestLanguage.renameFeatures());
        final LanguageServer.Builder hints = LanguageServer.builder(LspTestLanguage.hintFeatures());

        assertThatIllegalArgumentException().isThrownBy(() -> server.request("textDocument/codeAction",
                JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> params))
                .withMessage("method textDocument/codeAction is handled by the language server");
        for (final String method : List.of("textDocument/prepareRename", "textDocument/rename")) {
            assertThatIllegalArgumentException().isThrownBy(() -> rename.request(method,
                    JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> params))
                    .withMessage("method " + method + " is handled by the language server");
        }
        for (final String method : List.of("textDocument/inlayHint", "inlayHint/resolve")) {
            assertThatIllegalArgumentException().isThrownBy(() -> hints.request(method,
                    JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> params))
                    .withMessage("method " + method + " is handled by the language server");
        }
    }

    /**
     * Copies an object and appends one member, as a capability function of a server does.
     *
     * @param object source object
     * @param name name of the new member
     * @param value value of the new member
     * @return a new object with the member at the end
     */
    @NotNull
    private static JsonObject with(@NotNull final JsonObject object, @NotNull final String name,
                                   @NotNull final JsonValue value) {
        final JsonObject.Builder result = JsonObject.builder();
        for (final Map.Entry<String, JsonValue> member : object.members().entrySet()) {
            result.put(member.getKey(), member.getValue());
        }
        return result.put(name, value).build();
    }
}
