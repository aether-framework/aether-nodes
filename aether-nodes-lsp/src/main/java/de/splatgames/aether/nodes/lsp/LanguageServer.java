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

import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.IdeLimits;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.rpc.endpoint.NotificationHandler;
import de.splatgames.aether.nodes.json.rpc.endpoint.RequestHandler;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcTraceListener;
import de.splatgames.aether.nodes.json.rpc.transport.Framing;
import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import de.splatgames.aether.nodes.json.rpc.transport.StdioTransport;
import de.splatgames.aether.nodes.json.rpc.transport.TransportLimits;
import de.splatgames.aether.nodes.lsp.convert.DiagnosticMapper;
import de.splatgames.aether.nodes.lsp.convert.DiskFileLoader;
import de.splatgames.aether.nodes.lsp.internal.AddedMethods;
import de.splatgames.aether.nodes.lsp.internal.RecordingLoader;
import de.splatgames.aether.nodes.lsp.internal.ServerSession;
import de.splatgames.aether.nodes.lsp.internal.TypedRoute;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspServerInfo;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Configures and runs one single-use Language Server Protocol server for one language.
 *
 * <p>The server owns a protocol-independent analysis host and a JSON-RPC endpoint for the duration of {@link #run}.
 * Notifications and mutations are ordered on one dispatcher; typed requests execute concurrently on virtual threads
 * against snapshots captured at dispatch. Background diagnostics use a separate pool with the same configured bound,
 * so at most twice that number of request and diagnostics tasks can run together. The supplied transport is closed on
 * every return or failure path.
 *
 * <p>Push diagnostics run for every open file after the configured debounce. Languages with highlighting support
 * advertise and serve full and range semantic tokens. A language's completion, symbol, folding, link, hover, signature
 * help, definition, references, formatting and inlay-hint providers are advertised and served as the corresponding
 * requests, while selection ranges are always served. Document highlights are served from a registered highlight
 * provider or, without one, derived from the references provider. Configuration and watched-file changes request
 * semantic-token, folding-range and inlay-hint refreshes when the client supports them. Inlay hints can depend on other
 * files, so a change of another open document requests their refresh too, once the user pauses.
 *
 * <p>Instances are immutable apart from their atomic single-use marker. Configuration access and descriptions are
 * thread-safe; one caller may run the instance exactly once from any thread.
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
 * <h2>Language features</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=structureNavigationSession :
 * final LanguageFeatures features = LanguageFeatures.builder("tiny")
 *         .fileExtensions("tiny")
 *         .syntax(SYNTAX)
 *         .hover((context, offset) -> new Hover(
 *                 TextRange.of(0, context.text().length()),
 *                 Markup.markdown("**" + context.text().asString() + "**")))
 *         .build();
 * try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
 *     client.initialize(ClientCapabilityPresets.vscodeLike());
 *     client.open("file:///example.tiny", "tiny", "word");
 *     final JsonValue hover = client.request("textDocument/hover", LspTextDocumentPositionParams.CODEC.encode(
 *             new LspTextDocumentPositionParams(
 *                     new LspTextDocumentIdentifier("file:///example.tiny"), new LspPosition(0, 2))));
 *     client.shutdownAndExit();
 *     return Json.write(hover);
 * }
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Builder
 * @see LspLauncher
 */
public final class LanguageServer {

    /**
     * Default deadline applied to typed request work after permit acquisition.
     */
    public static final Duration DEFAULT_REQUEST_DEADLINE = Duration.ofSeconds(30);

    /**
     * Default quiet period before diagnostics work begins.
     */
    public static final Duration DEFAULT_DIAGNOSTICS_DEBOUNCE = Duration.ofMillis(100);

    /**
     * Default number of ordinary diagnostics retained per published document.
     */
    public static final int DEFAULT_MAX_DIAGNOSTICS_PER_DOCUMENT = 500;

    /**
     * Largest accepted per-document diagnostics limit.
     */
    public static final int MAX_DIAGNOSTICS_PER_DOCUMENT = DiagnosticMapper.MAX_LIMIT;

