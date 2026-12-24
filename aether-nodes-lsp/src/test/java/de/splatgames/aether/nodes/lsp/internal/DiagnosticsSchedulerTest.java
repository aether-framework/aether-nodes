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
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidCloseParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidOpenParams;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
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
    @DisplayName("an empty list is sent again for each new version, because the client may have dropped the last one")
    void repeatsEmptyListForNewVersion() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            fixture.checkAll(PATH);
            fixture.edit("a", 2);
            fixture.checkAll(PATH);
            fixture.checkAll(PATH);
            fixture.edit("a b", 3);
            fixture.checkAll(PATH);
            fixture.checkAll(PATH);

            assertThat(fixture.sent(URI)).containsExactly("1:1", "2:0", "3:0");
        }
    }

    @Test
    @DisplayName("an equal list is sent once for each version of its document")
    void repeatsEqualListForNewVersion() {
        try (Fixture fixture = Fixture.createInclude()) {
            fixture.checkAll(PATH);
            fixture.edit("include", 2);
            fixture.checkAll(PATH);
            fixture.checkAll(PATH);

            assertThat(fixture.sent(URI)).containsExactly("1:1", "2:1");
            assertThat(fixture.publicationsFor(URI).getFirst().diagnostics())
                    .isEqualTo(fixture.publicationsFor(URI).getLast().diagnostics());
            assertThat(fixture.sent(INCLUDED_URI)).containsExactly("null:1");
        }
    }

    @Test
    @DisplayName("a document that never had a message gets no list")
    void sendsNothingForCleanDocument() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a")) {
            fixture.checkAll(PATH);
            fixture.edit("a b", 2);
            fixture.checkAll(PATH);
            fixture.closeDocument(URI);

            assertThat(fixture.publications).isEmpty();
        }
    }

    @Test
    @DisplayName("a target of several sources gets one list for each version, in whatever order its own check ends")
    void sendsOneListPerVersionToSharedTarget() {
        try (Fixture fixture = Fixture.createIncludeAndTarget("a")) {
            fixture.open(SECOND_URI, "include", 1);
            fixture.checkAll(PATH, SECOND_PATH, INCLUDED_PATH);
            fixture.editIncluded("b", 2);
            fixture.checkAll(PATH, SECOND_PATH, INCLUDED_PATH);
            fixture.editIncluded("c", 3);
            fixture.checkAll(INCLUDED_PATH, PATH, SECOND_PATH);
            fixture.checkAll(PATH, SECOND_PATH, INCLUDED_PATH);

            assertThat(fixture.sent(INCLUDED_URI)).containsExactly("1:1", "2:1", "3:1");
        }
    }

    @Test
    @DisplayName("closing a document repeats its empty list without a version, and then nothing is left to repeat")
    void repeatsEmptyListOnClose() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            fixture.checkAll(PATH);
            fixture.edit("a", 2);
            fixture.checkAll(PATH);
            fixture.closeDocument(URI);
            fixture.open(URI, "a", 1);
            fixture.checkAll(PATH);

            assertThat(fixture.sent(URI)).containsExactly("1:1", "2:0", "null:0");
        }
    }

    @Test
    @DisplayName("closing a document sends no empty list while another source still reports into it")
    void keepsForeignMessagesOnClose() {
        try (Fixture fixture = Fixture.createIncludeAndTarget("a")) {
            fixture.checkAll(PATH, INCLUDED_PATH);
            fixture.closeDocument(INCLUDED_URI);
            fixture.checkAll(PATH);

            assertThat(fixture.sent(INCLUDED_URI)).containsExactly("1:1", "null:1");
        }
    }

    @Test
    @DisplayName("a diverged version sends the current list again and leaves the version out until the next edit")
    void leavesOutDivergedVersion() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            fixture.checkAll(PATH);
            fixture.diverge(URI);
            assertThat(fixture.sent(URI)).containsExactly("1:1", "null:1");
            assertThat(fixture.publications.getLast().diagnostics())
                    .isEqualTo(fixture.publications.getFirst().diagnostics());

            fixture.checkAll(PATH);
            assertThat(fixture.sent(URI)).hasSize(2);

            fixture.edit("a ! !", 2);
            fixture.checkAll(PATH);
            assertThat(fixture.sent(URI)).containsExactly("1:1", "null:1", "2:2");
        }
    }

    @Test
    @DisplayName("a diverged version sends an empty list again, which then has arrived")
    void sendsEmptyListForDivergedVersion() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            fixture.checkAll(PATH);
            fixture.edit("a", 2);
            fixture.checkAll(PATH);
            fixture.diverge(URI);
            fixture.edit("b", 3);
            fixture.checkAll(PATH);

            assertThat(fixture.sent(URI)).containsExactly("1:1", "2:0", "null:0");
        }
    }

    @Test
    @DisplayName("a version that diverges before the first check ends sends nothing until then")
    void divergesBeforeFirstCheck() {
        try (Fixture broken = Fixture.create(Duration.ZERO, "a !");
             Fixture clean = Fixture.create(Duration.ZERO, "a")) {
            for (final Fixture fixture : List.of(broken, clean)) {
                fixture.scheduler.scheduleAll(List.of(PATH));
                fixture.diverge(URI);
                assertThat(fixture.publications).isEmpty();
                fixture.executor.runNext();
                fixture.checkAll(PATH);
            }

            assertThat(broken.sent(URI)).containsExactly("null:1");
            assertThat(clean.sent(URI)).containsExactly("null:0");
        }
    }

    @Test
    @DisplayName("messages that another file changes later also leave the diverged version out")
    void leavesOutDivergedVersionForOtherSources() {
        try (Fixture fixture = Fixture.createIncludeAndTarget("a")) {
            fixture.checkAll(PATH, INCLUDED_PATH);
            fixture.diverge(INCLUDED_URI);
            fixture.edit("a", 2);
            fixture.checkAll(PATH, INCLUDED_PATH);
            fixture.edit("include", 3);
            fixture.checkAll(PATH, INCLUDED_PATH);
            fixture.editIncluded("b", 2);
            fixture.checkAll(PATH, INCLUDED_PATH);

            assertThat(fixture.sent(INCLUDED_URI)).containsExactly("1:1", "null:1", "null:0", "null:1", "2:1");
            assertThat(fixture.sent(URI)).containsExactly("1:1", "2:0", "3:1");
        }
    }

    @Test
    @DisplayName("an edit while a check runs brings the version back")
    void editEndsDivergedVersion() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            fixture.scheduler.scheduleAll(List.of(PATH));
            fixture.diverge(URI);
            fixture.edit("a ! !", 2);
            fixture.executor.runNext();
            assertThat(fixture.publications).isEmpty();
            fixture.checkAll(PATH);

            assertThat(fixture.sent(URI)).containsExactly("2:2");
        }
    }

    @Test
    @DisplayName("closing and opening a document brings the version back, also when the number is the same")
    void reopeningEndsDivergedVersion() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            fixture.checkAll(PATH);
            fixture.diverge(URI);
            fixture.closeDocument(URI);
            fixture.open(URI, "a !", 1);
            fixture.checkAll(PATH);

            assertThat(fixture.sent(URI)).containsExactly("1:1", "null:1", "null:0", "1:1");
        }
    }

    @Test
    @DisplayName("a second call sends the list once more and changes nothing else")
    void divergesTwice() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            fixture.checkAll(PATH);
            fixture.diverge(URI);
            fixture.diverge(URI);
            fixture.checkAll(PATH);
            fixture.edit("a", 2);
            fixture.checkAll(PATH);

            assertThat(fixture.sent(URI)).containsExactly("1:1", "null:1", "null:1", "2:0");
        }
    }

    @Test
    @DisplayName("a call about an older state of the document, a closed one or a stopped scheduler does nothing")
    void ignoresOutdatedDivergence() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            final DocumentStore.OpenDocument older = fixture.documents.find(PATH);
            fixture.checkAll(PATH);
            fixture.edit("! !", 2);
            fixture.scheduler.versionDiverged(PATH, older);
            fixture.checkAll(PATH);
            final DocumentStore.OpenDocument last = fixture.documents.find(PATH);
            fixture.closeDocument(URI);
            fixture.scheduler.versionDiverged(PATH, last);
            fixture.open(URI, "a !", 1);
            fixture.checkAll(PATH);
            fixture.scheduler.stop();
            fixture.diverge(URI);

            assertThat(fixture.sent(URI)).containsExactly("1:1", "2:2", "null:0", "1:1");
            assertThatNullPointerException().isThrownBy(() -> fixture.scheduler.versionDiverged(null, last))
                    .withMessage("target");
            assertThatNullPointerException().isThrownBy(() -> fixture.scheduler.versionDiverged(PATH, null))
                    .withMessage("document");
        }
    }

    @Test
    @DisplayName("a diverged version waits for the sources whose messages belong to an older text")
    void waitsForOtherSourcesBeforeSending() {
        try (Fixture fixture = Fixture.createIncludeAndTarget("a")) {
            fixture.checkAll(PATH, INCLUDED_PATH);
            fixture.editIncluded("b", 2);
            fixture.scheduler.scheduleAll(List.of(INCLUDED_PATH, PATH));
            fixture.executor.runNext();
            fixture.diverge(INCLUDED_URI);
            assertThat(fixture.sent(INCLUDED_URI)).containsExactly("1:1");
            fixture.executor.runNext();

            assertThat(fixture.sent(INCLUDED_URI)).containsExactly("1:1", "null:1");
        }
    }

    @Test
    @DisplayName("a failure while the list is sent again reaches the failure callback, and the next check sends it")
    void reportsFailureOfDivergedList() {
        try (Fixture fixture = Fixture.create(Duration.ZERO, "a !")) {
            fixture.checkAll(PATH);
            fixture.failNextPublication = true;
            fixture.diverge(URI);
            assertThat(fixture.failures).singleElement().satisfies(failure ->
                    assertThat(failure).hasMessage("publish failed"));
            fixture.checkAll(PATH);

            assertThat(fixture.sent(URI)).containsExactly("1:1", "null:1");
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
         * Schedules sources in the given order and runs every queued check, also superseded ones.
         *
         * @param sources sources to check
         */
        private void checkAll(@NotNull final VfsPath... sources) {
            this.scheduler.scheduleAll(List.of(sources));
            while (this.executor.size() > 0) {
                this.executor.runNext();
            }
        }

        /**
         * Replaces the main document as the server does: cancel, change, apply.
         *
         * @param text replacement text
         * @param version new version
         */
        private void edit(@NotNull final String text, final int version) {
            this.scheduler.cancelAll();
            this.mutate(text, version);
        }

        /**
         * Replaces the included target as the server does: cancel, change, apply.
         *
         * @param text replacement text
         * @param version new version
         */
        private void editIncluded(@NotNull final String text, final int version) {
            this.scheduler.cancelAll();
            this.mutateIncluded(text, version);
        }

        /**
         * Opens a document as the server does.
         *
         * @param uri document URI
         * @param text document text
         * @param version first version
         */
        private void open(@NotNull final String uri, @NotNull final String text, final int version) {
            this.scheduler.cancelAll();
            this.host.apply(this.documents.open(new LspDidOpenParams(
                    new LspTextDocumentItem(uri, "tiny", version, text))));
        }

        /**
         * Closes a document as the server does, without a new check of the remaining ones.
         *
         * @param uri document URI
         */
        private void closeDocument(@NotNull final String uri) {
            this.scheduler.cancelAll();
            this.host.apply(this.documents.close(new LspDidCloseParams(new LspTextDocumentIdentifier(uri))));
            this.scheduler.sourceClosed(DocumentUris.toPath(uri));
        }

        /**
         * Tells the scheduler that the client has another version of the current document.
         *
         * @param uri URI of an open document
         */
        private void diverge(@NotNull final String uri) {
            final VfsPath path = DocumentUris.toPath(uri);
            this.scheduler.versionDiverged(path, this.documents.find(path));
        }

        /**
         * Returns the publications of a target as {@code version:number of messages}.
         *
         * @param uri target URI
         * @return descriptions in arrival order
         */
        @NotNull
        private List<String> sent(@NotNull final String uri) {
            return this.publicationsFor(uri).stream()
                    .map(publication -> publication.version() + ":" + publication.diagnostics().size())
                    .toList();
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
