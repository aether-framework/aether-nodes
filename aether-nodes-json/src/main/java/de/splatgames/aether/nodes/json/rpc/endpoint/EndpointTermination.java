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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes the first reason for endpoint termination and its optional original cause.
 *
 * <p>Cause equality is by identity because two failures of the same shape are not the same observed termination. Hashes
 * remain deterministic by using the cause class name rather than its identity hash. Instances are immutable and
 * thread-safe.
 *
 * @param reason the condition that won the termination race
 * @param cause the original failure associated with the reason, or {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonRpcEndpoint#termination()
 */
public record EndpointTermination(@NotNull TerminationReason reason, @Nullable Throwable cause) {

    /**
     * Maximum exception-message units retained by {@link #toString()}.
     */
    private static final int MAX_CAUSE_MESSAGE = 200;

    /**
     * Rejects a missing reason.
     *
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public EndpointTermination {
        Objects.requireNonNull(reason, "reason");
    }

    /**
     * Compares reasons by enum identity and causes by throwable identity.
     *
     * @param other the candidate value
     * @return {@code true} when both components identify the same termination
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other
                || other instanceof EndpointTermination termination
                && this.reason == termination.reason
                && this.cause == termination.cause;
    }

    /**
     * Computes a deterministic hash from the reason ordinal and cause class name.
     *
     * @return a hash consistent with the identity-based equality contract
     */
    @Override
    public int hashCode() {
        return 31 * this.reason.ordinal()
                + (this.cause == null ? 0 : this.cause.getClass().getName().hashCode());
    }

    /**
     * Renders a bounded lifecycle summary without traversing the cause chain.
     *
     * @return the reason and either {@code none} or the cause type and bounded message
     */
    @NotNull
    @Override
    public String toString() {
        if (this.cause == null) {
            return "EndpointTermination[reason=" + this.reason + ", cause=none]";
        }
        final String message = this.cause.getMessage();
        final String suffix = message == null ? "" : ": " + bounded(message);
        return "EndpointTermination[reason=" + this.reason + ", cause="
                + this.cause.getClass().getSimpleName() + suffix + "]";
    }

    /**
     * Cuts an exception message without leaving an unpaired high surrogate.
     *
     * @param message the original message
     * @return the original or a bounded prefix followed by an ellipsis
     */
    @NotNull
    private static String bounded(@NotNull final String message) {
        if (message.length() <= MAX_CAUSE_MESSAGE) {
            return message;
        }
        int end = MAX_CAUSE_MESSAGE;
        if (Character.isHighSurrogate(message.charAt(end - 1))) {
            end--;
        }
        return message.substring(0, end) + "...";
    }
}
