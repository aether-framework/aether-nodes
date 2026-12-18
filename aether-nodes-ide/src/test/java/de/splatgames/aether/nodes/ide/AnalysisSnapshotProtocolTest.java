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
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies per-call snapshots, cancellation precedence and callback-thread deadlock guards.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class AnalysisSnapshotProtocolTest {

    /**
     * Context-free query used to verify old-handle query cancellation.
     */
    private static final QueryDef<String, String> ECHO = QueryDef.of("snapshot-echo", (context, key) -> key);

    @Test
    @DisplayName("every computing method on an old handle reports a new revision without leaking snapshots")
    void rejectsEveryOldHandleComputation() {
        final VfsPath path = VfsPath.of("mem:///old.tiny");
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).build()) {
            host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
            final Analysis old = host.snapshot();
            final FileId file = Objects.requireNonNull(old.fileId(path));
            host.apply(WorkspaceChange.builder().setOverlay(path, "b", List.of()).build());

            assertCancelled(() -> old.text(file), CancelReason.NEW_REVISION, host);
            assertCancelled(() -> old.parse(file, Cancellation.NONE), CancelReason.NEW_REVISION, host);
            assertCancelled(() -> old.diagnostics(file, Cancellation.NONE), CancelReason.NEW_REVISION, host);
            assertCancelled(() -> old.query(ECHO, "key", Cancellation.NONE), CancelReason.NEW_REVISION, host);

            assertThat(old.revision()).isEqualTo(2);
            assertThat(old.fileId(path)).isEqualTo(file);
            assertThat(old.path(file)).isEqualTo(path);
            assertThat(old.openFiles()).containsExactly(file);
            assertThat(old.settings()).isEqualTo(IdeSettings.empty());
            assertThat(host.revision()).isEqualTo(3);
        }
    }

    @Test
    @DisplayName("requested cancellation closes the per-call snapshot")
    void propagatesRequestedCancellation() {
        final VfsPath path = VfsPath.of("mem:///cancelled.tiny");
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).build();
             CancellationSource cancellation = CancellationSource.create()) {
            host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
            final Analysis analysis = host.snapshot();
            final FileId file = Objects.requireNonNull(analysis.fileId(path));
            cancellation.cancel();

            assertCancelled(
                    () -> analysis.diagnostics(file, cancellation.token()), CancelReason.REQUESTED, host);
        }
    }

    @Test
    @DisplayName("host close translates file-loader lifetime cancellation")
    void translatesLoaderLifetimeCancellation() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final FileLoader loader = (path, cancellation) -> {
            entered.countDown();
            awaitCancellation(cancellation);
            cancellation.checkCancelled();
            throw new AssertionError("lifetime cancellation did not abort the loader");
        };
        final VfsPath path = VfsPath.of("file:///workspace/blocked.tiny");
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).fileLoader(loader).build();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            host.apply(WorkspaceChange.builder().diskChanged(path).build());
            final Analysis analysis = host.snapshot();
            final FileId file = Objects.requireNonNull(analysis.fileId(path));
            final Future<?> reader = executor.submit(() -> analysis.text(file));
            assertThat(entered.await(60, TimeUnit.SECONDS)).as("loader did not start").isTrue();
            final Future<?> closer = executor.submit(host::close);

            assertThat(failure(reader)).isInstanceOfSatisfying(QueryCancelledException.class,
                    exception -> assertThat(exception.reason()).isSameAs(CancelReason.CLOSED));
            closer.get(60, TimeUnit.SECONDS);
            assertThat(host.openSnapshots()).isZero();
        }
    }

    @Test
    @DisplayName("an uncaught nested analysis call becomes a provider diagnostic without opening a snapshot")
    void reportsNestedAnalysisMisuse() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) ->
                        context.analysis().parse(context.file(), Cancellation.NONE))
                .build();
        final VfsPath path = VfsPath.of("mem:///nested.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            host.apply(WorkspaceChange.builder().setOverlay(path, "!", List.of()).build());
            final FileId file = Objects.requireNonNull(host.snapshot().fileId(path));

            final List<FileDiagnostic> result = host.snapshot().diagnostics(file, Cancellation.NONE);

            assertThat(result).hasSize(2);
            assertThat(result).filteredOn(item -> item.diagnostic().code() == IdeCodes.PROVIDER_FAILED)
                    .singleElement()
                    .satisfies(item -> assertThat(item.diagnostic().message().toPlainString()).contains(
                            "java.lang.IllegalStateException: Analysis computations cannot run inside a provider "
                                    + "or file loader of this host; read through the FeatureContext"));
            assertThat(host.openSnapshots()).isZero();
        }
    }

    @Test
    @DisplayName("apply waits for a provider that ignores cancellation while callback mutations fail immediately")
    void waitsForProviderIgnoringCancellation() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicReference<AnalysisHost> hostReference = new AtomicReference<>();
        final AtomicReference<IllegalStateException> nestedFailure = new AtomicReference<>();
        final AtomicReference<IllegalStateException> applyFailure = new AtomicReference<>();
        final AtomicReference<IllegalStateException> closeFailure = new AtomicReference<>();
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    entered.countDown();
                    awaitCancellation(context.cancellation());
                    try {
                        context.analysis().text(context.file());
                    } catch (final IllegalStateException exception) {
                        nestedFailure.set(exception);
                    }
                    try {
                        Objects.requireNonNull(hostReference.get()).apply(WorkspaceChange.builder().build());
                    } catch (final IllegalStateException exception) {
                        applyFailure.set(exception);
                    }
                    try {
                        Objects.requireNonNull(hostReference.get()).close();
                    } catch (final IllegalStateException exception) {
                        closeFailure.set(exception);
                    }
                    await(release);
                })
                .build();
        final VfsPath path = VfsPath.of("mem:///blocked.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features).build();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            hostReference.set(host);
            host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
            final Analysis analysis = host.snapshot();
            final FileId file = Objects.requireNonNull(analysis.fileId(path));
            final Future<List<FileDiagnostic>> reader = executor.submit(
                    () -> analysis.diagnostics(file, Cancellation.NONE));
            assertThat(entered.await(60, TimeUnit.SECONDS)).as("provider did not start").isTrue();
            final Future<?> writer = executor.submit(() -> host.apply(
                    WorkspaceChange.builder().setOverlay(path, "b", List.of()).build()));
            try {
                awaitFailure(nestedFailure);
                assertThat(writer.isDone()).isFalse();
            } finally {
                release.countDown();
            }

            writer.get(60, TimeUnit.SECONDS);
            assertThat(failure(reader)).isInstanceOfSatisfying(QueryCancelledException.class,
                    exception -> assertThat(exception.reason()).isSameAs(CancelReason.NEW_REVISION));
            assertThat(nestedFailure.get()).hasMessage(callbackFailureMessage());
            assertThat(applyFailure.get()).hasMessage(callbackFailureMessage());
            assertThat(closeFailure.get()).hasMessage(callbackFailureMessage());
            assertThat(host.revision()).isEqualTo(3);
            assertThat(host.snapshot().text(file).asString()).isEqualTo("b");
            assertThat(host.openSnapshots()).isZero();
        } finally {
            release.countDown();
        }
    }

    /**
     * Requires one computation to fail with an exact cancellation reason and leave no open snapshots.
     *
     * @param computation the computing operation
     * @param reason the expected cancellation reason
     * @param host the host whose snapshot count is inspected
     */
    private static void assertCancelled(@NotNull final Runnable computation, @NotNull final CancelReason reason,
                                        @NotNull final AnalysisHost host) {
        org.assertj.core.api.Assertions.assertThatThrownBy(computation::run)
                .isInstanceOfSatisfying(QueryCancelledException.class,
                        exception -> assertThat(exception.reason()).isSameAs(reason));
        assertThat(host.openSnapshots()).isZero();
    }

    /**
     * Waits a bounded interval for provider cancellation without throwing the signal.
     *
     * @param cancellation the provider query cancellation token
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
     * Waits a bounded interval for a test release latch.
     *
     * @param latch the latch to await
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
     * Waits until a callback misuse failure has been published.
     *
     * @param failure the callback failure slot
     */
    private static void awaitFailure(@NotNull final AtomicReference<IllegalStateException> failure) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (failure.get() == null && System.nanoTime() < deadline) {
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
        if (failure.get() == null) {
            throw new AssertionError("callback misuse failure was not published within 2 seconds");
        }
    }

    /**
     * Returns the failure from a completed future within a bounded interval.
     *
     * @param future the expected failed future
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

    /**
     * Returns the exact host callback misuse message.
     *
     * @return the stable callback guard message
     */
    @NotNull
    private static String callbackFailureMessage() {
        return "Analysis computations cannot run inside a provider or file loader of this host; "
                + "read through the FeatureContext";
    }
}
