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

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.rpc.JsonRpcMessage;
import de.splatgames.aether.nodes.json.rpc.JsonRpcMessages;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Owns one serialized message and optional trace problem until the single writer consumes it.
 *
 * <p>The payload array is deliberately not copied: serialization creates a fresh array, queue ownership transfers it to
 * the writer, and the transport does not retain it. {@link #STOP} is the unique identity marker for writer shutdown.
 * Ordinary instances are immutable by ownership and safe to transfer between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Outbound {

    /**
     * Unique queue marker that ends the writer loop.
     */
    @NotNull
    public static final Outbound STOP = new Outbound(null, new byte[0], null, null);

    /**
     * Message represented by the payload, absent only for the stop marker.
     */
    @Nullable
    private final JsonRpcMessage message;

    /**
     * Fresh UTF-8 payload owned by the writer queue.
     */
    private final byte @NotNull [] payload;

    /**
     * Optional diagnostic attached to the outgoing trace event.
     */
    @Nullable
    private final DiagnosticCode problem;

    /**
     * Bound diagnostic text present with {@link #problem}.
     */
    @Nullable
    private final String detail;

    /**
     * Creates one queue item from already-owned state.
     *
     * @param message the message, or {@code null} for the stop marker
     * @param payload the writer-owned payload
     * @param problem the optional trace problem
     * @param detail the optional bound problem text
     */
    private Outbound(@Nullable final JsonRpcMessage message,
            @NotNull final byte @NotNull [] payload,
            @Nullable final DiagnosticCode problem,
            @Nullable final String detail) {
        this.message = message;
        this.payload = payload;
        this.problem = problem;
        this.detail = detail;
    }

    /**
     * Serializes one message immediately in deterministic member order.
     *
     * @param message the valid message
     * @param problem an optional diagnostic to attach when written
     * @param detail the bound diagnostic text, present exactly with {@code problem}
     * @return a new writer-owned queue item
     * @throws NullPointerException if {@code message} is {@code null}
     * @throws IllegalArgumentException if problem and detail presence differ
     */
    @NotNull
    public static Outbound of(@NotNull final JsonRpcMessage message,
            @Nullable final DiagnosticCode problem,
            @Nullable final String detail) {
        Objects.requireNonNull(message, "message");
        if ((problem == null) != (detail == null)) {
            throw new IllegalArgumentException("problem and detail must be present together");
        }
        final byte[] payload = Json.write(JsonRpcMessages.toJson(message)).getBytes(StandardCharsets.UTF_8);
        return new Outbound(message, payload, problem, detail);
    }

    /**
     * Returns the represented message.
     *
     * @return the message, or {@code null} for the stop marker
     */
    @Nullable
    public JsonRpcMessage message() {
        return this.message;
    }

    /**
     * Returns the writer-owned serialized payload without copying it.
     *
     * @return the same UTF-8 array on every call
     */
    public byte @NotNull [] payload() {
        return this.payload;
    }

    /**
     * Returns the optional trace diagnostic.
     *
     * @return the problem code, or {@code null}
     */
    @Nullable
    public DiagnosticCode problem() {
        return this.problem;
    }

    /**
     * Returns the optional bound diagnostic text.
     *
     * @return the detail, or {@code null}
     */
    @Nullable
    public String detail() {
        return this.detail;
    }

    /**
     * Renders a bounded queue-item summary without payload contents.
     *
     * @return the marker state, payload size, and optional problem id
     */
    @NotNull
    @Override
    public String toString() {
        if (this == STOP) {
            return "Outbound[stop]";
        }
        return "Outbound[bytes=" + this.payload.length + ", problem="
                + (this.problem == null ? "none" : this.problem.id()) + "]";
    }
}