    /**
     * Largest supported endpoint work-permit count.
     */
    public static final int MAX_CONCURRENT_REQUESTS = 1_024;

    /**
     * Immutable session configuration.
     */
    @NotNull
    private final ServerSession.Configuration configuration;

    /**
     * Message transport limits used by stdio and launcher transports.
     */
    @NotNull
    private final TransportLimits transportLimits;

    /**
     * Single-use marker.
     */
    @NotNull
    private final AtomicBoolean run = new AtomicBoolean();

    /**
     * Stores an immutable builder snapshot.
     *
     * @param configuration session configuration
     * @param transportLimits message transport limits
     */
    private LanguageServer(@NotNull final ServerSession.Configuration configuration,
                           @NotNull final TransportLimits transportLimits) {
        this.configuration = configuration;
        this.transportLimits = transportLimits;
    }

    /**
     * Starts a reusable builder for one language definition.
     *
     * @param features immutable language features
     * @return a new builder with strict disk loading and finite defaults
     * @throws NullPointerException if {@code features} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Builder builder(@NotNull final LanguageFeatures features) {
        return new Builder(Objects.requireNonNull(features, "features"));
    }

    /**
     * Returns the immutable language features served by this instance.
     *
     * @return exact feature value supplied to the builder
     */
    @NotNull
    public LanguageFeatures features() {
        return this.configuration.features();
    }

    /**
     * Runs the server to endpoint termination and takes ownership of a transport.
     *
     * @param transport transport transferred to the server
     * @return zero only when an exit notification follows shutdown; otherwise one
     * @throws NullPointerException if {@code transport} is {@code null}
     * @throws IllegalStateException if this server instance has already run
     */
    @Blocking
    public int run(@NotNull final MessageTransport transport) {
        return this.run(transport, 0L);
    }

    /**
     * Claims standard input and output with content-length framing and runs the server.
     *
     * <p>Claiming redirects {@code System.out} to {@code System.err} for the remaining JVM lifetime.
     *
     * @return zero only for shutdown followed by exit; otherwise one
     * @throws IllegalStateException if standard streams were claimed or this server already ran
     */
    @Blocking
    public int runStdio() {
        if (this.run.get()) {
            throw new IllegalStateException("the language server has already run");
        }
        return this.run(StdioTransport.claim(Framing.CONTENT_LENGTH, this.transportLimits), 0L);
    }

    /**
     * Runs with an optional launcher-supplied client process id.
     *
     * @param transport transport transferred to the server
     * @param clientProcessId positive process id to watch, or zero for none
     * @return zero only for shutdown followed by exit; otherwise one
     * @throws NullPointerException if {@code transport} is {@code null}
     * @throws IllegalStateException if this server instance has already run
     */
    @Blocking
    int run(@NotNull final MessageTransport transport, final long clientProcessId) {
        Objects.requireNonNull(transport, "transport");
        if (!this.run.compareAndSet(false, true)) {
            final IllegalStateException failure = new IllegalStateException("the language server has already run");
            closeTransport(transport, failure);
            throw failure;
        }
        AnalysisHost host = null;
        ServerSession session = null;
        try {
            host = AnalysisHost.builder(this.configuration.features())
                    .fileLoader(this.configuration.loader())
                    .limits(this.configuration.limits())
                    .build();
            session = new ServerSession(this.configuration, host, transport, clientProcessId);
            host = null;
            session.start();
            try {
                session.endpoint().termination().get();
            } catch (final InterruptedException interrupted) {
                session.endpoint().close();
                Thread.currentThread().interrupt();
                return 1;
            } catch (final ExecutionException impossible) {
                return 1;
            }
            return session.exitCode();
        } catch (final RuntimeException | Error failure) {
            if (session == null) {
                closeTransport(transport, failure);
            }
            throw failure;
        } finally {
            if (session != null) {
                session.close();
            } else if (host != null) {
                host.close();
            }
        }
    }

