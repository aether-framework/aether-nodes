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

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents a JSON-RPC request that expects one response with the same id.
 *
 * <p>The method is retained exactly and may be empty or use the reserved {@code rpc.} prefix. Parameters are absent
 * when
 * {@code null}; a present value must be an object or array. Instances are immutable and thread-safe.
 *
 * @param id the non-null id echoed by the response
 * @param method the exact method name
 * @param params the object or array parameters, or {@code null} when absent
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RpcNotification
 * @see RpcResponse
 */
public record RpcRequest(@NotNull RequestId id, @NotNull String method, @Nullable JsonValue params)
        implements JsonRpcMessage {

    /**
     * Validates the required members and the JSON-RPC parameter shape.
     *
     * @throws NullPointerException if {@code id} or {@code method} is {@code null}
     * @throws IllegalArgumentException if {@code params} is present but is not an object or array
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RpcRequest {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(method, "method");
        if (params != null && !(params instanceof JsonObject) && !(params instanceof JsonArray)) {
            throw new IllegalArgumentException(
                    "params must be an object or an array, but was " + params.getClass().getSimpleName());
        }
    }

    /**
     * Returns a bounded diagnostic representation that distinguishes absent parameters.
     *
     * @return the request id, bounded quoted method, and bounded parameters
     */
    @NotNull
    @Override
    public String toString() {
        return "RpcRequest[id=" + this.id + ", method=" + new JsonString(this.method)
                + ", params=" + (this.params == null ? "absent" : this.params.toString()) + "]";
    }
}
