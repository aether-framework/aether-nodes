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

import java.io.Closeable;
import java.io.IOException;

/**
 * Exchanges complete byte payloads through a message-oriented channel.
 *
 * <h2>Payload ownership</h2>
 * Received arrays are fresh and owned by the caller. Sending does not retain the supplied array after the call returns.
 * Payloads conventionally contain UTF-8 JSON, but the transport does not parse or validate JSON.
 *
 * <h2>Framing failures</h2>
 * {@link RejectedFrameException} means one complete frame was discarded and the next receive continues at the next
 * frame. {@link FramingException} means synchronization was lost and subsequent receives may repeat the same failure.
 * Implementations without byte framing, such as {@link InMemoryTransport}, do not report either exception.
 *
 * <h2>Lifecycle and thread safety</h2>
 * {@link #close()} is idempotent, may run on any thread, and never waits for a blocked receive. A receive whose
 * underlying read returns after close discards any bytes and returns {@code null}. Closing sockets and in-memory
 * channels wakes blocked reads immediately; closing a pipe or standard input does not wake the read until the peer
 * writes or closes its end. Framework implementations serialize receives with each other and sends with each other,
 * while allowing one receive and one send to run concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StreamTransport
 * @see InMemoryTransport
 */
public interface MessageTransport extends Closeable {

    /**
     * Receives the next complete payload, blocking until one frame or end of stream is available.
     *
     * <p>The operation is not required to respond to thread interruption.
     *
     * @return a fresh caller-owned payload, or {@code null} at end of stream and after close
     * @throws RejectedFrameException if one complete frame was consumed and discarded; a later call may continue
     * @throws FramingException if framing cannot be resynchronized
     * @throws IOException if the underlying channel fails
     */
    @Blocking
    byte @Nullable [] receive() throws IOException;

    /**
     * Sends one payload as one complete frame and flushes it before returning.
     *
     * @param payload the payload bytes, retained only for the duration of the call
     * @throws NullPointerException if {@code payload} is {@code null}
     * @throws IllegalArgumentException if the selected framing cannot represent the payload
     * @throws IOException if the underlying channel fails or the transport is closed
     */
    @Blocking
    void send(@NotNull final byte @NotNull [] payload) throws IOException;

    /**
     * Closes both transport directions without waiting for blocked operations.
     *
     * @throws IOException if an owned channel cannot be closed
     */
    @Override
    void close() throws IOException;
}
