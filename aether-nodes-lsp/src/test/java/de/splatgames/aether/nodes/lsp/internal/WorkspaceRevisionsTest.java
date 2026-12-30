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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspTestLanguage;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests how a cancelled request finds the revision on which it can run again.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class WorkspaceRevisionsTest {

    /**
     * Longest wait for one coordination step in seconds.
     */
    private static final long BOUND = 20;

    /**
     * Document the requests are about.
     */
    @NotNull
    private static final VfsPath ASKED = VfsPath.of("file:///ws/asked.tiny");

    /**
     * Document that changes meanwhile.
     */
    @NotNull
    private static final VfsPath OTHER = VfsPath.of("file:///ws/other.tiny");

    /**
     * Host whose snapshots tell the revisions apart.
     */
    @NotNull
    private final AnalysisHost host = AnalysisHost.builder(LspTestLanguage.features()).build();

    /**
     * Channel without an endpoint.
     */
    @NotNull
    private final ClientChannel channel = new ClientChannel(new LifecycleGate());

    /**
     * History under test.
     */
    @NotNull
    private final WorkspaceRevisions revisions = new WorkspaceRevisions();

    /**
     * Cancellation of the waiting request.
     */
    @NotNull
    private final CancellationSource request = CancellationSource.create();

    @AfterEach
    void closeHost() {
        this.request.close();
        this.host.close();
    }

    @Test
    @DisplayName("a request finds the state after the newest change of other documents")
    void findsTheNewestRevision() {
        final WorkspaceRevisions.Revision accepted = this.revisions.capture(this::scope);
        this.change(OTHER, "a");
        this.change(OTHER, "b");

        final WorkspaceRevisions.Revision next = this.revisions.after(accepted, ASKED, this.request);

        assertThat(accepted.number()).isZero();
        assertThat(next).isNotNull();
        assertThat(next.number()).isEqualTo(2);
        assertThat(next.scope().analysis().revision()).isEqualTo(this.host.revision());
    }

    @Test
    @DisplayName("a change of the asked document ends the request, also when another change follows")
    void refusesAChangedDocument() {
        final WorkspaceRevisions.Revision accepted = this.revisions.capture(this::scope);
        this.change(ASKED, "a");
        this.change(OTHER, "b");
        final WorkspaceRevisions.Revision later = this.revisions.capture(this::scope);
        this.change(OTHER, "c");

        assertThat(this.revisions.after(accepted, ASKED, this.request)).isNull();
        assertThat(this.revisions.after(later, ASKED, this.request)).isNotNull();
    }

    @Test
    @DisplayName("a request without a document continues after every change, but not without one")
    void continuesWithoutADocument() {
        final WorkspaceRevisions.Revision accepted = this.revisions.capture(this::scope);
        assertThat(this.revisions.after(accepted, null, this.request)).isNull();
        this.change(ASKED, "a");

        final WorkspaceRevisions.Revision next = this.revisions.after(accepted, null, this.request);

        assertThat(next).isNotNull();
        assertThat(next.number()).isEqualTo(1);
        assertThat(this.revisions.after(next, null, this.request)).isNull();
        this.change(ASKED, "b");
        assertThat(this.revisions.newest(next, null)).isNotNull()
                .extracting(WorkspaceRevisions.Revision::number).isEqualTo(2L);
    }

    @Test
    @DisplayName("a cancellation that no change explains does not wait for one")
    void refusesWithoutAChange() {
        this.change(OTHER, "a");
        final WorkspaceRevisions.Revision accepted = this.revisions.capture(this::scope);

        assertThat(this.revisions.after(accepted, ASKED, this.request)).isNull();
    }

    @Test
    @DisplayName("a failed change is passed on and leaves no revision to continue on")
    void survivesAFailedChange() {
        final WorkspaceRevisions.Revision accepted = this.revisions.capture(this::scope);

        assertThatThrownBy(() -> this.revisions.change(List.of(OTHER), () -> {
            throw new IllegalStateException("failed");
        }, this::scope)).isInstanceOf(IllegalStateException.class).hasMessage("failed");

        assertThat(this.revisions.after(accepted, ASKED, this.request)).isNull();
        this.change(OTHER, "a");
        assertThat(this.revisions.after(accepted, ASKED, this.request)).isNotNull();
    }

    @Test
    @DisplayName("a request that waited for its turn starts on the newest revision unless its document changed")
    void startsOnTheNewestRevision() {
        final WorkspaceRevisions.Revision known = this.revisions.capture(this::scope);
        assertThat(this.revisions.newest(known, ASKED)).isSameAs(known);
        this.change(OTHER, "a");

        final WorkspaceRevisions.Revision newest = this.revisions.newest(known, ASKED);

        assertThat(newest).isNotNull();
        assertThat(newest.number()).isEqualTo(1);
        assertThat(newest.scope().analysis().revision()).isEqualTo(this.host.revision());
        this.change(ASKED, "b");
        assertThat(this.revisions.newest(newest, ASKED)).isNull();
    }

    @Test
    @DisplayName("a request that waits for a running change can be cancelled")
    void cancelsTheWait() throws Exception {
        final WorkspaceRevisions.Revision accepted = this.revisions.capture(this::scope);
        final CountDownLatch applying = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final FutureTask<Boolean> change = this.heldChange(applying, release);
        final FutureTask<WorkspaceRevisions.Revision> waiting = new FutureTask<>(
                () -> this.revisions.after(accepted, ASKED, this.request));
        try {
            Thread.ofVirtual().start(change);
            assertThat(applying.await(BOUND, TimeUnit.SECONDS)).isTrue();
            Thread.ofVirtual().start(waiting);
            this.awaitWaiting();

            this.request.cancel();

            assertThatThrownBy(() -> waiting.get(BOUND, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(CancelledException.class);
            assertThat(change.isDone()).isFalse();
        } finally {
            release.countDown();
        }
        assertThat(change.get(BOUND, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    @DisplayName("every revision is outdated during a change and the newest one is current after it")
    void waitsForTheEndOfAChange() throws Exception {
        final WorkspaceRevisions.Revision known = this.revisions.capture(this::scope);
        assertThat(this.revisions.isOutdated(known)).isFalse();
        this.revisions.awaitChange(this.request);
        final CountDownLatch applying = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final FutureTask<Boolean> change = this.heldChange(applying, release);
        final FutureTask<Boolean> waiting = new FutureTask<>(() -> {
            this.revisions.awaitChange(this.request);
            return true;
        });
        try {
            Thread.ofVirtual().start(change);
            assertThat(applying.await(BOUND, TimeUnit.SECONDS)).isTrue();
            assertThat(this.revisions.newest(known, ASKED)).isSameAs(known);
            assertThat(this.revisions.newest(known, OTHER)).isNull();
            assertThat(this.revisions.isOutdated(known)).isTrue();
            assertThat(this.revisions.isChanging()).isTrue();
            Thread.ofVirtual().start(waiting);
            this.awaitWaiting();
            assertThat(waiting.isDone()).isFalse();
        } finally {
            release.countDown();
        }

        assertThat(waiting.get(BOUND, TimeUnit.SECONDS)).isTrue();
        final WorkspaceRevisions.Revision newest = this.revisions.newest(known, ASKED);
        assertThat(newest).isNotNull();
        assertThat(newest.number()).isEqualTo(1);
        assertThat(this.revisions.isOutdated(newest)).isFalse();
        assertThat(this.revisions.isOutdated(known)).isTrue();
        assertThat(this.revisions.isChanging()).isFalse();
        assertThat(change.get(BOUND, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    @DisplayName("a request that waits for the end of a change before its run can be cancelled")
    void cancelsTheWaitForTheEndOfAChange() throws Exception {
        final CountDownLatch applying = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final FutureTask<Boolean> change = this.heldChange(applying, release);
        final FutureTask<Boolean> waiting = new FutureTask<>(() -> {
            this.revisions.awaitChange(this.request);
            return true;
        });
        try {
            Thread.ofVirtual().start(change);
            assertThat(applying.await(BOUND, TimeUnit.SECONDS)).isTrue();
            Thread.ofVirtual().start(waiting);
            this.awaitWaiting();

            this.request.cancel();

            assertThatThrownBy(() -> waiting.get(BOUND, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(CancelledException.class);
            assertThat(change.isDone()).isFalse();
        } finally {
            release.countDown();
        }
        assertThat(change.get(BOUND, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    @DisplayName("an interrupted thread stops waiting and stays interrupted")
    void stopsWhenInterrupted() {
        final WorkspaceRevisions.Revision accepted = this.revisions.capture(this::scope);
        this.change(OTHER, "a");

        Thread.currentThread().interrupt();
        final WorkspaceRevisions.Revision next = this.revisions.after(accepted, ASKED, this.request);

        assertThat(Thread.interrupted()).isTrue();
        assertThat(next).isNull();
    }

    /**
     * Creates a change of the other document that lasts until it is released.
     *
     * @param applying counted down when the change is being applied
     * @param release ends the change
     * @return task that applies the change
     */
    @NotNull
    private FutureTask<Boolean> heldChange(@NotNull final CountDownLatch applying,
            @NotNull final CountDownLatch release) {
        return new FutureTask<>(() -> {
            this.revisions.change(List.of(OTHER), () -> {
                applying.countDown();
                awaitRelease(release);
            }, this::scope);
            return true;
        });
    }

    /**
     * Applies one overlay change through the history.
     *
     * @param path changed document
     * @param text new content
     */
    private void change(@NotNull final VfsPath path, @NotNull final String text) {
        this.revisions.change(List.of(path), () -> this.host.apply(
                WorkspaceChange.builder().setOverlay(path, text, List.of()).build()), this::scope);
    }

    /**
     * Captures the current host state.
     *
     * @return request scope of the current revision
     */
    @NotNull
    private RequestScope scope() {
        return new RequestScope(this.host.snapshot(), ClientCapabilities.empty(), this.channel,
                new DocumentStore((code, args) -> {
                }), List.of());
    }

    /**
     * Waits until one request waits in the history.
     */
    private void awaitWaiting() {
        final long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(BOUND);
        while (this.revisions.waiting() == 0) {
            assertThat(System.nanoTime() - limit).as("time past the limit for the request to wait").isNegative();
            LockSupport.parkNanos(100_000);
        }
    }

    /**
     * Waits for a latch and fails instead of hanging.
     *
     * @param release latch to await
     */
    private static void awaitRelease(@NotNull final CountDownLatch release) {
        try {
            if (!release.await(BOUND, TimeUnit.SECONDS)) {
                throw new AssertionError("the change was not released");
            }
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError("the change was interrupted", failure);
        }
    }
}
