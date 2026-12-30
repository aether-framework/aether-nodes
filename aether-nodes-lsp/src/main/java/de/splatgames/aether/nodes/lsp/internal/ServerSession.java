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
package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.IdeLimits;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.highlight.HighlightLegend;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.rpc.RpcCodes;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.json.rpc.endpoint.IncomingNotification;
import de.splatgames.aether.nodes.json.rpc.endpoint.IncomingRequest;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.NotificationHandler;
import de.splatgames.aether.nodes.json.rpc.endpoint.RequestHandler;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcTraceEvent;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcTraceListener;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.InitializeContext;
import de.splatgames.aether.nodes.lsp.LspCodes;
import de.splatgames.aether.nodes.lsp.MessageType;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.TypedRequestHandler;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeAction;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeActionParams;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionList;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionParams;
import de.splatgames.aether.nodes.lsp.protocol.rename.LspPrepareRenameResult;
import de.splatgames.aether.nodes.lsp.protocol.rename.LspRenameParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeConfigurationParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidChangeParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeWatchedFilesParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeWorkspaceFoldersParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidCloseParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidOpenParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspDocumentFormattingParams;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentHighlight;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentLink;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentLinkParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspDocumentRangeFormattingParams;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspDocumentSymbolParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspFileEvent;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspFoldingRange;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspFoldingRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspHover;
import de.splatgames.aether.nodes.lsp.protocol.hint.LspInlayHint;
import de.splatgames.aether.nodes.lsp.protocol.hint.LspInlayHintParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeResult;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspReferenceParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspRegistration;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspRegistrationParams;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspSelectionRange;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspSelectionRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokens;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokensParams;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokensRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspServerInfo;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspSetTraceParams;
import de.splatgames.aether.nodes.lsp.protocol.signature.LspSignatureHelp;
import de.splatgames.aether.nodes.lsp.protocol.signature.LspSignatureHelpParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspTraceValue;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.ServerCapabilitiesBuilder;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.VisibleForTesting;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongFunction;
import java.util.function.UnaryOperator;

