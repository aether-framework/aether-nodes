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
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.IdeLimits;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import de.splatgames.aether.nodes.lsp.convert.DiskFileLoader;
import de.splatgames.aether.nodes.lsp.internal.RecordingLoader;
import de.splatgames.aether.nodes.lsp.internal.ServerSession;
import de.splatgames.aether.nodes.lsp.internal.TypedRoute;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies what repeated requests and waiting refreshes do to the rest of a session, up to its end.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class ServerSessionRepetitionTest {

    /**
     * First document with a running request.
     */
    @NotNull
    private static final String ASKED = "file:///ws/asked.tiny";

    /**
     * Second document with a running request.
     */
    @NotNull
    private static final String ASKED_TOO = "file:///ws/asked-too.tiny";

    /**
     * Document that changes meanwhile.
     */
    @NotNull
    private static final String OTHER = "file:///ws/other.tiny";

    /**
     * Document whose folding ranges keep a change from being applied.
     */
    @NotNull
    private static final String PINNED = "file:///ws/pinned.tiny";

    /**
     * Full-document colour request.
     */
    @NotNull
    private static final String TOKENS = "textDocument/semanticTokens/full";

    /**
     * Folding request.
     */
    @NotNull
    private static final String FOLDING = "textDocument/foldingRange";

    /**
     * Encoded colours of a two-letter document.
     */
    @NotNull
    private static final String TWO_LETTERS = "{\"data\":[0,0,2,8,0]}";

    /**
     * Pause after which the server sends a waiting refresh.
     */
    @NotNull
    private static final Duration REFRESH_PAUSE = Duration.ofMillis(250);

    /**
     * Longest wait for one coordination step in seconds.
     */
    private static final long BOUND = 10;

    @Test
    @DisplayName("an unrelated request runs while an interrupted request waits for the end of a change")
    void runsAnUnrelatedRequestDuringTheWait() throws Exception {
        try (Session session = new Session(2, null, ClientCapabilityPresets.minimal())) {
            final Waiting waiting = session.waiting();
            final OutgoingRequest unrelated = waiting.unrelated;

            assertThat(answer(unrelated)).isEqualTo("\"ran\"");
            assertThat(waiting.asked.finalResponse().isDone()).isFalse();
            session.runs.open = true;
            session.unpin.countDown();

            assertThat(answer(waiting.asked)).isEqualTo(TWO_LETTERS);
            assertThat(answer(waiting.pinned)).isEqualTo("[]");
        }
    }

    @Test
    @DisplayName("an unrelated request runs although more requests are repeated than the server has places")
    void keepsAPlaceFreeOfRepetitions() throws Exception {
        try (Session session = new Session(2, null, ClientCapabilityPresets.minimal())) {
            session.open(ASKED, "ab");
            session.open(ASKED_TOO, "ab");
            final OutgoingRequest first = session.client.request(TOKENS, params(ASKED));
            final OutgoingRequest second = session.client.request(TOKENS, params(ASKED_TOO));
            session.runs.awaitRun();
            session.runs.awaitRun();
            session.open(OTHER, "b");
            session.runs.awaitRun();

            assertThat(answer(session.client.request("test/unrelated", null))).isEqualTo("\"ran\"");
            assertThat(first.finalResponse().isDone()).isFalse();
            assertThat(second.finalResponse().isDone()).isFalse();
            session.runs.open = true;

            assertThat(answer(first)).isEqualTo(TWO_LETTERS);
            assertThat(answer(second)).isEqualTo(TWO_LETTERS);
        }
    }

    @Test
    @DisplayName("the client can cancel a request that waits for its repetition")
    void cancelsDuringTheWait() throws Exception {
        try (Session session = new Session(2, null, ClientCapabilityPresets.minimal())) {
            final Waiting waiting = session.waiting();
            assertThat(answer(waiting.unrelated)).isEqualTo("\"ran\"");

            waiting.asked.cancel();
            final RpcResponse response = waiting.asked.finalResponse().get(BOUND, TimeUnit.SECONDS);

            assertThat(response.error().code()).isEqualTo(-32800);
            assertThat(response.error().message()).isEqualTo("request cancelled");
            assertThat(waiting.pinned.finalResponse().isDone()).isFalse();
            assertThat(session.runs.count.get()).isEqualTo(1);
            session.unpin.countDown();
            assertThat(answer(waiting.pinned)).isEqualTo("[]");
        }
    }

    @Test
    @DisplayName("a request that waits for its repetition is still answered after shutdown")
    void answersAWaitingRequestAfterShutdown() throws Exception {
        try (Session session = new Session(2, null, ClientCapabilityPresets.minimal())) {
            final Waiting waiting = session.waiting();
            final OutgoingRequest shutdown = session.client.request("shutdown", null);
            session.runs.open = true;
            session.unpin.countDown();

            assertThat(answer(shutdown)).isEqualTo("null");
            assertThat(answer(waiting.asked)).isEqualTo(TWO_LETTERS);
            assertThat(session.exit()).isZero();
        }
    }

    @Test
    @DisplayName("exit ends the session although a request waits for its repetition")
    void exitsDuringTheWait() throws Exception {
        try (Session session = new Session(2, null, ClientCapabilityPresets.minimal())) {
            session.waiting();
            session.client.notify("exit", null);
            session.unpin.countDown();

            session.server.endpoint().termination().get(BOUND, TimeUnit.SECONDS);
            assertThat(session.server.exitCode()).isOne();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {TOKENS, FOLDING})
    @DisplayName("shutdown drops a refresh that waits for a pause")
    void dropsAWaitingRefreshOnShutdown(@NotNull final String method) throws Exception {
        try (Session session = new Session(2, null, ClientCapabilityPresets.vscodeLike())) {
            session.giveUp(method);

            assertThat(answer(session.client.request("shutdown", null))).isEqualTo("null");
            session.awaitRefreshPauses();

            assertThat(session.received).isEmpty();
            assertThat(session.exit()).isZero();
            assertThat(session.received).isEmpty();
        }
    }

    @Test
    @DisplayName("exit without shutdown drops a refresh that waits for a pause")
    void dropsAWaitingRefreshOnExit() throws Exception {
        try (Session session = new Session(2, null, ClientCapabilityPresets.vscodeLike())) {
            session.giveUp(TOKENS);

            assertThat(session.exit()).isOne();
            assertThat(session.received).isEmpty();
        }
    }

    @ParameterizedTest
    @CsvSource({TOKENS + ",workspace/semanticTokens/refresh", FOLDING + ",workspace/foldingRange/refresh"})
    @DisplayName("a client with refresh support is asked once to repeat the kind of request that got no answer")
    void sendsTheMatchingRefresh(@NotNull final String method, @NotNull final String refresh) throws Exception {
        try (Session session = new Session(2, null, ClientCapabilityPresets.vscodeLike())) {
            session.giveUp(method);
            session.awaitRefreshPauses();

            assertThat(session.received).containsExactly(refresh);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {TOKENS, FOLDING})
    @DisplayName("a client without refresh support receives no refresh")
    void sendsNoUnsupportedRefresh(@NotNull final String method) throws Exception {
        try (Session session = new Session(2, null, ClientCapabilityPresets.minimal())) {
            session.giveUp(method);
            session.awaitRefreshPauses();

            assertThat(session.received).isEmpty();
        }
    }

    @Test
    @DisplayName("the deadline covers the first run and its repetitions together")
    void keepsTheDeadlineForARepeatedRequest() throws Exception {
        final CountDownLatch releaseTimer = new CountDownLatch(1);
        try (Session session = new Session(2, Duration.ofMillis(1), ClientCapabilityPresets.minimal())) {
            session.holdTimer(releaseTimer);
            session.open(ASKED, "ab");
            final OutgoingRequest request = session.client.request(TOKENS, params(ASKED));
            session.runs.awaitRun();
            session.open(OTHER, "b");
            session.runs.awaitRun();
            releaseTimer.countDown();

            final RpcResponse response = request.finalResponse().get(BOUND, TimeUnit.SECONDS);

            assertThat(response.error().code()).isEqualTo(-32803);
            assertThat(response.error().message())
                    .isEqualTo("request textDocument/semanticTokens/full exceeded the deadline of 1ms");
            assertThat(session.runs.count.get()).isEqualTo(2);
        } finally {
            releaseTimer.countDown();
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    @DisplayName("changes before the first run cost a waiting request none of its runs")
    void keepsEveryRunOfAWaitingRequest(final int places) throws Exception {
        try (Session session = new Session(places, null, ClientCapabilityPresets.minimal())) {
            session.open(ASKED, "ab");
            session.holdPlaces(places);
            final OutgoingRequest asked = session.client.request(TOKENS, params(ASKED));
            session.open(OTHER, "b");
            session.awaitDispatch();
            session.unhold.countDown();

            session.interruptAllButTheLastRun();

            assertThat(answer(asked)).isEqualTo(TWO_LETTERS);
            assertThat(session.runs.count.get()).isEqualTo(4);
        }
    }

    @Test
    @DisplayName("a request whose turn comes during a change waits for its end and lets others work meanwhile")
    void startsAfterARunningChange() throws Exception {
        try (Session session = new Session(2, null, ClientCapabilityPresets.minimal())) {
            session.open(ASKED, "ab");
            session.pin();
            session.holdPlaces(1);
            final OutgoingRequest asked = session.client.request(TOKENS, params(ASKED));
            final OutgoingRequest unrelated = session.client.request("test/unrelated", null);
            session.open(OTHER, "b");
            await(session.changing);
            session.unhold.countDown();

            assertThat(answer(unrelated)).isEqualTo("\"ran\"");
            assertThat(session.runs.count.get()).isZero();
            session.unpin.countDown();
            session.interruptAllButTheLastRun();

            assertThat(answer(asked)).isEqualTo(TWO_LETTERS);
            assertThat(session.runs.count.get()).isEqualTo(4);
        }
    }

    @Test
    @DisplayName("a request whose document changes before its first run ends without a run")
    void refusesAChangeOfTheOwnDocumentBeforeTheFirstRun() throws Exception {
        try (Session session = new Session(1, null, ClientCapabilityPresets.minimal())) {
            session.open(ASKED, "ab");
            session.holdPlaces(1);
            final OutgoingRequest asked = session.client.request(TOKENS, params(ASKED));
            session.open(ASKED, "abc");
            session.awaitDispatch();
            session.unhold.countDown();

            final RpcResponse response = asked.finalResponse().get(BOUND, TimeUnit.SECONDS);

            assertThat(response.error().code()).isEqualTo(-32801);
            assertThat(response.error().message()).isEqualTo("content modified");
            assertThat(session.runs.count.get()).isZero();
        }
    }

    @Test
    @DisplayName("a request that fails after shutdown is answered and nothing else is sent")
    void sendsNoLogMessageForAFailureAfterShutdown() throws Exception {
        try (Session session = new Session(2, null, ClientCapabilityPresets.vscodeLike())) {
            final OutgoingRequest failing = session.client.request("test/hold", Json.parse("{\"fail\":true}"));
            session.awaitHeld(1);
            assertThat(answer(session.client.request("shutdown", null))).isEqualTo("null");
            session.unhold.countDown();

            assertThat(failing.finalResponse().get(BOUND, TimeUnit.SECONDS).error().code()).isEqualTo(-32603);
            session.awaitEverythingSent();
            assertThat(session.received).isEmpty();
        }
    }

    @Test
    @DisplayName("the server sends no request and no notification after shutdown")
    void sendsNothingAfterShutdown() throws Exception {
        try (Session session = new Session(2, null, ClientCapabilityPresets.vscodeLike())) {
            assertThat(answer(session.client.request("shutdown", null))).isEqualTo("null");

            session.server.channel().notify("test/late", null);
            assertThatThrownBy(() -> session.server.channel().request("test/late", null).get(BOUND, TimeUnit.SECONDS))
                    .hasRootCauseMessage("the language server is shutting down");

            session.awaitEverythingSent();
            assertThat(session.received).isEmpty();
        }
    }

    @Test
    @DisplayName("a request that hits its deadline after shutdown is answered and nothing else is sent")
    void sendsNoLogMessageForADeadlineAfterShutdown() throws Exception {
        final CountDownLatch releaseTimer = new CountDownLatch(1);
        try (Session session = new Session(2, Duration.ofMillis(1), ClientCapabilityPresets.vscodeLike())) {
            session.holdTimer(releaseTimer);
            session.open(ASKED, "ab");
            final OutgoingRequest asked = session.client.request(TOKENS, params(ASKED));
            session.runs.awaitRun();
            assertThat(answer(session.client.request("shutdown", null))).isEqualTo("null");
            releaseTimer.countDown();

            assertThat(asked.finalResponse().get(BOUND, TimeUnit.SECONDS).error().code()).isEqualTo(-32803);
            session.awaitEverythingSent();
            assertThat(session.received).isEmpty();
        } finally {
            releaseTimer.countDown();
        }
    }

    /**
     * Returns the encoded result of a request and fails on an error response.
     *
     * @param request sent request
     * @return result as JSON text
     * @throws Exception if no response arrives in time
     */
    @NotNull
    private static String answer(@NotNull final OutgoingRequest request) throws Exception {
        final RpcResponse response = request.finalResponse().get(BOUND, TimeUnit.SECONDS);
        assertThat(response.error()).as("error of the response").isNull();
        return Json.write(response.result());
    }

    /**
     * Names one document in request parameters.
     *
     * @param uri document URI
     * @return request parameters
     */
    @NotNull
    private static JsonObject params(@NotNull final String uri) {
        return JsonObject.builder().put("textDocument", JsonObject.builder().put("uri", uri).build()).build();
    }

    /**
     * Waits for a latch and fails instead of hanging.
     *
     * @param latch latch to await
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            if (!latch.await(2 * BOUND, TimeUnit.SECONDS)) {
                throw new AssertionError("the latch was not released");
            }
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted at a latch", failure);
        }
    }

    /**
     * Requests of a session in which one waits for the end of a change.
     *
     * @param asked interrupted request
     * @param pinned request whose computation the change waits for
     * @param unrelated request without a document that was accepted before the change
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Waiting(@NotNull OutgoingRequest asked, @NotNull OutgoingRequest pinned,
            @NotNull OutgoingRequest unrelated) {
    }

    /**
     * Server session with a client that records the requests of the server.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Session implements AutoCloseable {

        /**
         * Runs of the colour provider and of the folding provider outside the pinned document.
         */
        @NotNull
        private final Runs runs = new Runs();

        /**
         * Counted down when the pinned computation runs.
         */
        @NotNull
        private final CountDownLatch pinned = new CountDownLatch(1);

        /**
         * Ends the pinned computation.
         */
        @NotNull
        private final CountDownLatch unpin = new CountDownLatch(1);

        /**
         * Counted down when a change waits for the pinned computation.
         */
        @NotNull
        private final CountDownLatch changing = new CountDownLatch(1);

        /**
         * One permit for every request that holds a place.
         */
        @NotNull
        private final Semaphore held = new Semaphore(0);

        /**
         * Ends the requests that hold a place.
         */
        @NotNull
        private final CountDownLatch unhold = new CountDownLatch(1);

        /**
         * Methods of the requests and notifications the server sent, in order, without diagnostics and the marker.
         */
        @NotNull
        private final List<String> received = new CopyOnWriteArrayList<>();

        /**
         * Counted down when the client has handled everything sent before the marker.
         */
        @NotNull
        private final CountDownLatch marked = new CountDownLatch(1);

        /**
         * Host owned by the server.
         */
        @NotNull
        private final AnalysisHost host;

        /**
         * Client side.
         */
        @NotNull
        private final JsonRpcEndpoint client;

        /**
         * Session under test.
         */
        @NotNull
        private final ServerSession server;

        /**
         * Starts and initializes a session.
         *
         * @param places number of requests that work at once
         * @param deadline request deadline, or {@code null} for none
         * @param capabilities client capabilities
         * @throws Exception if the session does not start in time
         */
        private Session(final int places, @Nullable final Duration deadline, @NotNull final JsonObject capabilities)
                throws Exception {
            final LanguageFeatures features = LanguageFeatures.builder("tiny")
                    .fileExtensions("tiny")
                    .syntax(LspTestLanguage.SYNTAX)
                    .semanticHighlighting((context, range, sink) -> {
                        this.runs.compute(context);
                        sink.token(0, context.text().length(), HighlightKind.VARIABLE, 0);
                    })
                    .folding(context -> {
                        if (context.text().asString().equals("pin")) {
                            this.pinned.countDown();
                            this.stayPinned(context);
                        } else {
                            this.runs.compute(context);
                        }
                        return List.of();
                    })
                    .build();
            final InMemoryTransport.Pair pair = InMemoryTransport.pair();
            final RecordingLoader loader = new RecordingLoader(DiskFileLoader.strict());
            this.host = AnalysisHost.builder(features)
                    .fileLoader(loader)
                    .limits(IdeLimits.defaults())
                    .build();
            this.client = JsonRpcEndpoint.builder(pair.right())
                    .fallbackRequest(request -> {
                        this.received.add(request.method());
                        return RpcWork.result(JsonNull.INSTANCE);
                    })
                    .fallbackNotification(notification -> {
                        if (notification.method().equals("test/marker")) {
                            this.marked.countDown();
                        } else if (!notification.method().equals("textDocument/publishDiagnostics")) {
                            this.received.add(notification.method());
                        }
                    })
                    .build();
            this.server = new ServerSession(new ServerSession.Configuration(
                    features,
                    loader,
                    IdeLimits.defaults(),
                    null,
                    places,
                    deadline,
                    null,
                    null,
                    List.of(new TypedRoute<>("test/unrelated", JsonCodecs.RAW, JsonCodecs.RAW,
                            (params, context) -> new JsonString("ran")),
                            new TypedRoute<>("test/hold", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
                                this.held.release();
                                await(this.unhold);
                                if (params instanceof JsonObject) {
                                    throw new IllegalStateException("failed on request");
                                }
                                return JsonNull.INSTANCE;
                            })),
                    Map.of(),
                    Map.of(),
                    null,
                    Duration.ZERO,
                    null,
                    LanguageServer.DEFAULT_MAX_DIAGNOSTICS_PER_DOCUMENT,
                    true), this.host, pair.left(), 0L);
            this.client.start();
            this.server.start();
            answer(this.client.request("initialize", JsonObject.builder()
                    .put("processId", JsonNull.INSTANCE)
                    .put("capabilities", capabilities)
                    .build()));
        }

        /**
         * Opens or replaces a document.
         *
         * @param uri document URI
         * @param text content
         */
        private void open(@NotNull final String uri, @NotNull final String text) {
            this.client.notify("textDocument/didOpen", JsonObject.builder()
                    .put("textDocument", JsonObject.builder()
                            .put("uri", uri)
                            .put("languageId", "tiny")
                            .put("version", 1)
                            .put("text", text)
                            .build())
                    .build());
        }

        /**
         * Interrupts a request with a change that cannot end before {@link #unpin} is counted down.
         *
         * <p>Both places of the server are taken when the unrelated request arrives.
         *
         * @return running requests
         * @throws InterruptedException if the test is interrupted
         */
        @NotNull
        private Waiting waiting() throws InterruptedException {
            this.open(ASKED, "ab");
            final OutgoingRequest hold = this.pin();
            final OutgoingRequest asked = this.client.request(TOKENS, params(ASKED));
            this.runs.awaitRun();
            final OutgoingRequest unrelated = this.client.request("test/unrelated", null);
            this.open(OTHER, "b");
            return new Waiting(asked, hold, unrelated);
        }

        /**
         * Starts a request whose computation takes a place and keeps every later change from being applied.
         *
         * @return running request
         */
        @NotNull
        private OutgoingRequest pin() {
            this.open(PINNED, "pin");
            final OutgoingRequest request = this.client.request(FOLDING, params(PINNED));
            await(this.pinned);
            return request;
        }

        /**
         * Keeps the pinned computation running although a change has cancelled it.
         *
         * @param context context of the computation
         */
        private void stayPinned(@NotNull final FeatureContext context) {
            final long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(3 * BOUND);
            while (this.unpin.getCount() > 0) {
                if (context.cancellation().isCancelled()) {
                    this.changing.countDown();
                }
                if (System.nanoTime() - limit > 0) {
                    throw new AssertionError("the computation was not unpinned");
                }
                LockSupport.parkNanos(100_000);
            }
        }

        /**
         * Takes places with requests that hold them until {@link #unhold} is counted down.
         *
         * @param places number of places to take
         * @throws InterruptedException if the test is interrupted
         */
        private void holdPlaces(final int places) throws InterruptedException {
            for (int place = 0; place < places; place++) {
                assertThat(this.client.request("test/hold", null).finalResponse().isDone()).isFalse();
            }
            this.awaitHeld(places);
        }

        /**
         * Waits until requests hold a place.
         *
         * @param places number of further requests to wait for
         * @throws InterruptedException if the test is interrupted
         */
        private void awaitHeld(final int places) throws InterruptedException {
            assertThat(this.held.tryAcquire(places, BOUND, TimeUnit.SECONDS)).as("the places are held").isTrue();
        }

        /**
         * Waits until the server has handled everything sent before.
         *
         * @throws Exception if the server does not answer in time
         */
        private void awaitDispatch() throws Exception {
            final RpcResponse response = this.client.request("test/unknown", null)
                    .finalResponse().get(BOUND, TimeUnit.SECONDS);
            assertThat(response.error().code()).isEqualTo(-32601);
        }

        /**
         * Interrupts three runs with changes and lets the fourth one finish.
         *
         * @throws InterruptedException if the test is interrupted
         */
        private void interruptAllButTheLastRun() throws InterruptedException {
            for (int change = 0; change < 3; change++) {
                this.runs.awaitRun();
                this.open("file:///ws/tab" + change + ".tiny", "b");
            }
            this.runs.awaitRun();
            this.runs.open = true;
        }

        /**
         * Keeps the only thread of the timer busy, so that no deadline passes.
         *
         * @param release lets the timer go on
         */
        private void holdTimer(@NotNull final CountDownLatch release) {
            final CountDownLatch timerHeld = new CountDownLatch(1);
            final ScheduledFuture<?> hold = this.server.timer().schedule(() -> {
                timerHeld.countDown();
                await(release);
            }, Duration.ofNanos(1));
            assertThat(hold == null).isFalse();
            await(timerHeld);
        }

        /**
         * Waits until the client has handled everything the server sent before.
         *
         * <p>The marker does not pass the client channel, which sends nothing after shutdown.
         */
        private void awaitEverythingSent() {
            this.server.endpoint().notify("test/marker", null);
            await(this.marked);
        }

        /**
         * Interrupts every run of a request, so that it ends without an answer.
         *
         * @param method request method
         * @throws Exception if the request does not end in time
         */
        private void giveUp(@NotNull final String method) throws Exception {
            this.open(ASKED, "ab");
            final OutgoingRequest request = this.client.request(method, params(ASKED));
            for (int change = 0; change < 4; change++) {
                this.runs.awaitRun();
                this.open("file:///ws/tab" + change + ".tiny", "b");
            }
            final RpcResponse response = request.finalResponse().get(BOUND, TimeUnit.SECONDS);
            assertThat(response.error().code()).isEqualTo(-32801);
        }

        /**
         * Waits until every refresh that is due has reached the client.
         *
         * <p>The marker takes the way of a refresh that is requested now and waits once more because of the last
         * change. The timer has one thread and the client handles messages in order, so everything requested before
         * is handled first.
         */
        private void awaitRefreshPauses() {
            final Runnable marker = () -> this.server.endpoint().notify("test/marker", null);
            final ScheduledFuture<?> first = this.server.timer().schedule(() ->
                    this.server.timer().schedule(marker, REFRESH_PAUSE), REFRESH_PAUSE);
            assertThat(first == null).isFalse();
            await(this.marked);
        }

        /**
         * Sends {@code exit} and waits for the end of the server.
         *
         * @return exit code of the server
         * @throws Exception if the server does not end in time
         */
        private int exit() throws Exception {
            this.client.notify("exit", null);
            this.server.endpoint().termination().get(BOUND, TimeUnit.SECONDS);
            return this.server.exitCode();
        }

        @Override
        public void close() {
            this.runs.open = true;
            this.unpin.countDown();
            this.unhold.countDown();
            this.server.close();
            this.client.close();
        }
    }

    /**
     * Computation that runs until it is cancelled or opened.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Runs {

        /**
         * Number of runs that started.
         */
        @NotNull
        private final AtomicInteger count = new AtomicInteger();

        /**
         * One permit for every started run.
         */
        @NotNull
        private final Semaphore started = new Semaphore(0);

        /**
         * Whether runs finish by themselves.
         */
        private volatile boolean open;

        /**
         * Runs until the computation is cancelled or opened.
         *
         * @param context context of the run
         */
        private void compute(@NotNull final FeatureContext context) {
            this.count.incrementAndGet();
            this.started.release();
            final long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(3 * BOUND);
            while (!this.open) {
                context.cancellation().checkCancelled();
                if (System.nanoTime() - limit > 0) {
                    throw new AssertionError("the run was neither cancelled nor opened");
                }
                LockSupport.parkNanos(100_000);
            }
        }

        /**
         * Waits until one more run has started.
         *
         * @throws InterruptedException if the test is interrupted
         */
        private void awaitRun() throws InterruptedException {
            assertThat(this.started.tryAcquire(BOUND, TimeUnit.SECONDS)).as("another run starts").isTrue();
        }
    }
}
