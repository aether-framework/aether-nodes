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

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.json.rpc.JsonRpcMessage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes one message or protocol problem observed by a JSON-RPC endpoint.
 *
 * <p>A normal message event carries {@link #message()} and no problem. A problem event carries a diagnostic code and
 * its fully bound plain-text detail, and may additionally identify the related message. Byte counts refer to the JSON
 * payload rather than transport framing. {@link #nanoTime()} comes from {@link System#nanoTime()} and is useful only
 * for
 * elapsed-time comparisons in the producing JVM.
 *
 * <p>Instances are immutable and thread-safe. Listener delivery is synchronous on the thread that observes the event;
 * termination events may therefore be delivered on an application caller.
 *
 * @param direction whether the event concerns input or output
 * @param message the related valid message, or {@code null} for a message-less problem
 * @param bytes the non-negative payload byte count, or zero when no payload exists
 * @param nanoTime the monotonic timestamp captured when the event was produced
 * @param problem the diagnostic code for a problem, or {@code null} for an ordinary message
 * @param detail the bound diagnostic text, present exactly when {@code problem} is present
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RpcTraceListener
 */
public record RpcTraceEvent(@NotNull Direction direction,
        @Nullable JsonRpcMessage message,
        @Range(from = 0, to = Integer.MAX_VALUE) int bytes,
        long nanoTime,
        @Nullable DiagnosticCode problem,
        @Nullable String detail) {

    /**
     * Maximum units from a rendered message or detail retained in {@link #toString()}.
     */
    private static final int MAX_RENDERED_PART = 300;

    /**
     * Validates the event alternatives and payload size.
     *
     * @throws NullPointerException if {@code direction} is {@code null}
     * @throws IllegalArgumentException if {@code bytes} is negative, problem and detail presence differ, or neither a
     *         message nor a problem is present
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RpcTraceEvent {
        Objects.requireNonNull(direction, "direction");
        if (bytes < 0) {
            throw new IllegalArgumentException("bytes must not be negative");
        }
        if ((problem == null) != (detail == null)) {
            throw new IllegalArgumentException("problem and detail must be present together");
        }
        if (message == null && problem == null) {
            throw new IllegalArgumentException("message or problem must be present");
        }
    }

    /**
     * Compares every stable event component without relying on enum identity hashes.
     *
     * @param other the candidate value
     * @return {@code true} when every component is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other
                || other instanceof RpcTraceEvent event
                && this.direction == event.direction
                && Objects.equals(this.message, event.message)
                && this.bytes == event.bytes
                && this.nanoTime == event.nanoTime
                && Objects.equals(this.problem, event.problem)
                && Objects.equals(this.detail, event.detail);
    }

    /**
     * Computes a deterministic hash using ordinals and diagnostic ids instead of identity hashes.
     *
     * @return the deterministic component hash
     */
    @Override
    public int hashCode() {
        int hash = this.direction.ordinal();
        hash = 31 * hash + (this.problem == null ? 0 : this.problem.id().hashCode());
        hash = 31 * hash + Objects.hashCode(this.message);
        hash = 31 * hash + this.bytes;
        hash = 31 * hash + Long.hashCode(this.nanoTime);
        hash = 31 * hash + Objects.hashCode(this.detail);
        return hash;
    }

    /**
     * Renders a bounded event summary suitable for diagnostic logs.
     *
     * @return the direction, byte count, message, and optional problem without unbounded payload text
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder builder = new StringBuilder("RpcTraceEvent[")
                .append(this.direction)
                .append(", ")
                .append(this.bytes)
                .append(" bytes");
        if (this.message != null) {
            builder.append(", ").append(bounded(this.message.toString()));
        }
        if (this.problem != null) {
            builder.append(", problem=")
                    .append(this.problem.id())
                    .append(' ')
                    .append(bounded(Objects.requireNonNull(this.detail, "detail")));
        }
        return builder.append(']').toString();
    }

    /**
     * Cuts one rendered component without leaving an unpaired high surrogate.
     *
     * @param text the rendered component
     * @return the original text or its bounded prefix with an ellipsis
     */
    @NotNull
    private static String bounded(@NotNull final String text) {
        if (text.length() <= MAX_RENDERED_PART) {
            return text;
        }
        int end = MAX_RENDERED_PART;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "...";
    }

    /**
     * Identifies which side of the endpoint the event concerns.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Direction {

        /**
         * A message received from the peer or a problem attributed to peer input.
         */
        IN,

        /**
         * A message written to the peer or a problem involving an outgoing request.
         */
        OUT
    }
}
