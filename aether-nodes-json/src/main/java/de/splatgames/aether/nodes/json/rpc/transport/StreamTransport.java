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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Frames complete payloads over one input stream and one output stream.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=contentLengthFrame :
 * final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
 * try (StreamTransport transport = StreamTransport.of(InputStream.nullInputStream(), buffer)) {
 *     transport.send("{\"x\":\"ä\"}".getBytes(StandardCharsets.UTF_8));
 * }
 * return buffer.toString(StandardCharsets.UTF_8).replace("\r\n", "\\r\\n");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Framing</h2>
 * Content-length sends contain only an ASCII {@code Content-Length} header, a blank line, and the unchanged payload.
 * Newline-delimited sends append one LF and reject empty payloads, payloads containing LF, and payloads ending in CR.
 * The receiver would otherwise interpret trailing CR as a line terminator. Receive work is linear in bytes consumed.
 * {@link TransportLimits} bounds it, and no JSON parsing occurs.
 *
 * <h2>Lifecycle and thread safety</h2>
 * Receive calls are serialized separately from send calls, allowing one of each concurrently. Closing is idempotent,
 * closes every owned resource even after an earlier close failure, and does not wait for either operation lock.
 * It closes the underlying output directly instead of waiting for the buffer wrapper held by a blocked send, and
 * closes it before the input, so a peer that waits for the end of its own input can finish.
 * Closing an input pipe does not necessarily wake a blocked receive. Once its underlying read returns, the call
 * discards data and returns {@code null}. On Windows a pipe cannot be closed while a read or a write is pending in it.
 * A stream that is in use is therefore closed on a daemon thread, and the closing call waits only briefly for it; a
 * failure after that wait is not reported.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MessageTransport
 */
public final class StreamTransport implements MessageTransport {

    /**
     * Buffered output size matching the input scanner.
     */
    private static final int BUFFER_SIZE = 8_192;

    /**
     * Milliseconds a close waits for a stream that another thread is using.
     */
    private static final long BUSY_CLOSE_MILLIS = 100L;

    /**
     * Reads complete frames from the owned input.
     */
    @NotNull
    private final FrameReader reader;

    /**
     * Buffers each frame before its required flush.
     */
    @NotNull
    private final OutputStream out;

    /**
     * Closes the raw output without acquiring the buffer lock held by a blocked send.
     */
    @NotNull
    private final OutputStream closeOut;

    /**
     * Selected frame grammar.
     */
    @NotNull
    private final Framing framing;

    /**
     * Receive-side memory and scanning bounds.
     */
    @NotNull
    private final TransportLimits limits;

    /**
     * Optional owning resource closed after both streams, such as a socket.
     */
    @Nullable
    private final Closeable owner;

    /**
     * Serializes calls that consume the input scanner.
     */
    @NotNull
    private final ReentrantLock receiveLock = new ReentrantLock();

    /**
     * Serializes complete frame writes.
     */
    @NotNull
    private final ReentrantLock sendLock = new ReentrantLock();

