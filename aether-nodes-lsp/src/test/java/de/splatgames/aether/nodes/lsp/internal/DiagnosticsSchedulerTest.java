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

import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspTestLanguage;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidChangeParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidOpenParams;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentItem;
import de.splatgames.aether.nodes.lsp.protocol.document.LspVersionedTextDocumentIdentifier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic scheduling, cancellation and contribution publication.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticsSchedulerTest {

    /**
     * Fixture URI.
     */
    @NotNull
    private static final String URI = "file:///ws/a.tiny";

    /**
     * Fixture canonical path.
     */
    @NotNull
    private static final VfsPath PATH = DocumentUris.toPath(URI);

    /**
     * Second source URI used to share one included target.
     */
    @NotNull
    private static final String SECOND_URI = "file:///ws/b.tiny";

    /**
     * Second fixture canonical path.
     */
    @NotNull
    private static final VfsPath SECOND_PATH = DocumentUris.toPath(SECOND_URI);

    /**
     * Included target URI shared by the include fixture sources.
     */
    @NotNull
    private static final String INCLUDED_URI = "file:///ws/included.tiny";

    /**
     * Included target canonical path.
     */
    @NotNull
    private static final VfsPath INCLUDED_PATH = DocumentUris.toPath(INCLUDED_URI);

    @Test
    @DisplayName("zero debounce queues one job and publishes the open document version")
    void publishesZeroDebounceJob() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            fixture.scheduler.scheduleAll(List.of(PATH));

            assertThat(fixture.executor.size()).isOne();
            fixture.executor.runNext();

            assertThat(fixture.publications).singleElement().satisfies(publication -> {
                assertThat(publication.uri()).isEqualTo(URI);
                assertThat(publication.version()).isEqualTo(1);
                assertThat(publication.diagnostics()).singleElement()
                        .satisfies(diagnostic -> assertThat(diagnostic.severity()).isEqualTo(1));
            });
        }
    }

    @Test
    @DisplayName("shared included target deduplicates fallback related locations")
    void deduplicatesSharedTargetWithoutRelatedInformation() {
        try (Fixture fixture = Fixture.createIncludes()) {
            fixture.scheduler.scheduleAll(List.of(PATH, SECOND_PATH));
            fixture.executor.runNext();
            fixture.executor.runNext();

            assertThat(fixture.publicationsFor(INCLUDED_URI)).last().satisfies(publication -> {
                assertThat(publication.version()).isNull();
                assertThat(publication.diagnostics()).singleElement()
                        .satisfies(diagnostic -> assertThat(diagnostic.message()).startsWith("included error"));
            });
        }
    }

    @Test
    @DisplayName("the sources of a target are those with a contribution, sorted, until they close")
    void findsSourcesOfTarget() {
        try (Fixture fixture = Fixture.createIncludes()) {
            assertThat(fixture.scheduler.sourcesOf(INCLUDED_PATH)).isEmpty();
            fixture.scheduler.scheduleAll(List.of(SECOND_PATH, PATH));
            fixture.executor.runNext();
            fixture.executor.runNext();

            assertThat(fixture.scheduler.sourcesOf(INCLUDED_PATH)).containsExactly(PATH, SECOND_PATH);
            fixture.scheduler.cancelAll();
            assertThat(fixture.scheduler.sourcesOf(INCLUDED_PATH)).containsExactly(PATH, SECOND_PATH);
            fixture.scheduler.sourceClosed(PATH);
            assertThat(fixture.scheduler.sourcesOf(INCLUDED_PATH)).containsExactly(SECOND_PATH);
            assertThatNullPointerException().isThrownBy(() -> fixture.scheduler.sourcesOf(null))
                    .withMessage("target");
        }
    }

    @Test
    @DisplayName("a replacement omits stale contributions when another source finishes first")
    void omitsStaleContributionsAfterMutation() {
        try (Fixture fixture = Fixture.createIncludeAndTarget("!")) {
            fixture.scheduler.scheduleAll(List.of(PATH, INCLUDED_PATH));
            fixture.executor.runNext();
            fixture.executor.runNext();

            fixture.scheduler.cancelAll();
            fixture.mutateIncluded(" !", 2);
            fixture.scheduler.scheduleAll(List.of(PATH, INCLUDED_PATH));
            fixture.executor.runNext();

            assertThat(fixture.publicationsFor(INCLUDED_URI)).last().satisfies(publication -> {
                assertThat(publication.version()).isEqualTo(2);
                assertThat(publication.diagnostics()).isNotEmpty().allSatisfy(diagnostic ->
                        assertThat(diagnostic.range().start().character()).isEqualTo(1));
            });
        }
    }

    @Test
    @DisplayName("a replacement debounce cancels the first future and submits only the latest job")
    void debouncesReplacementJob() {
        try (Fixture fixture = Fixture.create(Duration.ofMillis(25), "a !")) {
            fixture.scheduler.scheduleAll(List.of(PATH));
            fixture.scheduler.scheduleAll(List.of(PATH));

            assertThat(fixture.delayer.futures).hasSize(2);
            assertThat(fixture.delayer.futures.getFirst().isCancelled()).isTrue();
            fixture.delayer.tasks.getFirst().run();
            assertThat(fixture.executor.size()).isZero();
            fixture.delayer.tasks.getLast().run();
            assertThat(fixture.executor.size()).isOne();
            fixture.executor.runNext();
            assertThat(fixture.publications).hasSize(1);
        }
    }

    @Test
    @DisplayName("equal contributions ignore new data keys and do not republish")
    void retainsEqualContribution() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            fixture.scheduler.scheduleAll(List.of(PATH));
            fixture.executor.runNext();
            final String firstData = fixture.publications.getFirst().diagnostics().getFirst().data().toString();

            fixture.scheduler.scheduleAll(List.of(PATH));
            fixture.executor.runNext();

            assertThat(fixture.publications).hasSize(1);
            assertThat(firstData).isEqualTo("{\"an\":1,\"key\":\"1/0\"}");
        }
    }

    @Test
    @DisplayName("removing an include publishes an empty list for its former target")
    void clearsRemovedIncludeContribution() {
        try (Fixture fixture = Fixture.createInclude()) {
            fixture.scheduler.scheduleAll(List.of(PATH));
            fixture.executor.runNext();

            fixture.scheduler.cancelAll();
            fixture.mutate("a", 2);
            fixture.scheduler.scheduleAll(List.of(PATH));
            fixture.executor.runNext();

            assertThat(fixture.publicationsFor(INCLUDED_URI)).last().satisfies(publication -> {
                assertThat(publication.version()).isNull();
                assertThat(publication.diagnostics()).isEmpty();
            });
        }
    }

    @Test
    @DisplayName("a changed diagnostic replaces the contribution and publishes new data keys")
    void replacesChangedContribution() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            fixture.scheduler.scheduleAll(List.of(PATH));
            fixture.executor.runNext();

            fixture.mutate("! !", 2);
            fixture.scheduler.scheduleAll(List.of(PATH));
            fixture.executor.runNext();

            assertThat(fixture.publications).hasSize(2);
            assertThat(fixture.publications.getLast().version()).isEqualTo(2);
            assertThat(fixture.publications.getLast().diagnostics()).hasSize(2);
            assertThat(fixture.publications.getLast().diagnostics()).extracting(value -> value.data().toString())
                    .containsExactly("{\"an\":1,\"key\":\"2/0\"}", "{\"an\":1,\"key\":\"2/1\"}");
        }
    }

    @Test
    @DisplayName("a changed diagnostic payload replaces its retained contribution")
    void replacesChangedPayload() {
        try (Fixture fixture = Fixture.createPayload("x")) {
            fixture.scheduler.scheduleAll(List.of(PATH));
            fixture.executor.runNext();

            fixture.mutate("y", 2);
            fixture.scheduler.scheduleAll(List.of(PATH));
            fixture.executor.runNext();

            assertThat(fixture.publications).hasSize(2);
            assertThat(fixture.publications.getLast().diagnostics()).singleElement().satisfies(diagnostic ->
                    assertThat(diagnostic.data().toString()).isEqualTo("{\"an\":1,\"key\":\"2/0\",\"payload\":\"y\"}"));
        }
    }

    @Test
    @DisplayName("cancelAll makes an already queued job publish nothing")
    void suppressesSupersededJob() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            fixture.scheduler.scheduleAll(List.of(PATH));
            fixture.scheduler.cancelAll();

            fixture.executor.runNext();

            assertThat(fixture.publications).isEmpty();
        }
    }

    @Test
    @DisplayName("a snapshot made stale before execution publishes nothing")
    void suppressesStaleSnapshot() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            fixture.scheduler.scheduleAll(List.of(PATH));
            fixture.mutate("a", 2);

            fixture.executor.runNext();

            assertThat(fixture.publications).isEmpty();
            assertThat(fixture.failures).isEmpty();
        }
    }

    @Test
    @DisplayName("closing a contributing source publishes an empty list")
    void clearsClosedSourceContribution() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            fixture.scheduler.scheduleAll(List.of(PATH));
            fixture.executor.runNext();

            fixture.scheduler.sourceClosed(PATH);

            assertThat(fixture.publications).hasSize(2);
            assertThat(fixture.publications.getLast().diagnostics()).isEmpty();
        }
    }

    @Test
    @DisplayName("a throwing publisher reaches the failure callback and a later job retries")
    void reportsPublisherFailureAndRetries() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            fixture.failNextPublication = true;
            fixture.scheduler.scheduleAll(List.of(PATH));
            fixture.executor.runNext();

            assertThat(fixture.failures).singleElement().satisfies(failure ->
                    assertThat(failure).isInstanceOf(IllegalStateException.class).hasMessage("publish failed"));
            assertThat(fixture.publications).isEmpty();

            fixture.scheduler.scheduleAll(List.of(PATH));
            fixture.executor.runNext();

            assertThat(fixture.publications).hasSize(1);
        }
    }

    @Test
    @DisplayName("a closed timer cancels the job without queueing executor work")
    void handlesClosedTimer() {
        try (Fixture fixture = Fixture.create(Duration.ofMillis(25), "a !")) {
            fixture.delayer.closed = true;

            fixture.scheduler.scheduleAll(List.of(PATH));

            assertThat(fixture.executor.size()).isZero();
            assertThat(fixture.scheduler.toString())
                    .isEqualTo("DiagnosticsScheduler[jobs=0, targets=0, stopped=false]");
        }
    }

    @Test
    @DisplayName("stop cancels queued work and refuses later schedules")
    void stopsPermanently() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            fixture.scheduler.scheduleAll(List.of(PATH));
            fixture.scheduler.stop();
            fixture.executor.runNext();
            fixture.scheduler.scheduleAll(List.of(PATH));

            assertThat(fixture.publications).isEmpty();
            assertThat(fixture.executor.size()).isZero();
            assertThat(fixture.scheduler.toString())
                    .isEqualTo("DiagnosticsScheduler[jobs=0, targets=0, stopped=true]");
        }
    }

    @Test
    @DisplayName("close is idempotent")
    void closesIdempotently() {
        final Fixture fixture = Fixture.create(Duration.ZERO, "a !");

        fixture.close();

        org.assertj.core.api.Assertions.assertThatCode(fixture::close).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("settings and constructor validate every collaborator")
    void validatesConstruction() {
        final DiagnosticsScheduler.Settings settings =
                new DiagnosticsScheduler.Settings(Duration.ZERO, "tiny", 1, true);
        final DocumentStore documents = new DocumentStore((code, args) -> {
        });
        final ManualExecutor executor = new ManualExecutor();
        final ManualDelayer delayer = new ManualDelayer();
        final DiagnosticsScheduler.Publisher publisher = (uri, version, diagnostics) -> {
        };

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new DiagnosticsScheduler.Settings(null, "tiny", 1, true)).withMessage("debounce"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new DiagnosticsScheduler.Settings(Duration.ZERO, null, 1, true)).withMessage("source"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new DiagnosticsScheduler.Settings(Duration.ofNanos(-1), "tiny", 1, true))
                        .withMessage("debounce must not be negative: PT-0.000000001S"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new DiagnosticsScheduler.Settings(Duration.ZERO, " ", 1, true))
                        .withMessage("source must not be blank"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new DiagnosticsScheduler.Settings(Duration.ZERO, "tiny", 0, true))
                        .withMessage("limit must be in [1, 1000000]: 0"),
                () -> assertThatNullPointerException().isThrownBy(() -> new DiagnosticsScheduler(
                        null, documents, () -> null, executor, delayer, publisher, failure -> {
                        })).withMessage("settings"),
                () -> assertThatNullPointerException().isThrownBy(() -> new DiagnosticsScheduler(
                        settings, null, () -> null, executor, delayer, publisher, failure -> {
                        })).withMessage("documents"),
                () -> assertThatNullPointerException().isThrownBy(() -> new DiagnosticsScheduler(
                        settings, documents, null, executor, delayer, publisher, failure -> {
                        })).withMessage("scopes"),
                () -> assertThatNullPointerException().isThrownBy(() -> new DiagnosticsScheduler(
                        settings, documents, () -> null, null, delayer, publisher, failure -> {
                        })).withMessage("executor"),
                () -> assertThatNullPointerException().isThrownBy(() -> new DiagnosticsScheduler(
                        settings, documents, () -> null, executor, null, publisher, failure -> {
                        })).withMessage("delayer"),
                () -> assertThatNullPointerException().isThrownBy(() -> new DiagnosticsScheduler(
                        settings, documents, () -> null, executor, delayer, null, failure -> {
                        })).withMessage("publisher"),
                () -> assertThatNullPointerException().isThrownBy(() -> new DiagnosticsScheduler(
                        settings, documents, () -> null, executor, delayer, publisher, null))
                        .withMessage("failures"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> new DiagnosticsScheduler.Settings(
                                        Duration.ZERO, "tiny", 1_000_001, true))
                        .withMessage("limit must be in [1, 1000000]: 1000001"));
    }

    @Test
    @DisplayName("public operations reject null paths and lists")
    void validatesOperations() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            final List<VfsPath> withNull = new ArrayList<>();
            withNull.add(null);

            assertThatNullPointerException().isThrownBy(() -> fixture.scheduler.scheduleAll(null))
                    .withMessage("sources");
            assertThatNullPointerException().isThrownBy(() -> fixture.scheduler.scheduleAll(withNull))
                    .withMessage("sources[0]");
            assertThatNullPointerException().isThrownBy(() -> fixture.scheduler.sourceClosed(null))
                    .withMessage("source");
        }
    }

    /**
     * Owns one real analysis host and deterministic scheduler collaborators.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Fixture implements AutoCloseable {

        /**
         * Analysis host.
         */
        @NotNull
        private final AnalysisHost host;

        /**
         * Open-document store.
         */
        @NotNull
        private final DocumentStore documents;

        /**
         * Manual work executor.
         */
        @NotNull
        private final ManualExecutor executor;

        /**
         * Manual debounce timer.
         */
        @NotNull
        private final ManualDelayer delayer;

        /**
         * Successful publications.
         */
        @NotNull
        private final List<Publication> publications = new ArrayList<>();

        /**
         * Reported runtime failures.
         */
        @NotNull
        private final List<Throwable> failures = new ArrayList<>();

        /**
         * Scheduler under test.
         */
        @NotNull
        private final DiagnosticsScheduler scheduler;

        /**
         * Whether the next publication callback throws.
         */
        private boolean failNextPublication;

        /**
         * Retains initialized fixture collaborators.
         *
         * @param host analysis host
         * @param documents document store
         * @param executor work executor
         * @param delayer timer
         * @param debounce configured delay
         */
        private Fixture(@NotNull final AnalysisHost host, @NotNull final DocumentStore documents,
                        @NotNull final ManualExecutor executor, @NotNull final ManualDelayer delayer,
                        @NotNull final Duration debounce) {
            this.host = host;
            this.documents = documents;
            this.executor = executor;
            this.delayer = delayer;
            final LifecycleGate gate = new LifecycleGate();
            final ClientChannel channel = new ClientChannel(gate);
            this.scheduler = new DiagnosticsScheduler(
                    new DiagnosticsScheduler.Settings(debounce, "tiny", 500, true),
                    documents,
                    () -> new RequestScope(host.snapshot(), ClientCapabilities.empty(), channel, documents, List.of()),
                    executor,
                    delayer,
                    (uri, version, diagnostics) -> {
                        if (this.failNextPublication) {
                            this.failNextPublication = false;
                            throw new IllegalStateException("publish failed");
                        }
                        this.publications.add(new Publication(uri, version, diagnostics));
                    },
                    this.failures::add);
        }

        /**
         * Creates a fixture with one open overlay.
         *
         * @param debounce configured delay
         * @param text initial document text
         * @return initialized fixture
         */
        @NotNull
        private static Fixture create(@NotNull final Duration debounce, @NotNull final String text) {
            final AnalysisHost host = AnalysisHost.builder(LspTestLanguage.features()).build();
            final DocumentStore documents = new DocumentStore((code, args) -> {
            });
            final WorkspaceChange open = documents.open(new LspDidOpenParams(
                    new LspTextDocumentItem(URI, "tiny", 1, text)));
            host.apply(open);
            return new Fixture(host, documents, new ManualExecutor(), new ManualDelayer(), debounce);
        }

        /**
         * Creates one open source whose sole provider diagnostic carries the document text as payload.
         *
         * @param text initial document text and diagnostic payload
         * @return initialized payload fixture
         */
        @NotNull
        private static Fixture createPayload(@NotNull final String text) {
            final AnalysisHost host = AnalysisHost.builder(LspTestLanguage.payloadFeatures()).build();
            final DocumentStore documents = new DocumentStore((code, args) -> {
            });
            host.apply(documents.open(new LspDidOpenParams(new LspTextDocumentItem(URI, "tiny", 1, text))));
            return new Fixture(host, documents, new ManualExecutor(), new ManualDelayer(), Duration.ZERO);
        }

        /**
         * Creates one open source that contributes an error to a non-open included target.
         *
         * @return initialized include-provenance fixture
         */
        @NotNull
        private static Fixture createInclude() {
            final AnalysisHost host = AnalysisHost.builder(LspTestLanguage.includeFeatures()).build();
            final DocumentStore documents = new DocumentStore((code, args) -> {
            });
            host.apply(documents.open(new LspDidOpenParams(new LspTextDocumentItem(URI, "tiny", 1, "include"))));
            return new Fixture(host, documents, new ManualExecutor(), new ManualDelayer(), Duration.ZERO);
        }

        /**
         * Creates two open sources that contribute one error to a shared, non-open included target.
         *
         * @return initialized include-provenance fixture
         */
        @NotNull
        private static Fixture createIncludes() {
            final AnalysisHost host = AnalysisHost.builder(LspTestLanguage.includeFeatures()).build();
            final DocumentStore documents = new DocumentStore((code, args) -> {
            });
            host.apply(documents.open(new LspDidOpenParams(new LspTextDocumentItem(URI, "tiny", 1, "include"))));
            host.apply(documents.open(new LspDidOpenParams(
                    new LspTextDocumentItem(SECOND_URI, "tiny", 1, "include"))));
            return new Fixture(host, documents, new ManualExecutor(), new ManualDelayer(), Duration.ZERO);
        }

        /**
         * Returns publications for one exact target URI in arrival order.
         *
         * @param uri target URI
         * @return matching publication snapshots
         */
        @NotNull
        private List<Publication> publicationsFor(@NotNull final String uri) {
            return this.publications.stream().filter(publication -> publication.uri().equals(uri)).toList();
        }

        /**
         * Creates an includer and its separately open included target.
         *
         * @param targetText initial included-target text
         * @return initialized fixture whose includer reports the target at character one
         */
        @NotNull
        private static Fixture createIncludeAndTarget(@NotNull final String targetText) {
            final AnalysisHost host = AnalysisHost.builder(LspTestLanguage.includeFeatures(" !")).build();
            final DocumentStore documents = new DocumentStore((code, args) -> {
            });
            host.apply(documents.open(new LspDidOpenParams(new LspTextDocumentItem(URI, "tiny", 1, "include"))));
            host.apply(documents.open(new LspDidOpenParams(
                    new LspTextDocumentItem(INCLUDED_URI, "tiny", 1, targetText))));
            return new Fixture(host, documents, new ManualExecutor(), new ManualDelayer(), Duration.ZERO);
        }

        /**
         * Applies one whole-document mutation without involving the scheduler protocol.
         *
         * @param text replacement text
         * @param version new version
         */
        private void mutate(@NotNull final String text, final int version) {
            final WorkspaceChange change = this.documents.change(new LspDidChangeParams(
                    new LspVersionedTextDocumentIdentifier(URI, version),
                    List.of(new de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange(null, text))));
            this.host.apply(change);
        }

        /**
         * Replaces the separately open included target.
         *
         * @param text replacement target text
         * @param version new target version
         */
        private void mutateIncluded(@NotNull final String text, final int version) {
            final WorkspaceChange change = this.documents.change(new LspDidChangeParams(
                    new LspVersionedTextDocumentIdentifier(INCLUDED_URI, version),
                    List.of(new de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange(null, text))));
            this.host.apply(change);
        }

        /**
         * Closes the scheduler before its analysis host.
         */
        @Override
        public void close() {
            this.scheduler.close();
            this.host.close();
        }
    }

    /**
     * Records one publication callback.
     *
     * @param uri target URI
     * @param version optional open version
     * @param diagnostics copied diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Publication(@NotNull String uri, @Nullable Integer version,
                               @NotNull List<LspDiagnostic> diagnostics) {

        /**
         * Copies the diagnostics list.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Publication {
            diagnostics = List.copyOf(diagnostics);
        }
    }

    /**
     * Queues executor work for explicit test advancement.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ManualExecutor implements Executor {

        /**
         * Queued work.
         */
        @NotNull
        private final ArrayDeque<Runnable> tasks = new ArrayDeque<>();

        /**
         * Queues one task.
         *
         * @param command task
         */
        @Override
        public void execute(@NotNull final Runnable command) {
            this.tasks.addLast(command);
        }

        /**
         * Runs the next queued task.
         */
        private void runNext() {
            final Runnable task = this.tasks.removeFirst();
            task.run();
        }

        /**
         * Returns queued work count.
         *
         * @return queue size
         */
        private int size() {
            return this.tasks.size();
        }
    }

    /**
     * Records delayed tasks and cancellation handles.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ManualDelayer implements DiagnosticsScheduler.Delayer {

        /**
         * Delayed callbacks.
         */
        @NotNull
        private final List<Runnable> tasks = new ArrayList<>();

        /**
         * Cancellation handles corresponding to callbacks.
         */
        @NotNull
        private final List<CompletableFuture<Void>> futures = new ArrayList<>();

        /**
         * Whether scheduling behaves as a closed timer.
         */
        private boolean closed;

        /**
         * Records a callback unless closed.
         *
         * @param task callback
         * @param delay positive delay
         * @return future handle or {@code null} when closed
         */
        @Nullable
        @Override
        public CompletableFuture<Void> schedule(@NotNull final Runnable task, @NotNull final Duration delay) {
            if (this.closed) {
                return null;
            }
            final CompletableFuture<Void> future = new CompletableFuture<>();
            this.tasks.add(task);
            this.futures.add(future);
            return future;
        }
    }
}
