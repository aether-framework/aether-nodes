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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies loopback socket adoption, connection failure, timeout validation, and close wake-up.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SocketTransportTest {

    @Test
    @Timeout(60)
    @DisplayName("connected client and adopted server transports exchange payloads in both directions")
    void roundTripsOverLoopback() throws Exception {
        try (ServerSocket server = serverSocket()) {
            final AtomicReference<MessageTransport> accepted = new AtomicReference<>();
            final AtomicReference<Throwable> acceptFailure = new AtomicReference<>();
            final Thread accepter = acceptTransport(server, accepted, acceptFailure);
            final MessageTransport client = SocketTransport.connect(
                    new InetSocketAddress(InetAddress.getLoopbackAddress(), server.getLocalPort()),
                    Framing.CONTENT_LENGTH,
                    TransportLimits.defaults(),
                    Duration.ofSeconds(1));
            accepter.join(60_000L);
            if (accepter.isAlive()) {
                server.close();
                accepter.join(60_000L);
            }
            final MessageTransport peer = accepted.get();
            assertThat(accepter.isAlive()).isFalse();
            assertThat(acceptFailure.get()).isNull();
            assertThat(peer).isNotNull();
            try (client; peer) {
                client.send(new byte[] {1, 2});
                peer.send(new byte[] {3, 4});
                assertAll(
                        () -> assertThat(peer.receive()).containsExactly(1, 2),
                        () -> assertThat(client.receive()).containsExactly(3, 4));
            }
        }
    }

    @Test
    @DisplayName("zero and negative connect timeouts are rejected before socket creation")
    void rejectsNonPositiveTimeouts() {
        final InetSocketAddress address = new InetSocketAddress(InetAddress.getLoopbackAddress(), 9);
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SocketTransport.connect(
                        address,
                        Framing.CONTENT_LENGTH,
                        TransportLimits.defaults(),
                        Duration.ZERO)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SocketTransport.connect(
                        address,
                        Framing.CONTENT_LENGTH,
                        TransportLimits.defaults(),
                        Duration.ofNanos(-1))));
    }

    @Test
    @DisplayName("a positive fractional-millisecond timeout rounds above the JDK infinite sentinel")
    void roundsPositiveSubMillisecondTimeout() {
        assertAll(
                () -> assertThat(SocketTransport.toConnectMillis(Duration.ofNanos(1))).isEqualTo(1),
                () -> assertThat(SocketTransport.toConnectMillis(Duration.ofMillis(1))).isEqualTo(1),
                () -> assertThat(SocketTransport.toConnectMillis(Duration.ofNanos(1_000_001))).isEqualTo(2));
    }

    @Test
    @DisplayName("connection refused and unresolved addresses preserve their JDK exception types")
    void preservesConnectionFailureTypes() throws IOException {
        final int port;
        try (ServerSocket server = serverSocket()) {
            port = server.getLocalPort();
        }
        assertAll(
                () -> assertThatThrownBy(() -> SocketTransport.connect(
                        new InetSocketAddress(InetAddress.getLoopbackAddress(), port),
                        Framing.CONTENT_LENGTH,
                        TransportLimits.defaults(),
                        Duration.ofSeconds(1)))
                        .isInstanceOf(ConnectException.class),
                () -> assertThatThrownBy(() -> SocketTransport.connect(
                        InetSocketAddress.createUnresolved("invalid.invalid", 1),
                        Framing.CONTENT_LENGTH,
                        TransportLimits.defaults(),
                        Duration.ofSeconds(1)))
                        .isInstanceOf(UnknownHostException.class));
    }

    @Test
    @DisplayName("adoption rejects unconnected and closed sockets")
    void rejectsUnconnectedAndClosedSockets() throws Exception {
        try (Socket unconnected = new Socket()) {
            assertThatIllegalArgumentException().isThrownBy(() -> SocketTransport.of(
                    unconnected, Framing.CONTENT_LENGTH, TransportLimits.defaults()));
        }
        try (ServerSocket server = serverSocket(); Socket closed = new Socket()) {
            final Thread accepter = Thread.ofPlatform().daemon().name("socket-closed-adoption-accept").start(() -> {
                try (Socket ignored = server.accept()) {
                    // Connection existence is sufficient for the closed-socket validation case.
                } catch (final IOException ignored) {
                    // The test closes the server if the bounded join expires.
                }
            });
            closed.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), server.getLocalPort()));
            closed.close();
            assertThatIllegalArgumentException().isThrownBy(() -> SocketTransport.of(
                    closed, Framing.CONTENT_LENGTH, TransportLimits.defaults()));
            accepter.join(60_000L);
            if (accepter.isAlive()) {
                server.close();
                accepter.join(60_000L);
            }
            assertThat(accepter.isAlive()).isFalse();
        }
    }

    @Test
    @DisplayName("closing a socket transport wakes a receive blocked in its second native read")
    void closeWakesBlockedReceive() throws Exception {
        try (ServerSocket server = serverSocket()) {
            final AtomicReference<MessageTransport> accepted = new AtomicReference<>();
            final AtomicReference<Throwable> acceptFailure = new AtomicReference<>();
            final Thread accepter = acceptTransport(server, accepted, acceptFailure);
            final MessageTransport client = SocketTransport.connect(
                    new InetSocketAddress(InetAddress.getLoopbackAddress(), server.getLocalPort()),
                    Framing.CONTENT_LENGTH,
                    TransportLimits.defaults(),
                    Duration.ofSeconds(1));
            accepter.join(60_000L);
            final MessageTransport peer = accepted.get();
            assertThat(peer).isNotNull();
            final CountDownLatch firstFrameReceived = new CountDownLatch(1);
            final CountDownLatch beginSecondRead = new CountDownLatch(1);
            final AtomicReference<byte[]> first = new AtomicReference<>();
            final AtomicReference<byte[]> value = new AtomicReference<>();
            final AtomicReference<Throwable> receiveFailure = new AtomicReference<>();
            final Thread reader = Thread.ofPlatform().daemon().name("socket-blocked-reader").start(() -> {
                try {
                    first.set(client.receive());
                    firstFrameReceived.countDown();
                    if (!beginSecondRead.await(60, TimeUnit.SECONDS)) {
                        throw new AssertionError("test did not release the second receive within two seconds");
                    }
                    value.set(client.receive());
                } catch (final Throwable throwable) {
                    receiveFailure.set(throwable);
                    firstFrameReceived.countDown();
                }
            });
            peer.send(new byte[] {9});
            assertThat(firstFrameReceived.await(60, TimeUnit.SECONDS)).isTrue();
            assertAll(
                    () -> assertThat(accepter.isAlive()).isFalse(),
                    () -> assertThat(acceptFailure.get()).isNull(),
                    () -> assertThat(receiveFailure.get()).isNull(),
                    () -> assertThat(first.get()).containsExactly(9));

            beginSecondRead.countDown();
            awaitRunnable(reader);
            client.close();
            reader.join(60_000L);
            if (reader.isAlive()) {
                peer.close();
                reader.interrupt();
                reader.join(60_000L);
            }

            assertAll(
                    () -> assertThat(reader.isAlive()).isFalse(),
                    () -> assertThat(receiveFailure.get()).isNull(),
                    () -> assertThat(value.get()).isNull());
            peer.close();
        }
    }

    @Test
    @DisplayName("socket factories reject null arguments")
    void rejectsNullArguments() {
        final InetSocketAddress address = new InetSocketAddress(InetAddress.getLoopbackAddress(), 9);
        assertAll(
                () -> assertThatThrownBy(() -> SocketTransport.connect(
                        null, Framing.CONTENT_LENGTH, TransportLimits.defaults(), Duration.ofSeconds(1)))
                        .isInstanceOf(NullPointerException.class).hasMessage("address"),
                () -> assertThatThrownBy(() -> SocketTransport.connect(
                        address, null, TransportLimits.defaults(), Duration.ofSeconds(1)))
                        .isInstanceOf(NullPointerException.class).hasMessage("framing"),
                () -> assertThatThrownBy(() -> SocketTransport.connect(
                        address, Framing.CONTENT_LENGTH, null, Duration.ofSeconds(1)))
                        .isInstanceOf(NullPointerException.class).hasMessage("limits"),
                () -> assertThatThrownBy(() -> SocketTransport.connect(
                        address, Framing.CONTENT_LENGTH, TransportLimits.defaults(), null))
                        .isInstanceOf(NullPointerException.class).hasMessage("timeout"),
                () -> assertThatThrownBy(() -> SocketTransport.of(
                        null, Framing.CONTENT_LENGTH, TransportLimits.defaults()))
                        .isInstanceOf(NullPointerException.class).hasMessage("socket"));
    }

    /**
     * Spins under a two-second deadline until a socket read is executing in the native socket path.
     *
     * @param thread the reader expected to block in a socket read
     */
    private static void awaitRunnable(@NotNull final Thread thread) {
        final long deadline = System.nanoTime() + 2_000_000_000L;
        while (thread.isAlive()
                && thread.getState() != Thread.State.RUNNABLE
                && System.nanoTime() - deadline < 0L) {
            Thread.onSpinWait();
        }
        assertThat(thread.isAlive()).isTrue();
        assertThat(thread.getState()).isSameAs(Thread.State.RUNNABLE);
    }

    /**
     * Binds one loopback server socket with an ephemeral port.
     *
     * @return the listening socket
     * @throws IOException if binding fails
     */
    @NotNull
    private static ServerSocket serverSocket() throws IOException {
        return new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
    }

    /**
     * Starts one bounded-test accept operation that adopts the accepted socket.
     *
     * @param server the listening socket
     * @param accepted destination for the adopted transport
     * @param failure destination for an accept or adoption failure
     * @return the started platform thread
     */
    @NotNull
    private static Thread acceptTransport(@NotNull final ServerSocket server,
            @NotNull final AtomicReference<MessageTransport> accepted,
            @NotNull final AtomicReference<Throwable> failure) {
        return Thread.ofPlatform().daemon().name("socket-transport-accept").start(() -> {
            try {
                final Socket socket = server.accept();
                accepted.set(SocketTransport.of(socket, Framing.CONTENT_LENGTH, TransportLimits.defaults()));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });
    }
}
