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
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.internal.FeatureOperations;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies caller-supplied actions that run with the feature context of one file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class AnalysisInFileTest {

    /**
     * File used by every test that needs a single overlay.
     */
    @NotNull
    private static final VfsPath PATH = VfsPath.of("mem:///action.tiny");

    @Test
    @DisplayName("an action sees text, syntax, unit, settings, files and queries of one revision")
    @SuppressWarnings("ReferenceEquality")
    void readsOneRevision() {
        final AtomicInteger computed = new AtomicInteger();
        final QueryDef<FileId, Integer> length = QueryDef.of("in-file-length", (context, key) -> {
            computed.incrementAndGet();
            return context.get(IdeQueries.PARSE, key).text().length();
        });
        final VfsPath other = VfsPath.of("mem:///other.tiny");
        final IdeSettings settings = IdeSettings.of(Map.of("mode", "strict"));
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).build()) {
            host.apply(WorkspaceChange.builder()
                    .setOverlay(PATH, "a + b", List.of())
                    .setOverlay(other, "other", List.of())
                    .settings(settings)
                    .build());
            final Analysis analysis = host.snapshot();
            final FileId file = Objects.requireNonNull(analysis.fileId(PATH));

            final String seen = analysis.inFile(file, Cancellation.NONE, context -> {
                assertThat(context.text()).isSameAs(context.syntax().text());
                assertThat(context.syntax().tree().root().fullText()).isEqualTo("a + b");
                assertThat(context.syntax().tree().unit()).isEqualTo(context.unit().id());
                assertThat(context.file()).isEqualTo(file);
                assertThat(context.path()).isEqualTo(PATH);
                assertThat(context.settings()).isEqualTo(settings);
                assertThat(context.analysis().revision()).isEqualTo(analysis.revision());
                assertThat(context.resolver().load(other.resource(), context.cancellation()))
                        .isInstanceOfSatisfying(LoadResult.Loaded.class,
                                loaded -> assertThat(loaded.text().asString()).isEqualTo("other"));
                return context.text().asString() + "/" + context.query(length, file);
            });

            assertThat(seen).isEqualTo("a + b/5");
            assertThat(analysis.<Integer>inFile(file, Cancellation.NONE, context -> context.query(length, file)))
                    .isEqualTo(5);
            assertThat(computed).as("the query is computed once and then reused").hasValue(1);
            assertThat(host.openSnapshots()).isZero();
        }
    }

    @Test
    @DisplayName("reuses the memoized parse of the file")
    @SuppressWarnings("ReferenceEquality")
    void reusesParse() {
        try (AnalysisHost host = open("a")) {
            final Analysis analysis = host.snapshot();
            final FileId file = file(analysis);
            final ParsedFile parsed = analysis.parse(file, Cancellation.NONE);

            assertThat(analysis.<ParsedFile>inFile(file, Cancellation.NONE, FeatureContext::syntax)).isSameAs(parsed);
        }
    }

    @Test
    @DisplayName("a kept context is dead after the action returned and after it threw")
    void closesContext() {
        final AtomicReference<FeatureContext> kept = new AtomicReference<>();
        final AtomicReference<ResourceResolver> keptResolver = new AtomicReference<>();
        try (AnalysisHost host = open("a")) {
            final Analysis analysis = host.snapshot();
            final FileId file = file(analysis);

            analysis.inFile(file, Cancellation.NONE, context -> {
                kept.set(context);
                keptResolver.set(context.resolver());
                return "done";
            });
            assertThatIllegalStateException().isThrownBy(() -> kept.get().text())
                    .withMessage("the feature context is no longer active");
            assertThatIllegalStateException().isThrownBy(() -> kept.get().limits());
            assertThatIllegalStateException().isThrownBy(() ->
                    keptResolver.get().load(PATH.resource(), Cancellation.NONE));

            kept.set(null);
            assertThatThrownBy(() -> analysis.inFile(file, Cancellation.NONE, context -> {
                kept.set(context);
                throw new IllegalArgumentException("boom");
            })).isInstanceOf(QueryFailedException.class);
            assertThatIllegalStateException().isThrownBy(() -> kept.get().text())
                    .withMessage("the feature context is no longer active");

            kept.set(null);
            assertThatThrownBy(() -> analysis.inFile(file, Cancellation.NONE, context -> {
                kept.set(context);
                throw new AssertionError("error");
            })).isInstanceOf(AssertionError.class).hasMessage("error");
            assertThatIllegalStateException().isThrownBy(() -> kept.get().text());
            assertThat(host.openSnapshots()).isZero();
        }
    }

    @Test
    @DisplayName("a runtime exception of the action is a query failure labelled ide.request")
    void labelsActionFailure() {
        final IllegalArgumentException failure = new IllegalArgumentException("boom");

        assertRequestFailure(context -> {
            throw failure;
        }, cause -> assertThat(cause).isSameAs(failure));
    }

    @Test
    @DisplayName("a cancellation exception without a cancelled token is a failure, not a cancellation")
    void convertsUnexpectedCancellation() {
        assertRequestFailure(context -> {
            throw CancelledException.shared();
        }, cause -> assertThat(cause).isInstanceOf(CancelledException.class));
    }

    @Test
    @DisplayName("a failure of a query read by the action keeps the frame of that query")
    void keepsQueryFailure() {
        final QueryDef<String, String> broken = QueryDef.of("in-file-broken", (context, key) -> {
            throw new IllegalStateException("broken");
        });
        try (AnalysisHost host = open("a")) {
            final Analysis analysis = host.snapshot();
            final FileId file = file(analysis);

            assertThatThrownBy(() -> analysis.inFile(
                    file, Cancellation.NONE, context -> context.query(broken, "key")))
                    .isInstanceOfSatisfying(QueryFailedException.class,
                            exception -> assertThat(exception.failedFrame().query()).isSameAs(broken));
        }
    }

    @Test
    @DisplayName("a loader failure is a query failure labelled ide.request and the action does not run")
    void labelsLoaderFailure() {
        final AtomicInteger calls = new AtomicInteger();
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features())
                .fileLoader((path, cancellation) -> {
                    throw new IllegalStateException("disk");
                })
                .build()) {
            host.apply(WorkspaceChange.builder().setOverlay(PATH, "a", List.of()).build());
            final FileId file = file(host.snapshot());
            host.apply(WorkspaceChange.builder().removeOverlay(PATH).build());

            assertThatThrownBy(() -> host.snapshot().inFile(
                    file, Cancellation.NONE, context -> calls.incrementAndGet()))
                    .isInstanceOfSatisfying(QueryFailedException.class, exception -> {
                        assertThat(exception.failedFrame().query()).isSameAs(FeatureOperations.REQUEST);
                        assertThat(exception).hasRootCauseMessage("disk");
                    });
            assertThat(calls).hasValue(0);
        }
    }

    @Test
    @DisplayName("a computing call or a change inside the action is rejected instead of blocking")
    void rejectsNesting() {
        try (AnalysisHost host = open("a")) {
            final Analysis analysis = host.snapshot();
            final FileId file = file(analysis);

            final String result = analysis.inFile(file, Cancellation.NONE, context -> {
                assertThatIllegalStateException().isThrownBy(() -> context.analysis().inFile(
                        file, Cancellation.NONE, FeatureContext::text));
                assertThatIllegalStateException().isThrownBy(() -> analysis.inFile(
                        file, Cancellation.NONE, FeatureContext::text));
                assertThatIllegalStateException().isThrownBy(() -> analysis.parse(file, Cancellation.NONE));
                assertThatIllegalStateException().isThrownBy(() -> host.apply(
                        WorkspaceChange.builder().setOverlay(PATH, "b", List.of()).build()));
                return "outer goes on with " + context.text().asString();
            });

            assertThat(result).isEqualTo("outer goes on with a");
            assertThat(host.openSnapshots()).isZero();
        }
        assertRequestFailure(
                context -> context.analysis().inFile(context.file(), Cancellation.NONE, FeatureContext::text),
                cause -> assertThat(cause).isInstanceOf(IllegalStateException.class));
    }

    @Test
    @DisplayName("a cancelled request ends the action with reason REQUESTED")
    void mapsRequestedCancellation() {
        try (AnalysisHost host = open("a"); CancellationSource source = CancellationSource.create()) {
            final Analysis analysis = host.snapshot();
            final FileId file = file(analysis);

            assertThatThrownBy(() -> analysis.inFile(file, source.token(), context -> {
                source.cancel();
                context.cancellation().checkCancelled();
                return "not cancelled";
            })).isInstanceOfSatisfying(QueryCancelledException.class,
                    exception -> assertThat(exception.reason()).isSameAs(CancelReason.REQUESTED));
        }
    }

    @Test
    @DisplayName("a workspace change ends a running action with reason NEW_REVISION and then goes through")
    void mapsRevisionCancellation() throws Exception {
        assertEndedFromOutside(CancelReason.NEW_REVISION, host -> host.apply(
                WorkspaceChange.builder().setOverlay(PATH, "b", List.of()).build()));
    }

    @Test
    @DisplayName("closing the host ends a running action with reason CLOSED")
    void mapsClosing() throws Exception {
        assertEndedFromOutside(CancelReason.CLOSED, AnalysisHost::close);
    }

    @Test
    @DisplayName("an old handle and a closed host do not run the action")
    void rejectsEndedRevisions() {
        final AtomicInteger calls = new AtomicInteger();
        try (AnalysisHost host = open("a")) {
            final Analysis old = host.snapshot();
            final FileId file = file(old);
            host.apply(WorkspaceChange.builder().setOverlay(PATH, "b", List.of()).build());

            assertThatThrownBy(() -> old.inFile(file, Cancellation.NONE, context -> calls.incrementAndGet()))
                    .isInstanceOfSatisfying(QueryCancelledException.class,
                            exception -> assertThat(exception.reason()).isSameAs(CancelReason.NEW_REVISION));

            final Analysis current = host.snapshot();
            host.close();
            assertThatThrownBy(() -> current.inFile(file, Cancellation.NONE, context -> calls.incrementAndGet()))
                    .isInstanceOfSatisfying(QueryCancelledException.class,
                            exception -> assertThat(exception.reason()).isSameAs(CancelReason.CLOSED));
            assertThat(calls).hasValue(0);
        }
    }

    @Test
    @DisplayName("two actions run at the same time on one analysis, and another one after them")
    void runsRepeatedAndParallelActions() throws Exception {
        final CountDownLatch bothInside = new CountDownLatch(2);
        try (AnalysisHost host = open("a b");
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Analysis analysis = host.snapshot();
            final FileId file = file(analysis);
            final Function<FeatureContext, String> action = context -> {
                bothInside.countDown();
                try {
                    if (!bothInside.await(30, TimeUnit.SECONDS)) {
                        throw new AssertionError("the other action did not start within 30 seconds");
                    }
                } catch (final InterruptedException exception) {
                    throw new AssertionError(exception);
                }
                return context.text().asString();
            };
            final Future<String> first = executor.submit(() -> analysis.inFile(file, Cancellation.NONE, action));
            final Future<String> second = executor.submit(() -> analysis.inFile(file, Cancellation.NONE, action));

            assertThat(first.get(60, TimeUnit.SECONDS)).isEqualTo("a b");
            assertThat(second.get(60, TimeUnit.SECONDS)).isEqualTo("a b");
            assertThat(analysis.<String>inFile(file, Cancellation.NONE, action)).isEqualTo("a b");
            assertThat(host.openSnapshots()).isZero();
        }
    }

    @Test
    @DisplayName("null arguments and unknown files are rejected before the action runs")
    void rejectsInvalidArguments() {
        try (AnalysisHost host = open("a")) {
            final Analysis analysis = host.snapshot();
            final FileId file = file(analysis);

            assertThatNullPointerException().isThrownBy(() ->
                    analysis.inFile(null, Cancellation.NONE, FeatureContext::text)).withMessage("file");
            assertThatNullPointerException().isThrownBy(() ->
                    analysis.inFile(file, null, FeatureContext::text)).withMessage("cancellation");
            assertThatNullPointerException().isThrownBy(() ->
                    analysis.inFile(file, Cancellation.NONE, null)).withMessage("action");
            assertThatIllegalArgumentException().isThrownBy(() ->
                    analysis.inFile(new FileId(4_711), Cancellation.NONE, FeatureContext::text));
        }
    }

    @Test
    @DisplayName("a null result is returned as null")
    void returnsNullResult() {
        final AtomicInteger calls = new AtomicInteger();
        try (AnalysisHost host = open("a")) {
            final Analysis analysis = host.snapshot();

            assertThat(analysis.<String>inFile(file(analysis), Cancellation.NONE, context -> {
                calls.incrementAndGet();
                return null;
            })).isNull();
            assertThat(calls).hasValue(1);
        }
    }

    @Test
    @DisplayName("the action runs for an empty file, but not for a file without text")
    void distinguishesEmptyAndMissingText() {
        final AtomicInteger calls = new AtomicInteger();
        final Function<FeatureContext, Integer> action = context -> {
            calls.incrementAndGet();
            return context.text().length();
        };
        try (AnalysisHost host = open("")) {
            final FileId file = file(host.snapshot());
            assertThat(host.snapshot().<Integer>inFile(file, Cancellation.NONE, action)).isZero();
            assertThat(calls).hasValue(1);

            host.apply(WorkspaceChange.builder().removeOverlay(PATH).build());
            assertThat(host.snapshot().<Integer>inFile(file, Cancellation.NONE, action)).isNull();
            assertThat(calls).hasValue(1);
        }
    }

    @Test
    @DisplayName("the action runs for text at the document limit, but not for one unit more")
    void respectsDocumentLimit() {
        final IdeLimits limits = IdeLimits.defaults().withMaxDocumentLength(3);
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).limits(limits).build()) {
            host.apply(WorkspaceChange.builder().setOverlay(PATH, "abc", List.of()).build());
            final FileId file = file(host.snapshot());
            assertThat(host.snapshot().limits()).isSameAs(limits);
            assertThat(host.snapshot().<IdeLimits>inFile(file, Cancellation.NONE, FeatureContext::limits))
                    .isSameAs(limits);

            host.apply(WorkspaceChange.builder().setOverlay(PATH, "abcd", List.of()).build());
            assertThat(host.snapshot().<IdeLimits>inFile(file, Cancellation.NONE, FeatureContext::limits)).isNull();
        }
    }

    /**
     * Opens one overlay at {@link #PATH} in a new host with default limits.
     *
     * @param text the overlay text
     * @return the caller-owned host
     */
    @NotNull
    private static AnalysisHost open(@NotNull final String text) {
        final AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).build();
        host.apply(WorkspaceChange.builder().setOverlay(PATH, text, List.of()).build());
        return host;
    }

    /**
     * Returns the id assigned to {@link #PATH}.
     *
     * @param analysis an analysis that knows the path
     * @return the host-local file id
     */
    @NotNull
    private static FileId file(@NotNull final Analysis analysis) {
        return Objects.requireNonNull(analysis.fileId(PATH));
    }

    /**
     * Requires one action to fail with the request frame.
     *
     * @param action the failing action
     * @param cause the check of the failure's cause
     */
    private static void assertRequestFailure(@NotNull final Function<FeatureContext, Object> action,
                                             @NotNull final Consumer<Throwable> cause) {
        try (AnalysisHost host = open("a")) {
            final Analysis analysis = host.snapshot();
            final FileId file = file(analysis);

            assertThatThrownBy(() -> analysis.inFile(file, Cancellation.NONE, action))
                    .isInstanceOfSatisfying(QueryFailedException.class, exception -> {
                        assertThat(exception.failedFrame().query()).isSameAs(FeatureOperations.REQUEST);
                        assertThat(exception.failedFrame().description())
                                .isEqualTo("ide.request of mem:///action.tiny");
                        cause.accept(exception.getCause());
                    });
            assertThat(host.openSnapshots()).isZero();
        }
    }

    /**
     * Requires an action that polls its context to end when another thread changes or closes the host.
     *
     * @param reason the expected cancellation reason
     * @param interruption the call of the other thread; it has to return once the action has ended
     * @throws Exception if waiting is interrupted or times out
     */
    private static void assertEndedFromOutside(@NotNull final CancelReason reason,
                                               @NotNull final Consumer<AnalysisHost> interruption) throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        try (AnalysisHost host = open("a");
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Analysis analysis = host.snapshot();
            final FileId file = file(analysis);
            final Future<String> reader = executor.submit(() ->
                    analysis.inFile(file, Cancellation.NONE, context -> {
                        entered.countDown();
                        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
                        while (System.nanoTime() < deadline) {
                            context.cancellation().checkCancelled();
                            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
                        }
                        throw new AssertionError("cancellation was not observed within 30 seconds");
                    }));
            assertThat(entered.await(30, TimeUnit.SECONDS)).as("the action started").isTrue();
            final Future<?> other = executor.submit(() -> interruption.accept(host));

            assertThatThrownBy(() -> reader.get(60, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .cause()
                    .isInstanceOfSatisfying(QueryCancelledException.class,
                            exception -> assertThat(exception.reason()).isSameAs(reason));
            other.get(60, TimeUnit.SECONDS);
        }
    }
}
