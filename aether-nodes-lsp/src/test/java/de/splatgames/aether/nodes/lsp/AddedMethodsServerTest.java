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
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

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
            assertThat(client.requestRaw("textDocument/completion", JsonObject.empty()).error().code())
                    .isEqualTo(-32601);
            assertThat(client.requestRaw("completionItem/resolve", JsonObject.empty()).error().code())
                    .isEqualTo(-32601);
            assertThat(client.requestRaw("textDocument/signatureHelp", JsonObject.empty()).error().code())
                    .isEqualTo(-32601);
            assertThat(client.shutdownAndExit()).isZero();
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
