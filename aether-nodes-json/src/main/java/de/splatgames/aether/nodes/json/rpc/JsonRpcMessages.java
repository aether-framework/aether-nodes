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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Converts immutable JSON-RPC messages to and from JSON values.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=rpcMessageRoundTrip :
 * final RpcRequest request = new RpcRequest(RequestId.of(1), "shutdown", null);
 * final String wire = Json.write(JsonRpcMessages.toJson(request));
 * final DecodedMessage decoded = JsonRpcMessages.fromJson(Json.parse(wire));
 * return wire + " -> " + request.equals(decoded.message());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Wire form</h2>
 * Serialized objects use stable member order: {@code jsonrpc}, then {@code id} where applicable, then the message
 * payload members. Absent parameters and error data are omitted. Embedded immutable JSON values are retained by
 * reference; only the small enclosing objects are allocated.
 *
 * <h2>Invalid messages</h2>
 * Decoding is total for every non-null {@link JsonValue}. It reports the first shape violation as a
 * {@link DecodedMessage} carrying {@code AN0944} text rather than throwing. Batch arrays are deliberately unsupported.
 * Invalid request-shaped values expect an error reply; invalid response-shaped values do not.
 *
 * <h2>Thread safety</h2>
 * Operations are stateless and safe to call concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DecodedMessage
 */
public final class JsonRpcMessages {

    /**
     * Protocol version written to every message object.
     */
    private static final String VERSION = "2.0";

    /**
     * Prevents construction of the stateless codec container.
     */
    private JsonRpcMessages() {
    }

    /**
     * Converts one valid model message to its deterministic JSON object.
     *
     * @param message the immutable message
     * @return a newly allocated outer JSON object containing the message members
     * @throws NullPointerException if {@code message} is {@code null}
     */
    @NotNull
    public static JsonValue toJson(@NotNull final JsonRpcMessage message) {
        Objects.requireNonNull(message, "message");
        return switch (message) {
            case final RpcRequest request -> requestToJson(request);
            case final RpcNotification notification -> notificationToJson(notification);
            case final RpcResponse response -> responseToJson(response);
        };
    }

    /**
     * Classifies one parsed JSON value as a valid message or a structured invalid-message decision.
     *
     * <p>Numeric request ids must use a plain integer lexeme in the signed {@code long} range. Values such as
     * {@code 1.0} and {@code 1e2} are rejected because their exact wire spelling cannot be retained by
     * {@link RequestId.Numeric}. A received JSON null {@code params} member is treated as absent.
     *
     * @param json the parsed JSON value
     * @return a valid message or the first invalidity with its reply decision
     * @throws NullPointerException if {@code json} is {@code null}
     */
    @NotNull
    public static DecodedMessage fromJson(@NotNull final JsonValue json) {
        Objects.requireNonNull(json, "json");
        if (json instanceof JsonArray) {
            return invalid(null, "batch messages are not supported", true);
        }
        if (!(json instanceof JsonObject object)) {
            return invalid(null, "the message is not a JSON object", true);
        }
        if (object.has("method")) {
            return decodeCall(object);
        }
        if (object.has("result") || object.has("error")) {
            return decodeResponse(object);
        }
        return decodeMissingMethod(object);
    }

    /**
     * Encodes one request in protocol member order.
     *
     * @param request the validated request
     * @return the new JSON object
     */
    @NotNull
    private static JsonObject requestToJson(@NotNull final RpcRequest request) {
        final JsonObject.Builder builder = JsonObject.builder()
                .put("jsonrpc", VERSION)
                .put("id", toJson(request.id()))
                .put("method", request.method());
        if (request.params() != null) {
            builder.put("params", request.params());
        }
        return builder.build();
    }

    /**
     * Encodes one notification in protocol member order.
     *
     * @param notification the validated notification
     * @return the new JSON object
     */
    @NotNull
    private static JsonObject notificationToJson(@NotNull final RpcNotification notification) {
        final JsonObject.Builder builder = JsonObject.builder()
                .put("jsonrpc", VERSION)
                .put("method", notification.method());
        if (notification.params() != null) {
            builder.put("params", notification.params());
        }
        return builder.build();
    }

