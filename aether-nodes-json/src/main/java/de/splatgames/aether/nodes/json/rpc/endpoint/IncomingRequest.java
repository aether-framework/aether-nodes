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
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.rpc.RequestId;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Exposes one incoming request to its handler and asynchronous task.
 *
 * <p>Absent parameters are represented as {@code null}; typed decoding supplies
 * {@link de.splatgames.aether.nodes.json.JsonNull#INSTANCE} to the codec for that case. A decode failure becomes an
 * {@link RpcException} carrying an invalid-params error, allowing a handler to use typed parameters without manual
 * protocol mapping. The cancellation token observes both peer cancellation and endpoint termination.
 *
 * <p>Views are immutable and thread-safe and remain usable from the task thread while the request is in flight.
 * Application code must not provide implementations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RequestHandler
 */
@ApiStatus.NonExtendable
public interface IncomingRequest {

    /**
     * Returns the peer-assigned request id.
     *
     * @return the numeric or textual id
     */
    @NotNull
    RequestId id();

    /**
     * Returns the exact method name supplied by the peer.
     *
     * @return the request method
     */
    @NotNull
    String method();

    /**
     * Returns the untyped object or array parameters.
     *
     * @return the parameters, or {@code null} when the member was absent or JSON null
     */
    @Nullable
    JsonValue params();

    /**
     * Decodes parameters with an application codec.
     *
     * @param <P> the decoded parameter type
     * @param codec the codec used for decoding
     * @return the non-null value produced by the codec
     * @throws NullPointerException if {@code codec} is {@code null} or returns {@code null}
     * @throws RpcException if the codec reports invalid parameters
     */
    @NotNull
    <P> P params(@NotNull final JsonCodec<P> codec);

    /**
     * Returns the token cancelled by a peer cancel notification or endpoint termination.
     *
     * <p>Cancellation listeners run synchronously on the reader for a peer cancellation and on the thread that begins
     * endpoint termination for local closure. They must not block. Calling {@link JsonRpcEndpoint#close()} reentrantly
     * from a listener invoked by local closure returns without waiting for termination.
     *
     * @return the stable request cancellation token
     */
    @NotNull
    Cancellation cancellation();

    /**
     * Returns the endpoint processing the request.
     *
     * @return the owning endpoint
     */
    @NotNull
    JsonRpcEndpoint endpoint();
}
