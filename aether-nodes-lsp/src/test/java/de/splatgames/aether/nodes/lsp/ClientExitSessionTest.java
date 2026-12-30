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
import de.splatgames.aether.nodes.ide.IdeLimits;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.diagnostics.DiagnosticsProvider;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcTraceEvent;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcTraceListener;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import de.splatgames.aether.nodes.lsp.convert.DiskFileLoader;
import de.splatgames.aether.nodes.lsp.internal.RecordingLoader;
import de.splatgames.aether.nodes.lsp.internal.ServerSession;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidOpenParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspSetTraceParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentItem;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspTraceValue;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests session-level termination when a watched client process exits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class ClientExitSessionTest {

    /**
     * Maximum wait for an in-process endpoint, dispatcher, timer, or process-watch event.
     */
    private static final long ASYNC_WAIT_SECONDS = 60L;

    @Test
    @DisplayName("an exited initialize process reports AN0973 and makes the session return one")
    void stopsSessionWhenInitializedClientExits() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final CountDownLatch logSent = new CountDownLatch(1);
        final CountDownLatch dispatcherBlocked = new CountDownLatch(1);
        final CountDownLatch releaseDispatcher = new CountDownLatch(1);
        final AtomicBoolean alive = new AtomicBoolean(true);
        final AtomicReference<JsonValue> logParams = new AtomicReference<>();
        final ServerSession.Configuration configuration = configuration(event -> {
            if (event.direction() == RpcTraceEvent.Direction.OUT
                    && event.message() instanceof RpcNotification notification
                    && notification.method().equals("window/logMessage")) {
                logParams.set(notification.params());
                logSent.countDown();
            }
        });
        try (AnalysisHost host = AnalysisHost.builder(LspTestLanguage.features())
                .fileLoader(DiskFileLoader.strict())
                .limits(IdeLimits.defaults())
                .build();
             JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right())
                     .fallbackRequest(ignored -> RpcWork.result(JsonNull.INSTANCE))
                     .fallbackNotification(notification -> {
                         if (notification.method().equals("test/block")) {
                             dispatcherBlocked.countDown();
                             await(releaseDispatcher, "the test dispatcher release");
                         }
                     })
                     .build()) {
            final ServerSession session = new ServerSession(configuration, host, pair.left(), 0L,
                    ignored -> alive::get, Duration.ofMillis(10));
            try {
                client.start();
                session.start();
                final LspInitializeParams params = new LspInitializeParams(
                        42, null, null, null, ClientCapabilityPresets.minimal(), null, null, null);
                assertThat(client.request("initialize", LspInitializeParams.CODEC.encode(params)).result()
                        .get(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)).isInstanceOf(JsonObject.class);
                session.endpoint().notify("test/block", null);
                assertThat(dispatcherBlocked.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
                alive.set(false);

                assertThat(logSent.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
                assertThat(session.endpoint().termination().get(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS))
                        .hasToString("EndpointTermination[reason=CLOSED_LOCALLY, cause=none]");
                assertThat(Json.write(logParams.get())).isEqualTo(
                        "{\"type\":1,\"message\":\"error[AN0973]: client process 42 exited; the server stops\"}");
                assertThat(session.exitCode()).isOne();
            } finally {
                releaseDispatcher.countDown();
                session.close();
            }
        }
    }

    @Test
    @DisplayName("shutdown prevents an in-flight diagnostics job from publishing after its response")
    void suppressesInFlightDiagnosticsOnShutdown() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final CountDownLatch diagnosticsStarted = new CountDownLatch(1);
        final CountDownLatch releaseDiagnostics = new CountDownLatch(1);
        final CountDownLatch diagnosticsFinished = new CountDownLatch(1);
        final AtomicInteger publications = new AtomicInteger();
        final DiagnosticsProvider provider = (context, diagnostics) -> {
            diagnosticsStarted.countDown();
            try {
                await(releaseDiagnostics, "the in-flight diagnostics provider release");
                diagnostics.emit(de.splatgames.aether.nodes.diagnostic.Diagnostic.error(
                        context.unit().span(0, 1), "delayed error"));
            } finally {
                diagnosticsFinished.countDown();
            }
        };
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .diagnostics(provider)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features)
                .fileLoader(DiskFileLoader.strict())
                .limits(IdeLimits.defaults())
                .build();
             JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right())
                     .fallbackRequest(ignored -> RpcWork.result(JsonNull.INSTANCE))
                     .fallbackNotification(notification -> {
                         if (notification.method().equals("textDocument/publishDiagnostics")) {
                             publications.incrementAndGet();
                         }
                     })
                     .build()) {
            final ServerSession session = new ServerSession(
                    configuration(features, Duration.ZERO), host, pair.left(), 0L);
            try {
                client.start();
                session.start();
                client.request("initialize", LspInitializeParams.CODEC.encode(new LspInitializeParams(
                                null, null, null, null, ClientCapabilityPresets.minimal(), null, null, null)))
                        .result().get(60, TimeUnit.SECONDS);
                client.notify("initialized", JsonObject.empty());
                client.notify("textDocument/didOpen", LspDidOpenParams.CODEC.encode(
                        new LspDidOpenParams(new LspTextDocumentItem("file:///delayed.tiny", "tiny", 1, "x"))));
                await(diagnosticsStarted, "the diagnostics provider start");

                assertThat(client.request("shutdown", null).result().get(60, TimeUnit.SECONDS))
                        .isEqualTo(JsonNull.INSTANCE);
                releaseDiagnostics.countDown();
                await(diagnosticsFinished, "the in-flight diagnostics provider completion");

                assertThat(publications).hasValue(0);
            } finally {
                releaseDiagnostics.countDown();
                session.close();
            }
        }
    }

    @Test
    @DisplayName("a positive diagnostics debounce runs through the session timer")
    void runsPositiveDiagnosticsDebounceThroughSessionTimer() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final CountDownLatch diagnosticsRan = new CountDownLatch(1);
        final DiagnosticsProvider provider = (context, diagnostics) -> {
            diagnostics.emit(de.splatgames.aether.nodes.diagnostic.Diagnostic.error(
                    context.unit().span(0, 1), "timer error"));
            diagnosticsRan.countDown();
        };
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .diagnostics(provider)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features)
                .fileLoader(DiskFileLoader.strict())
                .limits(IdeLimits.defaults())
                .build();
             JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right())
                     .fallbackRequest(ignored -> RpcWork.result(JsonNull.INSTANCE))
                     .fallbackNotification(ignored -> {
                     })
                     .build()) {
            final ServerSession session = new ServerSession(
                    configuration(features, Duration.ofMillis(25)), host, pair.left(), 0L);
            try {
                client.start();
                session.start();
                client.request("initialize", LspInitializeParams.CODEC.encode(new LspInitializeParams(
                                null, null, null, null, ClientCapabilityPresets.minimal(), null, null, null)))
                        .result().get(60, TimeUnit.SECONDS);
                client.notify("initialized", JsonObject.empty());
                client.notify("textDocument/didOpen", LspDidOpenParams.CODEC.encode(
                        new LspDidOpenParams(new LspTextDocumentItem("file:///timer.tiny", "tiny", 1, "x"))));

                await(diagnosticsRan, "the positive-debounce diagnostics provider");
            } finally {
                session.close();
            }
        }
    }

    @Test
    @DisplayName("exit received before peer closure succeeds when dispatch cannot run it")
    void retainsOrderlyExitWhenPeerClosesBeforeDispatch() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final CountDownLatch exitReceived = new CountDownLatch(1);
        final CountDownLatch releaseReader = new CountDownLatch(1);
        final ServerSession.Configuration configuration = new ServerSession.Configuration(
                LspTestLanguage.features(),
                new RecordingLoader(DiskFileLoader.strict()),
                IdeLimits.defaults(),
                null,
                1,
                null,
                event -> {
                    if (event.direction() == RpcTraceEvent.Direction.IN
                            && event.message() instanceof RpcNotification notification
                            && notification.method().equals("exit")) {
                        exitReceived.countDown();
                        await(releaseReader, "the test reader release");
                    }
                },
                null,
                List.of(),
                Map.of(),
                Map.of(),
                null,
                LanguageServer.DEFAULT_DIAGNOSTICS_DEBOUNCE,
                null,
                LanguageServer.DEFAULT_MAX_DIAGNOSTICS_PER_DOCUMENT,
                true);
        final JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right())
                .fallbackRequest(ignored -> RpcWork.result(JsonNull.INSTANCE))
                .fallbackNotification(ignored -> {
                })
                .build();
        try (AnalysisHost host = AnalysisHost.builder(LspTestLanguage.features())
                .fileLoader(DiskFileLoader.strict())
                .limits(IdeLimits.defaults())
                .build()) {
            final ServerSession session = new ServerSession(configuration, host, pair.left(), 0L);
            try {
                client.start();
                session.start();
                final LspInitializeParams params = new LspInitializeParams(
                        null, null, null, null, ClientCapabilityPresets.minimal(), null, null, null);
                assertThat(client.request("initialize", LspInitializeParams.CODEC.encode(params)).result()
                        .get(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)).isInstanceOf(JsonObject.class);
                assertThat(client.request("shutdown", null).result().get(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS))
                        .isEqualTo(JsonNull.INSTANCE);
                client.notify("exit", null);
                assertThat(exitReceived.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
                assertThat(session.exitCode()).isZero();
                releaseReader.countDown();
                client.close();

                assertThat(session.endpoint().termination().get(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)).isNotNull();
                assertThat(session.exitCode()).isZero();
            } finally {
                releaseReader.countDown();
                session.close();
            }
        } finally {
            client.close();
        }
    }

    @Test
    @DisplayName("the launcher client process is not probed before its endpoint starts")
    void startsLauncherProcessWatchAfterEndpoint() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final CountDownLatch logSent = new CountDownLatch(1);
        final CountDownLatch probed = new CountDownLatch(1);
        final AtomicInteger probes = new AtomicInteger();
        final ServerSession.Configuration configuration = configuration(event -> {
            if (event.direction() == RpcTraceEvent.Direction.OUT
                    && event.message() instanceof RpcNotification notification
                    && notification.method().equals("window/logMessage")) {
                logSent.countDown();
            }
        });
        try (AnalysisHost host = AnalysisHost.builder(LspTestLanguage.features())
                .fileLoader(DiskFileLoader.strict())
                .limits(IdeLimits.defaults())
                .build();
             JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right())
                     .fallbackRequest(ignored -> RpcWork.result(JsonNull.INSTANCE))
                     .fallbackNotification(ignored -> {
                     })
                     .build()) {
            final ServerSession session = new ServerSession(configuration, host, pair.left(), 42L,
                    ignored -> {
                        probes.incrementAndGet();
                        probed.countDown();
                        return () -> false;
                    }, Duration.ofMillis(10));
            try {
                assertThat(probes).hasValue(0);
                client.start();
                session.start();

                assertThat(probed.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
                assertThat(probes).hasValue(1);
                assertThat(logSent.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
                assertThat(session.endpoint().termination().get(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS))
                        .hasToString("EndpointTermination[reason=CLOSED_LOCALLY, cause=none]");
                assertThat(session.exitCode()).isOne();
            } finally {
                session.close();
            }
        }
    }

    @Test
    @DisplayName("an invisible initialize process id leaves the server running")
    void ignoresInvisibleInitializeProcessId() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.features()))) {
            client.initialize(new LspInitializeParams(
                    Integer.MAX_VALUE, null, null, null, ClientCapabilityPresets.minimal(), null, null, null));

            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("endpoint problems forward as verbose inbound trace messages")
    void forwardsEndpointProblemsToTrace() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final CountDownLatch traced = new CountDownLatch(1);
        final AtomicReference<JsonValue> traceParams = new AtomicReference<>();
        try (AnalysisHost host = AnalysisHost.builder(LspTestLanguage.features())
                .fileLoader(DiskFileLoader.strict())
                .limits(IdeLimits.defaults())
                .build();
             JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right())
                     .fallbackRequest(ignored -> RpcWork.result(JsonNull.INSTANCE))
                     .fallbackNotification(notification -> {
                         if (notification.method().equals("$/logTrace")) {
                             traceParams.set(notification.params());
                             traced.countDown();
                         }
                     })
                     .build()) {
            final ServerSession session = new ServerSession(configuration(), host, pair.left(), 0L);
            try {
                client.start();
                session.start();
                client.request("initialize", LspInitializeParams.CODEC.encode(new LspInitializeParams(
                        null, null, null, null, ClientCapabilityPresets.minimal(), null, null, null)))
                        .result().get(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS);
                client.notify("initialized", JsonObject.empty());
                client.notify("$/setTrace",
                        LspSetTraceParams.CODEC.encode(new LspSetTraceParams(LspTraceValue.VERBOSE)));
                // The answer shows that the trace mode is set. After a shutdown the server would send no trace.
                client.request("test/unknown", null).finalResponse().get(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS);

                pair.right().send("{".getBytes(StandardCharsets.UTF_8));

                assertThat(traced.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
                assertThat(Json.write(traceParams.get())).contains("\"verbose\":\"in, 1 bytes\"");
            } finally {
                session.close();
            }
        }
    }

    /**
     * Waits for the dispatcher fixture to be released without allowing a lost test wake-up to hang the suite.
     *
     * @param latch signal to await
     * @param description action named in the failure
     */
    private static void await(@NotNull final CountDownLatch latch, @NotNull final String description) {
        try {
            if (!latch.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new AssertionError("timed out waiting for " + description);
            }
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting for " + description, interrupted);
        }
    }

    /**
     * Creates the minimal immutable configuration needed by a direct session fixture.
     *
     * @return configuration with no custom routes or lifecycle hooks
     */
    @NotNull
    private static ServerSession.Configuration configuration() {
        return configuration(LspTestLanguage.features(), LanguageServer.DEFAULT_DIAGNOSTICS_DEBOUNCE, null);
    }

    /**
     * Creates a minimal session configuration with explicit diagnostic collaborators.
     *
     * @param features language features owned by the fixture
     * @param debounce diagnostics submission delay
     * @return configuration with no custom routes or lifecycle hooks
     */
    @NotNull
    private static ServerSession.Configuration configuration(@NotNull final LanguageFeatures features,
                                                             @NotNull final Duration debounce) {
        return configuration(features, debounce, null);
    }

    /**
     * Creates a direct-session configuration with an optional endpoint trace observer.
     *
     * @param traceListener trace observer, or {@code null} when the fixture does not inspect endpoint traffic
     * @return configuration with no custom routes or lifecycle hooks
     */
    @NotNull
    private static ServerSession.Configuration configuration(@Nullable final RpcTraceListener traceListener) {
        return configuration(LspTestLanguage.features(), LanguageServer.DEFAULT_DIAGNOSTICS_DEBOUNCE, traceListener);
    }

    /**
     * Creates a direct-session configuration from every collaborator the fixtures vary.
     *
     * @param features language features owned by the fixture
     * @param debounce diagnostics submission delay
     * @param traceListener trace observer, or {@code null} when the fixture does not inspect endpoint traffic
     * @return configuration with no custom routes or lifecycle hooks
     */
    @NotNull
    private static ServerSession.Configuration configuration(@NotNull final LanguageFeatures features,
                                                             @NotNull final Duration debounce,
                                                             @Nullable final RpcTraceListener traceListener) {
        return new ServerSession.Configuration(
                features,
                new RecordingLoader(DiskFileLoader.strict()),
                IdeLimits.defaults(),
                null,
                1,
                null,
                traceListener,
                null,
                List.of(),
                Map.of(),
                Map.of(),
                null,
                debounce,
                null,
                LanguageServer.DEFAULT_MAX_DIAGNOSTICS_PER_DOCUMENT,
                true);
    }
}
