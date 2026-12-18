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

package de.splatgames.aether.nodes.json.rpc.endpoint.internal;

import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Carries one request entry or notification through the ordered inbound queue with its retained byte cost.
 *
 * <p>{@link #STOP} is the unique identity sentinel that ends dispatch. Other values contain at most one message kind.
 * Instances are immutable and thread-safe.
 *
 * @param request the registered request entry, or {@code null}
 * @param notification the notification, or {@code null}
 * @param bytes the non-negative queue-budget cost
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record Inbound(@Nullable InflightEntry request,
        @Nullable RpcNotification notification,
        @Range(from = 0, to = Integer.MAX_VALUE) int bytes) {

    /**
     * Unique queue marker that ends the dispatcher loop.
     */
    @NotNull
    public static final Inbound STOP = new Inbound(null, null, 0);

    /**
     * Validates the item shape and byte cost.
     *
     * @throws IllegalArgumentException if both message alternatives are present or {@code bytes} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Inbound {
        if (request != null && notification != null) {
            throw new IllegalArgumentException("request and notification cannot both be present");
        }
        if (bytes < 0) {
            throw new IllegalArgumentException("bytes must not be negative");
        }
    }
}
