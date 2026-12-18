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

import java.time.Duration;
import java.util.Objects;

/**
 * Configures heartbeat requests initiated by a JSON-RPC endpoint.
 *
 * <p>The first {@value #METHOD} request is sent one interval after the endpoint starts. Any result or error response
 * proves liveness; the next heartbeat is sent one interval after that response. If no response arrives within the
 * timeout, the endpoint traces {@code AN0946} and terminates with
 * {@link TerminationReason#HEARTBEAT_TIMEOUT}. Answering
 * peer heartbeats is configured independently on {@link JsonRpcEndpoint.Builder#answerHeartbeats(boolean)}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param interval the positive delay before the first heartbeat and between an answer and the next heartbeat
 * @param timeout the positive maximum wait for any heartbeat response
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonRpcEndpoint.Builder#heartbeat(HeartbeatPolicy)
 */
public record HeartbeatPolicy(@NotNull Duration interval, @NotNull Duration timeout) {

    /**
     * Method name used for heartbeat requests and immediate heartbeat answers.
     */
    public static final String METHOD = "$/heartbeat";

    /**
     * Shared policy using a five-second interval and a fifteen-second timeout.
     */
    @NotNull
    private static final HeartbeatPolicy DEFAULTS = new HeartbeatPolicy(
            Duration.ofSeconds(5), Duration.ofSeconds(15));

    /**
     * Validates that both durations are present and positive.
     *
     * @throws NullPointerException if {@code interval} or {@code timeout} is {@code null}
     * @throws IllegalArgumentException if either duration is zero or negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public HeartbeatPolicy {
        Objects.requireNonNull(interval, "interval");
        Objects.requireNonNull(timeout, "timeout");
        if (!interval.isPositive()) {
            throw new IllegalArgumentException("interval must be positive");
        }
        if (!timeout.isPositive()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
    }

    /**
     * Returns the shared default policy.
     *
     * @return the same five-second interval and fifteen-second timeout policy on every call
     */
    @NotNull
    @Contract(pure = true)
    public static HeartbeatPolicy defaults() {
        return DEFAULTS;
    }
}
