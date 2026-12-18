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

import de.splatgames.aether.nodes.json.rpc.transport.Framing;
import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import de.splatgames.aether.nodes.json.rpc.transport.SocketTransport;
import de.splatgames.aether.nodes.json.rpc.transport.StdioTransport;
import de.splatgames.aether.nodes.json.rpc.transport.TransportLimits;
import de.splatgames.aether.nodes.lsp.internal.ClientChannel;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Parses conventional executable-server arguments, opens the selected transport and runs a language server.
 *
 * <p>No transport argument selects standard input and output. Socket mode connects to the editor's listening endpoint;
 * named pipes are not supported. Socket hosts stay unresolved until the transport connects, so hostname lookup belongs
 * to the connection operation and its timeout. The launcher returns process-style status codes and never calls
 * {@code System.exit}. Methods are stateless and thread-safe.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=languageServerMain :
 * final LanguageFeatures features = LanguageFeatures.builder("tiny")
 *         .fileExtensions("tiny")
 *         .syntax((text, sources, unit, diagnostics, cancellation) ->
 *                 new ParsedFile(text, TINY.parse(unit, diagnostics, cancellation)))
 *         .build();
 * final LanguageServer server = LanguageServer.builder(features).serverInfo("tiny-ls", "1.0.0").build();
 * return LspLauncher.launch(args, server);
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LanguageServer
 */
public final class LspLauncher {

    /**
     * Socket connection timeout.
     */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);

    /**
     * Command-line usage text.
     */
    private static final String USAGE =
            "usage: [--stdio | --socket=<port> [--host=<host>]] [--clientProcessId=<pid>]";

    /**
     * Production transport factory.
     */
    @NotNull
    private static final LaunchIo SYSTEM_IO = new LaunchIo() {
        /**
         * Claims process standard streams.
         *
         * @param limits receive limits
         * @return claimed transport
         */
        @NotNull
        @Override
        public MessageTransport stdio(@NotNull final TransportLimits limits) {
            return StdioTransport.claim(Framing.CONTENT_LENGTH, limits);
        }

        /**
         * Connects to an editor-owned socket.
         *
         * @param address peer address
         * @param limits receive limits
         * @param timeout connect timeout
         * @return connected transport
         * @throws IOException if connection fails
         */
        @NotNull
        @Override
        public MessageTransport socket(@NotNull final InetSocketAddress address,
                                       @NotNull final TransportLimits limits,
                                       @NotNull final Duration timeout) throws IOException {
            return connectSocket(address, limits, timeout);
        }
    };

    /**
     * Resolves an unresolved socket host without allowing name lookup to outlive the connection timeout.
     *
     * <p>The resolver runs away from the launch thread because JDK name lookup has no timeout parameter. Its result and
     * the subsequent socket connect share one deadline. A resolver that ignores interruption may finish after this
     * method returns, but it owns no socket and cannot block server startup.
     *
     * @param address unresolved or already resolved peer address
     * @param limits receive limits for the resulting transport
     * @param timeout combined resolution and connection timeout
     * @return connected transport
     * @throws IOException if resolution or connection fails within the timeout
     * @throws SocketTimeoutException if resolution or connection exhausts the timeout
     */
    @NotNull
    private static MessageTransport connectSocket(@NotNull final InetSocketAddress address,
                                                  @NotNull final TransportLimits limits,
                                                  @NotNull final Duration timeout) throws IOException {
        if (!address.isUnresolved()) {
            return SocketTransport.connect(address, Framing.CONTENT_LENGTH, limits, timeout);
        }
        final long deadline = System.nanoTime() + timeout.toNanos();
        final CompletableFuture<InetAddress> resolution = new CompletableFuture<>();
        Thread.ofVirtual().start(() -> resolve(address.getHostString(), resolution));
        try {
            final InetAddress host = resolution.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
            final long remaining = deadline - System.nanoTime();
            if (remaining <= 0L) {
                throw new SocketTimeoutException("timed out resolving " + address.getHostString());
            }
            return SocketTransport.connect(new InetSocketAddress(host, address.getPort()), Framing.CONTENT_LENGTH,
                    limits, Duration.ofNanos(remaining));
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted while resolving " + address.getHostString(), failure);
        } catch (final TimeoutException failure) {
            throw new SocketTimeoutException("timed out resolving " + address.getHostString());
        } catch (final ExecutionException failure) {
            final Throwable cause = failure.getCause();
            if (cause instanceof IOException io) {
                throw io;
            }
            throw new IOException("cannot resolve " + address.getHostString(), cause);
        }
    }

    /**
     * Resolves one host and completes the result owned by the connecting launcher thread.
     *
     * @param host textual peer host
     * @param result destination for an address or lookup failure
     */
    private static void resolve(@NotNull final String host, @NotNull final CompletableFuture<InetAddress> result) {
        try {
            result.complete(InetAddress.getByName(host));
        } catch (final IOException failure) {
            result.completeExceptionally(failure);
        }
    }

    /**
     * Prevents construction of a static launcher.
     */
    private LspLauncher() {
        throw new AssertionError("no instances");
    }

    /**
     * Parses executable arguments and runs a server using process I/O.
     *
     * @param args launcher arguments
     * @param server single-use server
     * @return zero for orderly shutdown, one for session or connection failure, or two for invalid arguments
     * @throws NullPointerException if an argument or array element is {@code null}
     * @throws IllegalStateException if selected standard streams are claimed or the server already ran
     */
    @Blocking
    public static int launch(@NotNull final String @NotNull [] args, @NotNull final LanguageServer server) {
        return launch(args, server, System.err, SYSTEM_IO);
    }

    /**
     * Runs the launcher through injectable streams and transport creation.
     *
     * @param args launcher arguments
     * @param server single-use server
     * @param err error output
     * @param io transport factory
     * @return zero for orderly shutdown, one for session or connection failure, or two for invalid arguments
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if transport creation or the server rejects use
     */
    @Blocking
    static int launch(@NotNull final String @NotNull [] args,
                      @NotNull final LanguageServer server,
                      @NotNull final PrintStream err,
                      @NotNull final LaunchIo io) {
        Objects.requireNonNull(args, "args");
        Objects.requireNonNull(server, "server");
        Objects.requireNonNull(err, "err");
        Objects.requireNonNull(io, "io");
        final LaunchArguments parsed;
        try {
            parsed = LaunchArguments.parse(args);
        } catch (final IllegalArgumentException failure) {
            err.println("error[AN0977]: invalid server arguments: " + failure.getMessage());
            err.println(USAGE);
            return 2;
        }
        server.requireUnused();
        final MessageTransport transport;
        if (parsed.stdio()) {
            transport = io.stdio(server.transportLimits());
        } else {
            try {
                transport = io.socket(InetSocketAddress.createUnresolved(parsed.host(), parsed.port()),
                        server.transportLimits(), CONNECT_TIMEOUT);
            } catch (final IOException failure) {
                err.println("error: cannot connect to " + parsed.host() + ':' + parsed.port() + ": "
                        + ClientChannel.exceptionText(failure));
                return 1;
            }
        }
        return server.run(transport, parsed.clientProcessId());
    }
}
