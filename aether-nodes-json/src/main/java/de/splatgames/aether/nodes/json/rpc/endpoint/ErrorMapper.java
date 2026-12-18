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

import de.splatgames.aether.nodes.json.rpc.RpcError;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Maps an unexpected request failure to an application-specific protocol error.
 *
 * <p>The endpoint consults the mapper after handling {@link de.splatgames.aether.nodes.json.rpc.RpcException} and fatal
 * virtual-machine failures, but before its built-in invalid-params, cancellation, and internal-error mappings.
 * Returning
 * {@code null} selects the built-in mapping. A mapper failure is ignored and also selects that mapping; a
 * {@link VirtualMachineError} terminates the endpoint.
 *
 * <p>Mapping may run on the dispatcher or concurrently on asynchronous work threads. Implementations must be
 * thread-safe and should return promptly.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonRpcEndpoint.Builder#errorMapper(ErrorMapper)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface ErrorMapper {

    /**
     * Maps one unwrapped request failure.
     *
     * @param method the request method
     * @param failure the original failure, with executor wrappers removed
     * @param cancelledByPeer whether a peer cancellation notification cancelled the request
     * @return the response error, or {@code null} to use the endpoint's built-in mapping
     */
    @Nullable
    RpcError map(@NotNull final String method,
            @NotNull final Throwable failure,
            final boolean cancelledByPeer);
}
