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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Performs asynchronous work for one incoming request.
 *
 * <p>The endpoint invokes a task at most once after acquiring a bounded work permit. Cancellation before
 * permit acquisition or before a selected executor starts the task answers cancellation without invoking it.
 * The task should poll the supplied cancellation token during proportional work; peer cancellation and endpoint
 * termination both cancel it. A {@code null} return is encoded as JSON null. The task instance is confined to its one
 * invocation unless shared by application code.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RpcWork#async(RpcTask)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface RpcTask {

    /**
     * Computes one request result cooperatively.
     *
     * @param cancellation the request token cancelled by the peer or endpoint termination
     * @return the result value, or {@code null} for JSON null
     * @throws Exception if request processing fails and needs protocol error mapping
     */
    @Nullable
    JsonValue run(@NotNull final Cancellation cancellation) throws Exception;
}
