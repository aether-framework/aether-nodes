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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies concurrent memoization, snapshot publication and serialized workspace updates.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class HostConcurrencyTest {

    @Test
    @DisplayName("concurrent diagnostics readers share one provider execution")
    void memoizesConcurrentDiagnostics() throws Exception {
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReferenceArray<Thread> readers = new AtomicReferenceArray<>(8);
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    calls.incrementAndGet();
                    entered.countDown();
                    await(release);
                    diagnostics.emit(Diagnostic.warning(context.unit().span(0, 0), "shared"));
                })
                .build();
        final VfsPath path = VfsPath.of("mem:///concurrent.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features).build();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
            final Analysis analysis = host.snapshot();
            final FileId file = Objects.requireNonNull(analysis.fileId(path));
            final ArrayList<Future<List<FileDiagnostic>>> futures = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                final int reader = index;
                futures.add(executor.submit(() -> {
                    readers.set(reader, Thread.currentThread());
                    await(start);
                    return analysis.diagnostics(file, Cancellation.NONE);
                }));
            }
            start.countDown();
            assertThat(entered.await(60, TimeUnit.SECONDS)).as("provider did not start").isTrue();
            awaitReadersParked(readers);
            release.countDown();

            final ArrayList<List<FileDiagnostic>> results = new ArrayList<>();
            for (final Future<List<FileDiagnostic>> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            assertThat(results).allSatisfy(result -> assertThat(result).isEqualTo(results.getFirst()));
            assertThat(results.getFirst()).singleElement().satisfies(item ->
                    assertThat(item.diagnostic().message().toPlainString()).isEqualTo("shared"));
            assertThat(calls).hasValue(1);
            assertThat(host.openSnapshots()).isZero();
        } finally {
            start.countDown();
            release.countDown();
        }
    }

    @Test
    @DisplayName("snapshots captured during apply observe either complete revision")
    void publishesUntornSnapshots() throws Exception {
        final VfsPath path = VfsPath.of("mem:///publication.tiny");
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).build();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
            final FileId file = Objects.requireNonNull(host.snapshot().fileId(path));
            final ArrayList<Analysis> handles = new ArrayList<>();
            handles.add(host.snapshot());
            final Future<?> writer = executor.submit(() -> host.apply(
                    WorkspaceChange.builder().setOverlay(path, "b", List.of()).build()));
            for (int index = 0; index < 10_000 && !writer.isDone(); index++) {
                handles.add(host.snapshot());
            }
            writer.get(60, TimeUnit.SECONDS);
            handles.add(host.snapshot());

            assertThat(handles).allSatisfy(handle -> {
                assertThat(handle.openFiles()).containsExactly(file);
                if (handle.revision() == 2) {
                    assertThatThrownBy(() -> handle.text(file))
                            .isInstanceOfSatisfying(QueryCancelledException.class,
                                    exception -> assertThat(exception.reason()).isSameAs(CancelReason.NEW_REVISION));
                } else {
                    assertThat(handle.revision()).isEqualTo(3);
                    assertThat(handle.text(file).asString()).isEqualTo("b");
                }
            });
            assertThat(host.openSnapshots()).isZero();
        }
    }

    @Test
    @DisplayName("concurrent applies serialize without losing independent overlays")
    void serializesConcurrentApplies() throws Exception {
        final CountDownLatch start = new CountDownLatch(1);
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).build();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final ArrayList<Future<?>> futures = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                final int current = index;
                futures.add(executor.submit(() -> {
                    await(start);
                    final VfsPath path = VfsPath.of("mem:///parallel-" + current + ".tiny");
                    host.apply(WorkspaceChange.builder().setOverlay(path, "v" + current, List.of()).build());
                }));
            }
            start.countDown();
            for (final Future<?> future : futures) {
                future.get(60, TimeUnit.SECONDS);
            }

            final Analysis analysis = host.snapshot();
            assertThat(host.revision()).isEqualTo(9);
            assertThat(analysis.openFiles()).hasSize(8);
            for (int index = 0; index < 8; index++) {
                final VfsPath path = VfsPath.of("mem:///parallel-" + index + ".tiny");
                final FileId file = Objects.requireNonNull(analysis.fileId(path));
                assertThat(analysis.text(file).asString()).isEqualTo("v" + index);
            }
        } finally {
            start.countDown();
        }
    }

    /**
     * Confirms that every released reader parked while the provider still owns its query claim.
     *
     * @param readers the virtual threads that invoked diagnostics
     */
    private static void awaitReadersParked(@NotNull final AtomicReferenceArray<Thread> readers) {
        final boolean[] parked = new boolean[readers.length()];
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < deadline) {
            boolean complete = true;
            for (int index = 0; index < readers.length(); index++) {
                final Thread reader = readers.get(index);
                if (reader == null) {
                    complete = false;
                    continue;
                }
                final Thread.State state = reader.getState();
                if (state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING) {
                    parked[index] = true;
                }
                complete &= parked[index];
            }
            if (complete) {
                return;
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
        throw new AssertionError("not every concurrent diagnostics reader parked within 2 seconds");
    }

    /**
     * Waits a bounded interval for a test latch.
     *
     * @param latch the latch to await
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            if (!latch.await(60, TimeUnit.SECONDS)) {
                throw new AssertionError("latch was not released within 2 seconds");
            }
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("test task was interrupted", exception);
        }
    }
}