    /**
     * Rejects a launch attempt before it claims a transport when this server was already used.
     *
     * <p>The launcher performs this check before it claims standard streams or opens a socket. The later atomic claim
     * in
     * {@link #run(MessageTransport, long)} remains the single-use authority when callers race.
     *
     * @throws IllegalStateException if this server instance has already run
     */
    void requireUnused() {
        if (this.run.get()) {
            throw new IllegalStateException("the language server has already run");
        }
    }

    /**
     * Returns transport limits to the package-private launcher seam.
     *
     * @return immutable configured transport limits
     */
    @NotNull
    TransportLimits transportLimits() {
        return this.transportLimits;
    }

    /**
     * Returns a bounded identity and lifecycle description.
     *
     * @return language identifier and whether a run was attempted
     */
    @NotNull
    @Override
    public String toString() {
        return "LanguageServer[language=" + this.features().languageId() + ", started=" + this.run.get() + ']';
    }

    /**
     * Closes a rejected or unclaimed transport and suppresses close failure on the primary failure.
     *
     * @param transport transport to close
     * @param primary primary failure
     */
    private static void closeTransport(@NotNull final MessageTransport transport,
                                       @NotNull final Throwable primary) {
        try {
            transport.close();
        } catch (final IOException closeFailure) {
            primary.addSuppressed(closeFailure);
        }
    }

    /**
     * Builds immutable single-use language servers and snapshots settings at every {@link #build()} call.
     *
     * <p>The builder is confined to one thread and reusable. Setters replace earlier values; route registrations retain
     * insertion order and reject duplicates. Later builder changes do not affect an already built server.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Language features.
         */
        @NotNull
        private final LanguageFeatures features;

        /**
         * Disk loader.
         */
        @NotNull
        private FileLoader loader = DiskFileLoader.strict();

        /**
         * Host limits.
         */
        @NotNull
        private IdeLimits limits = IdeLimits.defaults();

        /**
         * Transport limits.
         */
        @NotNull
        private TransportLimits transportLimits = TransportLimits.defaults();

        /**
         * Optional server identity.
         */
        @Nullable
        private LspServerInfo serverInfo;

        /**
         * Work permit count.
         */
        private int maxConcurrentRequests;

        /**
         * Optional typed-route deadline.
         */
        @Nullable
        private Duration requestDeadline = DEFAULT_REQUEST_DEADLINE;

        /**
         * Quiet period before diagnostics work starts.
         */
        @NotNull
        private Duration diagnosticsDebounce = DEFAULT_DIAGNOSTICS_DEBOUNCE;

        /**
         * Optional source override for uncoded diagnostics.
         */
        @Nullable
        private String diagnosticSource;

        /**
         * Maximum ordinary diagnostics retained per target document.
         */
        private int maxDiagnosticsPerDocument = DEFAULT_MAX_DIAGNOSTICS_PER_DOCUMENT;

        /**
         * Whether included-file errors are mirrored at include directives.
         */
        private boolean mirrorIncludeErrors = true;

        /**
         * Optional endpoint trace listener.
         */
        @Nullable
        private RpcTraceListener trace;

        /**
         * Optional initialize hook.
         */
        @Nullable
        private Consumer<InitializeContext> onInitialize;

        /**
         * Typed routes in registration order.
         */
        @NotNull
        private final List<TypedRoute<?, ?>> typedRoutes = new ArrayList<>();

        /**
         * Raw request routes in registration order.
         */
        @NotNull
        private final Map<String, RequestHandler> rawRequests = new LinkedHashMap<>();

        /**
         * Notification routes in registration order.
         */
        @NotNull
        private final Map<String, NotificationHandler> notifications = new LinkedHashMap<>();

        /**
         * All request names across typed and raw registrations.
         */
        @NotNull
        private final java.util.Set<String> requestMethods = new java.util.LinkedHashSet<>();

        /**
         * Optional final capability customizer.
         */
        @Nullable
        private UnaryOperator<JsonObject> capabilitiesCustomizer;

