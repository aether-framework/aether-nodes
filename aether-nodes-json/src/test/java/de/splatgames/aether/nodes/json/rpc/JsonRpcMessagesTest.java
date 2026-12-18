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

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic JSON-RPC message conversion and total shape classification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonRpcMessagesTest {

    @Test
    @DisplayName("requests and notifications preserve id type, parameters, and member order")
    void decodesCallsAndWritesStableOrder() {
        final DecodedMessage text = decodeMessage("{\"jsonrpc\":\"2.0\",\"id\":\"7\",\"method\":\"m\"}");
        final DecodedMessage numeric = decodeMessage("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"m\"}");
        final DecodedMessage nullParams = decodeMessage(
                "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"m\",\"params\":null}");
        final DecodedMessage arrayParams = decodeMessage(
                "{\"jsonrpc\":\"2.0\",\"method\":\"m\",\"params\":[]}");
        final RpcRequest request = new RpcRequest(RequestId.of(1), "shutdown", null);
        final RpcNotification notification = new RpcNotification("notify", JsonObject.empty());

        assertAll(
                () -> assertThat(text.message())
                        .isEqualTo(new RpcRequest(RequestId.of("7"), "m", null)),
                () -> assertThat(numeric.message())
                        .isEqualTo(new RpcRequest(RequestId.of(7), "m", null)),
                () -> assertThat(nullParams.message())
                        .isEqualTo(new RpcRequest(RequestId.of(3), "m", null)),
                () -> assertThat(arrayParams.message())
                        .isEqualTo(new RpcNotification("m", JsonArray.empty())),
                () -> assertThat(Json.write(JsonRpcMessages.toJson(request)))
                        .isEqualTo("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"shutdown\"}"),
                () -> assertThat(Json.write(JsonRpcMessages.toJson(notification)))
                        .isEqualTo("{\"jsonrpc\":\"2.0\",\"method\":\"notify\",\"params\":{}}"));
    }

    @Test
    @DisplayName("request ids reject non-plain numbers, null, booleans, and overflow")
    void rejectsInvalidRequestIds() {
        final String[] values = {"7.5", "1.0", "1e2", "null", "true", "9223372036854775808"};
        for (final String value : values) {
            final DecodedMessage decoded = decodeMessage(
                    "{\"jsonrpc\":\"2.0\",\"id\":" + value + ",\"method\":\"m\"}");
            assertInvalid(
                    decoded,
                    null,
                    "the id member must be a string or an integer",
                    true);
        }
        assertAll(
                () -> assertThat(decodeMessage(
                        "{\"jsonrpc\":\"2.0\",\"id\":-9223372036854775808,\"method\":\"m\"}").message())
                        .isEqualTo(new RpcRequest(RequestId.of(Long.MIN_VALUE), "m", null)),
                () -> assertThat(decodeMessage("{\"jsonrpc\":\"2.0\",\"id\":-0,\"method\":\"m\"}").message())
                        .isEqualTo(new RpcRequest(RequestId.of(0), "m", null)));
    }

    @Test
    @DisplayName("arrays and non-object values become replyable invalid requests")
    void rejectsUnsupportedTopLevelShapes() {
        final DecodedMessage emptyBatch = decodeMessage("[]");
        final DecodedMessage batch = decodeMessage("[{\"jsonrpc\":\"2.0\",\"method\":\"a\"}]");
        assertAll(
                () -> assertInvalid(emptyBatch, null, "batch messages are not supported", true),
                () -> assertInvalid(batch, null, "batch messages are not supported", true),
                () -> assertInvalid(decodeMessage("\"x\""), null, "the message is not a JSON object", true),
                () -> assertInvalid(decodeMessage("1"), null, "the message is not a JSON object", true),
                () -> assertInvalid(decodeMessage("null"), null, "the message is not a JSON object", true));
    }

    @Test
    @DisplayName("call validation reports version, method, and parameter failures in order")
    void validatesCallMembersInOrder() {
        assertAll(
                () -> assertInvalid(
                        decodeMessage("{\"method\":\"m\"}"),
                        null,
                        "the jsonrpc member must be the string 2.0",
                        true),
                () -> assertInvalid(
                        decodeMessage("{\"jsonrpc\":\"1.0\",\"id\":3,\"method\":\"m\"}"),
                        RequestId.of(3),
                        "the jsonrpc member must be the string 2.0",
                        true),
                () -> assertInvalid(
                        decodeMessage("{\"jsonrpc\":2.0,\"method\":\"m\"}"),
                        null,
                        "the jsonrpc member must be the string 2.0",
                        true),
                () -> assertInvalid(
                        decodeMessage("{\"jsonrpc\":\"2.0\",\"method\":1,\"params\":\"bar\"}"),
                        null,
                        "the method member must be a string",
                        true),
                () -> assertInvalid(
                        decodeMessage("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"m\",\"params\":5}"),
                        RequestId.of(3),
                        "the params member must be an object or an array",
                        true));
    }

    @Test
    @DisplayName("successful and failed responses retain null distinctions and stable member order")
    void decodesAndWritesResponses() {
        final DecodedMessage resultResponse = decodeMessage(
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":null}");
        final DecodedMessage error = decodeMessage(
                "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32700,\"message\":\"x\"}}");
        final DecodedMessage errorNullData = decodeMessage(
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"error\":{\"code\":1,\"message\":\"x\",\"data\":null}}");
        final DecodedMessage errorAbsentData = decodeMessage(
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"error\":{\"code\":1,\"message\":\"x\"}}");
        final RpcResponse response = RpcResponse.ofResult(RequestId.of("a"), JsonNull.INSTANCE);
        final RpcResponse failure = RpcResponse.ofError(null, new RpcError(-32600, "bad", JsonNull.INSTANCE));

        assertAll(
                () -> assertThat(resultResponse.message())
                        .isEqualTo(RpcResponse.ofResult(RequestId.of(1), JsonNull.INSTANCE)),
                () -> assertThat(error.message())
                        .isEqualTo(RpcResponse.ofError(null, RpcError.of(-32700, "x"))),
                () -> assertThat(((RpcResponse) errorNullData.message()).error().data())
                        .isSameAs(JsonNull.INSTANCE),
                () -> assertThat(((RpcResponse) errorAbsentData.message()).error().data()).isNull(),
                () -> assertThat(Json.write(JsonRpcMessages.toJson(response)))
                        .isEqualTo("{\"jsonrpc\":\"2.0\",\"id\":\"a\",\"result\":null}"),
                () -> assertThat(Json.write(JsonRpcMessages.toJson(failure)))
                        .isEqualTo("{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32600,"
                                + "\"message\":\"bad\",\"data\":null}}"));
    }

    @Test
    @DisplayName("invalid responses never request a reply")
    void invalidResponsesNeverRequestReply() {
        assertAll(
                () -> assertInvalid(
                        decodeMessage("{\"jsonrpc\":\"2.0\",\"result\":1}"),
                        null,
                        "the response has no id member",
                        false),
                () -> assertInvalid(
                        decodeMessage("{\"jsonrpc\":\"2.0\",\"id\":[],\"result\":1}"),
                        null,
                        "the response id must be a string, an integer or null",
                        false),
                () -> assertInvalid(
                        decodeMessage("{\"jsonrpc\":\"2.0\",\"id\":null,\"result\":1}"),
                        null,
                        "a successful response must not have a null id",
                        false),
                () -> assertInvalid(
                        decodeMessage("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":1,"
                                + "\"error\":{\"code\":1,\"message\":\"x\"}}"),
                        RequestId.of(1),
                        "the response has both result and error members",
                        false),
                () -> assertThat(decodeMessage(
                        "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":2,\"error\":null}").message())
                        .isEqualTo(RpcResponse.ofResult(RequestId.of(1), JsonNumber.of(2))));
    }

    @Test
    @DisplayName("response error objects validate their code and message")
    void validatesResponseErrorObjects() {
        assertAll(
                () -> assertInvalid(
                        decodeMessage("{\"jsonrpc\":\"2.0\",\"id\":1,\"error\":1}"),
                        RequestId.of(1),
                        "the error member must be an object",
                        false),
                () -> assertInvalid(
                        decodeMessage("{\"jsonrpc\":\"2.0\",\"id\":1,\"error\":{\"code\":1.5,"
                                + "\"message\":\"x\"}}"),
                        RequestId.of(1),
                        "the error code must be an integer",
                        false),
                () -> assertInvalid(
                        decodeMessage("{\"jsonrpc\":\"2.0\",\"id\":1,\"error\":{\"code\":2147483648,"
                                + "\"message\":\"x\"}}"),
                        RequestId.of(1),
                        "the error code must be an integer",
                        false),
                () -> assertInvalid(
                        decodeMessage("{\"jsonrpc\":\"2.0\",\"id\":1,\"error\":{\"code\":1,\"message\":2}}"),
                        RequestId.of(1),
                        "the error message must be a string",
                        false),
                () -> assertInvalid(
                        decodeMessage("{\"jsonrpc\":\"2.0\",\"id\":1,\"error\":null}"),
                        RequestId.of(1),
                        "the response has neither a result nor an error member",
                        false));
    }

    @Test
    @DisplayName("objects without a message discriminator retain a valid id in their reply")
    void handlesMissingMethod() {
        assertInvalid(
                decodeMessage("{\"jsonrpc\":\"2.0\",\"id\":4}"),
                RequestId.of(4),
                "the method member is missing",
                true);
    }

    @Test
    @DisplayName("unknown members do not affect any message kind")
    void ignoresUnknownMembers() {
        assertAll(
                () -> assertThat(decodeMessage(
                        "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"m\",\"extra\":1}").message())
                        .isEqualTo(new RpcRequest(RequestId.of(1), "m", null)),
                () -> assertThat(decodeMessage(
                        "{\"jsonrpc\":\"2.0\",\"method\":\"m\",\"extra\":1}").message())
                        .isEqualTo(new RpcNotification("m", null)),
                () -> assertThat(decodeMessage(
                        "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":2,\"extra\":1}").message())
                        .isEqualTo(RpcResponse.ofResult(RequestId.of(1), JsonNumber.of(2))));
    }

    @Test
    @DisplayName("every valid message round-trips through its deterministic JSON form")
    void validMessagesRoundTrip() {
        final RpcError error = new RpcError(3, "bad", JsonObject.empty());
        final JsonRpcMessage[] messages = {
            new RpcRequest(RequestId.of(1), "m", JsonObject.empty()),
            new RpcNotification("n", JsonArray.empty()),
            RpcResponse.ofResult(RequestId.of("x"), JsonNull.INSTANCE),
            RpcResponse.ofError(null, error)
        };
        for (final JsonRpcMessage message : messages) {
            assertThat(JsonRpcMessages.fromJson(JsonRpcMessages.toJson(message)))
                    .isEqualTo(DecodedMessage.valid(message));
        }
    }

    @Test
    @DisplayName("request id helpers preserve protocol types and reject non-plain values")
    void convertsRequestIds() {
        assertAll(
                () -> assertThat(JsonRpcMessages.toJson(RequestId.of(7))).isEqualTo(JsonNumber.of(7)),
                () -> assertThat(JsonRpcMessages.toJson(RequestId.of("7"))).isEqualTo(new JsonString("7")),
                () -> assertThat(JsonRpcMessages.tryRequestId(Json.parse("7"))).isEqualTo(RequestId.of(7)),
                () -> assertThat(JsonRpcMessages.tryRequestId(Json.parse("\"7\""))).isEqualTo(RequestId.of("7")),
                () -> assertThat(JsonRpcMessages.tryRequestId(Json.parse("-0"))).isEqualTo(RequestId.of(0)),
                () -> assertThat(JsonRpcMessages.tryRequestId(Json.parse("-9223372036854775808")))
                        .isEqualTo(RequestId.of(Long.MIN_VALUE)),
                () -> assertThat(JsonRpcMessages.tryRequestId(Json.parse("7.0"))).isNull(),
                () -> assertThat(JsonRpcMessages.tryRequestId(Json.parse("1e2"))).isNull(),
                () -> assertThat(JsonRpcMessages.tryRequestId(Json.parse("true"))).isNull(),
                () -> assertThat(JsonRpcMessages.tryRequestId(null)).isNull(),
                () -> assertThat(JsonRpcMessages.tryRequestId(JsonNull.INSTANCE)).isNull(),
                () -> assertThat(JsonRpcMessages.tryRequestId(Json.parse("9223372036854775808"))).isNull());
    }

    @Test
    @DisplayName("message conversion rejects null arguments")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatThrownBy(() -> JsonRpcMessages.toJson((JsonRpcMessage) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("message"),
                () -> assertThatThrownBy(() -> JsonRpcMessages.toJson((RequestId) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("id"),
                () -> assertThatThrownBy(() -> JsonRpcMessages.fromJson(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("json"));
    }

    /**
     * Parses one literal JSON value and applies the message classifier.
     *
     * @param text the complete JSON text
     * @return the decode result
     */
    @NotNull
    private static DecodedMessage decodeMessage(@NotNull final String text) {
        return JsonRpcMessages.fromJson(Json.parse(text));
    }

    /**
     * Asserts the complete stable invalid-message value, including its exact generated error text.
     *
     * @param decoded the actual result
     * @param id the expected known id, or {@code null}
     * @param reason the literal first-failure reason
     * @param replyExpected the expected endpoint reply decision
     */
    private static void assertInvalid(@NotNull final DecodedMessage decoded,
            @Nullable final RequestId id,
            @NotNull final String reason,
            final boolean replyExpected) {
        final RpcError expectedError = RpcError.of(
                RpcErrorCodes.INVALID_REQUEST,
                "invalid JSON-RPC message: " + reason);
        assertThat(decoded).isEqualTo(DecodedMessage.invalid(id, expectedError, replyExpected));
    }
}
