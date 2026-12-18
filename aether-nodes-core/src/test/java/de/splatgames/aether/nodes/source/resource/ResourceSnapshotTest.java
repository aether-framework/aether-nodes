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

package de.splatgames.aether.nodes.source.resource;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies resource snapshot memoization, retry, inspection, re-entrancy and concurrency.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResourceSnapshotTest {

    @Test
    @DisplayName("each operation memoizes by its complete documented key")
    // Memoization explicitly promises result identity.
    @SuppressWarnings("ReferenceEquality")
    void memoizesEveryOperationKey() {
        final CountingResolver delegate = new CountingResolver();
        final ResourceSnapshot snapshot = ResourceResolvers.snapshot(delegate);
        final ResourceId resource = ResourceId.parse("mem:/a.cfg");
        final ResourceId firstBase = ResourceId.parse("mem:/one/main.cfg");
        final ResourceId secondBase = ResourceId.parse("mem:/two/main.cfg");

        final ResourceLookup resolveOne = snapshot.resolve("a.cfg", firstBase);
        final ResourceLookup resolveAgain = snapshot.resolve("a.cfg", firstBase);
        final ResourceLookup resolveOther = snapshot.resolve("a.cfg", secondBase);
        final LoadResult loadOne = snapshot.load(resource, Cancellation.NONE);
        final LoadResult loadAgain = snapshot.load(resource, Cancellation.NONE);
        final ListingResult listOne = snapshot.list(resource, Cancellation.NONE);
        final ListingResult listAgain = snapshot.list(resource, Cancellation.NONE);
        final EnvironmentValue environmentOne = snapshot.environment("HOME");
        final EnvironmentValue environmentAgain = snapshot.environment("HOME");
        final EnvironmentValue environmentOther = snapshot.environment("PATH");

        assertAll(
                () -> assertThat(resolveOne == resolveAgain).isTrue(),
                () -> assertThat(loadOne == loadAgain).isTrue(),
                () -> assertThat(listOne == listAgain).isTrue(),
                () -> assertThat(environmentOne == environmentAgain).isTrue(),
                () -> assertThat(resolveOther).isNotSameAs(resolveOne),
                () -> assertThat(environmentOther).isNotSameAs(environmentOne),
                () -> assertThat(delegate.resolveCalls.get()).isEqualTo(2),
                () -> assertThat(delegate.loadCalls.get()).isEqualTo(1),
                () -> assertThat(delegate.listCalls.get()).isEqualTo(1),
                () -> assertThat(delegate.environmentCalls.get()).isEqualTo(2));
    }

    @Test
    @DisplayName("loaded resources are sorted and include only successful completed loads")
    void inspectionReportsOnlyLoadedContent() {
        final CountingResolver delegate = new CountingResolver();
        final ResourceSnapshot snapshot = ResourceResolvers.snapshot(delegate);
        final ResourceId b = ResourceId.parse("mem:/b.cfg");
        final ResourceId failed = ResourceId.parse("mem:/failed.cfg");
        final ResourceId a = ResourceId.parse("mem:/a.cfg");
        final ResourceId never = ResourceId.parse("mem:/never.cfg");

        final LoadResult loadedB = snapshot.load(b, Cancellation.NONE);
        final LoadResult failedResult = snapshot.load(failed, Cancellation.NONE);
        final LoadResult loadedA = snapshot.load(a, Cancellation.NONE);

        assertAll(
                () -> assertThat(loadedB).isInstanceOf(LoadResult.Loaded.class),
                () -> assertThat(failedResult).isInstanceOf(LoadResult.Failed.class),
                () -> assertThat(loadedA).isInstanceOf(LoadResult.Loaded.class),
                () -> assertThat(snapshot.loadedResources()).containsExactly(a, b),
                () -> assertThat(snapshot.contentOf(a).asString()).isEqualTo("mem:/a.cfg"),
                () -> assertThat(snapshot.contentOf(failed)).isNull(),
                () -> assertThat(snapshot.contentOf(never)).isNull(),
                () -> assertThat(snapshot.delegate()).isSameAs(delegate),
                () -> assertThat(snapshot.toString()).isEqualTo(
                        "ResourceSnapshot[delegate=" + CountingResolver.class.getName()
                                + ", resolutions=0, loads=3, listings=0, environments=0]"),
                () -> assertThatThrownBy(() -> snapshot.loadedResources().add(never))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("rewriting a file behind the delegate does not change a memoized content result")
    // Snapshot semantics explicitly include result identity.
    @SuppressWarnings("ReferenceEquality")
    void retainsFirstContentWhenDelegateChanges() {
        final MutableContentResolver delegate = new MutableContentResolver("first");
        final ResourceSnapshot snapshot = ResourceResolvers.snapshot(delegate);
        final ResourceId id = ResourceId.parse("mem:/a.cfg");

        final LoadResult first = snapshot.load(id, Cancellation.NONE);
        delegate.content = "second";
        final LoadResult second = snapshot.load(id, Cancellation.NONE);

        assertAll(
                () -> assertThat(first == second).isTrue(),
                () -> assertThat(((LoadResult.Loaded) second).text().asString()).isEqualTo("first"),
                () -> assertThat(snapshot.contentOf(id).asString()).isEqualTo("first"),
                () -> assertThat(delegate.calls.get()).isEqualTo(1));
    }

    @Test
    @DisplayName("cancelled, exceptional and null first calls reset their slots for retry")
    void abnormalFirstCallsRemainRetryable() {
        for (final FirstFailure failure : FirstFailure.values()) {
            final FlakyResolver delegate = new FlakyResolver(failure);
            final ResourceSnapshot snapshot = ResourceResolvers.snapshot(delegate);
            final ResourceId id = ResourceId.parse("mem:/" + failure.name().toLowerCase(Locale.ROOT) + ".cfg");

            switch (failure) {
                case CANCELLED -> assertThatThrownBy(() -> snapshot.load(id, Cancellation.NONE))
                        .isSameAs(CancelledException.shared());
                case EXCEPTION -> assertThatThrownBy(() -> snapshot.load(id, Cancellation.NONE))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("delegate failed");
                case NULL -> assertThatNullPointerException()
                        .isThrownBy(() -> snapshot.load(id, Cancellation.NONE))
                        .withMessage("resolver returned null from load(...)");
            }

            final LoadResult.Loaded retried = (LoadResult.Loaded) snapshot.load(id, Cancellation.NONE);
            assertAll(
                    () -> assertThat(retried.text().asString()).isEqualTo("success"),
                    () -> assertThat(delegate.calls.get()).isEqualTo(2));
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("a same-thread callback for the same key delegates directly without deadlock")
    void sameThreadReentrancyDoesNotDeadlock() {
        final ReentrantResolver delegate = new ReentrantResolver();
        final ResourceSnapshot snapshot = ResourceResolvers.snapshot(delegate);
        delegate.snapshot = snapshot;
        final ResourceId id = ResourceId.parse("mem:/a.cfg");

        final LoadResult.Loaded loaded = (LoadResult.Loaded) snapshot.load(id, Cancellation.NONE);

        assertAll(
                () -> assertThat(loaded.text().asString()).isEqualTo("reentrant"),
                () -> assertThat(delegate.calls.get()).isEqualTo(2),
                () -> assertThat(snapshot.loadedResources()).containsExactly(id));
    }

    @Test
    @Timeout(60)
    @DisplayName("sixteen concurrent callers invoke the delegate once and share one result instance")
    // Snapshot semantics explicitly include result identity.
    @SuppressWarnings("ReferenceEquality")
    void concurrentCallersShareOneLoad() throws Exception {
        final BlockingResolver delegate = new BlockingResolver();
        final ResourceSnapshot snapshot = ResourceResolvers.snapshot(delegate);
        final ResourceId id = ResourceId.parse("mem:/a.cfg");
        final List<Future<LoadResult>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(16)) {
            for (int index = 0; index < 16; index++) {
                futures.add(executor.submit(() -> snapshot.load(id, Cancellation.NONE)));
            }
            assertThat(delegate.entered.await(60, TimeUnit.SECONDS)).isTrue();
            delegate.release.countDown();
            final List<LoadResult> results = new ArrayList<>();
            for (final Future<LoadResult> future : futures) {
                results.add(future.get());
            }
            final LoadResult first = results.getFirst();

            assertAll(
                    () -> assertThat(delegate.calls.get()).isEqualTo(1),
                    () -> assertThat(results).allSatisfy(result -> assertThat(result == first).isTrue()));
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("a cancelled waiter aborts while another thread owns the load slot")
    void waitingLoadPollsCancellation() throws Exception {
        final BlockingResolver delegate = new BlockingResolver();
        final ResourceSnapshot snapshot = ResourceResolvers.snapshot(delegate);
        final ResourceId id = ResourceId.parse("mem:/a.cfg");
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 2;
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            try {
                final Future<LoadResult> owner = executor.submit(
                        () -> snapshot.load(id, Cancellation.NONE));
                assertThat(delegate.entered.await(60, TimeUnit.SECONDS)).isTrue();
                final Future<LoadResult> waiter = executor.submit(
                        () -> snapshot.load(id, cancellation));

                assertThatThrownBy(() -> waiter.get(60, TimeUnit.SECONDS))
                        .hasCause(CancelledException.shared());
                assertThat(polls.get()).isEqualTo(2);
                delegate.release.countDown();
                assertThat(owner.get(60, TimeUnit.SECONDS)).isInstanceOf(LoadResult.Loaded.class);
            } finally {
                delegate.release.countDown();
            }
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("an interrupted waiter delegates without replacing the owner's memoized answer")
    void interruptedWaiterDelegatesWithoutMemoizing() throws Exception {
        final InterruptAwareBlockingResolver delegate = new InterruptAwareBlockingResolver();
        final ResourceSnapshot snapshot = ResourceResolvers.snapshot(delegate);
        final ResourceId id = ResourceId.parse("mem:/a.cfg");
        final AtomicReference<Thread> waiterThread = new AtomicReference<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            try {
                final Future<LoadResult> owner = executor.submit(
                        () -> snapshot.load(id, Cancellation.NONE));
                assertThat(delegate.entered.await(60, TimeUnit.SECONDS)).isTrue();
                final Future<LoadResult> waiter = executor.submit(() -> {
                    waiterThread.set(Thread.currentThread());
                    return snapshot.load(id, Cancellation.NONE);
                });
                awaitWaitingThread(waiterThread);
                Objects.requireNonNull(waiterThread.get(), "waiter thread").interrupt();
                final LoadResult direct = waiter.get(60, TimeUnit.SECONDS);
                delegate.release.countDown();
                final LoadResult owned = owner.get(60, TimeUnit.SECONDS);
                final LoadResult memoized = snapshot.load(id, Cancellation.NONE);

                assertAll(
                        () -> assertThat(((LoadResult.Loaded) direct).text().asString()).isEqualTo("interrupted"),
                        () -> assertThat(((LoadResult.Loaded) owned).text().asString()).isEqualTo("owner"),
                        () -> assertThat(memoized).isSameAs(owned),
                        () -> assertThat(delegate.calls.get()).isEqualTo(2),
                        () -> assertThat(delegate.sawInterrupt.get()).isTrue());
            } finally {
                delegate.release.countDown();
            }
        }
    }

    @Test
    @DisplayName("cancelled callers abort before receiving an existing memoized load or listing")
    void cancellationIsCheckedBeforeMemoLookup() {
        final CountingResolver delegate = new CountingResolver();
        final ResourceSnapshot snapshot = ResourceResolvers.snapshot(delegate);
        final ResourceId id = ResourceId.parse("mem:/a.cfg");
        final LoadResult warmLoad = snapshot.load(id, Cancellation.NONE);
        final ListingResult warmList = snapshot.list(id, Cancellation.NONE);
        final Cancellation cancelled = () -> true;

        assertAll(
                () -> assertThat(warmLoad).isInstanceOf(LoadResult.Loaded.class),
                () -> assertThat(warmList).isInstanceOf(ListingResult.Listed.class),
                () -> assertThatThrownBy(() -> snapshot.load(id, cancelled))
                        .isSameAs(CancelledException.shared()),
                () -> assertThatThrownBy(() -> snapshot.list(id, cancelled))
                        .isSameAs(CancelledException.shared()),
                () -> assertThat(delegate.loadCalls.get()).isEqualTo(1),
                () -> assertThat(delegate.listCalls.get()).isEqualTo(1));
    }

    @Test
    @DisplayName("snapshot methods reject all null non-null parameters")
    void rejectsNullArguments() {
        final ResourceSnapshot snapshot = ResourceResolvers.snapshot(new CountingResolver());
        final ResourceId id = ResourceId.parse("mem:/a");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> snapshot.resolve(null, null))
                        .withMessage("request"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> snapshot.load(null, Cancellation.NONE))
                        .withMessage("resource"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> snapshot.load(id, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> snapshot.list(null, Cancellation.NONE))
                        .withMessage("directory"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> snapshot.list(id, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> snapshot.environment(null))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> snapshot.contentOf(null))
                        .withMessage("resource"));
    }

    /**
     * Enumerates abnormal first-call behaviours used to verify slot reset.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum FirstFailure {

        /**
         * Throws the shared cancellation exception.
         */
        CANCELLED,

        /**
         * Throws an ordinary resolver exception.
         */
        EXCEPTION,

        /**
         * Violates the resolver contract by returning null.
         */
        NULL
    }

    /**
     * Supplies deterministic answers and counts each operation family.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingResolver implements ResourceResolver {

        /**
         * Number of resolution calls.
         */
        @NotNull
        private final AtomicInteger resolveCalls = new AtomicInteger();

        /**
         * Number of loading calls.
         */
        @NotNull
        private final AtomicInteger loadCalls = new AtomicInteger();

        /**
         * Number of listing calls.
         */
        @NotNull
        private final AtomicInteger listCalls = new AtomicInteger();

        /**
         * Number of environment calls.
         */
        @NotNull
        private final AtomicInteger environmentCalls = new AtomicInteger();

        /**
         * Creates a counter with no prior calls.
         */
        private CountingResolver() {
        }

        /**
         * Counts and returns a request/base-specific missing result.
         *
         * @param request the request to validate and report
         * @param base the optional base included in the candidate text
         * @return the deterministic missing result
         * @throws NullPointerException if {@code request} is {@code null}
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            Objects.requireNonNull(request, "request");
            this.resolveCalls.incrementAndGet();
            return new ResourceLookup.NotFound(List.of(request + "@" + (base == null ? "null" : base.canonical())));
        }

        /**
         * Counts and returns source text except for the designated failed identity.
         *
         * @param resource the resource to load
         * @param cancellation the token checked before returning
         * @return a deterministic loaded or failed result
         * @throws NullPointerException if an argument is {@code null}
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(cancellation, "cancellation");
            cancellation.checkCancelled();
            this.loadCalls.incrementAndGet();
            if (resource.canonical().equals("mem:/failed.cfg")) {
                return new LoadResult.Failed(new LoadProblem(
                        resource.canonical(), LoadProblem.Kind.IO, -1, "no such file"), null);
            }
            return loaded(resource, resource.canonical());
        }

        /**
         * Counts and returns one empty listing.
         *
         * @param directory the directory to validate
         * @param cancellation the token checked before returning
         * @return an empty listed result
         * @throws NullPointerException if an argument is {@code null}
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        @NotNull
        @Override
        public ListingResult list(@NotNull final ResourceId directory, @NotNull final Cancellation cancellation) {
            Objects.requireNonNull(directory, "directory");
            Objects.requireNonNull(cancellation, "cancellation");
            cancellation.checkCancelled();
            this.listCalls.incrementAndGet();
            return new ListingResult.Listed(List.of());
        }

        /**
         * Counts and returns the name itself as the environment value.
         *
         * @param name the exact name to validate and return
         * @return a present value containing the name
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Override
        public EnvironmentValue environment(@NotNull final String name) {
            Objects.requireNonNull(name, "name");
            this.environmentCalls.incrementAndGet();
            return new EnvironmentValue.Present(name);
        }
    }

    /**
     * Changes its returned text after construction so snapshot stability is observable.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MutableContentResolver implements ResourceResolver {

        /**
         * Number of delegated loads.
         */
        @NotNull
        private final AtomicInteger calls = new AtomicInteger();

        /**
         * Text returned by the next delegated load.
         */
        @NotNull
        private String content;

        /**
         * Creates a resolver with initial mutable content.
         *
         * @param content the initial text
         */
        private MutableContentResolver(@NotNull final String content) {
            this.content = content;
        }

        /**
         * Returns a fixed not-found resolution result.
         *
         * @param request the request to validate
         * @param base the unused optional base
         * @return an empty not-found result
         * @throws NullPointerException if {@code request} is {@code null}
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            Objects.requireNonNull(request, "request");
            return new ResourceLookup.NotFound(List.of());
        }

        /**
         * Counts and returns the current mutable text.
         *
         * @param resource the resource used as display name
         * @param cancellation the token checked before returning
         * @return source text containing the current content
         * @throws NullPointerException if an argument is {@code null}
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(cancellation, "cancellation");
            cancellation.checkCancelled();
            this.calls.incrementAndGet();
            return loaded(resource, this.content);
        }
    }

    /**
     * Fails its first load in one configured way and succeeds thereafter.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FlakyResolver implements ResourceResolver {

        /**
         * First-call behaviour.
         */
        @NotNull
        private final FirstFailure failure;

        /**
         * Number of delegated loads.
         */
        @NotNull
        private final AtomicInteger calls = new AtomicInteger();

        /**
         * Creates a resolver with one configured first failure.
         *
         * @param failure the abnormal first-call behaviour
         */
        private FlakyResolver(@NotNull final FirstFailure failure) {
            this.failure = failure;
        }

        /**
         * Returns a fixed not-found resolution result.
         *
         * @param request the request to validate
         * @param base the unused optional base
         * @return an empty not-found result
         * @throws NullPointerException if {@code request} is {@code null}
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            Objects.requireNonNull(request, "request");
            return new ResourceLookup.NotFound(List.of());
        }

        /**
         * Applies the configured first abnormal exit and then returns successful text.
         *
         * @param resource the resource used as display name
         * @param cancellation the token checked before behaviour selection
         * @return successful text after the first call; the null mode deliberately violates this contract once
         * @throws NullPointerException if an argument is {@code null}
         * @throws CancelledException on the configured cancelled first call
         * @throws IllegalStateException on the configured exceptional first call
         */
        @NotNull
        @Override
        @SuppressWarnings("NullAway")
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(cancellation, "cancellation");
            cancellation.checkCancelled();
            if (this.calls.incrementAndGet() == 1) {
                return switch (this.failure) {
                    case CANCELLED -> throw CancelledException.shared();
                    case EXCEPTION -> throw new IllegalStateException("delegate failed");
                    case NULL -> null;
                };
            }
            return loaded(resource, "success");
        }
    }

    /**
     * Calls back into its owning snapshot once to exercise same-key re-entrancy.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReentrantResolver implements ResourceResolver {

        /**
         * Number of delegated loads.
         */
        @NotNull
        private final AtomicInteger calls = new AtomicInteger();

        /**
         * Snapshot assigned after construction to complete the callback cycle.
         */
        @Nullable
        private ResourceSnapshot snapshot;

        /**
         * Creates a resolver awaiting its snapshot assignment.
         */
        private ReentrantResolver() {
        }

        /**
         * Returns a fixed not-found resolution result.
         *
         * @param request the request to validate
         * @param base the unused optional base
         * @return an empty not-found result
         * @throws NullPointerException if {@code request} is {@code null}
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            Objects.requireNonNull(request, "request");
            return new ResourceLookup.NotFound(List.of());
        }

        /**
         * Re-enters on the first call and returns source text on the direct inner call.
         *
         * @param resource the resource used for both calls
         * @param cancellation the shared cancellation token
         * @return the inner direct call's loaded text
         * @throws NullPointerException if an argument or assigned snapshot is {@code null}
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(cancellation, "cancellation");
            if (this.calls.incrementAndGet() == 1) {
                return Objects.requireNonNull(this.snapshot, "snapshot").load(resource, cancellation);
            }
            return loaded(resource, "reentrant");
        }
    }

    /**
     * Waits until a submitted snapshot caller is blocked in the snapshot wait loop.
     *
     * @param waiterThread the reference populated by the submitted caller
     * @throws InterruptedException if the test thread is interrupted while waiting
     */
    private static void awaitWaitingThread(@NotNull final AtomicReference<Thread> waiterThread)
            throws InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (true) {
            final Thread waiter = waiterThread.get();
            if (waiter != null && (waiter.getState() == Thread.State.WAITING
                    || waiter.getState() == Thread.State.TIMED_WAITING)) {
                return;
            }
            if (System.nanoTime() >= deadline) {
                throw new AssertionError("snapshot waiter did not enter its wait loop");
            }
            Thread.sleep(10);
        }
    }

    /**
     * Blocks an owner call while recording whether an interrupted waiter delegates directly.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class InterruptAwareBlockingResolver implements ResourceResolver {

        /**
         * Number of delegated loads.
         */
        @NotNull
        private final AtomicInteger calls = new AtomicInteger();

        /**
         * Signals that the owner delegate call started.
         */
        @NotNull
        private final CountDownLatch entered = new CountDownLatch(1);

        /**
         * Releases the owner delegate call.
         */
        @NotNull
        private final CountDownLatch release = new CountDownLatch(1);

        /**
         * Records the interrupt state observed by the direct waiter call.
         */
        @NotNull
        private final AtomicBoolean sawInterrupt = new AtomicBoolean();

        /**
         * Creates a resolver with one blocked owner invocation.
         */
        private InterruptAwareBlockingResolver() {
        }

        /**
         * Returns a fixed not-found resolution result.
         *
         * @param request the request to validate
         * @param base the unused optional base
         * @return an empty not-found result
         * @throws NullPointerException if {@code request} is {@code null}
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            Objects.requireNonNull(request, "request");
            return new ResourceLookup.NotFound(List.of());
        }

        /**
         * Blocks the owner and returns immediately for the interrupted direct waiter call.
         *
         * @param resource the resource used as display name
         * @param cancellation the token checked before waiting
         * @return distinct owner or direct-waiter content
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalStateException if the deterministic owner wait is interrupted
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(cancellation, "cancellation");
            cancellation.checkCancelled();
            if (this.calls.incrementAndGet() != 1) {
                this.sawInterrupt.set(Thread.currentThread().isInterrupted());
                return loaded(resource, "interrupted");
            }
            this.entered.countDown();
            try {
                this.release.await();
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("test delegate interrupted", exception);
            }
            return loaded(resource, "owner");
        }
    }

    /**
     * Blocks its sole expected delegate load on latches while counting invocations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BlockingResolver implements ResourceResolver {

        /**
         * Number of delegated loads.
         */
        @NotNull
        private final AtomicInteger calls = new AtomicInteger();

        /**
         * Signals that the delegate call started.
         */
        @NotNull
        private final CountDownLatch entered = new CountDownLatch(1);

        /**
         * Releases the delegate call after all callers have been submitted.
         */
        @NotNull
        private final CountDownLatch release = new CountDownLatch(1);

        /**
         * Creates a blocked resolver with fresh latches.
         */
        private BlockingResolver() {
        }

        /**
         * Returns a fixed not-found resolution result.
         *
         * @param request the request to validate
         * @param base the unused optional base
         * @return an empty not-found result
         * @throws NullPointerException if {@code request} is {@code null}
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            Objects.requireNonNull(request, "request");
            return new ResourceLookup.NotFound(List.of());
        }

        /**
         * Signals entry, waits for deterministic release and returns one loaded result.
         *
         * @param resource the resource used as display name
         * @param cancellation the token checked before waiting
         * @return loaded concurrent-test text
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalStateException if the deterministic test wait is interrupted
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(cancellation, "cancellation");
            cancellation.checkCancelled();
            this.calls.incrementAndGet();
            this.entered.countDown();
            try {
                this.release.await();
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("test delegate interrupted", exception);
            }
            return loaded(resource, "concurrent");
        }
    }

    /**
     * Creates one successful UTF-8 load result for test resolvers.
     *
     * @param resource the source display identity
     * @param content the exact decoded content
     * @return a new loaded result
     */
    @NotNull
    private static LoadResult.Loaded loaded(@NotNull final ResourceId resource,
                                            @NotNull final String content) {
        return new LoadResult.Loaded(
                SourceText.of(resource.canonical(), content), StandardCharsets.UTF_8, false);
    }
}