        /**
         * Creates a builder with finite defaults.
         *
         * @param features immutable language features
         */
        private Builder(@NotNull final LanguageFeatures features) {
            this.features = features;
            this.maxConcurrentRequests = Math.min(MAX_CONCURRENT_REQUESTS,
                    Math.max(2, Runtime.getRuntime().availableProcessors()));
        }

        /**
         * Replaces the optional server identity sent during initialization.
         *
         * @param name non-null server name
         * @param version optional server version; null omits the member
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder serverInfo(@NotNull final String name, @Nullable final String version) {
            this.serverInfo = new LspServerInfo(Objects.requireNonNull(name, "name"), version);
            return this;
        }

        /**
         * Replaces the lazy file loader.
         *
         * <p>Not only the analysis calls the loader. Before the server sends an edit, it loads files that are not open
         * and compares them with the text it knows. So calls can run in parallel, also for one path, and a path gives
         * the same text until its file changes.
         *
         * @param value thread-safe file loader
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        public Builder fileLoader(@NotNull final FileLoader value) {
            this.loader = Objects.requireNonNull(value, "loader");
            return this;
        }

        /**
         * Replaces finite IDE host limits.
         *
         * @param value immutable limits
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        public Builder limits(@NotNull final IdeLimits value) {
            this.limits = Objects.requireNonNull(value, "limits");
            return this;
        }

        /**
         * Replaces message transport limits.
         *
         * @param value immutable transport limits
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        public Builder transportLimits(@NotNull final TransportLimits value) {
            this.transportLimits = Objects.requireNonNull(value, "transportLimits");
            return this;
        }

        /**
         * Replaces the concurrency bound used independently by typed requests and diagnostics jobs.
         *
         * <p>Each subsystem may run up to {@code max} tasks, so their combined worst case is {@code 2 * max}. A
         * built-in request that a change of another document interrupts holds no permit until it runs again, and fewer
         * than {@code max} such repetitions run at once unless {@code max} is one.
         *
         * @param max work permits and diagnostics workers in {@code [1, 1024]}
         * @return this builder
         * @throws IllegalArgumentException if {@code max} is outside {@code [1, 1024]}
         */
        @NotNull
        public Builder maxConcurrentRequests(
                @Range(from = 1, to = MAX_CONCURRENT_REQUESTS) final int max) {
            if (max < 1 || max > MAX_CONCURRENT_REQUESTS) {
                throw new IllegalArgumentException("maxConcurrentRequests must be in [1, 1024]: " + max);
            }
            this.maxConcurrentRequests = max;
            return this;
        }

        /**
         * Replaces the typed-request deadline measured after the first permit acquisition.
         *
         * @param deadline positive deadline, or {@code null} to disable deadlines
         * @return this builder
         * @throws IllegalArgumentException if non-null {@code deadline} is zero or negative
         */
        @NotNull
        public Builder requestDeadline(@Nullable final Duration deadline) {
            if (deadline != null && (deadline.isZero() || deadline.isNegative())) {
                throw new IllegalArgumentException("requestDeadline must be positive: " + deadline);
            }
            this.requestDeadline = deadline;
            return this;
        }

        /**
         * Replaces the quiet period after a document mutation before diagnostics work starts.
         *
         * <p>{@link Duration#ZERO} schedules diagnostics immediately. A positive delay is debounced per source file;
         * superseded work is cancelled before a replacement is scheduled.
         *
         * @param delay non-negative debounce duration
         * @return this builder
         * @throws NullPointerException if {@code delay} is {@code null}
         * @throws IllegalArgumentException if {@code delay} is negative
         */
        @NotNull
        public Builder diagnosticsDebounce(@NotNull final Duration delay) {
            Objects.requireNonNull(delay, "delay");
            if (delay.isNegative()) {
                throw new IllegalArgumentException("diagnosticsDebounce must not be negative: " + delay);
            }
            this.diagnosticsDebounce = delay;
            return this;
        }

