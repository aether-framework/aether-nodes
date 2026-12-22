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

package de.splatgames.aether.nodes.analysis.scope;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.Visibility;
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
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.Ns.VALUE;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.symbol;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies publication and single materialization under concurrent scope reads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeConcurrencyTest {

    /**
     * Number of simultaneous readers.
     */
    private static final int THREAD_COUNT = 8;

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("a frozen scope yields the same results to concurrent readers")
    void resolvesConcurrentlyAfterFreeze() throws Exception {
        final Scope<ScopeFixtures.Sym> scope = Scope.root();
        final List<ScopeFixtures.Sym> symbols = new ArrayList<>();
        for (int index = 0; index < 128; index++) {
            final ScopeFixtures.Sym symbol = symbol("v" + index, VALUE, Integer.toString(index));
            symbols.add(symbol);
            scope.declare(symbol);
        }
        scope.freeze();
        final Resolution<ScopeFixtures.Sym> expectedFound = new Resolution.Found<>(symbols.get(73));
        final Resolution<ScopeFixtures.Sym> expectedMissing = scope.resolve(Name.of("absent"), VALUE);
        final CountDownLatch ready = new CountDownLatch(THREAD_COUNT);
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService executor = Executors.newFixedThreadPool(THREAD_COUNT);
        final List<Future<Boolean>> futures = new ArrayList<>();
        try {
            for (int worker = 0; worker < THREAD_COUNT; worker++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    assertThat(start.await(60, TimeUnit.SECONDS)).as("reader start gate").isTrue();
                    for (int iteration = 0; iteration < 10_000; iteration++) {
                        assertThat(scope.resolve(Name.of("v73"), VALUE)).isEqualTo(expectedFound);
                    }
                    final Resolution<ScopeFixtures.Sym> missing = scope.resolve(Name.of("absent"), VALUE);
                    assertThat(missing).isEqualTo(expectedMissing);
                    final Resolution.NotFound<ScopeFixtures.Sym> notFound =
                            (Resolution.NotFound<ScopeFixtures.Sym>) missing;
                    assertThat(notFound.suggestions()).isEmpty();
                    return true;
                }));
            }
            assertThat(ready.await(60, TimeUnit.SECONDS)).as("all readers ready").isTrue();
            start.countDown();
            for (final Future<Boolean> future : futures) {
                assertThat(future.get(60, TimeUnit.SECONDS)).isTrue();
            }
        } finally {
            shutdown(executor);
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("one shared missing result materializes its suggestions once under contention")
    void materializesSharedSuggestionsOnce() throws Exception {
        final ScopeFixtures.Sym length = symbol("length", VALUE, "length");
        final Scope<ScopeFixtures.Sym> scope = Scope.root();
        scope.declare(length);
        scope.freeze();
        final CountDownLatch callersReady = new CountDownLatch(THREAD_COUNT);
        final CountDownLatch callStart = new CountDownLatch(1);
        final CountDownLatch supplierEntered = new CountDownLatch(1);
        final CountDownLatch releaseSupplier = new CountDownLatch(1);
        final AtomicInteger supplierCalls = new AtomicInteger();
        final AtomicReference<Thread> supplierThread = new AtomicReference<>();
        final Visibility<ScopeFixtures.Sym> visibility = candidate -> {
            supplierCalls.incrementAndGet();
            supplierThread.set(Thread.currentThread());
            supplierEntered.countDown();
            try {
                assertThat(releaseSupplier.await(60, TimeUnit.SECONDS)).as("supplier release").isTrue();
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("suggestion supplier interrupted", exception);
            }
            return null;
        };
        final Resolution.NotFound<ScopeFixtures.Sym> missing =
                (Resolution.NotFound<ScopeFixtures.Sym>) scope.resolve(Name.of("lenght"), VALUE, 0, visibility);
        final List<Thread> workers = new ArrayList<>();
        final ThreadFactory workerFactory = runnable -> {
            final Thread worker = new Thread(runnable, "scope-suggestion-reader");
            workers.add(worker);
            return worker;
        };
        final ExecutorService executor = Executors.newFixedThreadPool(THREAD_COUNT, workerFactory);
        final List<Future<List<ScopeFixtures.Sym>>> futures = new ArrayList<>();
        try {
            for (int worker = 0; worker < THREAD_COUNT; worker++) {
                futures.add(executor.submit(() -> {
                    callersReady.countDown();
                    assertThat(callStart.await(60, TimeUnit.SECONDS)).as("suggestion caller start gate").isTrue();
                    final List<ScopeFixtures.Sym> suggestions = missing.suggestions();
                    assertThat(suggestions).containsExactly(length);
                    return suggestions;
                }));
            }
            assertThat(callersReady.await(60, TimeUnit.SECONDS)).as("all suggestion callers ready").isTrue();
            callStart.countDown();
            assertThat(supplierEntered.await(60, TimeUnit.SECONDS)).as("supplier entered").isTrue();
            final Thread supplier = Objects.requireNonNull(supplierThread.get(), "supplierThread");
            assertThat(awaitsSupplier(workers, supplier)).as("all readers contend for lazy suggestions").isTrue();
            releaseSupplier.countDown();
            List<ScopeFixtures.Sym> first = null;
            for (final Future<List<ScopeFixtures.Sym>> future : futures) {
                final List<ScopeFixtures.Sym> suggestions = future.get(60, TimeUnit.SECONDS);
                assertThat(suggestions).containsExactly(length);
                if (first == null) {
                    first = suggestions;
                } else {
                    assertThat(suggestions).isSameAs(first);
                }
            }
            assertThat(supplierCalls).hasValue(1);
        } finally {
            releaseSupplier.countDown();
            shutdown(executor);
        }
    }

    /**
     * Waits until every worker is either blocked on the lazy-list monitor or held in the supplier's release latch.
     *
     * @param workers the platform workers submitted to the reader executor
     * @param supplier the worker currently held in the supplier's release latch
     * @return whether every other worker waits before the supplier is released
     */
    private static boolean awaitsSupplier(@NotNull final List<Thread> workers, @NotNull final Thread supplier) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < deadline) {
            int waiting = 0;
            for (final Thread worker : workers) {
                final Thread.State state = worker.getState();
                if (!worker.equals(supplier) && (state == Thread.State.BLOCKED || state == Thread.State.WAITING)) {
                    waiting++;
                }
            }
            if (waiting == THREAD_COUNT - 1) {
                return true;
            }
            Thread.onSpinWait();
        }
        return false;
    }

    /**
     * Stops an executor and proves that its platform threads terminate promptly.
     *
     * @param executor the executor to stop
     * @throws InterruptedException if the test thread is interrupted
     */
    private static void shutdown(@NotNull final ExecutorService executor) throws InterruptedException {
        executor.shutdown();
        assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).as("reader executor terminated").isTrue();
    }
}
