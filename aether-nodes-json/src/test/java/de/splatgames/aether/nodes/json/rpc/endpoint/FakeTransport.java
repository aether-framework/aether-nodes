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
import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Provides scripted receive outcomes, recorded sends, and an optionally uncloseable receive for lifecycle tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FakeTransport implements MessageTransport {

    /**
     * Unique scripted clean-end marker.
     */
    @NotNull
    private static final Object END = new Object();

    /**
     * Scripted payload, end, and failure outcomes.
     */
    @NotNull
    private final LinkedBlockingQueue<Object> receives = new LinkedBlockingQueue<>();

    /**
     * Payloads accepted by send, copied for test ownership.
     */
    @NotNull
    private final LinkedBlockingQueue<byte[]> sends = new LinkedBlockingQueue<>();

    /**
     * Latch used by the close-ignoring receive mode.
     */
    @NotNull
    private final CountDownLatch blockedReceive = new CountDownLatch(1);

    /**
     * Whether receive waits on {@link #blockedReceive} and ignores close.
     */
    private volatile boolean ignoreCloseWhileReceiving;

    /**
     * Configured send failure.
     */
    @Nullable
    private volatile IOException sendFailure;

    /**
     * Whether close has been called.
     */
    private volatile boolean closed;

    /**
     * Queues one fresh payload for receive.
     *
     * @param payload the payload bytes
     * @throws NullPointerException if {@code payload} is {@code null}
     */
    void receivePayload(@NotNull final byte @NotNull [] payload) {
        this.receives.add(Arrays.copyOf(Objects.requireNonNull(payload, "payload"), payload.length));
    }

    /**
     * Queues a clean end of stream for receive.
     */
    void receiveEnd() {
        this.receives.add(END);
    }

    /**
     * Queues one receive failure.
     *
     * @param failure the I/O or runtime failure
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    void receiveFailure(@NotNull final Throwable failure) {
        this.receives.add(Objects.requireNonNull(failure, "failure"));
    }

    /**
     * Configures all sends to fail with one I/O exception.
     *
     * @param failure the send failure
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    void failSendsWith(@NotNull final IOException failure) {
        this.sendFailure = Objects.requireNonNull(failure, "failure");
    }

    /**
     * Configures receive to ignore close and remain blocked until explicitly released.
     */
    void blockReceiveIgnoringClose() {
        this.ignoreCloseWhileReceiving = true;
    }

    /**
     * Releases a receive blocked in the close-ignoring mode.
     */
    void releaseBlockedReceive() {
        this.blockedReceive.countDown();
    }

    /**
     * Returns one recorded send within a bounded interval.
     *
     * @param timeout the maximum wait
     * @return a copied payload, or {@code null} on timeout
     * @throws InterruptedException if the test thread is interrupted
     */
    byte @Nullable [] sent(@NotNull final Duration timeout) throws InterruptedException {
        final byte[] payload = this.sends.poll(timeout.toNanos(), TimeUnit.NANOSECONDS);
        return payload == null ? null : Arrays.copyOf(payload, payload.length);
    }

    /**
     * Reports whether close was called.
     *
     * @return {@code true} after the first close
     */
    boolean isClosed() {
        return this.closed;
    }

    /**
     * Returns the next scripted receive outcome.
     *
     * @return a copied payload or {@code null} at scripted end
     * @throws IOException for a scripted I/O failure or interrupted wait
     */
    @Override
    @SuppressWarnings("ReferenceEquality")
    public byte @Nullable [] receive() throws IOException {
        if (this.ignoreCloseWhileReceiving) {
            try {
                while (!this.blockedReceive.await(1, TimeUnit.SECONDS)) {
                    // The fake deliberately remains blocked until the test releases it.
                }
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                final InterruptedIOException interrupted = new InterruptedIOException("receive interrupted");
                interrupted.initCause(exception);
                throw interrupted;
            }
            return null;
        }
        final Object outcome;
        try {
            outcome = this.receives.take();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            final InterruptedIOException interrupted = new InterruptedIOException("receive interrupted");
            interrupted.initCause(exception);
            throw interrupted;
        }
        if (outcome == END) {
            return null;
        }
        if (outcome instanceof IOException exception) {
            throw exception;
        }
        if (outcome instanceof RuntimeException exception) {
            throw exception;
        }
        return Arrays.copyOf((byte[]) outcome, ((byte[]) outcome).length);
    }

    /**
     * Records a copy or throws the configured failure.
     *
     * @param payload the outgoing payload
     * @throws NullPointerException if {@code payload} is {@code null}
     * @throws IOException if a send failure is configured or the transport is closed
     */
    @Override
    public void send(@NotNull final byte @NotNull [] payload) throws IOException {
        Objects.requireNonNull(payload, "payload");
        if (this.sendFailure != null) {
            throw this.sendFailure;
        }
        if (this.closed) {
            throw new IOException("transport closed");
        }
        this.sends.add(Arrays.copyOf(payload, payload.length));
    }

    /**
     * Marks the transport closed and wakes ordinary scripted receives.
     */
    @Override
    public void close() {
        this.closed = true;
        if (!this.ignoreCloseWhileReceiving) {
            this.receives.add(END);
        }
    }
}
