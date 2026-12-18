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

package de.splatgames.aether.nodes.json.rpc.endpoint;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.rpc.RequestId;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.InflightEntry;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Presents one internal in-flight entry through the non-extendable request API.
 *
 * <p>The view retains only immutable request data, the thread-safe cancellation entry, and its endpoint. Typed decoding
 * translates malformed application parameters to the protocol's invalid-params error at the API boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IncomingRequestView implements IncomingRequest {

    /**
     * Internal request and cancellation state.
     */
    @NotNull
    private final InflightEntry entry;

    /**
     * Endpoint processing the request.
     */
    @NotNull
    private final JsonRpcEndpoint endpoint;

    /**
     * Creates a public request view.
     *
     * @param entry the in-flight request entry
     * @param endpoint the processing endpoint
     * @throws NullPointerException if an argument is {@code null}
     */
    IncomingRequestView(@NotNull final InflightEntry entry,
            @NotNull final JsonRpcEndpoint endpoint) {
        this.entry = Objects.requireNonNull(entry, "entry");
        this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
    }

    /**
     * Returns the peer-assigned id.
     *
     * @return the request id
     */
    @NotNull
    @Override
    public RequestId id() {
        return this.entry.id();
    }

    /**
     * Returns the exact method name.
     *
     * @return the request method
     */
    @NotNull
    @Override
    public String method() {
        return this.entry.method();
    }

    /**
     * Returns the untyped parameters.
     *
     * @return object or array parameters, or {@code null}
     */
    @Nullable
    @Override
    public JsonValue params() {
        return this.entry.params();
    }

    /**
     * Decodes parameters and maps a decode failure to invalid parameters.
     *
     * @param <P> the decoded type
     * @param codec the parameter codec
     * @return the non-null decoded value
     * @throws NullPointerException if {@code codec} is {@code null} or returns {@code null}
     * @throws RpcException if decoding fails
     */
    @NotNull
    @Override
    public <P> P params(@NotNull final JsonCodec<P> codec) {
        Objects.requireNonNull(codec, "codec");
        try {
            final JsonValue value = this.entry.params() == null ? JsonNull.INSTANCE : this.entry.params();
            return Objects.requireNonNull(codec.decode(value), "codec returned null");
        } catch (final JsonDecodeException exception) {
            throw new RpcException(
                    RpcError.of(RpcErrorCodes.INVALID_PARAMS, "invalid params: " + exception.getMessage()),
                    exception);
        }
    }

    /**
     * Returns the request cancellation token.
     *
     * @return the token linked to endpoint termination
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        return this.entry.cancellation();
    }

    /**
     * Returns the processing endpoint.
     *
     * @return the owning endpoint
     */
    @NotNull
    @Override
    public JsonRpcEndpoint endpoint() {
        return this.endpoint;
    }
}
