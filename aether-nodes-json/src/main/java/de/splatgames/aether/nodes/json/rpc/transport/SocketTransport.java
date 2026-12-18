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

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.Objects;

/**
 * Creates framed transports that own connected TCP sockets.
 *
 * <p>Client connections enable TCP no-delay and apply a positive bounded connect timeout. A timeout fraction is rounded
 * up to one millisecond so a positive duration never requests the JDK's zero-millisecond infinite timeout. No socket
 * read
 * timeout is installed. Returned transports inherit {@link StreamTransport}'s thread safety; closing one closes the
 * socket and wakes a blocked receive.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StreamTransport
 */
public final class SocketTransport {

    /**
     * Largest connect timeout accepted by {@link Socket#connect(java.net.SocketAddress, int)}.
     */
    @NotNull
    private static final Duration MAX_CONNECT_TIMEOUT = Duration.ofMillis(Integer.MAX_VALUE);

    /**
     * Prevents construction of the socket factory container.
     */
    private SocketTransport() {
    }

    /**
     * Connects a new owned TCP socket and wraps it in a framed transport.
     *
     * @param address the remote address, resolved or unresolved
     * @param framing the frame grammar used in both directions
     * @param limits the receive-side bounds
     * @param timeout the strictly positive connect timeout, rounded up to milliseconds and capped at the JDK maximum
     * @return a new transport that owns the connected socket
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code timeout} is zero or negative
     * @throws IOException if address resolution, connection, socket setup, or stream access fails
     */
    @Blocking
    @NotNull
    public static MessageTransport connect(@NotNull final InetSocketAddress address,
            @NotNull final Framing framing,
            @NotNull final TransportLimits limits,
            @NotNull final Duration timeout) throws IOException {
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(framing, "framing");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive, but was " + timeout);
        }
        final int timeoutMillis = toConnectMillis(timeout);
        final Socket socket = new Socket();
        try {
            socket.setTcpNoDelay(true);
            socket.connect(address, timeoutMillis);
            return StreamTransport.of(
                    socket.getInputStream(),
                    socket.getOutputStream(),
                    framing,
                    limits,
                    socket);
        } catch (final IOException | RuntimeException exception) {
            closeAfterFailure(socket, exception);
            throw exception;
        }
    }

    /**
     * Adopts an already connected server-side or caller-created socket.
     *
     * @param socket the connected open socket whose ownership transfers to the transport
     * @param framing the frame grammar used in both directions
     * @param limits the receive-side bounds
     * @return a new transport that owns {@code socket}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code socket} is unconnected or closed
     * @throws IOException if stream access fails; the adopted socket is closed before the exception is rethrown
     */
    @NotNull
    public static MessageTransport of(@NotNull final Socket socket,
            @NotNull final Framing framing,
            @NotNull final TransportLimits limits) throws IOException {
        Objects.requireNonNull(socket, "socket");
        Objects.requireNonNull(framing, "framing");
        Objects.requireNonNull(limits, "limits");
        if (!socket.isConnected() || socket.isClosed()) {
            throw new IllegalArgumentException("socket must be connected and open");
        }
        try {
            return StreamTransport.of(
                    socket.getInputStream(),
                    socket.getOutputStream(),
                    framing,
                    limits,
                    socket);
        } catch (final IOException | RuntimeException exception) {
            closeAfterFailure(socket, exception);
            throw exception;
        }
    }

    /**
     * Converts a positive duration to the rounded-up bounded JDK timeout.
     *
     * @param timeout the validated positive duration
     * @return a value from 1 through {@link Integer#MAX_VALUE}
     */
    static int toConnectMillis(@NotNull final Duration timeout) {
        if (timeout.compareTo(MAX_CONNECT_TIMEOUT) >= 0) {
            return Integer.MAX_VALUE;
        }
        long milliseconds = timeout.toMillis();
        if (!timeout.minusMillis(milliseconds).isZero()) {
            milliseconds++;
        }
        return (int) milliseconds;
    }

    /**
     * Closes a socket after setup failure and suppresses a distinct close failure.
     *
     * @param socket the partially configured socket
     * @param failure the failure that will be rethrown
     */
    private static void closeAfterFailure(@NotNull final Socket socket, @NotNull final Throwable failure) {
        try {
            socket.close();
        } catch (final IOException closeFailure) {
            if (failure != closeFailure) {
                failure.addSuppressed(closeFailure);
            }
        }
    }
}