    /**
     * Publishes closure without taking an operation lock.
     */
    @NotNull
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Records clean end of stream under {@link #receiveLock}.
     */
    private boolean ended;

    /**
     * Records the first fatal receive failure under {@link #receiveLock}.
     */
    @Nullable
    private IOException failure;

    /**
     * Creates a content-length transport with the default receive limits.
     *
     * @param in the input stream owned by the transport
     * @param out the output stream owned by the transport
     * @return a new transport
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new")
    public static StreamTransport of(@NotNull final InputStream in, @NotNull final OutputStream out) {
        return of(in, out, Framing.CONTENT_LENGTH, TransportLimits.defaults(), null);
    }

    /**
     * Creates a transport with explicit framing and receive limits.
     *
     * @param in the input stream owned by the transport
     * @param out the output stream owned by the transport
     * @param framing the frame grammar used in both directions
     * @param limits the receive-side bounds
     * @return a new transport
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new")
    public static StreamTransport of(@NotNull final InputStream in,
            @NotNull final OutputStream out,
            @NotNull final Framing framing,
            @NotNull final TransportLimits limits) {
        return of(in, out, framing, limits, null);
    }

    /**
     * Creates a transport that closes an additional owner after its streams.
     *
     * @param in the input stream owned by the transport
     * @param out the output stream owned by the transport
     * @param framing the frame grammar used in both directions
     * @param limits the receive-side bounds
     * @param owner the additional owner, or {@code null}
     * @return a new transport
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    static StreamTransport of(@NotNull final InputStream in,
            @NotNull final OutputStream out,
            @NotNull final Framing framing,
            @NotNull final TransportLimits limits,
            @Nullable final Closeable owner) {
        return new StreamTransport(in, out, framing, limits, owner);
    }

    /**
     * Takes ownership of the streams and optional owner.
     *
     * @param in the input stream
     * @param out the output stream
     * @param framing the selected grammar
     * @param limits the receive bounds
     * @param owner the additional owner, or {@code null}
     * @throws NullPointerException if a required argument is {@code null}
     */
    private StreamTransport(@NotNull final InputStream in,
            @NotNull final OutputStream out,
            @NotNull final Framing framing,
            @NotNull final TransportLimits limits,
            @Nullable final Closeable owner) {
        final InputStream checkedIn = Objects.requireNonNull(in, "in");
        this.framing = Objects.requireNonNull(framing, "framing");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.reader = new FrameReader(checkedIn, this.framing, this.limits);
        this.closeOut = Objects.requireNonNull(out, "out");
        this.out = new BufferedOutputStream(this.closeOut, BUFFER_SIZE);
        this.owner = owner;
    }

    /**
     * Returns the frame grammar used in both directions.
     *
     * @return the immutable framing selected at construction
     */
    @NotNull
    public Framing framing() {
        return this.framing;
    }

    /**
     * Returns the receive-side bounds.
     *
     * @return the immutable limits selected at construction
     */
    @NotNull
    public TransportLimits limits() {
        return this.limits;
    }

    /**
     * Receives the next complete payload while serializing input consumption.
     *
     * @return a fresh payload, or {@code null} at end of stream and after close
     * @throws RejectedFrameException if one complete frame was discarded
     * @throws FramingException if framing cannot be resynchronized
     * @throws IOException if the underlying input fails
     */
    @Blocking
    @Override
    public byte @Nullable [] receive() throws IOException {
        this.receiveLock.lock();
        try {
            if (this.closed.get()) {
                return null;
            }
            if (this.failure != null) {
                throw this.failure;
            }
            if (this.ended) {
                return null;
            }
            final byte[] payload;
            try {
                payload = this.reader.next();
            } catch (final RejectedFrameException exception) {
                if (this.reader.ended()) {
                    this.ended = true;
                }
                if (this.closed.get()) {
                    return null;
                }
                throw exception;
            } catch (final IOException exception) {
                if (this.closed.get()) {
                    return null;
                }
                this.failure = exception;
                throw exception;
            }
            if (payload == null) {
                this.ended = true;
                return null;
            }
            if (this.closed.get()) {
                return null;
            }
            return payload;
        } finally {
            this.receiveLock.unlock();
        }
    }

    /**
     * Writes and flushes one complete frame while serializing output access.
     *
     * @param payload the payload bytes retained only for the call
     * @throws NullPointerException if {@code payload} is {@code null}
     * @throws IllegalArgumentException if newline framing receives an empty payload, one containing LF, or one ending
     *         in CR
     * @throws IOException if the output fails or the transport is closed
     */
    @Blocking
    @Override
    public void send(@NotNull final byte @NotNull [] payload) throws IOException {
        Objects.requireNonNull(payload, "payload");
        if (this.framing == Framing.NEWLINE_DELIMITED) {
            if (payload.length == 0) {
                throw new IllegalArgumentException("newline-delimited payload must not be empty");
            }
            for (final byte value : payload) {
                if (value == '\n') {
                    throw new IllegalArgumentException("newline-delimited payload must not contain LF");
                }
            }
            if (payload[payload.length - 1] == '\r') {
                throw new IllegalArgumentException("newline-delimited payload must not end in CR");
            }
        }
        this.sendLock.lock();
        try {
            if (this.closed.get()) {
                throw new IOException("transport is closed");
            }
            if (this.framing == Framing.CONTENT_LENGTH) {
                final byte[] header = ("Content-Length: " + payload.length + "\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII);
                this.out.write(header);
                this.out.write(payload);
            } else {
                this.out.write(payload);
                this.out.write('\n');
            }
            this.out.flush();
        } finally {
            this.sendLock.unlock();
        }
    }

    /**
     * Closes the output, input, and optional owner once without waiting for a blocked receive or send.
     *
     * @throws IOException if one or more resources fail to close in time; the failure of the input is thrown before
     *         that of the output and of the owner, and distinct other failures are suppressed
     */
    @Override
    public void close() throws IOException {
        if (!this.closed.compareAndSet(false, true)) {
            return;
        }
        final IOException outputFailure = closeStream(this.sendLock, this.closeOut, "output");
        IOException first = closeStream(this.receiveLock, this.reader::close, "input");
        if (outputFailure != null) {
            first = combine(first, outputFailure);
        }
        if (this.owner != null) {
            try {
                this.owner.close();
            } catch (final IOException exception) {
                first = combine(first, exception);
            }
        }
        if (first != null) {
            throw first;
        }
    }

    /**
     * Closes one stream, on a thread of its own when an operation is using it.
     *
     * @param operation lock held by a running receive or send of the stream
     * @param stream stream to close
     * @param name stream name for the thread
     * @return the failure, or {@code null} when the stream closed or is still closing
     */
    @Nullable
    private static IOException closeStream(@NotNull final ReentrantLock operation,
            @NotNull final Closeable stream,
            @NotNull final String name) {
        if (operation.tryLock()) {
            try {
                return closeNow(stream);
            } finally {
                operation.unlock();
            }
        }
        final CompletableFuture<IOException> result = new CompletableFuture<>();
        Thread.ofPlatform().daemon().name("aether-transport-close-" + name).start(() -> {
            try {
                result.complete(closeNow(stream));
            } catch (final RuntimeException | Error failure) {
                result.complete(new IOException("cannot close the " + name, failure));
            }
        });
        try {
            return result.get(BUSY_CLOSE_MILLIS, TimeUnit.MILLISECONDS);
        } catch (final TimeoutException pending) {
            return null;
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            return null;
        } catch (final ExecutionException impossible) {
            throw new AssertionError("close future completed exceptionally", impossible);
        }
    }

    /**
     * Closes a stream and returns its failure.
     *
     * @param stream stream to close
     * @return the failure, or {@code null} when the stream closed
     */
    @Nullable
    private static IOException closeNow(@NotNull final Closeable stream) {
        try {
            stream.close();
            return null;
        } catch (final IOException exception) {
            return exception;
        }
    }

    /**
     * Returns the selected framing without exposing mutable channel state.
     *
     * @return the transport name and framing constant
     */
    @NotNull
    @Override
    public String toString() {
        return "StreamTransport[" + this.framing + "]";
    }

    /**
     * Retains the first close failure and suppresses a distinct later failure.
     *
     * @param first the existing first failure, or {@code null}
     * @param later the later failure
     * @return the first failure, or {@code later} when no first failure existed
     */
    @NotNull
    private static IOException combine(@Nullable final IOException first,
            @NotNull final IOException later) {
        if (first == null) {
            return later;
        }
        if (first != later) {
            first.addSuppressed(later);
        }
        return first;
    }
}
