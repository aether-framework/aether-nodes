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

package de.splatgames.aether.nodes.json.rpc;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonParseResult;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes total JSON-RPC message classification and model round trips.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonRpcMessagesFuzzTest {

    @FuzzTest
    @DisplayName("every parsed JSON value decodes totally and valid messages round-trip")
    void decodeIsTotal(@NotNull final byte @NotNull [] data) {
        final JsonParseResult parsed = Json.readUtf8(data);
        final JsonValue value = parsed.value();
        if (value == null) {
            return;
        }

        final DecodedMessage decoded = JsonRpcMessages.fromJson(value);
        assertThat(decoded.message() == null).isEqualTo(decoded.error() != null);
        if (decoded.isValid()) {
            final JsonRpcMessage message = decoded.message();
            assertThat(message).isNotNull();
            assertThat(JsonRpcMessages.fromJson(JsonRpcMessages.toJson(message)))
                    .isEqualTo(DecodedMessage.valid(message));
        }
        assertSeedShape(new String(data, StandardCharsets.UTF_8), decoded);
    }

    /**
     * Proves that named corpus values reach the intended message classification rather than only replaying as bytes.
     *
     * @param text the decoded seed text or arbitrary fuzz text
     * @param decoded the classifier result
     */
    private static void assertSeedShape(@NotNull final String text,
            @NotNull final DecodedMessage decoded) {
        switch (text) {
            case "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"m\"}" ->
                    assertThat(decoded.message()).isInstanceOf(RpcRequest.class);
            case "{\"jsonrpc\":\"2.0\",\"method\":\"n\"}" ->
                    assertThat(decoded.message()).isInstanceOf(RpcNotification.class);
            case "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":null}" ->
                    assertThat(decoded.message()).isInstanceOf(RpcResponse.class);
            case "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32700,\"message\":\"x\"}}" ->
                    assertThat(decoded.message()).isInstanceOf(RpcResponse.class);
            case "[]" -> assertAll(
                    () -> assertThat(decoded.isValid()).isFalse(),
                    () -> assertThat(decoded.replyExpected()).isTrue());
            case "{\"jsonrpc\":\"2.0\",\"id\":1.0,\"method\":\"m\"}",
                    "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"m\",\"params\":1}" ->
                    assertThat(decoded.isValid()).isFalse();
            default -> {
                // Arbitrary fuzz inputs have no prescribed shape beyond the invariants above.
            }
        }
    }
}
