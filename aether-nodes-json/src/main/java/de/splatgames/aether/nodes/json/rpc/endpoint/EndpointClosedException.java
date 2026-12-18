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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.util.Objects;

/**
 * Reports that an outgoing request could not finish because its endpoint terminated.
 *
 * <p>The exception is stackless because it is created by endpoint infrastructure rather than at the caller's request
 * site. Its {@linkplain #reason() reason} identifies the termination that failed the operation. Instances are immutable
 * and safe to transfer between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonRpcEndpoint#termination()
 */
public final class EndpointClosedException extends RuntimeException {

    /**
     * Serialization version for the stable reason-only form.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * The endpoint termination reason that failed the request.
     */
    @NotNull
    private final TerminationReason reason;

    /**
     * Creates a stackless exception for one termination reason.
     *
     * @param reason the endpoint termination reason
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    public EndpointClosedException(@NotNull final TerminationReason reason) {
        super("endpoint closed: " + Objects.requireNonNull(reason, "reason"), null, false, false);
        this.reason = reason;
    }

    /**
     * Returns the endpoint termination reason that failed the request.
     *
     * @return the non-null reason supplied at construction
     */
    @NotNull
    @Contract(pure = true)
    public TerminationReason reason() {
        return this.reason;
    }
}
