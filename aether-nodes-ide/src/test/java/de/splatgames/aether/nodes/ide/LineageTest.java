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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies source sweeping, overlay roots and generation reset semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class LineageTest {

    @Test
    @DisplayName("sweep removes the preceding root and keeps the unit created for the new revision")
    void sweepKeepsUnitsOfTheNewRevision() {
        final VfsPath path = VfsPath.of("mem:///sweep.tiny");
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).build()) {
            host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
            final FileId file = Objects.requireNonNull(host.snapshot().fileId(path));
            final ParsedFile a = Objects.requireNonNull(host.snapshot().parse(file, Cancellation.NONE));
            final SourceMap sources = host.sources();
            assertThat(sources.findUnit(a.tree().unit())).isNotNull();

            host.apply(WorkspaceChange.builder().setOverlay(path, "b", List.of()).build());
            assertThat(sources.findUnit(a.tree().unit())).isNull();
            host.snapshot().diagnostics(file, Cancellation.NONE);
            final ParsedFile b = Objects.requireNonNull(host.snapshot().parse(file, Cancellation.NONE));
            assertThat(sources.findUnit(b.tree().unit())).isNotNull();

            host.apply(WorkspaceChange.builder().setOverlay(path, "c", List.of()).build());
            assertThat(sources.findUnit(b.tree().unit())).isNull();
            final ParsedFile c = Objects.requireNonNull(host.snapshot().parse(file, Cancellation.NONE));
            assertThat(sources.findUnit(c.tree().unit())).isNotNull();
            assertThat(host.sources()).isSameAs(sources);
        }
    }

    @Test
    @DisplayName("disk invalidation beneath an overlay keeps its live parse root and memo")
    void diskChangeWithOverlayKeepsRoot() {
        final VfsPath path = VfsPath.of("file:///workspace/overlay.tiny");
        final FileLoader loader = (requested, cancellation) ->
                new LoadedFile(SourceText.of(requested.value(), "disk"), List.of());
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).fileLoader(loader).build()) {
            host.apply(WorkspaceChange.builder().diskChanged(path).build());
            final FileId file = Objects.requireNonNull(host.snapshot().fileId(path));
            assertThat(host.snapshot().text(file).asString()).isEqualTo("disk");
            host.apply(WorkspaceChange.builder().setOverlay(path, "overlay", List.of()).build());
            final ParsedFile parsed = Objects.requireNonNull(host.snapshot().parse(file, Cancellation.NONE));
            final SourceMap sources = host.sources();

            host.apply(WorkspaceChange.builder().diskChanged(path).build());

            assertThat(host.snapshot().parse(file, Cancellation.NONE)).isSameAs(parsed);
            assertThat(sources.findUnit(parsed.tree().unit())).isNotNull();
            assertThat(host.sources()).isSameAs(sources);
        }
    }

    @Test
    @DisplayName("lineage reset preserves files and diagnostics while advancing the revision twice")
    void resetsLineageAfterAllocatedIdThreshold() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch cancelled = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicBoolean block = new AtomicBoolean();
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    if (block.get()) {
                        entered.countDown();
                        awaitCancellation(context.cancellation());
                        cancelled.countDown();
                        await(release);
                    }
                    diagnostics.emit(Diagnostic.warning(context.unit().span(0, 0), "stable"));
                })
                .build();
        final IdeLimits limits = IdeLimits.defaults().withLineageResetThreshold(5);
        final ArrayList<VfsPath> paths = new ArrayList<>();
        final WorkspaceChange.Builder opening = WorkspaceChange.builder();
        for (int index = 0; index < 7; index++) {
            final VfsPath path = VfsPath.of("mem:///reset-" + index + ".tiny");
            paths.add(path);
            opening.setOverlay(path, "a", List.of());
        }
        try (AnalysisHost host = AnalysisHost.builder(features).limits(limits).build();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            host.apply(opening.build());
            final Analysis initial = host.snapshot();
            final ArrayList<FileId> files = new ArrayList<>();
            for (final VfsPath path : paths) {
                files.add(Objects.requireNonNull(initial.fileId(path)));
            }
            for (int index = 0; index < 5; index++) {
                initial.parse(files.get(index), Cancellation.NONE);
            }
            final List<FileDiagnostic> before = initial.diagnostics(files.getFirst(), Cancellation.NONE);
            initial.parse(files.get(5), Cancellation.NONE);
            assertThat(host.sources().size()).isEqualTo(6);
            final SourceMap oldSources = host.sources();
            final long revision = host.revision();

            block.set(true);
            final Future<List<FileDiagnostic>> reader = executor.submit(
                    () -> initial.diagnostics(files.get(6), Cancellation.NONE));
            assertThat(entered.await(60, TimeUnit.SECONDS)).as("provider did not start").isTrue();
            final Future<?> writer = executor.submit(() -> host.apply(
                    WorkspaceChange.builder().settings(IdeSettings.of(Map.of("reset", "now")))
                            .folders(List.of(VfsPath.of("mem:///ws"))).build()));
            try {
                assertThat(cancelled.await(60, TimeUnit.SECONDS))
                        .as("provider did not observe cancellation")
                        .isTrue();
                assertThat(writer.isDone()).isFalse();
            } finally {
                release.countDown();
            }

            writer.get(60, TimeUnit.SECONDS);
            assertThat(failure(reader)).isInstanceOfSatisfying(QueryCancelledException.class,
                    exception -> assertThat(exception.reason()).isSameAs(CancelReason.NEW_REVISION));
            assertThat(host.generation()).isEqualTo(1);
            assertThat(host.sources()).isNotSameAs(oldSources);
            assertThat(host.revision()).isEqualTo(revision + 2);
            assertThat(host.openSnapshots()).isZero();
            final Analysis reset = host.snapshot();
            for (int index = 0; index < paths.size(); index++) {
                assertThat(reset.fileId(paths.get(index))).isEqualTo(files.get(index));
            }
            block.set(false);
            assertThat(reset.diagnostics(files.getFirst(), Cancellation.NONE)).isEqualTo(before);
            assertThat(reset.settings()).isEqualTo(IdeSettings.of(Map.of("reset", "now")));
            assertThat(reset.folders()).containsExactly(VfsPath.of("mem:///ws/"));
            final List<VfsPath> read =
                    reset.inFile(files.getFirst(), Cancellation.NONE, FeatureContext::folders);
            assertThat(read).containsExactly(VfsPath.of("mem:///ws/"));
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("a read in the reset window translates closed old generation to new revision")
    void translatesClosedOldGenerationToNewRevision() throws Exception {
        final CountDownLatch resetWindow = new CountDownLatch(1);
        final CountDownLatch releaseReset = new CountDownLatch(1);
        final CountDownLatch providerEntered = new CountDownLatch(1);
        final AtomicBoolean block = new AtomicBoolean();
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    if (block.get()) {
                        providerEntered.countDown();
                        awaitCancellation(context.cancellation());
                    }
                    diagnostics.emit(Diagnostic.warning(context.unit().span(0, 0), "stable"));
                })
                .build();
        final IdeLimits limits = IdeLimits.defaults().withLineageResetThreshold(5);
        final ArrayList<VfsPath> paths = new ArrayList<>();
        final WorkspaceChange.Builder opening = WorkspaceChange.builder();
        for (int index = 0; index < 6; index++) {
            final VfsPath path = VfsPath.of("mem:///reset-window-" + index + ".tiny");
            paths.add(path);
            opening.setOverlay(path, "a", List.of());
        }
        try (AnalysisHost host = AnalysisHost.builder(features).limits(limits).build();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            host.apply(opening.build());
            final Analysis initial = host.snapshot();
            final ArrayList<FileId> files = new ArrayList<>();
            for (final VfsPath path : paths) {
                files.add(Objects.requireNonNull(initial.fileId(path)));
            }
            for (final FileId file : files) {
                initial.parse(file, Cancellation.NONE);
            }
            assertThat(host.sources().size()).isEqualTo(6);
            host.beforeLineageReset(() -> {
                resetWindow.countDown();
                await(releaseReset);
            });

            final Future<?> writer = executor.submit(() -> host.apply(
                    WorkspaceChange.builder().settings(IdeSettings.of(Map.of("reset", "window"))).build()));
            assertThat(resetWindow.await(60, TimeUnit.SECONDS)).as("lineage reset did not reach its window").isTrue();
            final Analysis oldGeneration = host.snapshot();
            final FileId file = files.getFirst();
            block.set(true);
            final Future<List<FileDiagnostic>> reader = executor.submit(
                    () -> oldGeneration.diagnostics(file, Cancellation.NONE));
            try {
                assertThat(providerEntered.await(60, TimeUnit.SECONDS)).as("provider did not start").isTrue();
                releaseReset.countDown();

                writer.get(60, TimeUnit.SECONDS);
                assertThat(failure(reader)).isInstanceOfSatisfying(QueryCancelledException.class,
                        exception -> assertThat(exception.reason()).isSameAs(CancelReason.NEW_REVISION));
                assertThat(host.generation()).isEqualTo(1);
                assertThat(host.openSnapshots()).isZero();
            } finally {
                releaseReset.countDown();
            }
        }
    }

    /**
     * Waits until a provider observes snapshot cancellation.
     *
     * @param cancellation the active provider cancellation
     */
    private static void awaitCancellation(@NotNull final Cancellation cancellation) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!cancellation.isCancelled() && System.nanoTime() < deadline) {
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
        if (!cancellation.isCancelled()) {
            throw new AssertionError("provider cancellation was not observed within 2 seconds");
        }
    }

    /**
     * Waits a bounded interval for the provider release latch.
     *
     * @param latch the release latch
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            if (!latch.await(60, TimeUnit.SECONDS)) {
                throw new AssertionError("release was not observed within 2 seconds");
            }
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("provider wait was interrupted", exception);
        }
    }

    /**
     * Returns an expected future failure within a bounded interval.
     *
     * @param future the failed future
     * @return its non-null cause
     * @throws Exception if waiting is interrupted or times out
     */
    @NotNull
    private static Throwable failure(@NotNull final Future<?> future) throws Exception {
        try {
            future.get(60, TimeUnit.SECONDS);
            throw new AssertionError("future completed successfully");
        } catch (final ExecutionException exception) {
            return Objects.requireNonNull(exception.getCause());
        }
    }
}