        /**
         * Replaces the source reported for diagnostics that have no code.
         *
         * <p>The default is the language id from {@link LanguageFeatures#languageId()}. Coded diagnostics always use
         * their code space's display name.
         *
         * <!-- @formatter:off -->
         * {@snippet lang=java id=diagnosticSettings :
         * final LanguageServer server = ServerSnippets.lineCountServer()
         *         .diagnosticsDebounce(Duration.ofMillis(25))
         *         .diagnosticSource("tiny-custom")
         *         .maxDiagnosticsPerDocument(250)
         *         .mirrorIncludeErrors(false)
         *         .build();
         * return server;
         * }
         * <!-- @formatter:on -->
         *
         * @param source non-blank source name
         * @return this builder
         * @throws NullPointerException if {@code source} is {@code null}
         * @throws IllegalArgumentException if {@code source} is blank
         */
        @NotNull
        public Builder diagnosticSource(@NotNull final String source) {
            Objects.requireNonNull(source, "source");
            if (source.isBlank()) {
                throw new IllegalArgumentException("diagnosticSource must not be blank");
            }
            this.diagnosticSource = source;
            return this;
        }

        /**
         * Replaces the maximum number of ordinary diagnostics retained for one published document.
         *
         * <p>An {@code AN0990} information diagnostic is added when the deduplicated union exceeds the limit, so a
         * publication may contain {@code limit + 1} values.
         *
         * @param limit maximum ordinary diagnostics in {@code [1, 1000000]}
         * @return this builder
         * @throws IllegalArgumentException if {@code limit} is outside {@code [1, 1000000]}
         */
        @NotNull
        public Builder maxDiagnosticsPerDocument(
                @Range(from = 1, to = MAX_DIAGNOSTICS_PER_DOCUMENT) final int limit) {
            if (limit < 1 || limit > MAX_DIAGNOSTICS_PER_DOCUMENT) {
                throw new IllegalArgumentException("maxDiagnosticsPerDocument must be in [1, "
                        + MAX_DIAGNOSTICS_PER_DOCUMENT + "]: " + limit);
            }
            this.maxDiagnosticsPerDocument = limit;
            return this;
        }

        /**
         * Selects whether errors in included files are mirrored at include directives.
         *
         * @param mirror whether to emit include-error mirrors
         * @return this builder
         */
        @NotNull
        public Builder mirrorIncludeErrors(final boolean mirror) {
            this.mirrorIncludeErrors = mirror;
            return this;
        }

        /**
         * Replaces the observational endpoint trace listener.
         *
         * @param listener thread-safe non-blocking listener
         * @return this builder
         * @throws NullPointerException if {@code listener} is {@code null}
         */
        @NotNull
        public Builder trace(@NotNull final RpcTraceListener listener) {
            this.trace = Objects.requireNonNull(listener, "listener");
            return this;
        }

        /**
         * Replaces the initialization hook run on the dispatcher before capabilities are published.
         *
         * @param hook initialization consumer
         * @return this builder
         * @throws NullPointerException if {@code hook} is {@code null}
         */
        @NotNull
        public Builder onInitialize(@NotNull final Consumer<InitializeContext> hook) {
            this.onInitialize = Objects.requireNonNull(hook, "hook");
            return this;
        }

        /**
         * Registers one typed asynchronous request route.
         *
         * <!-- @formatter:off -->
         * {@snippet lang=java id=typedRequest :
         * server.request("tiny/lineCount", LineCountParams.CODEC, JsonCodecs.INT, (params, context) -> {
         *     final FileId file = context.fileOf(params.uri());
         *     final PositionConverter positions = file == null ? null : context.positions(file);
         *     return positions == null ? 0 : positions.text().lines().lineCount();
         * });
         * }
         * <!-- @formatter:on -->
         *
         * @param <P> decoded parameter type
         * @param <R> response result type
         * @param method non-empty unreserved request method
         * @param params parameter codec
         * @param result result codec
         * @param handler typed handler
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the method is empty, reserved or already registered as a request
         */
        @NotNull
        public <P, R> Builder request(@NotNull final String method,
                                      @NotNull final JsonCodec<P> params,
                                      @NotNull final JsonCodec<R> result,
                                      @NotNull final TypedRequestHandler<P, R> handler) {
            Objects.requireNonNull(params, "params");
            Objects.requireNonNull(result, "result");
            Objects.requireNonNull(handler, "handler");
            this.checkRequestMethod(method);
            this.typedRoutes.add(new TypedRoute<>(method, params, result, handler));
            return this;
        }

