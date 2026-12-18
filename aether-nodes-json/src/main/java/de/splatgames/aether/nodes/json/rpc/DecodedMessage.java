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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries either one valid JSON-RPC message or one invalid-message decision.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=invalidMessageReply :
 * final DecodedMessage decoded = JsonRpcMessages.fromJson(
 *         Json.parse("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":42}"));
 * final RpcResponse reply = decoded.reply();
 * return reply == null ? "no reply" : Json.write(JsonRpcMessages.toJson(reply));
 * }
 * <!-- @formatter:on -->
 *
 * <p>An invalid request-shaped value expects an error reply, including when its id is unknown and the response id must
 * be JSON null. An invalid response-shaped value never expects a reply, which prevents two peers from answering errors
 * indefinitely. Consumers send {@link #reply()} when non-null and may trace {@code AN0944} for every invalid value.
 * Instances are immutable and thread-safe.
 *
 * @param message the valid decoded message, or {@code null} for an invalid value
 * @param idIfKnown the id detected before an invalidity, or {@code null}
 * @param error the invalid-request error, or {@code null} for a valid message
 * @param replyExpected whether the invalid value requires an error response
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonRpcMessages#fromJson(de.splatgames.aether.nodes.json.JsonValue)
 */
public record DecodedMessage(@Nullable JsonRpcMessage message,
        @Nullable RequestId idIfKnown,
        @Nullable RpcError error,
        boolean replyExpected) {

    /**
     * Validates the exclusive valid and invalid alternatives.
     *
     * @throws IllegalArgumentException if exactly one of {@code message} and {@code error} is not present, or valid
     *         state retains an id or expects a reply
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DecodedMessage {
        if ((message == null) == (error == null)) {
            throw new IllegalArgumentException("exactly one of message and error must be present");
        }
        if (message != null && (idIfKnown != null || replyExpected)) {
            throw new IllegalArgumentException("a valid message cannot retain an id or expect a reply");
        }
    }

    /**
     * Creates a successful decode result.
     *
     * @param message the valid message
     * @return a new valid result without an error or reply
     * @throws NullPointerException if {@code message} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static DecodedMessage valid(@NotNull final JsonRpcMessage message) {
        return new DecodedMessage(Objects.requireNonNull(message, "message"), null, null, false);
    }

    /**
     * Creates an invalid-message result with the endpoint's reply decision.
     *
     * @param idIfKnown the id decoded before the failure, or {@code null}
     * @param error the protocol error describing the first invalid member
     * @param replyExpected whether the invalid value requires an error response
     * @return a new invalid result
     * @throws NullPointerException if {@code error} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static DecodedMessage invalid(@Nullable final RequestId idIfKnown,
            @NotNull final RpcError error,
            final boolean replyExpected) {
        return new DecodedMessage(null, idIfKnown, Objects.requireNonNull(error, "error"), replyExpected);
    }

    /**
     * Reports whether decoding produced a usable message.
     *
     * @return {@code true} exactly when {@link #message()} is non-null
     */
    @Contract(pure = true)
    public boolean isValid() {
        return this.message != null;
    }

    /**
     * Creates the error response required for an invalid request-shaped value.
     *
     * @return the response with the known id or JSON null id, or {@code null} for a valid message or invalid response
     */
    @Nullable
    @Contract(pure = true)
    public RpcResponse reply() {
        if (!this.replyExpected) {
            return null;
        }
        return RpcResponse.ofError(this.idIfKnown, Objects.requireNonNull(this.error, "error"));
    }
}
