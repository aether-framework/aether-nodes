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
package de.splatgames.aether.nodes.lsp;

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.json.rpc.transport.Framing;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import de.splatgames.aether.nodes.json.rpc.transport.SocketTransport;
import de.splatgames.aether.nodes.json.rpc.transport.TransportLimits;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspClientInfo;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Tests launcher diagnostics and stdio/socket selection without claiming real process streams.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class LspLauncherTest {

    @Test
    @DisplayName("unsupported pipe writes the exact diagnostic and usage lines")
    void reportsInvalidArguments() {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final PrintStream err = new PrintStream(bytes, true, StandardCharsets.UTF_8);
        final LanguageServer server = LanguageServer.builder(LspTestLanguage.features()).build();
        final LaunchIo unused = new UnusedIo();

        final int result = LspLauncher.launch(new String[]{"--pipe=x"}, server, err, unused);

        assertThat(result).isEqualTo(2);
        assertThat(bytes.toString(StandardCharsets.UTF_8)).isEqualTo("""
                error[AN0977]: invalid server arguments: "--pipe" is not supported; use "--stdio" or "--socket=<port>"
                usage: [--stdio | --socket=<port> [--host=<host>]] [--clientProcessId=<pid>]
                """.replace("\n", System.lineSeparator()));
        assertThat(server).hasToString("LanguageServer[language=tiny, started=false]");
    }

    @Test
    @DisplayName("no transport flag uses injectable stdio, accepts the own PID and rejects second use")
    void defaultsToStdio() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final LanguageServer server = LanguageServer.builder(LspTestLanguage.features()).build();
        final FixedIo io = new FixedIo(pair.left());
        final CompletableFuture<Integer> launched = new CompletableFuture<>();
        final String[] args = {"--clientProcessId=" + ProcessHandle.current().pid()};
        final Thread launcher = launch(args, server, System.err, io, launched);

        driveOrderlySession(pair.right());

        assertThat(launched.get(60, TimeUnit.SECONDS)).isZero();
        assertThat(launcher.join(Duration.ofSeconds(60))).isTrue();
        assertThat(io.stdioCalls).isOne();
        assertThat(io.socketCalls).isZero();
        assertThat(server).hasToString("LanguageServer[language=tiny, started=true]");

        final InMemoryTransport.Pair second = InMemoryTransport.pair();
        final FixedIo secondIo = new FixedIo(second.left());
        assertThatIllegalStateException()
                .isThrownBy(() -> LspLauncher.launch(new String[0], server, System.err, secondIo))
                .withMessage("the language server has already run");
        assertThat(secondIo.stdioCalls).isZero();
        second.left().close();
        second.right().close();
    }

    @Test
    @DisplayName("socket arguments pass address, limits and ten-second timeout through the seam")
    void selectsSocketThroughSeam() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final LanguageServer server = LanguageServer.builder(LspTestLanguage.features()).build();
        final FixedIo io = new FixedIo(pair.left());
        final CompletableFuture<Integer> launched = new CompletableFuture<>();
        final Thread launcher = launch(
                new String[]{"--socket=4321", "--host=localhost"}, server, System.err, io, launched);

        driveOrderlySession(pair.right());

        assertThat(launched.get(60, TimeUnit.SECONDS)).isZero();
        assertThat(launcher.join(Duration.ofSeconds(60))).isTrue();
        assertThat(io.stdioCalls).isZero();
        assertThat(io.socketCalls).isOne();
        assertThat(io.address).isEqualTo(InetSocketAddress.createUnresolved("localhost", 4321));
        assertThat(io.address.isUnresolved()).isTrue();
        assertThat(io.timeout).isEqualTo(Duration.ofSeconds(10));
        assertThat(io.limits).isEqualTo(TransportLimits.defaults());
    }

    @Test
    @DisplayName("production socket mode completes an orderly real loopback session")
    void connectsRealLoopbackSocket() throws Exception {
        final InetAddress loopback = InetAddress.getLoopbackAddress();
        try (ServerSocket listener = new ServerSocket(0, 1, loopback)) {
            listener.setSoTimeout(2_000);
            final LanguageServer server = LanguageServer.builder(LspTestLanguage.features()).build();
            final CompletableFuture<Integer> launched = new CompletableFuture<>();
            final String[] args = {
                    "--socket=" + listener.getLocalPort(), "--host=" + loopback.getHostAddress()};
            final Thread launcher = Thread.ofVirtual().start(() -> {
                try {
                    launched.complete(LspLauncher.launch(args, server));
                } catch (final Throwable failure) {
                    launched.completeExceptionally(failure);
                }
            });

            final Socket socket = listener.accept();
            driveOrderlySession(SocketTransport.of(
                    socket, Framing.CONTENT_LENGTH, TransportLimits.defaults()));

            assertThat(launched.get(60, TimeUnit.SECONDS)).isZero();
            assertThat(launcher.join(Duration.ofSeconds(60))).isTrue();
        }
    }

    @Test
    @DisplayName("socket connection failure writes a bounded error and leaves the server unused")
    void reportsConnectionFailure() {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final PrintStream err = new PrintStream(bytes, true, StandardCharsets.UTF_8);
        final LanguageServer server = LanguageServer.builder(LspTestLanguage.features()).build();
        final LaunchIo failing = new FailingSocketIo();

        final int result = LspLauncher.launch(
                new String[]{"--socket=6543"}, server, err, failing);

        assertThat(result).isOne();
        assertThat(bytes.toString(StandardCharsets.UTF_8)).isEqualTo(
                "error: cannot connect to 127.0.0.1:6543: java.io.IOException: refused line"
                        + System.lineSeparator());
        assertThat(server).hasToString("LanguageServer[language=tiny, started=false]");
    }

    /**
     * Starts one virtual launcher thread and completes a future with its status or failure.
     *
     * @param args launcher arguments
     * @param server server to run
     * @param err error stream
     * @param io injectable transport factory
     * @param result completion destination
     * @return started thread
     */
    @NotNull
    private static Thread launch(@NotNull final String @NotNull [] args,
                                 @NotNull final LanguageServer server,
                                 @NotNull final PrintStream err,
                                 @NotNull final LaunchIo io,
                                 @NotNull final CompletableFuture<Integer> result) {
        return Thread.ofVirtual().start(() -> {
            try {
                result.complete(LspLauncher.launch(args, server, err, io));
            } catch (final Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
    }

    /**
     * Drives initialize, initialized, shutdown and exit over one client transport.
     *
     * @param transport client-side transport
     * @throws Exception if a bounded request or transport operation fails
     */
    private static void driveOrderlySession(@NotNull final MessageTransport transport) throws Exception {
        try (JsonRpcEndpoint client = JsonRpcEndpoint.builder(transport)
                .fallbackRequest(ignored -> RpcWork.result(JsonNull.INSTANCE))
                .fallbackNotification(ignored -> {
                })
                .build()) {
            client.start();
            final LspInitializeParams params = new LspInitializeParams(null,
                    new LspClientInfo("test", null), null, null, JsonObject.empty(), null, null, null);
            assertThat(client.request("initialize", LspInitializeParams.CODEC.encode(params)).result()
                    .get(60, TimeUnit.SECONDS)).isInstanceOf(JsonObject.class);
            client.notify("initialized", JsonObject.empty());
            assertThat(client.request("shutdown", null).result().get(60, TimeUnit.SECONDS))
                    .isSameAs(JsonNull.INSTANCE);
            client.notify("exit", null);
        }
    }

    /**
     * Returns one fixed in-memory transport and records which creation route was selected.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FixedIo implements LaunchIo {
        /**
         * Transport returned by the selected operation.
         */
        @NotNull
        private final MessageTransport transport;
        /**
         * Captured socket address.
         */
        @Nullable
        private InetSocketAddress address;
        /**
         * Captured receive limits.
         */
        @Nullable
        private TransportLimits limits;
        /**
         * Captured connect timeout.
         */
        @Nullable
        private Duration timeout;
        /**
         * Number of stdio selections.
         */
        private int stdioCalls;
        /**
         * Number of socket selections.
         */
        private int socketCalls;

        /**
         * Creates a fixed factory.
         *
         * @param transport transport to return
         */
        private FixedIo(@NotNull final MessageTransport transport) {
            this.transport = transport;
        }

        /**
         * Records stdio selection.
         *
         * @param value receive limits
         * @return fixed transport
         */
        @NotNull
        @Override
        public MessageTransport stdio(@NotNull final TransportLimits value) {
            this.stdioCalls++;
            this.limits = value;
            return this.transport;
        }

        /**
         * Records socket selection.
         *
         * @param value socket peer
         * @param receiveLimits receive limits
         * @param connectTimeout connection timeout
         * @return fixed transport
         */
        @NotNull
        @Override
        public MessageTransport socket(@NotNull final InetSocketAddress value,
                                       @NotNull final TransportLimits receiveLimits,
                                       @NotNull final Duration connectTimeout) {
            this.socketCalls++;
            this.address = value;
            this.limits = receiveLimits;
            this.timeout = connectTimeout;
            return this.transport;
        }
    }

    /**
     * Rejects every socket connection with a deterministic I/O failure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingSocketIo implements LaunchIo {
        /**
         * Rejects unexpected stdio selection.
         *
         * @param limits unused limits
         * @return never returns
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public MessageTransport stdio(@NotNull final TransportLimits limits) {
            throw new AssertionError("stdio not expected");
        }

        /**
         * Simulates a refused connection.
         *
         * @param address unused address
         * @param limits unused limits
         * @param timeout unused timeout
         * @return never returns
         * @throws IOException always
         */
        @NotNull
        @Override
        public MessageTransport socket(@NotNull final InetSocketAddress address,
                                       @NotNull final TransportLimits limits,
                                       @NotNull final Duration timeout) throws IOException {
            throw new IOException("refused\nline");
        }
    }

    /**
     * Rejects any transport creation for argument-error tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class UnusedIo implements LaunchIo {
        /**
         * Rejects unexpected stdio selection.
         *
         * @param limits unused limits
         * @return never returns
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public MessageTransport stdio(@NotNull final TransportLimits limits) {
            throw new AssertionError("stdio not expected");
        }

        /**
         * Rejects unexpected socket selection.
         *
         * @param address unused address
         * @param limits unused limits
         * @param timeout unused timeout
         * @return never returns
         * @throws IOException retained interface failure
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public MessageTransport socket(@NotNull final InetSocketAddress address,
                                       @NotNull final TransportLimits limits,
                                       @NotNull final Duration timeout) throws IOException {
            throw new AssertionError("socket not expected");
        }
    }
}