    /**
     * Encodes one result or error response in protocol member order.
     *
     * @param response the validated response
     * @return the new JSON object
     */
    @NotNull
    private static JsonObject responseToJson(@NotNull final RpcResponse response) {
        final JsonObject.Builder builder = JsonObject.builder()
                .put("jsonrpc", VERSION)
                .put("id", response.id() == null ? JsonNull.INSTANCE : toJson(response.id()));
        if (response.error() == null) {
            builder.put("result", Objects.requireNonNull(response.result(), "result"));
        } else {
            builder.put("error", errorToJson(response.error()));
        }
        return builder.build();
    }

    /**
     * Converts one request id to the corresponding JSON scalar while preserving its protocol type.
     *
     * <p>Numeric ids become plain integer numbers and textual ids become strings. The returned value is immutable and
     * may be retained by the caller.
     *
     * @param id the request id to encode
     * @return a JSON number or string representing {@code id}
     * @throws NullPointerException if {@code id} is {@code null}
     * @see #tryRequestId(JsonValue)
     */
    @NotNull
    public static JsonValue toJson(@NotNull final RequestId id) {
        Objects.requireNonNull(id, "id");
        return switch (id) {
            case final RequestId.Numeric numeric -> JsonNumber.of(numeric.value());
            case final RequestId.Text text -> new JsonString(text.value());
        };
    }

    /**
     * Encodes one structured error in stable member order.
     *
     * @param error the non-null error
     * @return a new error object retaining optional data by reference
     */
    @NotNull
    private static JsonObject errorToJson(@NotNull final RpcError error) {
        final JsonObject.Builder builder = JsonObject.builder()
                .put("code", JsonNumber.of(error.code()))
                .put("message", error.message());
        if (error.data() != null) {
            builder.put("data", error.data());
        }
        return builder.build();
    }

    /**
     * Decodes an object with a method member as a request or notification.
     *
     * @param object the candidate object
     * @return the valid call or first invalidity
     */
    @NotNull
    private static DecodedMessage decodeCall(@NotNull final JsonObject object) {
        final boolean hasId = object.has("id");
        final RequestId id;
        if (hasId) {
            id = tryRequestId(object.find("id"));
            if (id == null) {
                return invalid(null, "the id member must be a string or an integer", true);
            }
        } else {
            id = null;
        }
        if (!hasVersion(object)) {
            return invalid(id, "the jsonrpc member must be the string 2.0", true);
        }
        final JsonValue methodValue = object.find("method");
        if (!(methodValue instanceof JsonString method)) {
            return invalid(id, "the method member must be a string", true);
        }
        final JsonValue paramsValue = object.find("params");
        final JsonValue params;
        if (paramsValue == null || paramsValue == JsonNull.INSTANCE) {
            params = null;
        } else if (paramsValue instanceof JsonObject || paramsValue instanceof JsonArray) {
            params = paramsValue;
        } else {
            return invalid(id, "the params member must be an object or an array", true);
        }
        if (hasId) {
            return DecodedMessage.valid(new RpcRequest(Objects.requireNonNull(id, "id"), method.value(), params));
        }
        return DecodedMessage.valid(new RpcNotification(method.value(), params));
    }

    /**
     * Decodes an object with a result or error member as a response without ever requesting a reply.
     *
     * @param object the candidate response object
     * @return the valid response or first invalidity
     */
    @NotNull
    private static DecodedMessage decodeResponse(@NotNull final JsonObject object) {
        if (!object.has("id")) {
            return invalid(null, "the response has no id member", false);
        }
        final JsonValue idValue = object.find("id");
        final RequestId id;
        if (idValue == JsonNull.INSTANCE) {
            id = null;
        } else {
            id = tryRequestId(idValue);
            if (id == null) {
                return invalid(null, "the response id must be a string, an integer or null", false);
            }
        }
        if (!hasVersion(object)) {
            return invalid(id, "the jsonrpc member must be the string 2.0", false);
        }

        final JsonValue errorValue = object.find("error");
        if (errorValue != null && errorValue != JsonNull.INSTANCE) {
            if (!(errorValue instanceof JsonObject errorObject)) {
                return invalid(id, "the error member must be an object", false);
            }
            final JsonValue codeValue = errorObject.find("code");
            final int code;
            if (!(codeValue instanceof JsonNumber codeNumber)) {
                return invalid(id, "the error code must be an integer", false);
            }
            try {
                code = codeNumber.intValueExact();
            } catch (final ArithmeticException exception) {
                return invalid(id, "the error code must be an integer", false);
            }
            final JsonValue messageValue = errorObject.find("message");
            if (!(messageValue instanceof JsonString message)) {
                return invalid(id, "the error message must be a string", false);
            }
            final JsonValue data = errorObject.find("data");
            if (object.has("result")) {
                return invalid(id, "the response has both result and error members", false);
            }
            return DecodedMessage.valid(new RpcResponse(id, null, new RpcError(code, message.value(), data)));
        }

        if (!object.has("result")) {
            return invalid(id, "the response has neither a result nor an error member", false);
        }
        if (id == null) {
            return invalid(null, "a successful response must not have a null id", false);
        }
        return DecodedMessage.valid(new RpcResponse(id, object.find("result"), null));
    }