        /**
         * Registers one raw dispatcher request route.
         *
         * @param method non-empty unreserved request method
         * @param handler dispatcher handler
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the method is empty, reserved or already registered as a request
         */
        @NotNull
        public Builder rawRequest(@NotNull final String method, @NotNull final RequestHandler handler) {
            Objects.requireNonNull(handler, "handler");
            this.checkRequestMethod(method);
            this.rawRequests.put(method, handler);
            return this;
        }

        /**
         * Registers one custom dispatcher notification route.
         *
         * @param method non-empty unreserved notification method
         * @param handler dispatcher handler
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the method is empty, reserved or already registered as a notification
         */
        @NotNull
        public Builder notification(@NotNull final String method, @NotNull final NotificationHandler handler) {
            this.checkMethod(method);
            if (this.notifications.containsKey(method)) {
                throw new IllegalArgumentException("notification method " + method + " is already registered");
            }
            this.notifications.put(method, Objects.requireNonNull(handler, "handler"));
            return this;
        }

        /**
         * Replaces the final initialize-capability customizer.
         *
         * @param customizer function run after built-in capabilities are built
         * @return this builder
         * @throws NullPointerException if {@code customizer} is {@code null}
         */
        @NotNull
        public Builder capabilities(@NotNull final UnaryOperator<JsonObject> customizer) {
            this.capabilitiesCustomizer = Objects.requireNonNull(customizer, "customizer");
            return this;
        }

        /**
         * Snapshots every current setting into an independent single-use server.
         *
         * @return a new immutable language server
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public LanguageServer build() {
            final ServerSession.Configuration snapshot = new ServerSession.Configuration(
                    this.features,
                    new RecordingLoader(this.loader),
                    this.limits,
                    this.serverInfo,
                    this.maxConcurrentRequests,
                    this.requestDeadline,
                    this.trace,
                    this.onInitialize,
                    List.copyOf(this.typedRoutes),
                    new LinkedHashMap<>(this.rawRequests),
                    new LinkedHashMap<>(this.notifications),
                    this.capabilitiesCustomizer,
                    this.diagnosticsDebounce,
                    this.diagnosticSource,
                    this.maxDiagnosticsPerDocument,
                    this.mirrorIncludeErrors);
            return new LanguageServer(snapshot, this.transportLimits);
        }

        /**
         * Validates and reserves one request method.
         *
         * @param method candidate method
         * @throws NullPointerException if {@code method} is {@code null}
         * @throws IllegalArgumentException if the method is empty, reserved or already registered
         */
        private void checkRequestMethod(@NotNull final String method) {
            this.checkMethod(method);
            if (!this.requestMethods.add(method)) {
                throw new IllegalArgumentException("request method " + method + " is already registered");
            }
        }

        /**
         * Validates a method against empty and built-in names.
         *
         * <p>A method that became built-in after 0.1.0 is reserved only when the language registered its feature.
         *
         * @param method candidate method
         * @throws NullPointerException if {@code method} is {@code null}
         * @throws IllegalArgumentException if the method is empty or reserved
         */
        private void checkMethod(@NotNull final String method) {
            Objects.requireNonNull(method, "method");
            if (method.isEmpty()) {
                throw new IllegalArgumentException("method must not be empty");
            }
            final AddedMethods added = AddedMethods.of(method);
            if (ServerSession.RESERVED_METHODS.contains(method) || added != null && added.claimed(this.features)) {
                throw new IllegalArgumentException("method " + method + " is handled by the language server");
            }
        }
    }
}
