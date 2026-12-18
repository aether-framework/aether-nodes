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
 * Filters incoming requests and notifications immediately before handler lookup.
 *
 * <p>The endpoint invokes the filter on its single dispatcher after checking whether a request was cancelled before
 * dispatch. Returning an error rejects a request with that error; returning {@code false} drops a notification. Filter
 * failures are handled in the same way as failures from the corresponding handler. Calls are serialized, so an
 * implementation may rely on dispatcher confinement unless used independently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonRpcEndpoint.Builder#dispatchFilter(DispatchFilter)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface DispatchFilter {

    /**
     * Examines one request before its handler is selected.
     *
     * @param request the incoming request view
     * @return an error that rejects the request, or {@code null} to continue dispatch
     */
    @Nullable
    RpcError beforeRequest(@NotNull final IncomingRequest request);

    /**
     * Examines one notification before its handler is selected.
     *
     * @param notification the incoming notification view
     * @return {@code true} to continue dispatch or {@code false} to drop the notification
     */
    default boolean beforeNotification(@NotNull final IncomingNotification notification) {
        return true;
    }
}
