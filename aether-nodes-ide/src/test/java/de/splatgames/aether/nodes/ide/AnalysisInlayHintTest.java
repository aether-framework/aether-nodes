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
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.ide.hints.InlayHintProvider;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BiFunction;
import java.util.function.Consumer;

import static de.splatgames.aether.nodes.ide.CodeActionFixture.MAIN;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.file;
import static de.splatgames.aether.nodes.ide.CodeActionFixture.set;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies inlay hints and their tooltips: ranges, order, bound, failures and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class AnalysisInlayHintTest {

    @Test
    @DisplayName("hints exactly at both ends of the range belong to it, those one beyond do not")
    void range() {
        final AtomicReference<TextRange> asked = new AtomicReference<>();
        try (AnalysisHost host = open((context, range) -> {
            asked.set(range);
            return List.of(at(0), at(1), at(2), at(3), at(4), at(5));
        }, "abcde")) {
            assertThat(offsets(hints(host, TextRange.of(2, 4)))).containsExactly(2, 3, 4);
            assertThat(asked).hasValue(TextRange.of(2, 4));
            assertThat(offsets(hints(host, TextRange.of(3, 3)))).containsExactly(3);
            assertThat(asked).hasValue(TextRange.of(3, 3));
            assertThat(offsets(hints(host, TextRange.of(5, 5)))).as("the end of the text").containsExactly(5);
            assertThat(offsets(hints(host, null))).containsExactly(0, 1, 2, 3, 4, 5);
            assertThat(asked).as("the whole text").hasValue(TextRange.of(0, 5));
        }
        try (AnalysisHost host = open((context, range) -> List.of(at(range.end())), "")) {
            assertThat(offsets(hints(host, null))).as("an empty file").containsExactly(0);
        }
    }

    @Test
    @DisplayName("a hint inside a line break or an emoji moves in front of it and counts for the range that ends there")
    void movesHintsOutOfPairs() {
        final AtomicReference<TextRange> asked = new AtomicReference<>();
        for (final String text : List.of("ab\r\nc", "ab\uD83D\uDE00c")) {
            final InlayHint inside = InlayHint.parameter(3, "p").withTooltip(Markup.plaintext("t")).withData("d");
            final InlayHint moved = InlayHint.parameter(2, "p").withTooltip(Markup.plaintext("t")).withData("d");
            try (AnalysisHost host = open((context, range) -> {
                asked.set(range);
                return List.of(at(4), inside, moved, at(2));
            }, text)) {
                assertThat(hints(host, null)).containsExactly(moved, at(2), at(4));
                assertThat(hints(host, TextRange.of(0, 2))).containsExactly(moved, at(2));
                assertThat(asked).as("a provider that obeys the range sees the place").hasValue(TextRange.of(0, 3));
                assertThat(hints(host, TextRange.of(4, 5))).containsExactly(at(4));
                assertThat(asked).hasValue(TextRange.of(4, 5));
            }
        }
        try (AnalysisHost host = open((context, range) -> List.of(at(1), at(2), at(3), at(4)), "\r\r\n\n")) {
            assertThat(offsets(hints(host, null))).as("only CR LF belongs together").containsExactly(1, 3, 4);
        }
    }

    @Test
    @DisplayName("hints are sorted, keep the provider's order at one offset, and equal ones count once")
    void order() {
        final InlayHint first = InlayHint.type(2, ": b");
        final InlayHint second = InlayHint.type(2, ": a");
        try (AnalysisHost host = open((context, range) ->
                List.of(at(4), first, at(0), second, InlayHint.type(2, ": b"), at(4), second), "abcde")) {
            final List<InlayHint> hints = hints(host, null);

            assertThat(hints).containsExactly(at(0), first, second, at(4));
            assertThatThrownBy(() -> hints.add(at(0))).isInstanceOf(UnsupportedOperationException.class);
        }
    }

    @Test
    @DisplayName("10,000 hints stay, of 10,001 the last one is missing, and hints outside of the range do not count")
    void bound() {
        final AtomicInteger count = new AtomicInteger(10_000);
        final InlayHintProvider descending = (context, range) -> {
            final List<InlayHint> hints = new ArrayList<>();
            for (int offset = count.get() - 1; offset >= 0; offset--) {
                hints.add(at(offset));
                hints.add(at(offset));
            }
            return hints;
        };
        try (AnalysisHost host = open(descending, "a".repeat(20_000))) {
            assertThat(hints(host, null)).hasSize(10_000).startsWith(at(0)).endsWith(at(9_999));
            count.set(10_001);
            assertThat(hints(host, null)).hasSize(10_000).startsWith(at(0)).endsWith(at(9_999));
            count.set(20_000);
            assertThat(hints(host, TextRange.of(19_998, 20_000))).containsExactly(at(19_998), at(19_999));
            assertThat(hints(host, TextRange.of(5_000, 14_999))).hasSize(10_000)
                    .startsWith(at(5_000)).endsWith(at(14_999));
        }
    }

    @Test
    @DisplayName("a host can choose a smaller bound")
    void obeysLimit() {
        final InlayHintProvider provider = (context, range) -> List.of(at(2), at(0), at(1));
        final LanguageFeatures features = LanguageFeatures.builder("tiny").syntax(HostTestLanguage.SYNTAX)
                .inlayHints(provider).build();
        try (AnalysisHost host = AnalysisHost.builder(features)
                .limits(IdeLimits.defaults().withMaxInlayHints(2)).build()) {
            host.apply(WorkspaceChange.builder().setOverlay(MAIN, "abc", List.of()).build());
            assertThat(hints(host, null)).containsExactly(at(0), at(1));
        }
    }

    @Test
    @DisplayName("a missing list, a missing hint and a hint behind the text fail with the frame, inside and outside")
    void contract() {
        assertFails((context, range) -> null, "inlay hint provider result");
        assertFails((context, range) -> Collections.singletonList(null), "inlay hint");
        assertFails((context, range) -> List.of(at(6)), "inlay hint at 6 lies beyond text length 5");
        assertFails((context, range) -> {
            throw new IllegalStateException("boom");
        }, "boom");
        assertFails((context, range) -> {
            throw CancelledException.shared();
        }, "operation cancelled");
    }

    @Test
    @DisplayName("a range answers like the whole file cut to it, in 1,000 texts and ranges")
    void answersLikeTheWholeFile() {
        final Random random = new Random(20_261_223L);
        final List<String> pieces = List.of("a", "bc", " ", "+", "\r\n", "\n", "\uD83D\uDE00", "word");
        try (AnalysisHost host = AnalysisHost.builder(features(new WordEnds())).build()) {
            for (int round = 0; round < 1_000; round++) {
                final StringBuilder text = new StringBuilder();
                for (int piece = random.nextInt(30); piece > 0; piece--) {
                    text.append(pieces.get(random.nextInt(pieces.size())));
                }
                set(host, MAIN, text.toString());
                final int one = random.nextInt(text.length() + 1);
                final int other = random.nextInt(text.length() + 1);
                final TextRange range = TextRange.of(Math.min(one, other), Math.max(one, other));

                assertThat(hints(host, range)).as("round %d, %s of %s", round, range, text)
                        .isEqualTo(hints(host, null).stream()
                                .filter(hint -> range.start() <= hint.offset() && hint.offset() <= range.end())
                                .toList());
            }
        }
    }

    @Test
    @DisplayName("without a provider there are no hints and no tooltip, and the arguments are still checked")
    void answersWithoutProvider() {
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).build()) {
            set(host, MAIN, "ab");
            assertThat(host.features().supports(LanguageFeatures.Feature.INLAY_HINTS)).isFalse();
            assertThat(hints(host, null)).isEmpty();
            assertThat(resolve(host, "d")).isNull();
            assertThatIllegalArgumentException().isThrownBy(() -> hints(host, TextRange.of(0, 3)))
                    .withMessage("inlay hint range ends beyond text length: 3 > 2");
        }
    }

    @Test
    @DisplayName("a file without text or above the document limit has no hints and no provider call")
    void ignoresUnusableTexts() {
        final AtomicInteger calls = new AtomicInteger();
        final InlayHintProvider provider = provider((context, range) -> {
            calls.incrementAndGet();
            return List.of(at(0));
        }, (context, data) -> {
            calls.incrementAndGet();
            return Markup.plaintext(data);
        });
        try (AnalysisHost host = AnalysisHost.builder(features(provider))
                .limits(IdeLimits.defaults().withMaxDocumentLength(3)).build()) {
            set(host, MAIN, "abcd");
            assertThat(hints(host, null)).isEmpty();
            assertThat(resolve(host, "d")).isNull();
            host.apply(WorkspaceChange.builder().removeOverlay(MAIN).build());
            assertThat(hints(host, null)).isEmpty();
            assertThat(resolve(host, "d")).isNull();
            assertThat(calls).hasValue(0);
            set(host, MAIN, "abc");
            assertThat(hints(host, null)).containsExactly(at(0));
            assertThat(resolve(host, "d")).isEqualTo(Markup.plaintext("d"));
            assertThat(calls).hasValue(2);
        }
    }

    @Test
    @DisplayName("a tooltip gets the data unchanged and the current text, and a provider without one gives none")
    void resolves() {
        final InlayHintProvider lazy = provider((context, range) -> List.of(),
                (context, data) -> data.isEmpty() ? null : Markup.markdown(data + context.text().length()));
        try (AnalysisHost host = open(lazy, "abc")) {
            assertThat(resolve(host, "\u0000\uD83D\n\"")).isEqualTo(Markup.markdown("\u0000\uD83D\n\"3"));
            assertThat(resolve(host, "")).isNull();
            assertThat(resolve(host, "d".repeat(4_096))).isNotNull();
            assertThatIllegalArgumentException().isThrownBy(() -> resolve(host, "d".repeat(4_097)))
                    .withMessage("the data of an inlay hint has 4097 units, more than 4096");
        }
        try (AnalysisHost host = open((context, range) -> List.of(at(0)), "abc")) {
            assertThat(resolve(host, "d")).isNull();
        }
        try (AnalysisHost host = open(provider((context, range) -> List.of(), (context, data) -> {
            throw new IllegalStateException("boom");
        }), "abc")) {
            assertFailure(() -> resolve(host, "d"), "ide.inlayHintResolve of mem:///main.tiny", "boom");
        }
    }

    @Test
    @DisplayName("null arguments, unknown files and a range beyond the text are rejected before the provider runs")
    void rejectsInvalidRequests() {
        final AtomicInteger calls = new AtomicInteger();
        try (AnalysisHost host = open((context, range) -> {
            calls.incrementAndGet();
            return List.of();
        }, "ab")) {
            final Analysis analysis = host.snapshot();
            final FileId file = file(analysis, MAIN);
            final FileId unknown = new FileId(99);

            assertThatNullPointerException().isThrownBy(() -> analysis.inlayHints(null, null, Cancellation.NONE))
                    .withMessage("file");
            assertThatNullPointerException().isThrownBy(() -> analysis.inlayHints(file, null, null))
                    .withMessage("cancellation");
            assertThatNullPointerException().isThrownBy(
                    () -> analysis.resolveInlayHint(null, "d", Cancellation.NONE)).withMessage("file");
            assertThatNullPointerException().isThrownBy(
                    () -> analysis.resolveInlayHint(file, null, Cancellation.NONE)).withMessage("data");
            assertThatNullPointerException().isThrownBy(() -> analysis.resolveInlayHint(file, "d", null))
                    .withMessage("cancellation");
            assertThatIllegalArgumentException().isThrownBy(
                    () -> analysis.inlayHints(unknown, null, Cancellation.NONE));
            assertThatIllegalArgumentException().isThrownBy(
                    () -> analysis.resolveInlayHint(unknown, "d", Cancellation.NONE));
            assertThatIllegalArgumentException().isThrownBy(() -> hints(host, TextRange.of(1, 3)))
                    .withMessage("inlay hint range ends beyond text length: 3 > 2");
            assertThat(calls).hasValue(0);
        }
    }

    @Test
    @DisplayName("the context is dead after both calls, and neither may start a computation")
    void confinesContext() {
        final List<FeatureContext> contexts = new ArrayList<>();
        final InlayHintProvider nested = provider((context, range) -> {
            contexts.add(context);
            assertThatIllegalStateException().isThrownBy(
                    () -> context.analysis().inlayHints(context.file(), null, Cancellation.NONE));
            return List.of(at(0));
        }, (context, data) -> {
            contexts.add(context);
            assertThatIllegalStateException().isThrownBy(
                    () -> context.analysis().resolveInlayHint(context.file(), data, Cancellation.NONE));
            return Markup.plaintext(data);
        });
        try (AnalysisHost host = open(nested, "ab")) {
            assertThat(hints(host, null)).containsExactly(at(0));
            assertThat(resolve(host, "d")).isEqualTo(Markup.plaintext("d"));

            assertThat(contexts).hasSize(2);
            for (final FeatureContext context : contexts) {
                assertThatIllegalStateException().isThrownBy(context::text);
            }
            assertThat(host.openSnapshots()).isZero();
        }
    }

    @Test
    @DisplayName("a cancelled request, a change and the end of the host end hints and tooltip with their reason")
    void cancellation() throws Exception {
        for (final boolean inHints : new boolean[] {true, false}) {
            try (CancellationSource source = CancellationSource.create()) {
                assertEnded(inHints, CancelReason.REQUESTED, source, host -> source.cancel());
            }
            assertEnded(inHints, CancelReason.NEW_REVISION, null, host -> set(host, MAIN, "b"));
            assertEnded(inHints, CancelReason.CLOSED, null, AnalysisHost::close);
        }
    }

    @Test
    @DisplayName("two requests run at the same time on one analysis")
    void runsInParallel() throws Exception {
        final CountDownLatch bothInside = new CountDownLatch(2);
        try (AnalysisHost host = open((context, range) -> {
            bothInside.countDown();
            try {
                assertThat(bothInside.await(30, TimeUnit.SECONDS)).as("both providers run").isTrue();
            } catch (final InterruptedException exception) {
                throw new AssertionError(exception);
            }
            return List.of(at(0), at(1), at(2));
        }, "ab"); ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<List<InlayHint>> first = executor.submit(() -> hints(host, TextRange.of(0, 1)));
            final Future<List<InlayHint>> second = executor.submit(() -> hints(host, TextRange.of(1, 2)));

            assertThat(offsets(first.get(50, TimeUnit.SECONDS))).containsExactly(0, 1);
            assertThat(offsets(second.get(50, TimeUnit.SECONDS))).containsExactly(1, 2);
        }
    }

    /**
     * Requires a provider to fail for the whole file and for a range without its hint, and the next request to work.
     *
     * @param hints the hints of the broken provider
     * @param message the message of the cause
     */
    private static void assertFails(@NotNull final BiFunction<FeatureContext, TextRange, List<InlayHint>> hints,
                                    @NotNull final String message) {
        final AtomicInteger calls = new AtomicInteger();
        try (AnalysisHost host = open((context, range) ->
                calls.incrementAndGet() <= 2 ? hints.apply(context, range) : List.of(at(1)), "abcde")) {
            assertFailure(() -> hints(host, null), "ide.inlayHint of mem:///main.tiny", message);
            assertFailure(() -> hints(host, TextRange.of(0, 1)), "ide.inlayHint of mem:///main.tiny", message);
            assertThat(hints(host, null)).containsExactly(at(1));
            assertThat(host.openSnapshots()).isZero();
        }
    }

    /**
     * Requires a request to fail with one frame and cause.
     *
     * @param request the failing request
     * @param frame the description of the failed frame
     * @param message the message of the cause
     */
    private static void assertFailure(@NotNull final Runnable request, @NotNull final String frame,
                                      @NotNull final String message) {
        assertThatThrownBy(request::run).isInstanceOfSatisfying(QueryFailedException.class, failure -> {
            assertThat(failure.failedFrame().description()).isEqualTo(frame);
            assertThat(failure.getCause()).hasMessage(message);
        });
    }

    /**
     * Requires a provider that polls its context to end when another thread interferes.
     *
     * @param inHints whether the hints wait, otherwise the tooltip does
     * @param reason the expected cancellation reason
     * @param source the cancellation of the request, or {@code null} for none
     * @param interruption the call of the other thread; it has to return once the provider has ended
     * @throws Exception if waiting is interrupted or times out
     */
    private static void assertEnded(final boolean inHints, @NotNull final CancelReason reason,
                                    @Nullable final CancellationSource source,
                                    @NotNull final Consumer<AnalysisHost> interruption) throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final Consumer<FeatureContext> waiting = context -> {
            entered.countDown();
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            while (System.nanoTime() < deadline) {
                context.cancellation().checkCancelled();
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
            }
            throw new AssertionError("cancellation was not observed within 20 seconds");
        };
        final InlayHintProvider provider = provider((context, range) -> {
            waiting.accept(context);
            return List.of();
        }, (context, data) -> {
            waiting.accept(context);
            return null;
        });
        try (AnalysisHost host = open(provider, "ab");
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Analysis analysis = host.snapshot();
            final FileId file = file(analysis, MAIN);
            final Cancellation cancellation = source == null ? Cancellation.NONE : source.token();
            final Future<?> reader = executor.submit(() -> inHints
                    ? analysis.inlayHints(file, null, cancellation)
                    : analysis.resolveInlayHint(file, "d", cancellation));
            assertThat(entered.await(20, TimeUnit.SECONDS)).as("the provider started").isTrue();
            final Future<?> other = executor.submit(() -> interruption.accept(host));

            assertThatThrownBy(() -> reader.get(30, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .cause()
                    .isInstanceOfSatisfying(QueryCancelledException.class,
                            exception -> assertThat(exception.reason()).isSameAs(reason));
            other.get(30, TimeUnit.SECONDS);
        }
    }

    /**
     * Creates a provider from its two methods.
     *
     * @param hints computes the hints
     * @param tooltip computes the tooltip
     * @return the provider
     */
    @NotNull
    private static InlayHintProvider provider(
            @NotNull final BiFunction<FeatureContext, TextRange, List<InlayHint>> hints,
            @NotNull final BiFunction<FeatureContext, String, Markup> tooltip) {
        return new InlayHintProvider() {
            @NotNull
            @Override
            public List<InlayHint> hints(@NotNull final FeatureContext context, @NotNull final TextRange range) {
                return hints.apply(context, range);
            }

            @Nullable
            @Override
            public Markup resolve(@NotNull final FeatureContext context, @NotNull final String data) {
                return tooltip.apply(context, data);
            }
        };
    }

    /**
     * Creates features with one inlay hint provider.
     *
     * @param provider the provider
     * @return the features
     */
    @NotNull
    private static LanguageFeatures features(@NotNull final InlayHintProvider provider) {
        return LanguageFeatures.builder("tiny").syntax(HostTestLanguage.SYNTAX).inlayHints(provider).build();
    }

    /**
     * Opens a host whose main file has a text.
     *
     * @param provider the inlay hint provider
     * @param text the text of the main file
     * @return the caller-owned host
     */
    @NotNull
    private static AnalysisHost open(@NotNull final InlayHintProvider provider, @NotNull final String text) {
        final AnalysisHost host = AnalysisHost.builder(features(provider)).build();
        set(host, MAIN, text);
        return host;
    }

    /**
     * Asks for the hints of the main file.
     *
     * @param host the host to ask
     * @param range the range, or {@code null} for the whole file
     * @return the hints
     */
    @NotNull
    private static List<InlayHint> hints(@NotNull final AnalysisHost host, @Nullable final TextRange range) {
        final Analysis analysis = host.snapshot();
        return analysis.inlayHints(file(analysis, MAIN), range, Cancellation.NONE);
    }

    /**
     * Asks for the tooltip of a hint of the main file.
     *
     * @param host the host to ask
     * @param data the data of the hint
     * @return the tooltip
     */
    @Nullable
    private static Markup resolve(@NotNull final AnalysisHost host, @NotNull final String data) {
        final Analysis analysis = host.snapshot();
        return analysis.resolveInlayHint(file(analysis, MAIN), data, Cancellation.NONE);
    }

    /**
     * Creates a plain hint.
     *
     * @param offset its offset
     * @return the hint
     */
    @NotNull
    private static InlayHint at(final int offset) {
        return InlayHint.of(offset, "x");
    }

    /**
     * Reads the offsets of an answer.
     *
     * @param hints the answer
     * @return the offsets in the same order
     */
    @NotNull
    private static List<Integer> offsets(@NotNull final List<InlayHint> hints) {
        return hints.stream().map(InlayHint::offset).toList();
    }

    /**
     * Offers a hint at both ends of every word near the range, in descending order and with some more around it.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class WordEnds implements InlayHintProvider {

        /**
         * Walks the characters from two behind the range to two in front of it.
         *
         * @param context the active request context
         * @param range the asked range
         * @return the hints
         */
        @NotNull
        @Override
        public List<InlayHint> hints(@NotNull final FeatureContext context, @NotNull final TextRange range) {
            final String text = context.text().asString();
            final List<InlayHint> hints = new ArrayList<>();
            for (int offset = Math.min(text.length(), range.end() + 2); offset >= Math.max(0, range.start() - 2);
                    offset--) {
                final boolean before = offset > 0 && Character.isLetter(text.charAt(offset - 1));
                final boolean after = offset < text.length() && Character.isLetter(text.charAt(offset));
                if (before && !after) {
                    hints.add(InlayHint.type(offset, "end"));
                    hints.add(InlayHint.type(offset, "also"));
                }
                if (after && !before) {
                    hints.add(InlayHint.parameter(offset, "start"));
                }
            }
            return hints;
        }
    }
}
