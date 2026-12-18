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

import de.splatgames.aether.nodes.json.rpc.RpcException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Produces the immediate or asynchronous work for one incoming request.
 *
 * <p>The endpoint invokes handlers on its single dispatcher in message arrival order and never invokes two handlers,
 * notification handlers, or dispatch filters concurrently. A handler should return asynchronous work instead of
 * blocking for long because a blocked handler delays all later dispatch. Waiting boundedly for one of the endpoint's
 * outgoing requests is safe because responses bypass the dispatcher. Returning {@code null} is treated as a handler
 * failure and mapped to an internal-error response.
 *
 * <p>Implementations are confined to dispatcher invocation unless application code calls them independently; their own
 * thread-safety policy may follow that confinement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RpcWork
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface RequestHandler {

    /**
     * Produces the response work for one request.
     *
     * @param request the immutable request view and its cancellation token
     * @return the non-null immediate or asynchronous work
     * @throws RpcException to answer the request with the exception's protocol error
     */
    @NotNull
    RpcWork handle(@NotNull final IncomingRequest request);
}
