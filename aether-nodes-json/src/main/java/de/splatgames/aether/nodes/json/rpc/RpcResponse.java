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

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents one JSON-RPC result or error response.
 *
 * <p>Exactly one of {@code result} and {@code error} is present. A successful response always has an id and
 * represents a
 * JSON null result with {@link JsonNull#INSTANCE}. An error response may use a Java-null id when the request id was not
 * detectable. Instances are immutable and thread-safe.
 *
 * @param id the echoed request id, or {@code null} only for an error response
 * @param result the result value, including JSON null, or {@code null} for an error response
 * @param error the structured error, or {@code null} for a result response
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RpcRequest
 */
public record RpcResponse(@Nullable RequestId id, @Nullable JsonValue result, @Nullable RpcError error)
        implements JsonRpcMessage {

    /**
     * Validates the exclusive result and error alternatives and the successful response id.
     *
     * @throws IllegalArgumentException if both or neither of {@code result} and {@code error} are present, or a
     *         successful response has a {@code null} id
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RpcResponse {
        if ((result == null) == (error == null)) {
            throw new IllegalArgumentException("exactly one of result and error must be present");
        }
        if (error == null && id == null) {
            throw new IllegalArgumentException("a successful response needs an id");
        }
    }

    /**
     * Creates a successful response, converting Java null to a present JSON null result.
     *
     * @param id the non-null id echoed from the request
     * @param result the result value, or {@code null} to send JSON null
     * @return a new successful response
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static RpcResponse ofResult(@NotNull final RequestId id, @Nullable final JsonValue result) {
        return new RpcResponse(
                Objects.requireNonNull(id, "id"),
                result == null ? JsonNull.INSTANCE : result,
                null);
    }

    /**
     * Creates an error response, retaining a nullable id for failures whose id was not detectable.
     *
     * @param id the detected request id, or {@code null}
     * @param error the structured error
     * @return a new error response
     * @throws NullPointerException if {@code error} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static RpcResponse ofError(@Nullable final RequestId id, @NotNull final RpcError error) {
        return new RpcResponse(id, null, Objects.requireNonNull(error, "error"));
    }

    /**
     * Returns a bounded diagnostic representation of the active response alternative.
     *
     * @return the id and bounded result or error
     */
    @NotNull
    @Override
    public String toString() {
        if (this.error != null) {
            return "RpcResponse[id=" + this.id + ", error=" + this.error + "]";
        }
        return "RpcResponse[id=" + this.id + ", result=" + this.result + "]";
    }
}
