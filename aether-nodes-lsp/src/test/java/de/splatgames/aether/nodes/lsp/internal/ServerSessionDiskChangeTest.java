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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.IdeLimits;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import de.splatgames.aether.nodes.lsp.LanguageServer;
import de.splatgames.aether.nodes.lsp.LspTestLanguage;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.assertj.core.api.ThrowableAssert;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies what a request sees of a change on disk that the session is still applying.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class ServerSessionDiskChangeTest {

    /**
     * Closed file that changes on disk.
     */
    @NotNull
    private static final VfsPath CLOSED = VfsPath.of("file:///ws/closed.tiny");

    /**
     * Open file whose folding ranges keep a change from being applied.
     */
    @NotNull
    private static final VfsPath PINNED = VfsPath.of("file:///ws/pinned.tiny");

    /**
     * Longest wait for one coordination step in seconds.
     */
    private static final long BOUND = 10;

    @Test
    @DisplayName("a request that ends while a change of a closed file is applied is outdated")
    void outdatesRequestsDuringChange() throws Exception {
        final CountDownLatch pinned = new CountDownLatch(1);
        final CountDownLatch applying = new CountDownLatch(1);
        final CountDownLatch unpin = new CountDownLatch(1);
        final AtomicReference<String> disk = new AtomicReference<>("old");
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(LspTestLanguage.features().syntaxProvider())
                .folding(context -> {
                    pinned.countDown();
                    stayPinned(context, applying, unpin);
                    return List.of();
                })
                .build();
        final RecordingLoader loader = new RecordingLoader((path, cancellation) ->
                new LoadedFile(SourceText.of(path.value(), disk.get()), List.of()));
        final AnalysisHost host = AnalysisHost.builder(features).fileLoader(loader).build();
        try (ServerSession session = new ServerSession(configuration(features, loader), host,
                InMemoryTransport.pair().left(), 0L);
             ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            host.apply(WorkspaceChange.builder().setOverlay(PINNED, "pin", List.of()).diskChanged(CLOSED).build());
            final Analysis analysis = host.snapshot();
            final FileId closed = Objects.requireNonNull(analysis.fileId(CLOSED));
            assertThat(textOf(analysis, closed)).isEqualTo("old");
            final RequestScope request = session.newScope();
            assertThat(session.closedFiles().changedSources(request)).isEmpty();
            final Future<?> pin = threads.submit(() -> analysis.folding(
                    Objects.requireNonNull(analysis.fileId(PINNED)), Cancellation.NONE));
            assertThat(pinned.await(BOUND, TimeUnit.SECONDS)).isTrue();

            disk.set("new");
            final Future<?> change = threads.submit(() -> session.diskChanged(List.of(CLOSED)));
            try {
                assertThat(applying.await(BOUND, TimeUnit.SECONDS)).as("the host waits for the pin").isTrue();
                assertThat(host.revision()).as("the change is not over").isEqualTo(request.analysis().revision());

                assertOutdated(() -> session.closedFiles().changedSources(request));
                assertOutdated(() -> session.closedFiles().changed(List.of(), List.of(closed), request));
                assertOutdated(() -> session.closedFiles().requireCurrent(request));
            } finally {
                unpin.countDown();
            }

            change.get(BOUND, TimeUnit.SECONDS);
            assertThatThrownBy(() -> pin.get(BOUND, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(QueryCancelledException.class);
            assertOutdated(() -> session.closedFiles().changedSources(request));
            final RequestScope next = session.newScope();
            assertThat(textOf(next.analysis(), closed)).isEqualTo("new");
            assertThat(session.closedFiles().changedSources(next)).isEmpty();
        }
    }

    /**
     * Keeps a computation running although a change has cancelled it.
     *
     * @param context context of the computation
     * @param applying counted down once a change waits for the computation
     * @param unpin ends the computation
     */
    private static void stayPinned(@NotNull final FeatureContext context, @NotNull final CountDownLatch applying,
                                   @NotNull final CountDownLatch unpin) {
        final long start = System.nanoTime();
        while (unpin.getCount() > 0) {
            if (context.cancellation().isCancelled()) {
                applying.countDown();
            }
            if (System.nanoTime() - start > TimeUnit.SECONDS.toNanos(3 * BOUND)) {
                throw new AssertionError("the computation was not unpinned");
            }
            LockSupport.parkNanos(100_000);
        }
        context.cancellation().checkCancelled();
    }

    /**
     * Reads the text that an analysis has of a file.
     *
     * @param analysis the analysis
     * @param file an existing file
     * @return its characters
     */
    @NotNull
    private static String textOf(@NotNull final Analysis analysis, @NotNull final FileId file) {
        return Objects.requireNonNull(analysis.text(file)).asString();
    }

    /**
     * Requires a call to end because the workspace changed.
     *
     * @param call the call
     */
    private static void assertOutdated(@NotNull final ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(QueryCancelledException.class, failure ->
                assertThat(failure.reason()).isEqualTo(CancelReason.NEW_REVISION));
    }

    /**
     * Creates a configuration without own routes.
     *
     * @param features language features
     * @param loader loader of the host
     * @return the configuration
     */
    @NotNull
    private static ServerSession.Configuration configuration(@NotNull final LanguageFeatures features,
                                                             @NotNull final RecordingLoader loader) {
        return new ServerSession.Configuration(features, loader, IdeLimits.defaults(), null, 1, null, null, null,
                List.of(), Map.of(), Map.of(), null, Duration.ZERO, null,
                LanguageServer.DEFAULT_MAX_DIAGNOSTICS_PER_DOCUMENT, true);
    }
}
