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

package de.splatgames.aether.nodes.json.rpc.transport;

import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Joins one outgoing and one incoming in-memory channel into a full-duplex endpoint.
 *
 * <p>Closing marks the outgoing sender and incoming receiver independently, which wakes every waiter while leaving the
 * peer able to drain payloads sent before closure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class InMemoryEndpoint implements MessageTransport {

    /**
     * Direction used by this endpoint's sends.
     */
    @NotNull
    private final InMemoryChannel outgoing;

    /**
     * Direction used by this endpoint's receives.
     */
    @NotNull
    private final InMemoryChannel incoming;

    /**
     * Makes close idempotent across threads.
     */
    @NotNull
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Creates an endpoint over two opposite directions.
     *
     * @param outgoing the channel sent into
     * @param incoming the channel received from
     * @throws NullPointerException if an argument is {@code null}
     */
    InMemoryEndpoint(@NotNull final InMemoryChannel outgoing, @NotNull final InMemoryChannel incoming) {
        this.outgoing = Objects.requireNonNull(outgoing, "outgoing");
        this.incoming = Objects.requireNonNull(incoming, "incoming");
    }

    /**
     * Receives from the incoming bounded FIFO.
     *
     * @return the next owned payload, or {@code null} after local close or drained peer close
     * @throws java.io.InterruptedIOException if interrupted while waiting, with interrupt status restored
     * @throws IOException if the incoming channel fails
     */
    @Blocking
    @Override
    public byte @Nullable [] receive() throws IOException {
        return this.incoming.receive();
    }

    /**
     * Copies and sends through the outgoing bounded FIFO.
     *
     * @param payload the caller-owned payload
     * @throws NullPointerException if {@code payload} is {@code null}
     * @throws java.io.InterruptedIOException if interrupted while waiting, with interrupt status restored
     * @throws IOException if this endpoint or its peer is closed
     */
    @Blocking
    @Override
    public void send(@NotNull final byte @NotNull [] payload) throws IOException {
        this.outgoing.send(payload);
    }

    /**
     * Closes both local channel halves and wakes every waiter.
     */
    @Override
    public void close() {
        if (this.closed.compareAndSet(false, true)) {
            this.outgoing.closeSender();
            this.incoming.closeReceiver();
        }
    }
}
