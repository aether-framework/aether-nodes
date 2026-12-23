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

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.signature.Signature;
import de.splatgames.aether.nodes.ide.signature.SignatureHelp;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a request about an unchanged document is answered while the rest of the workspace changes.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class LanguageServerRepetitionTest {

    /**
     * Document the requests are about.
     */
    @NotNull
    private static final String ASKED = "file:///ws/asked.tiny";

    /**
     * Document that changes meanwhile.
     */
    @NotNull
    private static final String OTHER = "file:///ws/other.tiny";

    /**
     * Full-document colour request.
     */
    @NotNull
    private static final String TOKENS = "textDocument/semanticTokens/full";

    /**
     * Refresh the client receives when its colours are worth another request.
     */
    @NotNull
    private static final String REFRESH = "workspace/semanticTokens/refresh";

    /**
     * Encoded colours of a two-letter document.
     */
    @NotNull
    private static final String TWO_LETTERS = "{\"data\":[0,0,2,8,0]}";

    /**
     * Encoded colours of a three-letter document.
     */
    @NotNull
    private static final String THREE_LETTERS = "{\"data\":[0,0,3,8,0]}";

    /**
     * Longest wait for one coordination step in seconds.
     */
    private static final long BOUND = 20;

    @ParameterizedTest
    @EnumSource(OtherChange.class)
    @DisplayName("a request about an unchanged document is answered although something else changes")
    void answersWhileSomethingElseChanges(@NotNull final OtherChange change) throws Exception {
        final Colours colours = new Colours(1);
        try (LspTestClient client = started(colours)) {
            client.open(ASKED, "tiny", "ab");
            change.before.accept(client);
            final OutgoingRequest request = client.send(TOKENS, params(ASKED));
            colours.awaitRun();

            change.during.accept(client);

            assertThat(answer(request)).isEqualTo(TWO_LETTERS);
            assertThat(colours.runs.get()).isEqualTo(2);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest
    @CsvSource({ASKED + "," + OTHER, OTHER + "," + ASKED})
    @DisplayName("two documents opened and asked for in quick succession both get their colours")
    void answersBothOfTwoOpenedDocuments(@NotNull final String first, @NotNull final String second) throws Exception {
        final Colours colours = new Colours(1);
        try (LspTestClient client = started(colours)) {
            client.open(first, "tiny", "ab");
            final OutgoingRequest firstRequest = client.send(TOKENS, params(first));
            colours.awaitRun();
            client.open(second, "tiny", "abc");
            final OutgoingRequest secondRequest = client.send(TOKENS, params(second));

            assertThat(answer(firstRequest)).isEqualTo(TWO_LETTERS);
            assertThat(answer(secondRequest)).isEqualTo(THREE_LETTERS);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a burst of opened documents does not use up the repetitions")
    void answersAfterManyOpenedDocuments() throws Exception {
        final Colours colours = new Colours(1);
        try (LspTestClient client = started(colours)) {
            client.open(ASKED, "tiny", "ab");
            final OutgoingRequest request = client.send(TOKENS, params(ASKED));
            colours.awaitRun();
            for (int index = 0; index < 40; index++) {
                client.open("file:///ws/tab" + index + ".tiny", "tiny", "x");
            }

            assertThat(answer(request)).isEqualTo(TWO_LETTERS);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("typing in another document delays an answer but does not prevent it")
    void answersWhileAnotherDocumentIsTyped() throws Exception {
        final Colours colours = new Colours(3);
        try (LspTestClient client = started(colours)) {
            client.open(ASKED, "tiny", "ab");
            client.open(OTHER, "tiny", "b");
            final OutgoingRequest request = client.send(TOKENS, params(ASKED));
            for (int typed = 0; typed < 3; typed++) {
                colours.awaitRun();
                client.change(OTHER, List.of(new LspContentChange(null, "b".repeat(typed + 2))));
            }

            assertThat(answer(request)).isEqualTo(TWO_LETTERS);
            assertThat(colours.runs.get()).isEqualTo(4);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("typing that interrupts every repetition ends in content modified and one later refresh")
    void givesUpAndAsksTheClientToRepeat() throws Exception {
        final Colours colours = new Colours(4);
        try (LspTestClient client = started(colours)) {
            client.open(ASKED, "tiny", "ab");
            client.open(OTHER, "tiny", "b");
            final OutgoingRequest request = client.send(TOKENS, params(ASKED));
            for (int typed = 0; typed < 4; typed++) {
                colours.awaitRun();
                client.change(OTHER, List.of(new LspContentChange(null, "b".repeat(typed + 2))));
            }
            final RpcResponse response = request.finalResponse().get(BOUND, TimeUnit.SECONDS);

            assertThat(response.error().code()).isEqualTo(-32801);
            assertThat(response.error().message()).isEqualTo("content modified");
            assertThat(colours.runs.get()).isEqualTo(4);
            assertThat(client.awaitServerRequest(REFRESH).method()).isEqualTo(REFRESH);
            assertThat(Json.write(client.request(TOKENS, params(ASKED)))).isEqualTo(TWO_LETTERS);
            assertThat(client.serverRequests()).filteredOn(sent -> sent.method().equals(REFRESH)).hasSize(1);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an uninterrupted stream of changes ends a request with bounded work")
    void boundsTheWorkUnderAStreamOfChanges() throws Exception {
        final Colours colours = new Colours(Integer.MAX_VALUE);
        try (LspTestClient client = started(colours)) {
            client.open(ASKED, "tiny", "ab");
            client.open(OTHER, "tiny", "b");
            final OutgoingRequest request = client.send(TOKENS, params(ASKED));
            colours.awaitRun();
            final long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(BOUND);
            for (int typed = 0; !request.finalResponse().isDone() && System.nanoTime() < limit; typed++) {
                client.change(OTHER, List.of(new LspContentChange(null, "b" + typed)));
                client.request("test/barrier", JsonObject.empty());
            }

            assertThat(request.finalResponse().get(BOUND, TimeUnit.SECONDS).error().code()).isEqualTo(-32801);
            assertThat(colours.runs.get()).isLessThanOrEqualTo(4);
            colours.blocked = 0;
            assertThat(client.awaitServerRequest(REFRESH).method()).isEqualTo(REFRESH);
            assertThat(Json.write(client.request(TOKENS, params(ASKED)))).isEqualTo(TWO_LETTERS);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest
    @EnumSource(OwnChange.class)
    @DisplayName("a request whose own document changes ends with content modified and is not repeated")
    void refusesAfterAChangeOfTheOwnDocument(@NotNull final OwnChange change) throws Exception {
        final Colours colours = new Colours(1);
        try (LspTestClient client = started(colours)) {
            client.open(ASKED, "tiny", "ab");
            final OutgoingRequest request = client.send(TOKENS, params(ASKED));
            colours.awaitRun();

            change.during.accept(client);
            final RpcResponse response = request.finalResponse().get(BOUND, TimeUnit.SECONDS);

            assertThat(response.error().code()).isEqualTo(-32801);
            assertThat(response.error().message()).isEqualTo("content modified");
            assertThat(colours.runs.get()).isEqualTo(1);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a change of the own document also ends a request that is already repeated")
    void refusesAfterAChangeOfTheOwnDocumentInTheRepetition() throws Exception {
        final Colours colours = new Colours(2);
        try (LspTestClient client = started(colours)) {
            client.open(ASKED, "tiny", "ab");
            final OutgoingRequest request = client.send(TOKENS, params(ASKED));
            colours.awaitRun();
            client.open(OTHER, "tiny", "b");
            colours.awaitRun();

            client.change(ASKED, List.of(new LspContentChange(null, "abc")));

            assertThat(request.finalResponse().get(BOUND, TimeUnit.SECONDS).error().code()).isEqualTo(-32801);
            assertThat(colours.runs.get()).isEqualTo(2);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("the client can cancel a repeated request")
    void cancelsARepeatedRequest() throws Exception {
        final Colours colours = new Colours(2);
        try (LspTestClient client = started(colours)) {
            client.open(ASKED, "tiny", "ab");
            final OutgoingRequest request = client.send(TOKENS, params(ASKED));
            colours.awaitRun();
            client.open(OTHER, "tiny", "b");
            colours.awaitRun();

            request.cancel();
            final RpcResponse response = request.finalResponse().get(BOUND, TimeUnit.SECONDS);

            assertThat(response.error().code()).isEqualTo(-32800);
            assertThat(response.error().message()).isEqualTo("request cancelled");
            assertThat(colours.runs.get()).isEqualTo(2);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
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
            "textDocument/rangeFormatting"})
    @DisplayName("every built-in document request is answered after another document was opened")
    void repeatsEveryBuiltInDocumentRequest(@NotNull final String method) throws Exception {
        assertRepeated(LspTestLanguage.allFeatures(), method);
    }

    @ParameterizedTest
    @MethodSource("addedRequests")
    @DisplayName("a document request that joined the built-in features later is answered the same way")
    void repeatsEveryAddedDocumentRequest(@NotNull final String method, @NotNull final LanguageFeatures features)
            throws Exception {
        assertRepeated(features, method);
    }

    /**
     * Lists the document requests that a server answers only when its language registers a provider for them.
     *
     * @return request method and features with its provider
     */
    @NotNull
    static Stream<Arguments> addedRequests() {
        return Stream.of(
                Arguments.of("textDocument/completion", LspTestLanguage.completionFeatures()),
                Arguments.of("textDocument/codeAction", LspTestLanguage.codeActionFeatures()),
                Arguments.of("textDocument/prepareRename", LspTestLanguage.renameFeatures()),
                Arguments.of("textDocument/rename", LspTestLanguage.renameFeatures()),
                Arguments.of("textDocument/inlayHint", LspTestLanguage.hintFeatures()),
                Arguments.of("textDocument/signatureHelp", LanguageFeatures.builder("tiny")
                        .syntax(LspTestLanguage.SYNTAX)
                        .signatureHelp((context, offset, trigger) -> SignatureHelp.of(
                                List.of(Signature.builder().text("f()").build()), 0), Set.of('('))
                        .build()));
    }

    /**
     * Checks that a request gets its ordinary answer when another document is opened before it runs.
     *
     * @param features features with a provider for the request
     * @param method request method
     * @throws Exception if an answer does not arrive in time
     */
    private static void assertRepeated(@NotNull final LanguageFeatures features, @NotNull final String method)
            throws Exception {
        final CountDownLatch release = new CountDownLatch(1);
        try (LspTestClient client = held(release, features)) {
            client.open(ASKED, "tiny", "ab");
            final OutgoingRequest hold = client.send("test/hold", JsonObject.empty());
            final OutgoingRequest request = client.send(method, params(ASKED));
            client.open(OTHER, "tiny", "b!");
            client.awaitDiagnostics(OTHER);
            release.countDown();

            final String answer = answer(request);

            assertThat(answer(hold)).isEqualTo("null");
            assertThat(answer).isEqualTo(Json.write(client.request(method, params(ASKED))));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an answer that depends on another document is computed from its new content")
    void computesTheAnswerOnTheNewRevision() throws Exception {
        final CountDownLatch release = new CountDownLatch(1);
        try (LspTestClient client = held(release, LspTestLanguage.allFeatures())) {
            client.open(ASKED, "tiny", "ab");
            final OutgoingRequest hold = client.send("test/hold", JsonObject.empty());
            final OutgoingRequest request = client.send("textDocument/definition", params(ASKED));
            client.open("file:///ws/target.tiny", "tiny", "target!");
            client.awaitDiagnostics("file:///ws/target.tiny");
            release.countDown();

            assertThat(answer(hold)).isEqualTo("null");
            assertThat(answer(request)).contains("file:///ws/target.tiny");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a request of the server's own runs once and ends with content modified")
    void runsOwnRequestsOnce() throws Exception {
        final AtomicInteger runs = new AtomicInteger();
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final LanguageServer.Builder server = TestRoutes.addTo(LanguageServer.builder(LspTestLanguage.features()))
                .request("tiny/own", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
                    runs.incrementAndGet();
                    started.countDown();
                    awaitRelease(release);
                    return new JsonString(context.positions(context.fileOf(ASKED)).text().asString());
                });
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(ASKED, "tiny", "ab");
            final OutgoingRequest request = client.send("tiny/own", params(ASKED));
            assertThat(started.await(BOUND, TimeUnit.SECONDS)).isTrue();
            client.open(OTHER, "tiny", "b");
            client.request("test/barrier", JsonObject.empty());
            release.countDown();

            assertThat(request.finalResponse().get(BOUND, TimeUnit.SECONDS).error().code()).isEqualTo(-32801);
            assertThat(runs.get()).isEqualTo(1);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Starts an initialized client whose server computes the supplied colours.
     *
     * @param colours controllable colour provider
     * @return open client that supports refreshes
     */
    @NotNull
    private static LspTestClient started(@NotNull final Colours colours) {
        final LspTestClient client = LspTestClient.start(server(colours));
        client.initialize(ClientCapabilityPresets.vscodeLike());
        return client;
    }

    /**
     * Creates a server with controllable colours and the shared test routes.
     *
     * @param colours controllable colour provider
     * @return server builder
     */
    @NotNull
    private static LanguageServer.Builder server(@NotNull final Colours colours) {
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .semanticHighlighting((context, range, sink) -> {
                    colours.compute(context);
                    sink.token(0, context.text().length(), HighlightKind.VARIABLE, 0);
                })
                .build();
        return TestRoutes.addTo(LanguageServer.builder(features)).maxConcurrentRequests(4);
    }

    /**
     * Starts a client whose server runs one request at a time and has a route that keeps the only place.
     *
     * <p>A request sent behind {@code test/hold} is accepted at once but runs only after the release, so a change sent
     * after it always replaces the revision it was accepted in.
     * The diagnostics of the changed document, which needs an error for that, show that the change has been applied.
     *
     * @param release opens the place
     * @param features language features of the server
     * @return open client
     */
    @NotNull
    private static LspTestClient held(@NotNull final CountDownLatch release,
                                      @NotNull final LanguageFeatures features) {
        final LspTestClient client = LspTestClient.start(LanguageServer.builder(features)
                .maxConcurrentRequests(1)
                .request("test/hold", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
                    awaitRelease(release);
                    return JsonNull.INSTANCE;
                }));
        client.initialize(ClientCapabilityPresets.vscodeLike());
        return client;
    }

    /**
     * Waits for a latch and fails instead of hanging.
     *
     * @param release latch to await
     * @throws InterruptedException if the server stops the handler
     */
    private static void awaitRelease(@NotNull final CountDownLatch release) throws InterruptedException {
        if (!release.await(BOUND, TimeUnit.SECONDS)) {
            throw new AssertionError("the handler was not released");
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
     * Creates parameters that every built-in document request accepts.
     *
     * @param uri document URI
     * @return request parameters
     */
    @NotNull
    private static JsonValue params(@NotNull final String uri) {
        return Json.parse("""
                {"textDocument":{"uri":"%s"},
                "position":{"line":0,"character":1},
                "positions":[{"line":0,"character":1}],
                "range":{"start":{"line":0,"character":0},"end":{"line":0,"character":2}},
                "context":{"includeDeclaration":true,"triggerKind":1,"isRetrigger":false,"diagnostics":[]},
                "newName":"renamed",
                "options":{"tabSize":4,"insertSpaces":true}}""".formatted(uri));
    }

    /**
     * Changes outside the asked document.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum OtherChange {
        /**
         * Another document is opened.
         */
        OPENED(client -> {
        }, client -> client.open(OTHER, "tiny", "b")),
        /**
         * Another document is changed.
         */
        CHANGED(client -> client.open(OTHER, "tiny", "b"),
                client -> client.change(OTHER, List.of(new LspContentChange(null, "bc")))),
        /**
         * Another document is closed.
         */
        CLOSED(client -> client.open(OTHER, "tiny", "b"), client -> client.close(OTHER)),
        /**
         * A file changes on disk.
         */
        WATCHED(client -> {
        }, client -> client.notify("workspace/didChangeWatchedFiles",
                Json.parse("{\"changes\":[{\"uri\":\"" + OTHER + "\",\"type\":2}]}"))),
        /**
         * The disk text below the open asked document changes, which its overlay hides.
         */
        HIDDEN(client -> {
        }, client -> client.notify("workspace/didChangeWatchedFiles",
                Json.parse("{\"changes\":[{\"uri\":\"" + ASKED + "\",\"type\":2}]}"))),
        /**
         * The settings change.
         */
        CONFIGURED(client -> {
        }, client -> client.notify("workspace/didChangeConfiguration",
                Json.parse("{\"settings\":{\"tiny\":{\"mode\":\"new\"}}}")));

        /**
         * Preparation before the request.
         */
        @NotNull
        private final Consumer<LspTestClient> before;

        /**
         * Change while the request runs.
         */
        @NotNull
        private final Consumer<LspTestClient> during;

        /**
         * Creates one change.
         *
         * @param before preparation before the request
         * @param during change while the request runs
         */
        OtherChange(@NotNull final Consumer<LspTestClient> before, @NotNull final Consumer<LspTestClient> during) {
            this.before = before;
            this.during = during;
        }
    }

    /**
     * Changes of the asked document itself.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum OwnChange {
        /**
         * The document is edited.
         */
        EDITED(client -> client.change(ASKED, List.of(new LspContentChange(null, "abc")))),
        /**
         * The document is closed.
         */
        CLOSED(client -> client.close(ASKED)),
        /**
         * The document is edited and another one is opened directly afterwards.
         */
        EDITED_BEFORE_ANOTHER_OPENS(client -> {
            client.change(ASKED, List.of(new LspContentChange(null, "abc")));
            client.open(OTHER, "tiny", "b");
        });

        /**
         * Change while the request runs.
         */
        @NotNull
        private final Consumer<LspTestClient> during;

        /**
         * Creates one change.
         *
         * @param during change while the request runs
         */
        OwnChange(@NotNull final Consumer<LspTestClient> during) {
            this.during = during;
        }
    }

    /**
     * Colour provider whose first runs wait until a new revision cancels them.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Colours {

        /**
         * Number of runs that started.
         */
        @NotNull
        private final AtomicInteger runs = new AtomicInteger();

        /**
         * One permit for every started run.
         */
        @NotNull
        private final Semaphore started = new Semaphore(0);

        /**
         * Number of first runs that never finish by themselves.
         */
        private volatile int blocked;

        /**
         * Creates a provider.
         *
         * @param blocked number of first runs that wait for their cancellation
         */
        private Colours(final int blocked) {
            this.blocked = blocked;
        }

        /**
         * Counts one run and keeps it running if it is one of the blocked ones.
         *
         * @param context context of the run
         */
        private void compute(@NotNull final FeatureContext context) {
            final int run = this.runs.incrementAndGet();
            this.started.release();
            if (run > this.blocked) {
                return;
            }
            final long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(BOUND);
            while (System.nanoTime() < limit) {
                context.cancellation().checkCancelled();
                LockSupport.parkNanos(100_000);
            }
            throw new AssertionError("run " + run + " was not cancelled");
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
