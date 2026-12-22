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

import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Moves a raw in-memory peer's received payloads into a bounded-wait test queue.
 *
 * <p>The daemon receiver owns the transport receive side. Test methods retain the send side and never wait longer than
 * two seconds unless an explicit duration is supplied.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RawPeer implements AutoCloseable {

    /**
     * Transport endpoint controlled by the test peer.
     */
    @NotNull
    private final MessageTransport transport;

    /**
     * Received UTF-8 payloads in transport order.
     */
    @NotNull
    private final LinkedBlockingQueue<String> received = new LinkedBlockingQueue<>();

    /**
     * Signals clean end of stream or receiver failure.
     */
    @NotNull
    private final CountDownLatch ended = new CountDownLatch(1);

    /**
     * Daemon transport receiver.
     */
    @NotNull
    private final Thread receiver;

    /**
     * Receiver failure not caused by local close.
     */
    @Nullable
    private volatile Throwable failure;

    /**
     * Whether local close has begun.
     */
    private volatile boolean closed;

    /**
     * Starts a daemon receiver for one raw peer transport.
     *
     * @param transport the peer transport endpoint
     * @throws NullPointerException if {@code transport} is {@code null}
     */
    RawPeer(@NotNull final MessageTransport transport) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.receiver = Thread.ofPlatform().daemon(true).name("aether-rpc-test-raw-peer").unstarted(this::receiveLoop);
        this.receiver.start();
    }

    /**
     * Sends one exact UTF-8 JSON payload.
     *
     * @param json the complete payload text
     * @throws NullPointerException if {@code json} is {@code null}
     * @throws IOException if the peer send fails
     */
    void send(@NotNull final String json) throws IOException {
        this.transport.send(Objects.requireNonNull(json, "json").getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Sends one exact arbitrary payload.
     *
     * @param payload the complete payload bytes
     * @throws NullPointerException if {@code payload} is {@code null}
     * @throws IOException if the peer send fails
     */
    void send(@NotNull final byte @NotNull [] payload) throws IOException {
        this.transport.send(Objects.requireNonNull(payload, "payload"));
    }

    /**
     * Returns the next received payload within two seconds.
     *
     * @return the exact UTF-8 payload text
     * @throws AssertionError if no message arrives, the receiver fails, or the test thread is interrupted
     */
    @NotNull
    String next() {
        try {
            final String value = this.received.poll(60, TimeUnit.SECONDS);
            if (value != null) {
                return value;
            }
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting for a peer message", exception);
        }
        if (this.failure != null) {
            throw new AssertionError("raw peer receiver failed", this.failure);
        }
        throw new AssertionError("no message within 2 s");
    }

    /**
     * Asserts that no payload arrives during a bounded interval.
     *
     * @param duration the positive silence interval
     * @throws AssertionError if a payload arrives or the test thread is interrupted
     */
    void assertSilentFor(@NotNull final Duration duration) {
        Objects.requireNonNull(duration, "duration");
        try {
            final String value = this.received.poll(duration.toNanos(), TimeUnit.NANOSECONDS);
            if (value != null) {
                throw new AssertionError("unexpected peer message: " + value);
            }
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while checking peer silence", exception);
        }
    }

    /**
     * Waits boundedly for the endpoint to close its transport direction.
     *
     * @param duration the maximum wait
     * @return {@code true} when the receiver observed end of stream
     * @throws AssertionError if the test thread is interrupted
     */
    boolean closedByPeer(@NotNull final Duration duration) {
        Objects.requireNonNull(duration, "duration");
        try {
            return this.ended.await(duration.toNanos(), TimeUnit.NANOSECONDS) && this.failure == null;
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting for peer closure", exception);
        }
    }

    /**
     * Closes the peer transport and joins its receiver for at most two seconds.
     *
     * @throws Exception if transport close fails or the joining thread is interrupted
     */
    @Override
    public void close() throws Exception {
        this.closed = true;
        this.transport.close();
        this.receiver.join(Duration.ofSeconds(60));
        if (this.receiver.isAlive()) {
            throw new AssertionError("raw peer receiver did not stop within 2 s");
        }
    }

    /**
     * Receives and decodes payloads until end of stream or local close.
     */
    private void receiveLoop() {
        try {
            while (true) {
                final byte[] payload = this.transport.receive();
                if (payload == null) {
                    return;
                }
                this.received.add(new String(payload, StandardCharsets.UTF_8));
            }
        } catch (final Throwable thrown) {
            if (!this.closed) {
                this.failure = thrown;
            }
        } finally {
            this.ended.countDown();
        }
    }
}