    /**
     * Decodes enough of an object with no message discriminator to produce a precise request-shaped failure.
     *
     * @param object the candidate object
     * @return an invalid result that expects a reply
     */
    @NotNull
    private static DecodedMessage decodeMissingMethod(@NotNull final JsonObject object) {
        final RequestId id;
        if (object.has("id")) {
            id = tryRequestId(object.find("id"));
            if (id == null) {
                return invalid(null, "the id member must be a string or an integer", true);
            }
        } else {
            id = null;
        }
        if (!hasVersion(object)) {
            return invalid(id, "the jsonrpc member must be the string 2.0", true);
        }
        return invalid(id, "the method member is missing", true);
    }

    /**
     * Tests the exact protocol-version member.
     *
     * @param object the candidate message object
     * @return {@code true} only for a string member equal to {@code 2.0}
     */
    private static boolean hasVersion(@NotNull final JsonObject object) {
        final JsonValue value = object.find("jsonrpc");
        return value instanceof JsonString string && VERSION.equals(string.value());
    }

    /**
     * Attempts to decode a JSON scalar as a request id.
     *
     * <p>Strings are accepted as textual ids. Numbers are accepted only when their wire lexeme is a plain integer of
     * the form {@code -?(0|[1-9][0-9]*)} in the signed {@code long} range. Decimal and exponent spellings, booleans,
     * JSON null, absent values, and out-of-range integers return {@code null}.
     *
     * @param value the candidate value, or {@code null} when no value is present
     * @return the decoded id, or {@code null} when {@code value} is not an accepted request id
     * @see #toJson(RequestId)
     */
    @Nullable
    public static RequestId tryRequestId(@Nullable final JsonValue value) {
        if (value instanceof JsonString string) {
            return RequestId.of(string.value());
        }
        if (!(value instanceof JsonNumber number) || !isPlainInteger(number.lexeme())) {
            return null;
        }
        try {
            return RequestId.of(number.longValueExact());
        } catch (final ArithmeticException exception) {
            return null;
        }
    }

    /**
     * Checks the bounded plain-integer spelling without accepting decimal points or exponents.
     *
     * @param lexeme the validated JSON number spelling
     * @return {@code true} for {@code -?(0|[1-9][0-9]*)} of at most twenty characters
     */
    private static boolean isPlainInteger(@NotNull final String lexeme) {
        final int length = lexeme.length();
        if (length == 0 || length > 20) {
            return false;
        }
        final int firstDigit = lexeme.charAt(0) == '-' ? 1 : 0;
        if (firstDigit == length) {
            return false;
        }
        final char first = lexeme.charAt(firstDigit);
        if (first == '0' && firstDigit + 1 != length) {
            return false;
        }
        if (first < '0' || first > '9') {
            return false;
        }
        for (int index = firstDigit + 1; index < length; index++) {
            final char character = lexeme.charAt(index);
            if (character < '0' || character > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * Builds the stable invalid-request error text from the diagnostic template.
     *
     * @param id the request id decoded before the failure, or {@code null}
     * @param reason the literal first-failure reason
     * @param replyExpected whether the candidate was request-shaped
     * @return a new invalid decode result
     */
    @NotNull
    private static DecodedMessage invalid(@Nullable final RequestId id,
            @NotNull final String reason,
            final boolean replyExpected) {
        final String message = RpcCodes.INVALID_MESSAGE.template()
                .bind(Arg.text("reason", reason))
                .toPlainString();
        return DecodedMessage.invalid(id, RpcError.of(RpcErrorCodes.INVALID_REQUEST, message), replyExpected);
    }
}