/**
 * Owns all mutable state and endpoint registrations for one language-server run.
 *
 * <p>Lifecycle and workspace mutations run on the endpoint dispatcher. Typed requests capture analysis and workspace
 * state there before running concurrently. Background diagnostics use a separate bounded virtual-thread pool. Closing
 * stops diagnostics before releasing their executor, the timer, process watcher, endpoint and host in that order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ServerSession implements AutoCloseable {

    /**
     * Methods reserved for protocol lifecycle, synchronization and the language features of 0.1.0.
     *
     * <p>The list does not grow. A request that joins the built-in features is declared in {@link AddedMethods},
     * because an existing server may have registered it itself.
     */
    public static final List<String> RESERVED_METHODS = List.of(
            "initialize",
            "initialized",
            "shutdown",
            "exit",
            "textDocument/semanticTokens/full",
            "textDocument/semanticTokens/range",
            "textDocument/documentSymbol",
            "textDocument/foldingRange",
            "textDocument/selectionRange",
            "textDocument/documentLink",
            "textDocument/hover",
            "textDocument/definition",
            "textDocument/references",
            "textDocument/documentHighlight",
            "textDocument/formatting",
            "textDocument/rangeFormatting",
            "textDocument/didOpen",
            "textDocument/didChange",
            "textDocument/didClose",
            "workspace/didChangeConfiguration",
            "workspace/didChangeWatchedFiles",
            "workspace/didChangeWorkspaceFolders",
            "$/setTrace",
            "$/cancelRequest");

    /**
     * Pause between changes after which the client is asked to repeat requests that got no answer.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final Duration REFRESH_PAUSE = Duration.ofMillis(250);

    /**
     * Immutable session configuration.
     */
    @NotNull
    private final Configuration configuration;

    /**
     * Protocol-independent analysis host.
     */
    @NotNull
    private final AnalysisHost host;

    /**
     * Lifecycle filter.
     */
    @NotNull
    private final LifecycleGate gate = new LifecycleGate();

    /**
     * Client channel.
     */
    @NotNull
    private final ClientChannel channel = new ClientChannel(this.gate);

    /**
     * Open document registry.
     */
    @NotNull
    private final DocumentStore documents = new DocumentStore(this.channel::report);

    /**
     * Shared timer.
     */
    @NotNull
    private final ServerTimer timer = new ServerTimer();

    /**
     * Bounded virtual-thread pool for background diagnostics jobs.
     */
    @NotNull
    private final ExecutorService diagnosticsExecutor;

    /**
     * Debounced diagnostics contribution scheduler.
     */
    @NotNull
    private final DiagnosticsScheduler diagnostics;

    /**
     * Decides when the client loads inlay hints again.
     *
     * @since 0.2.0
     */
    @NotNull
    private final InlayHintRefresher inlayHints;

    /**
     * JSON-RPC endpoint.
     */
    @NotNull
    private final JsonRpcEndpoint endpoint;

    /**
     * Client process watcher.
     */
    @NotNull
    private final ClientProcessWatcher watcher;

    /**
     * Positive client process identifier supplied when the launcher starts this session.
     */
    private final long launcherClientProcessId;

    /**
     * Held while documents, host and scheduled diagnostics change together.
     *
     * @since 0.2.0
     */
    @NotNull
    private final ReentrantLock workspace = new ReentrantLock();

    /**
     * Decides whether the edits of an answer still fit.
     *
     * @since 0.2.0
     */
    @NotNull
    private final ClosedFileCheck closedFiles;

    /**
     * Initialized client capability view.
     */
    @NotNull
    private volatile ClientCapabilities client = ClientCapabilities.empty();

    /**
     * History of workspace changes that lets cancelled requests run again.
     *
     * @since 0.2.0
     */
    @NotNull
    private final WorkspaceRevisions revisions = new WorkspaceRevisions();

    /**
     * Refresh requests that wait for a pause between changes, guarded by the set itself.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Set<String> waitingRefreshes = new HashSet<>();

    /**
     * Current workspace-root URI spellings.
     */
    @NotNull
    private volatile List<String> roots = List.of();

    /**
     * Guards idempotent closure.
     */
    private boolean closed;

    /**
     * Builds one endpoint and registers all protocol routes.
     *
     * @param configuration immutable server configuration
     * @param host analysis host owned by this session
     * @param transport message transport transferred to the endpoint
     * @param clientProcessId positive launcher client id, or zero for none
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public ServerSession(@NotNull final Configuration configuration,
                         @NotNull final AnalysisHost host,
                         @NotNull final MessageTransport transport,
                         final long clientProcessId) {
        this(configuration, host, transport, clientProcessId, null, null, false);
    }

    /**
     * Builds one endpoint with a supplied process probe for deterministic lifecycle tests.
     *
     * <p>The production constructor uses the system process probe and its one-second interval. This overload permits a
     * test to emulate an unavailable or exited client without creating a child process.
     *
     * @param configuration immutable server configuration
     * @param host analysis host owned by this session
     * @param transport message transport transferred to the endpoint
     * @param clientProcessId positive launcher client id, or zero for none
     * @param processProbe lookup of a positive process id to its liveness probe
     * @param processPollInterval positive delay between liveness probes
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public ServerSession(@NotNull final Configuration configuration,
                         @NotNull final AnalysisHost host,
                         @NotNull final MessageTransport transport,
                         final long clientProcessId,
                         @NotNull final LongFunction<@Nullable BooleanSupplier> processProbe,
                         @NotNull final Duration processPollInterval) {
        this(configuration, host, transport, clientProcessId,
                Objects.requireNonNull(processProbe, "processProbe"),
                Objects.requireNonNull(processPollInterval, "processPollInterval"), true);
    }

    /**
     * Builds one endpoint with either the production watcher or a supplied deterministic watcher.
     *
     * @param configuration immutable server configuration
     * @param host analysis host owned by this session
     * @param transport message transport transferred to the endpoint
     * @param clientProcessId positive launcher client id, or zero for none
     * @param processProbe optional test liveness probe
     * @param processPollInterval optional test polling interval
     * @param useTestWatcher whether to construct the supplied deterministic watcher
     * @throws NullPointerException if configuration, host, transport, or a selected watcher collaborator is
     *                              {@code null}
     */
    private ServerSession(@NotNull final Configuration configuration,
                          @NotNull final AnalysisHost host,
                          @NotNull final MessageTransport transport,
                          final long clientProcessId,
                          @Nullable final LongFunction<@Nullable BooleanSupplier> processProbe,
                          @Nullable final Duration processPollInterval,
                          final boolean useTestWatcher) {
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.host = Objects.requireNonNull(host, "host");
        Objects.requireNonNull(transport, "transport");
        this.closedFiles = new ClosedFileCheck(configuration.loader(), this::settledRevision, this::diskChanged);
        this.diagnosticsExecutor = Executors.newFixedThreadPool(
                configuration.maxConcurrentRequests(),
                Thread.ofVirtual().name("language-server-diagnostics-", 0).factory());
        final String configuredDiagnosticSource = configuration.diagnosticSource();
        final String diagnosticSource = configuredDiagnosticSource == null
                ? configuration.features().languageId() : configuredDiagnosticSource;
        this.diagnostics = new DiagnosticsScheduler(
                new DiagnosticsScheduler.Settings(
                        configuration.diagnosticsDebounce(),
                        diagnosticSource,
                        configuration.maxDiagnosticsPerDocument(),
                        configuration.mirrorIncludeErrors()),
                this.documents,
                this::newScope,
                this.diagnosticsExecutor,
                this.timer::schedule,
                (uri, version, values) -> this.channel.notify(
                        "textDocument/publishDiagnostics",
                        LspPublishDiagnosticsParams.CODEC.encode(
                                new LspPublishDiagnosticsParams(uri, version, values))),
                failure -> this.reportFailure("textDocument/publishDiagnostics", failure));
        this.inlayHints = new InlayHintRefresher(
                this::requestInlayHintRefresh, path -> this.documents.find(path) != null, this.timer::schedule,
                configuration.diagnosticsDebounce());

        final JsonRpcEndpoint.Builder builder = JsonRpcEndpoint.builder(transport)
                .name("language-server")
                .answerHeartbeats(false)
                .heartbeat(null)
                .maxConcurrentWork(configuration.maxConcurrentRequests())
                .dispatchFilter(this.gate)
                .errorMapper(this::mapRawFailure)
                .trace(this::trace);
        this.registerBuiltIns(builder);
        for (final TypedRoute<?, ?> route : configuration.typedRoutes()) {
            builder.onRequest(route.method(), request -> route.dispatch(request, this));
        }
        for (final Map.Entry<String, RequestHandler> entry : configuration.rawRequests().entrySet()) {
            builder.onRequest(entry.getKey(), entry.getValue());
        }
        for (final Map.Entry<String, NotificationHandler> entry : configuration.notifications().entrySet()) {
            builder.onNotification(entry.getKey(), entry.getValue());
        }
        this.endpoint = builder.build();
        this.channel.setEndpoint(this.endpoint);
        this.launcherClientProcessId = clientProcessId;
        this.watcher = !useTestWatcher
                ? ClientProcessWatcher.system(this.timer, this::clientExited)
                : new ClientProcessWatcher(this.timer,
                        Objects.requireNonNull(processPollInterval, "processPollInterval"),
                        Objects.requireNonNull(processProbe, "processProbe"), this::clientExited);
    }

    /**
     * Starts endpoint worker threads before arming the launcher-supplied client-process watch.
     *
     * <p>Arming the watch only after startup lets an already dead client terminate a running endpoint, which preserves
     * the server's ordinary close and exit-code path.
     *
     * @throws IllegalStateException if the endpoint was already started or closed
     */
    public void start() {
        this.endpoint.start();
        if (this.launcherClientProcessId > 0) {
            this.watcher.watch(this.launcherClientProcessId);
        }
    }

    /**
     * Returns the endpoint termination future owner.
     *
     * @return running endpoint
     */
    @NotNull
    public JsonRpcEndpoint endpoint() {
        return this.endpoint;
    }

    /**
     * Captures current analysis, client and workspace roots on the dispatcher.
     *
     * @return immutable request scope
     */
    @NotNull
    public RequestScope newScope() {
        return new RequestScope(this.host.snapshot(), this.client, this.channel, this.documents, this.roots,
                this.diagnostics, this.closedFiles);
    }

    /**
     * Returns the history of workspace changes.
     *
     * @return history shared by all requests of this session
     * @since 0.2.0
     */
    @NotNull
    WorkspaceRevisions revisions() {
        return this.revisions;
    }

    /**
     * Returns the check that code actions and renames of this session share.
     *
     * <p>A test asks it while a change is being applied, which no request can be timed to do.
     *
     * @return comparison of closed files with the disk
     * @since 0.2.0
     */
    @NotNull
    @VisibleForTesting
    ClosedFileCheck closedFiles() {
        return this.closedFiles;
    }

    /**
     * Asks the client to repeat a kind of request as soon as no change has arrived for a moment.
     *
     * <p>The protocol offers this for semantic tokens, folding ranges and inlay hints only. An immediate refresh would
     * lead the client into the same changes that just prevented the answer. Several requests share one waiting
     * refresh. After shutdown and exit the client channel drops it.
     *
     * @param method request method that ended without an answer although its document did not change
     * @since 0.2.0
     */
    void refreshAfterPause(@NotNull final String method) {
        switch (method) {
            case "textDocument/semanticTokens/full", "textDocument/semanticTokens/range" ->
                    this.refreshAfterPause("workspace/semanticTokens/refresh", this::requestSemanticTokensRefresh);
            case "textDocument/foldingRange" ->
                    this.refreshAfterPause("workspace/foldingRange/refresh", this::requestFoldingRangeRefresh);
            case "textDocument/inlayHint" -> this.inlayHints.lost();
            default -> {
                // The protocol has no refresh for this request.
            }
        }
    }

    /**
     * Schedules one refresh unless the same one already waits.
     *
     * @param refresh refresh request method
     * @param send sends the refresh when both sides support it
     * @since 0.2.0
     */
    private void refreshAfterPause(@NotNull final String refresh, @NotNull final Runnable send) {
        synchronized (this.waitingRefreshes) {
            if (this.waitingRefreshes.add(refresh)) {
                this.awaitPause(refresh, send, this.revisions.number());
            }
        }
    }

    /**
     * Sends a waiting refresh after a pause and waits once more when a change arrived meanwhile.
     *
     * <p>{@link InlayHintRefresher} waits for a pause too, but starts its longer one again with every change it is told
     * about and can be told to stop. Here one lost request starts the wait, and nobody reports later changes.
     *
     * @param refresh refresh request method
     * @param send sends the refresh when both sides support it
     * @param seen number of changes at the start of the pause
     * @since 0.2.0
     */
    @SuppressWarnings("FutureReturnValueIgnored")
    private void awaitPause(@NotNull final String refresh, @NotNull final Runnable send, final long seen) {
        this.timer.schedule(() -> {
            synchronized (this.waitingRefreshes) {
                final long current = this.revisions.number();
                if (current != seen) {
                    this.awaitPause(refresh, send, current);
                    return;
                }
                this.waitingRefreshes.remove(refresh);
                send.run();
            }
        }, REFRESH_PAUSE);
    }

    /**
     * Returns the request deadline.
     *
     * @return positive duration, or {@code null} when disabled
     */
    @Nullable
    public Duration requestDeadline() {
        return this.configuration.requestDeadline();
    }

    /**
     * Returns the session timer.
     *
     * @return timer shared by request deadlines and process polling
     */
    @NotNull
    public ServerTimer timer() {
        return this.timer;
    }

    /**
     * Returns the client channel.
     *
     * @return non-blocking endpoint channel
     */
    @NotNull
    public ClientChannel channel() {
        return this.channel;
    }

    /**
     * Returns the process status selected by the lifecycle gate.
     *
     * @return zero only for shutdown followed by exit; otherwise one
     */
    public int exitCode() {
        return this.gate.exitCode();
    }

    /**
     * Closes every owned resource in diagnostics, timer, watcher, endpoint and host order.
     */
    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        this.inlayHints.stop();
        Throwable failure = null;
        try {
            this.diagnostics.close();
        } catch (final Throwable thrown) {
            failure = thrown;
        }
        try {
            this.diagnosticsExecutor.shutdownNow();
        } catch (final Throwable thrown) {
            failure = combine(failure, thrown);
        }
        try {
            this.timer.close();
        } catch (final Throwable thrown) {
            failure = combine(failure, thrown);
        }
        try {
            this.watcher.close();
        } catch (final Throwable thrown) {
            failure = combine(failure, thrown);
        }
        try {
            this.endpoint.close();
        } catch (final Throwable thrown) {
            failure = combine(failure, thrown);
        }
        try {
            this.host.close();
        } catch (final Throwable thrown) {
            failure = combine(failure, thrown);
        }
        rethrow(failure);
    }

    /**
     * Registers protocol lifecycle, synchronization and language-feature handlers.
     *
     * @param builder endpoint builder
     */
    private void registerBuiltIns(@NotNull final JsonRpcEndpoint.Builder builder) {
        final HighlightLegend legend = this.configuration.features().highlightLegend();
        builder.onRequest("initialize", this::initialize);
        builder.onNotification("initialized", ignored -> this.initialized());
        builder.onRequest("shutdown", ignored -> {
            this.diagnostics.stop();
            this.inlayHints.stop();
            this.gate.markShutdown();
            return RpcWork.result(JsonNull.INSTANCE);
        });
        builder.onNotification("exit", ignored -> {
            this.gate.markExited();
            this.endpoint.close();
        });
        this.feature(builder,
                "textDocument/semanticTokens/full",
                LspSemanticTokensParams.CODEC,
                LspSemanticTokens.CODEC,
                (params, context) -> FeatureHandlers.semanticTokensFull(params, context, legend));
        this.feature(builder,
                "textDocument/semanticTokens/range",
                LspSemanticTokensRangeParams.CODEC,
                LspSemanticTokens.CODEC,
                (params, context) -> FeatureHandlers.semanticTokensRange(params, context, legend));
        this.feature(builder,
                "textDocument/documentSymbol",
                LspDocumentSymbolParams.CODEC,
                JsonCodecs.RAW,
                FeatureHandlers::documentSymbols);
        if (AddedMethods.CODE_ACTIONS.active(this.configuration.features(), this.configuration.requestMethods())) {
            final CodeActionHandlers codeActions =
                    new CodeActionHandlers(this.diagnostics::sourcesOf, this.closedFiles);
            this.feature(builder,
                    "textDocument/codeAction",
                    LspCodeActionParams.CODEC,
                    JsonCodecs.listOf(LspCodeAction.CODEC),
                    codeActions::codeActions);
            this.feature(builder,
                    "codeAction/resolve",
                    Wire.OBJECT_CODEC,
                    Wire.OBJECT_CODEC,
                    codeActions::resolve);
        }
        this.feature(builder,
                "textDocument/foldingRange",
                LspFoldingRangeParams.CODEC,
                JsonCodecs.listOf(LspFoldingRange.CODEC),
                FeatureHandlers::foldingRanges);
        if (AddedMethods.INLAY_HINTS.active(this.configuration.features(), this.configuration.requestMethods())) {
            final InlayHintHandlers hints = new InlayHintHandlers(this.inlayHints);
            this.feature(builder,
                    "textDocument/inlayHint",
                    LspInlayHintParams.CODEC,
                    JsonCodecs.listOf(LspInlayHint.CODEC),
                    hints::hints);
            this.feature(builder,
                    "inlayHint/resolve",
                    Wire.OBJECT_CODEC,
                    Wire.OBJECT_CODEC,
                    InlayHintHandlers::resolve);
        }
        this.feature(builder,
                "textDocument/selectionRange",
                LspSelectionRangeParams.CODEC,
                JsonCodecs.listOf(LspSelectionRange.CODEC),
                FeatureHandlers::selectionRanges);
        this.feature(builder,
                "textDocument/documentLink",
                LspDocumentLinkParams.CODEC,
                JsonCodecs.listOf(LspDocumentLink.CODEC),
                FeatureHandlers::documentLinks);
        this.feature(builder,
                "textDocument/hover",
                LspTextDocumentPositionParams.CODEC,
                LspHover.CODEC,
                FeatureHandlers::hover);
        if (AddedMethods.COMPLETION.active(this.configuration.features(), this.configuration.requestMethods())) {
            this.feature(builder,
                    "textDocument/completion",
                    LspCompletionParams.CODEC,
                    LspCompletionList.CODEC,
                    CompletionHandlers::complete);
            // A client inserts the chosen word while it waits for the answer, which changes the document.
            final TypedRoute<JsonObject, JsonObject> resolve = TypedRoute.repeatableAfterEdits(
                    "completionItem/resolve", Wire.OBJECT_CODEC, Wire.OBJECT_CODEC, CompletionHandlers::resolve);
            builder.onRequest(resolve.method(), request -> resolve.dispatch(request, this));
        }
        if (AddedMethods.SIGNATURE_HELP.active(this.configuration.features(), this.configuration.requestMethods())) {
            this.feature(builder,
                    "textDocument/signatureHelp",
                    LspSignatureHelpParams.CODEC,
                    LspSignatureHelp.CODEC,
                    SignatureHandlers::signatureHelp);
        }
        this.feature(builder,
                "textDocument/definition",
                LspTextDocumentPositionParams.CODEC,
                JsonCodecs.RAW,
                FeatureHandlers::definition);
        final TypedRoute<LspReferenceParams, FeatureHandlers.Found> references = TypedRoute.repeatable(
                "textDocument/references", LspReferenceParams.CODEC, FeatureHandlers.Found.CODEC,
                FeatureHandlers::references)
                .withFollowUp(found -> this.showNotice(found.notice()));
        builder.onRequest(references.method(), request -> references.dispatch(request, this));
        this.feature(builder,
                "textDocument/documentHighlight",
                LspTextDocumentPositionParams.CODEC,
                JsonCodecs.listOf(LspDocumentHighlight.CODEC),
                FeatureHandlers::documentHighlights);
        this.feature(builder,
                "textDocument/formatting",
                LspDocumentFormattingParams.CODEC,
                JsonCodecs.listOf(LspTextEdit.CODEC),
                FeatureHandlers::formatting);
        this.feature(builder,
                "textDocument/rangeFormatting",
                LspDocumentRangeFormattingParams.CODEC,
                JsonCodecs.listOf(LspTextEdit.CODEC),
                FeatureHandlers::rangeFormatting);
        if (AddedMethods.RENAME.active(this.configuration.features(), this.configuration.requestMethods())) {
            final RenameHandlers renames = new RenameHandlers(this.closedFiles);
            this.feature(builder,
                    "textDocument/prepareRename",
                    LspTextDocumentPositionParams.CODEC,
                    LspPrepareRenameResult.CODEC,
                    renames::prepareRename);
            final TypedRoute<LspRenameParams, RenameHandlers.Renamed> rename = TypedRoute.repeatable(
                    "textDocument/rename", LspRenameParams.CODEC, RenameHandlers.Renamed.CODEC, renames::rename)
                    .withFollowUp(renamed -> this.showNotice(renamed.notice()));
            builder.onRequest(rename.method(), request -> rename.dispatch(request, this));
        }
        builder.onNotification("textDocument/didOpen", notification -> this.decode(
                notification, LspDidOpenParams.CODEC, this.exclusively(this::didOpen)));
        builder.onNotification("textDocument/didChange", notification -> this.decode(
                notification, LspDidChangeParams.CODEC, this.exclusively(this::didChange)));
        builder.onNotification("textDocument/didClose", notification -> this.decode(
                notification, LspDidCloseParams.CODEC, this.exclusively(this::didClose)));
        builder.onNotification("workspace/didChangeConfiguration", notification -> this.decode(
                notification, LspDidChangeConfigurationParams.CODEC, this.exclusively(this::configurationChanged)));
        builder.onNotification("workspace/didChangeWatchedFiles", notification -> this.decode(
                notification, LspDidChangeWatchedFilesParams.CODEC, this::watchedFiles));
        builder.onNotification("workspace/didChangeWorkspaceFolders", notification -> this.decode(
                notification, LspDidChangeWorkspaceFoldersParams.CODEC, this.exclusively(this::workspaceFolders)));
        builder.onNotification("$/setTrace", notification -> this.decode(
                notification, LspSetTraceParams.CODEC, params -> this.channel.setTrace(params.value())));
    }

    /**
     * Registers one typed language-feature request route.
     *
     * <p>Every built-in feature only reads the workspace, so its requests may run again after a change.
     *
     * @param <P> decoded parameter type
     * @param <R> encoded result type
     * @param builder endpoint builder
     * @param method exact protocol request method
     * @param params parameter codec
     * @param result result codec
     * @param handler typed request handler
     */
    private <P, R> void feature(@NotNull final JsonRpcEndpoint.Builder builder,
            @NotNull final String method,
            @NotNull final JsonCodec<P> params,
            @NotNull final JsonCodec<R> result,
            @NotNull final TypedRequestHandler<P, R> handler) {
        final TypedRoute<P, R> route = TypedRoute.repeatable(method, params, result, handler);
        builder.onRequest(route.method(), request -> route.dispatch(request, this));
    }

    /**
     * Handles the only initialize request and publishes state only after every hook and customizer succeeds.
     *
     * @param request incoming initialize request
     * @return immediate encoded initialize result
     * @throws RpcException if parameters are invalid or initialization cannot complete
     */
    @NotNull
    private RpcWork initialize(@NotNull final IncomingRequest request) {
        final LspInitializeParams params = request.params(LspInitializeParams.CODEC);
        final ClientCapabilities decodedClient = ClientCapabilities.of(params.capabilities());
        final List<String> decodedRoots = roots(params);
        final LspTraceValue decodedTrace = params.trace() == null ? LspTraceValue.OFF : params.trace();
        if (params.processId() != null && params.processId() > 0) {
            this.watcher.watch(params.processId());
        }
        try {
            final String clientName = params.clientInfo() == null ? null : params.clientInfo().name();
            final String clientVersion = params.clientInfo() == null ? null : params.clientInfo().version();
            if (this.configuration.onInitialize() != null) {
                this.configuration.onInitialize().accept(new InitializeContext(
                        params.initializationOptions(), decodedRoots, decodedClient, clientName, clientVersion));
            }
            JsonObject capabilities = AddedMethods.withoutReplaced(
                    ServerCapabilitiesBuilder.of(this.configuration.features(), decodedClient).build(),
                    this.configuration.requestMethods());
            if (this.configuration.capabilitiesCustomizer() != null) {
                capabilities = Objects.requireNonNull(
                        this.configuration.capabilitiesCustomizer().apply(capabilities),
                        "capabilities customizer returned null");
            }
            this.client = decodedClient;
            this.roots = decodedRoots;
            this.apply(this.foldersChange(decodedRoots, Set.of()), List.of());
            this.channel.setTrace(decodedTrace);
            this.gate.markInitialized();
            return RpcWork.result(LspInitializeResult.CODEC.encode(
                    new LspInitializeResult(capabilities, this.configuration.serverInfo())));
        } catch (final RpcException failure) {
            throw failure;
        } catch (final VirtualMachineError failure) {
            throw failure;
        } catch (final Throwable failure) {
            this.channel.report(LspCodes.REQUEST_FAILED,
                    Arg.code("method", "initialize"),
                    Arg.text("exception", ClientChannel.exceptionText(failure)));
            FailureLog.requestFailed(System.err, "initialize", failure);
            throw new RpcException(RpcError.of(RpcErrorCodes.INTERNAL_ERROR, "request initialize failed"), failure);
        }
    }

    /**
     * Registers watched files once after the initialized notification.
     */
    @SuppressWarnings("FutureReturnValueIgnored")
    private void initialized() {
        if (!this.gate.markInitializedNotified()
                || !this.client.supports(ProtocolFeature.WATCHED_FILES_DYNAMIC_REGISTRATION)) {
            return;
        }
        final String glob = watchedFilesGlob(this.configuration.features());
        if (glob == null) {
            return;
        }
        final JsonObject options = JsonObject.builder()
                .put("watchers", JsonArray.of(List.of(
                        JsonObject.builder().put("globPattern", glob).build())))
                .build();
        final LspRegistration registration = new LspRegistration(
                "aether-nodes/watched-files", "workspace/didChangeWatchedFiles", options);
        this.channel.request("client/registerCapability",
                LspRegistrationParams.CODEC.encode(new LspRegistrationParams(List.of(registration))));
    }

    /**
     * Applies a change to the analysis host and leads the requests it cancels to the new revision.
     *
     * <p>Every change of the host belongs here. A request that is cancelled by a direct change is not repeated. Once
     * requests can run, the caller holds the workspace lock, because the history takes one change at a time.
     *
     * @param change workspace change
     * @param documents documents whose own content the change replaces
     * @since 0.2.0
     */
    private void apply(@NotNull final WorkspaceChange change, @NotNull final List<VfsPath> documents) {
        this.apply(change, documents, List.of());
    }

    /**
     * Applies a change to the analysis host that drops the kept disk texts of files.
     *
     * <p>The loader has to forget the files before the host does, see {@link RecordingLoader#forget}. In between, a
     * request does not find them among the files to compare. That is safe only as a part of the change, where
     * {@link #settledRevision} already outdates every request.
     *
     * @param change workspace change
     * @param documents documents whose own content the change replaces
     * @param dropped files whose disk texts the change drops
     * @since 0.2.0
     */
    private void apply(@NotNull final WorkspaceChange change, @NotNull final List<VfsPath> documents,
                       @NotNull final Collection<VfsPath> dropped) {
        this.revisions.change(documents, () -> {
            this.configuration.loader().forget(dropped);
            this.host.apply(change);
        }, this::newScope);
    }

    /**
     * Returns the revision that an answer has to belong to.
     *
     * @return latest revision of the host, or zero, which no analysis has, while a change is being applied
     * @since 0.2.0
     */
    private long settledRevision() {
        // In this order: a change that ends between the two reads has raised the revision by then.
        return this.revisions.isChanging() ? 0L : this.host.revision();
    }

    /**
     * Opens one overlay under the diagnostics mutation protocol. Inlay hints of other documents may depend on it.
     *
     * @param params decoded open parameters
     */
    private void didOpen(@NotNull final LspDidOpenParams params) {
        final VfsPath path;
        try {
            path = DocumentUris.toPath(params.textDocument().uri());
        } catch (final IllegalArgumentException ignored) {
            this.documents.open(params);
            return;
        }
        this.diagnostics.cancelAll();
        final WorkspaceChange change = this.documents.open(params);
        if (change != null) {
            this.apply(change, List.of(path));
            this.inlayHints.changed(path);
        }
        this.diagnostics.scheduleAll(this.documents.openPaths());
    }

    /**
     * Applies ordered document changes under the diagnostics mutation protocol. A change without content refreshes no
     * inlay hints.
     *
     * @param params decoded change parameters
     */
    private void didChange(@NotNull final LspDidChangeParams params) {
        final VfsPath path;
        try {
            path = DocumentUris.toPath(params.textDocument().uri());
        } catch (final IllegalArgumentException ignored) {
            this.documents.change(params);
            return;
        }
        if (this.documents.find(path) == null) {
            this.documents.change(params);
            return;
        }
        this.diagnostics.cancelAll();
        final WorkspaceChange change = this.documents.change(params);
        if (change != null) {
            this.apply(change, List.of(path));
            this.inlayHints.changed(path);
        }
        this.diagnostics.scheduleAll(this.documents.openPaths());
    }

    /**
     * Closes one overlay, clears its contribution and reschedules remaining sources.
     *
     * @param params decoded close parameters
     */
    private void didClose(@NotNull final LspDidCloseParams params) {
        final VfsPath path;
        try {
            path = DocumentUris.toPath(params.textDocument().uri());
        } catch (final IllegalArgumentException ignored) {
            this.documents.close(params);
            return;
        }
        if (this.documents.find(path) == null) {
            this.documents.close(params);
            return;
        }
        this.diagnostics.cancelAll();
        final WorkspaceChange change = this.documents.close(params);
        if (change != null) {
            this.apply(change, List.of(path));
            this.diagnostics.sourceClosed(path);
            this.inlayHints.closed(path);
        }
        this.diagnostics.scheduleAll(this.documents.openPaths());
    }

    /**
     * Applies flattened settings, reschedules diagnostics and requests semantic-token, folding and inlay-hint
     * refreshes when supported.
     *
     * @param params decoded configuration parameters
     */
    private void configurationChanged(@NotNull final LspDidChangeConfigurationParams params) {
        this.diagnostics.cancelAll();
        this.apply(WorkspaceChange.builder()
                .settings(SettingsFlattener.flatten(params.settings()))
                .build(), List.of());
        this.diagnostics.scheduleAll(this.documents.openPaths());
        this.requestSemanticTokensRefresh();
        this.requestFoldingRangeRefresh();
        this.inlayHints.everything();
    }

    /**
     * Applies watched-file invalidations in notification order.
     *
     * @param params decoded file events
     */
    private void watchedFiles(@NotNull final LspDidChangeWatchedFilesParams params) {
        final List<VfsPath> changed = new ArrayList<>(params.changes().size());
        for (final LspFileEvent event : params.changes()) {
            try {
                changed.add(DocumentUris.toPath(event.uri()));
            } catch (final IllegalArgumentException failure) {
                this.channel.report(LspCodes.INVALID_URI,
                        Arg.path("uri", ClientChannel.bounded(event.uri())));
            }
        }
        this.diskChanged(changed);
    }

    /**
     * Drops the kept disk texts of files, so that the next read loads them again.
     *
     * <p>Diagnostics are computed again and the client is asked to refresh what it shows. This is the only workspace
     * change that a request thread may make, outside of any snapshot and provider call. The lock keeps it apart from
     * the changes of the dispatcher: between a new version in the document store and the new text in the host,
     * diagnostics scheduled here would name the version of a text they were not made for.
     *
     * @param paths changed files in notification order; an empty collection changes nothing
     * @throws NullPointerException if {@code paths} or an element is {@code null}
     * @throws IllegalStateException if the host is closed or the caller runs in a provider or loader
     * @since 0.2.0
     */
    void diskChanged(@NotNull final Collection<VfsPath> paths) {
        Objects.requireNonNull(paths, "paths");
        if (paths.isEmpty()) {
            return;
        }
        // Changes nothing, but fails for a closed host and in a provider before the loader has forgotten a file.
        this.host.apply(WorkspaceChange.builder().build());
        final WorkspaceChange.Builder change = WorkspaceChange.builder();
        paths.forEach(change::diskChanged);
        this.workspace.lock();
        try {
            // An open document shows the text of its editor, so a change of its file leaves the document as it is.
            final List<VfsPath> visible = paths.stream().filter(path -> this.documents.find(path) == null).toList();
            this.diagnostics.cancelAll();
            this.apply(change.build(), visible, paths);
            this.diagnostics.scheduleAll(this.documents.openPaths());
        } finally {
            this.workspace.unlock();
        }
        this.requestSemanticTokensRefresh();
        this.requestFoldingRangeRefresh();
        this.inlayHints.everything();
    }

    /**
     * Keeps a workspace change of the dispatcher apart from {@link #diskChanged(Collection)} on a request thread.
     *
     * @param <P> decoded parameter type
     * @param change change of documents and host with its diagnostics schedule
     * @return the change under the workspace lock
     * @since 0.2.0
     */
    @NotNull
    private <P> Consumer<P> exclusively(@NotNull final Consumer<P> change) {
        return params -> {
            this.workspace.lock();
            try {
                change.accept(params);
            } finally {
                this.workspace.unlock();
            }
        };
    }

    /**
     * Updates workspace-root URI spellings in protocol order and hands changed folders to the analysis host.
     *
     * <p>Removal deletes every matching occurrence while additions retain the initialized spelling and append only a
     * URI that is not already present. The linked sets make membership and removal linear in the event and root counts,
     * while {@code next} preserves duplicate roots supplied at initialization until a matching removal.
     *
     * @param params decoded folder event
     */
    private void workspaceFolders(@NotNull final LspDidChangeWorkspaceFoldersParams params) {
        final Set<String> removedUris = new LinkedHashSet<>();
        for (final LspWorkspaceFolder removed : params.event().removed()) {
            removedUris.add(removed.uri());
        }
        final List<String> next = new ArrayList<>(this.roots.size() + params.event().added().size());
        final Set<String> presentUris = new LinkedHashSet<>();
        for (final String root : this.roots) {
            if (!removedUris.contains(root)) {
                next.add(root);
                presentUris.add(root);
            }
        }
        for (final LspWorkspaceFolder added : params.event().added()) {
            if (presentUris.add(added.uri())) {
                next.add(added.uri());
            }
        }
        if (next.equals(this.roots)) {
            return;
        }
        final WorkspaceChange change = this.foldersChange(next, new HashSet<>(this.roots));
        this.roots = List.copyOf(next);
        this.diagnostics.cancelAll();
        this.apply(change, List.of());
        this.diagnostics.scheduleAll(this.documents.openPaths());
        this.requestSemanticTokensRefresh();
        this.requestFoldingRangeRefresh();
        this.inlayHints.everything();
    }

    /**
     * Converts the workspace roots to the folders of the analysis host.
     *
     * <p>A root that is not a valid document URI is left out. It is reported once, when it appears.
     *
     * @param uris root URIs in the order of the client
     * @param known root URIs that were there before
     * @return a change that replaces the folders
     * @since 0.2.0
     */
    @NotNull
    private WorkspaceChange foldersChange(@NotNull final List<String> uris, @NotNull final Set<String> known) {
        final List<VfsPath> folders = new ArrayList<>(uris.size());
        for (final String uri : uris) {
            try {
                folders.add(DocumentUris.toPath(uri));
            } catch (final IllegalArgumentException failure) {
                if (!known.contains(uri)) {
                    this.channel.report(LspCodes.INVALID_URI, Arg.path("uri", ClientChannel.bounded(uri)));
                }
            }
        }
        return WorkspaceChange.builder().folders(folders).build();
    }

    /**
     * Requests a complete semantic-token refresh when both server and client support it.
     */
    @SuppressWarnings("FutureReturnValueIgnored")
    private void requestSemanticTokensRefresh() {
        if (this.configuration.features().supports(LanguageFeatures.Feature.HIGHLIGHTING)
                && this.client.supports(ProtocolFeature.SEMANTIC_TOKENS_REFRESH)) {
            this.channel.request("workspace/semanticTokens/refresh", null);
        }
    }

    /**
     * Requests a complete folding-range refresh when both server and client support it.
     */
    @SuppressWarnings("FutureReturnValueIgnored")
    private void requestFoldingRangeRefresh() {
        if (this.configuration.features().supports(LanguageFeatures.Feature.FOLDING)
                && this.client.supports(ProtocolFeature.FOLDING_RANGE_REFRESH)) {
            this.channel.request("workspace/foldingRange/refresh", null);
        }
    }

    /**
     * Requests that all inlay hints are loaded again when the server computes them, the client supports it and the
     * session has not begun to end.
     *
     * @since 0.2.0
     */
    @SuppressWarnings("FutureReturnValueIgnored")
    private void requestInlayHintRefresh() {
        if (AddedMethods.INLAY_HINTS.active(this.configuration.features(), this.configuration.requestMethods())
                && this.client.supports(ProtocolFeature.INLAY_HINT_REFRESH)
                && this.gate.state() == LifecycleGate.State.INITIALIZED) {
            this.channel.request("workspace/inlayHint/refresh", null);
        }
    }

    /**
     * Shows what the language says about an answer that was sent.
     *
     * @param notice one line for the user, or {@code null} when there is nothing to say
     * @since 0.2.0
     */
    private void showNotice(@Nullable final String notice) {
        if (notice != null) {
            this.channel.showMessage(MessageType.INFO, notice);
        }
    }

    /**
     * Reports one isolated failure that fails no request through the ordinary request-failure code.
     *
     * @param method protocol method whose work failed in part
     * @param failure unexpected failure
     * @since 0.2.0
     */
    private void reportFailure(@NotNull final String method, @NotNull final Throwable failure) {
        this.channel.report(LspCodes.REQUEST_FAILED,
                Arg.code("method", method),
                Arg.text("exception", ClientChannel.exceptionText(failure)));
        FailureLog.requestFailed(System.err, method, failure);
    }

    /**
     * Decodes a built-in notification and logs invalid parameters because notifications have no response.
     *
     * @param <P> decoded parameter type
     * @param notification incoming notification
     * @param codec parameter codec
     * @param action state mutation
     */
    private <P> void decode(@NotNull final IncomingNotification notification,
                            @NotNull final JsonCodec<P> codec,
                            @NotNull final Consumer<P> action) {
        try {
            action.accept(notification.params(codec));
        } catch (final JsonDecodeException failure) {
            this.channel.logMessage(MessageType.WARNING,
                    "warning[" + RpcCodes.INVALID_MESSAGE.id() + "]: invalid JSON-RPC message: invalid params of "
                            + notification.method() + ": " + ClientChannel.bounded(failure.getMessage()));
        }
    }

    /**
     * Maps raw-route query cancellation to protocol-specific errors.
     *
     * @param method request method
     * @param failure request failure
     * @param cancelledByPeer whether the peer cancelled
     * @return mapped error, or {@code null} for endpoint mapping
     */
    @Nullable
    private RpcError mapRawFailure(@NotNull final String method,
                                   @NotNull final Throwable failure,
                                   final boolean cancelledByPeer) {
        if (failure instanceof QueryCancelledException cancelled) {
            return switch (cancelled.reason()) {
                case NEW_REVISION -> RpcError.of(RpcErrorCodes.CONTENT_MODIFIED, "content modified");
                case CLOSED -> RpcError.of(RpcErrorCodes.REQUEST_CANCELLED,
                        "the language server is shutting down");
                case REQUESTED -> null;
            };
        }
        return null;
    }

    /**
     * Records exit intent before dispatch can be preempted by peer closure, then forwards traces and user events.
     *
     * <p>The endpoint emits inbound message traces before dispatcher admission. Recording {@code exit} here preserves
     * the protocol status when a client closes its stream immediately after sending the notification.
     *
     * @param event endpoint trace event
     */
    private void trace(@NotNull final RpcTraceEvent event) {
        if (event.direction() == RpcTraceEvent.Direction.IN
                && event.message() instanceof RpcNotification notification
                && notification.method().equals("exit")) {
            this.gate.markExited();
        }
        if (event.problem() != null && this.channel.trace() != LspTraceValue.OFF) {
            try {
                final String message = event.problem().defaultSeverity().label() + '[' + event.problem().id()
                        + "]: " + event.detail();
                final String verbose = event.direction().name().toLowerCase(Locale.ROOT)
                        + ", " + event.bytes() + " bytes";
                this.channel.logTrace(message, verbose);
            } catch (final RuntimeException ignored) {
                // Trace observers cannot influence endpoint handling.
            }
        }
        final RpcTraceListener listener = this.configuration.traceListener();
        if (listener != null) {
            try {
                listener.event(event);
            } catch (final RuntimeException ignored) {
                // User tracing is observational and isolated.
            }
        }
    }

    /**
     * Reports client death and closes the endpoint away from the timer thread.
     *
     * @param pid dead process id
     */
    private void clientExited(final long pid) {
        this.channel.report(LspCodes.CLIENT_EXITED, Arg.number("pid", pid));
        Thread.ofVirtual().start(this.endpoint::close);
    }

    /**
     * Selects initialize workspace roots with workspaceFolders taking precedence over rootUri.
     *
     * @param params decoded initialize parameters
     * @return immutable URI list preserving client order
     */
    @NotNull
    private static List<String> roots(@NotNull final LspInitializeParams params) {
        if (params.workspaceFolders() != null) {
            final List<String> result = new ArrayList<>(params.workspaceFolders().size());
            for (final LspWorkspaceFolder folder : params.workspaceFolders()) {
                result.add(folder.uri());
            }
            return List.copyOf(result);
        }
        return params.rootUri() == null ? List.of() : List.of(params.rootUri());
    }

    /**
     * Builds a deterministic glob from safe configured extensions.
     *
     * @param features language features
     * @return glob pattern, or {@code null} when no extension is safe
     */
    @Nullable
    private static String watchedFilesGlob(@NotNull final LanguageFeatures features) {
        final TreeSet<String> safe = new TreeSet<>();
        for (final String extension : features.fileExtensions()) {
            if (!extension.isEmpty() && extension.chars().noneMatch(ServerSession::isGlobMeta)) {
                safe.add(extension);
            }
        }
        if (safe.isEmpty()) {
            return null;
        }
        return safe.size() == 1 ? "**/*." + safe.getFirst() : "**/*.{" + String.join(",", safe) + '}';
    }

    /**
     * Reports whether one character is unsafe in a glob extension.
     *
     * @param value UTF-16 code unit
     * @return whether the character is glob syntax or a path separator
     */
    private static boolean isGlobMeta(final int value) {
        return "*?[]{},!/\\".indexOf(value) >= 0;
    }

    /**
     * Attaches a later close failure to the first.
     *
     * @param first first failure, or {@code null}
     * @param later later failure
     * @return first failure when present, otherwise later
     */
    @NotNull
    private static Throwable combine(@Nullable final Throwable first, @NotNull final Throwable later) {
        if (first == null) {
            return later;
        }
        if (first != later) {
            first.addSuppressed(later);
        }
        return first;
    }

    /**
     * Rethrows a close failure without checked wrapping.
     *
     * @param failure optional failure
     * @throws RuntimeException if {@code failure} is a runtime exception
     * @throws Error if {@code failure} is an error
     * @throws IllegalStateException if {@code failure} is a checked exception
     */
    private static void rethrow(@Nullable final Throwable failure) {
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure != null) {
            throw new IllegalStateException("language server close failed", failure);
        }
    }

    /**
     * Holds an immutable snapshot of server builder settings.
     *
     * @param features language features
     * @param loader file loader of the analysis host; belongs to one session
     * @param limits IDE host limits
     * @param serverInfo optional server identity
     * @param maxConcurrentRequests endpoint work permit count
     * @param requestDeadline optional positive request deadline
     * @param traceListener optional endpoint trace listener
     * @param onInitialize optional initialize hook
     * @param typedRoutes copied typed routes in registration order
     * @param rawRequests copied raw requests in registration order
     * @param notifications copied custom notifications in registration order
     * @param capabilitiesCustomizer optional final capability customizer
     * @param diagnosticsDebounce non-negative diagnostics debounce
     * @param diagnosticSource optional non-blank source override
     * @param maxDiagnosticsPerDocument per-document ordinary diagnostics limit
     * @param mirrorIncludeErrors whether included-file errors are mirrored
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Configuration(@NotNull LanguageFeatures features,
            @NotNull RecordingLoader loader,
            @NotNull IdeLimits limits,
            @Nullable LspServerInfo serverInfo,
            int maxConcurrentRequests,
            @Nullable Duration requestDeadline,
            @Nullable RpcTraceListener traceListener,
            @Nullable Consumer<InitializeContext> onInitialize,
            @NotNull List<TypedRoute<?, ?>> typedRoutes,
            @NotNull Map<String, RequestHandler> rawRequests,
            @NotNull Map<String, NotificationHandler> notifications,
            @Nullable UnaryOperator<JsonObject> capabilitiesCustomizer,
            @NotNull Duration diagnosticsDebounce,
            @Nullable String diagnosticSource,
            int maxDiagnosticsPerDocument,
            boolean mirrorIncludeErrors) {

        /**
         * Validates required collaborators and copies route collections.
         *
         * @throws NullPointerException if a required component, key or value is {@code null}
         * @throws IllegalArgumentException if the concurrency limit, request deadline, diagnostics debounce, diagnostic
         *                                  source or per-document diagnostics limit is invalid
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Configuration {
            Objects.requireNonNull(features, "features");
            Objects.requireNonNull(loader, "loader");
            Objects.requireNonNull(limits, "limits");
            if (maxConcurrentRequests < 1 || maxConcurrentRequests > 1_024) {
                throw new IllegalArgumentException("maxConcurrentRequests must be in [1, 1024]: "
                        + maxConcurrentRequests);
            }
            if (requestDeadline != null && (requestDeadline.isZero() || requestDeadline.isNegative())) {
                throw new IllegalArgumentException("requestDeadline must be positive: " + requestDeadline);
            }
            Objects.requireNonNull(diagnosticsDebounce, "diagnosticsDebounce");
            if (diagnosticsDebounce.isNegative()) {
                throw new IllegalArgumentException("diagnosticsDebounce must not be negative: " + diagnosticsDebounce);
            }
            if (diagnosticSource != null && diagnosticSource.isBlank()) {
                throw new IllegalArgumentException("diagnosticSource must not be blank");
            }
            if (maxDiagnosticsPerDocument < 1 || maxDiagnosticsPerDocument > 1_000_000) {
                throw new IllegalArgumentException("maxDiagnosticsPerDocument must be in [1, 1000000]: "
                        + maxDiagnosticsPerDocument);
            }
            typedRoutes = List.copyOf(Objects.requireNonNull(typedRoutes, "typedRoutes"));
            rawRequests = Collections.unmodifiableMap(
                    new LinkedHashMap<>(Objects.requireNonNull(rawRequests, "rawRequests")));
            notifications = Collections.unmodifiableMap(
                    new LinkedHashMap<>(Objects.requireNonNull(notifications, "notifications")));
        }

        /**
         * Returns the request methods that have an own route.
         *
         * @return a new set of the typed and raw request methods
         * @since 0.2.0
         */
        @NotNull
        Set<String> requestMethods() {
            final Set<String> methods = new LinkedHashSet<>(this.rawRequests.keySet());
            for (final TypedRoute<?, ?> route : this.typedRoutes) {
                methods.add(route.method());
            }
            return methods;
        }
    }
}
