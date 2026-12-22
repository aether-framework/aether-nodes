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
import de.splatgames.aether.nodes.ide.highlight.HighlightFilter;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightProvider;
import de.splatgames.aether.nodes.ide.highlight.HighlightSink;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.ide.highlight.TokenClassifier;
import de.splatgames.aether.nodes.ide.internal.FeatureOperations;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies syntactic and semantic highlighting through the snapshot protocol.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class AnalysisHighlightsTest {

    @Test
    @DisplayName("classifies tokens, ordinary trivia and EOF-owned comments")
    void classifiesTokensAndTrivia() {
        try (AnalysisHost host = StructureTestLanguage.host(features(classifier()))) {
            final VfsPath path = VfsPath.of("mem:///p.st");
            final FileId file = StructureTestLanguage.open(host, path, StructureTestLanguage.TEXT);

            assertThat(host.snapshot().highlights(file, null, Cancellation.NONE)).containsExactly(
                    token(0, 1, HighlightKind.VARIABLE),
                    token(2, 3, HighlightKind.OPERATOR),
                    token(4, 8, HighlightKind.COMMENT),
                    token(11, 12, HighlightKind.VARIABLE),
                    token(13, 14, HighlightKind.OPERATOR),
                    token(17, 18, HighlightKind.OPERATOR),
                    token(19, 20, HighlightKind.OPERATOR),
                    token(21, 31, HighlightKind.COMMENT),
                    token(32, 38, HighlightKind.COMMENT));
        }
    }

    @Test
    @DisplayName("filters range requests without clipping intersecting tokens")
    void filtersRangeRequests() {
        try (AnalysisHost host = StructureTestLanguage.host(features(classifier()))) {
            final VfsPath path = VfsPath.of("mem:///range.st");
            final FileId file = StructureTestLanguage.open(host, path, StructureTestLanguage.TEXT);
            final Analysis analysis = host.snapshot();

            assertThat(analysis.highlights(file, TextRange.of(3, 12), Cancellation.NONE)).containsExactly(
                    token(4, 8, HighlightKind.COMMENT), token(11, 12, HighlightKind.VARIABLE));
            assertThat(analysis.highlights(file, TextRange.of(5, 12), Cancellation.NONE)).containsExactly(
                    token(4, 8, HighlightKind.COMMENT), token(11, 12, HighlightKind.VARIABLE));
            assertThat(analysis.highlights(file, TextRange.of(39, 39), Cancellation.NONE)).isEmpty();
            assertThat(analysis.highlights(file, TextRange.of(5, 5), Cancellation.NONE)).isEmpty();
            assertThatIllegalArgumentException().isThrownBy(() ->
                    analysis.highlights(file, TextRange.of(0, 40), Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("filters range results from complete highlights for seeded syntax and semantic tokens")
    void filtersRangeResultsFromCompleteHighlights() {
        final AtomicReference<List<TextRange>> semanticRanges = new AtomicReference<>(List.of());
        final LanguageFeatures features = rangePropertyFeatures(semanticRanges);
        final SplittableRandom random = new SplittableRandom(0xC01A7E5L);
        final VfsPath path = VfsPath.of("mem:///range-property.st");
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(host, path, "a");
            for (int sample = 0; sample < 500; sample++) {
                final String text = randomText(random);
                semanticRanges.set(randomSemanticRanges(random, text.length()));
                host.apply(WorkspaceChange.builder().setOverlay(path, text, List.of()).build());
                final Analysis analysis = host.snapshot();
                final TextRange request = randomRange(random, text.length());
                final List<HighlightToken> complete = analysis.highlights(file, null, Cancellation.NONE);

                assertThat(analysis.highlights(file, request, Cancellation.NONE))
                        .as("sample %s for %s in %s", sample, request, text)
                        .containsExactlyElementsOf(intersecting(complete, request));
            }
        }
    }

    @Test
    @DisplayName("normalizes semantic tokens over the syntactic layer")
    void normalizesSemanticTokens() {
        final LanguageFeatures features = LanguageFeatures.builder("structure")
                .syntax(StructureTestLanguage.SYNTAX)
                .highlighting(classifier())
                .semanticHighlighting((context, range, sink) ->
                        sink.token(2, 8, HighlightKind.PARAMETER, 0))
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///semantic.st");
            final FileId file = StructureTestLanguage.open(host, path, "abcdefghij");

            assertThat(host.snapshot().highlights(file, null, Cancellation.NONE)).containsExactly(
                    token(0, 2, HighlightKind.VARIABLE),
                    token(2, 8, HighlightKind.PARAMETER),
                    token(8, 10, HighlightKind.VARIABLE));
        }
    }

    @Test
    @DisplayName("preserves syntactic winners around an intersecting semantic range token")
    void preservesSyntacticWinnersAroundIntersectingSemanticRangeToken() {
        final LanguageFeatures features = LanguageFeatures.builder("structure")
                .syntax(StructureTestLanguage.SYNTAX)
                .highlighting(classifier())
                .semanticHighlighting((context, range, sink) ->
                        sink.token(0, 4, HighlightKind.TYPE, 0))
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///semantic-range.st");
            final FileId file = StructureTestLanguage.open(host, path, "a bc");
            final Analysis analysis = host.snapshot();

            assertThat(analysis.highlights(file, null, Cancellation.NONE)).containsExactly(
                    token(0, 1, HighlightKind.VARIABLE),
                    token(1, 2, HighlightKind.TYPE),
                    token(2, 4, HighlightKind.VARIABLE));
            assertThat(analysis.highlights(file, TextRange.of(1, 2), Cancellation.NONE)).containsExactly(
                    token(1, 2, HighlightKind.TYPE));
        }
    }

    @Test
    @DisplayName("does not invoke either highlighting layer for an empty range")
    void skipsEmptyRanges() {
        final AtomicInteger calls = new AtomicInteger();
        final TokenClassifier counting = (final var kind) -> {
            calls.incrementAndGet();
            return HighlightKind.VARIABLE;
        };
        final LanguageFeatures features = LanguageFeatures.builder("structure")
                .syntax(StructureTestLanguage.SYNTAX)
                .highlighting(counting)
                .semanticHighlighting((context, range, sink) -> calls.incrementAndGet())
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///empty-range.st");
            final FileId file = StructureTestLanguage.open(host, path, "a");

            assertThat(host.snapshot().highlights(file, TextRange.of(0, 0), Cancellation.NONE)).isEmpty();
            assertThat(calls).hasValue(0);
        }
    }

    @Test
    @DisplayName("turns sink and classifier contract violations into labelled query failures")
    void wrapsContractViolations() {
        final HighlightKind custom = HighlightKind.custom("domain", HighlightKind.TYPE);
        final LanguageFeatures beyondText = semantic((context, range, sink) ->
                sink.token(0, 2, HighlightKind.TYPE, 0));
        final LanguageFeatures reversed = semantic((context, range, sink) ->
                sink.token(1, 0, HighlightKind.TYPE, 0));
        final LanguageFeatures negative = semantic((context, range, sink) ->
                sink.token(-1, 0, HighlightKind.TYPE, 0));
        final LanguageFeatures invalidModifier = semantic((context, range, sink) ->
                sink.token(0, 1, HighlightKind.TYPE, 1 << 10));
        final LanguageFeatures unregisteredKind = semantic((context, range, sink) ->
                sink.token(0, 1, custom, 0));
        final LanguageFeatures invalidClassifier = LanguageFeatures.builder("structure")
                .syntax(StructureTestLanguage.SYNTAX)
                .highlighting(kind -> custom)
                .build();

        assertHighlightFailure(beyondText, IllegalArgumentException.class);
        assertHighlightFailure(reversed, IllegalArgumentException.class);
        assertHighlightFailure(negative, IllegalArgumentException.class);
        assertHighlightFailure(invalidModifier, IllegalArgumentException.class);
        assertHighlightFailure(unregisteredKind, IllegalArgumentException.class);
        assertHighlightFailure(invalidClassifier, IllegalStateException.class);
    }

    @Test
    @DisplayName("accepts and drops an empty semantic token")
    void dropsEmptySemanticToken() {
        final LanguageFeatures features = semantic((context, range, sink) ->
                sink.token(0, 0, HighlightKind.TYPE, 0));
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///empty-token.st");
            final FileId file = StructureTestLanguage.open(host, path, "a");

            assertThat(host.snapshot().highlights(file, null, Cancellation.NONE)).isEmpty();
        }
    }

    @Test
    @DisplayName("invalidates a retained sink after provider return")
    void invalidatesRetainedSink() {
        final AtomicReference<HighlightSink> captured = new AtomicReference<>();
        final LanguageFeatures features = LanguageFeatures.builder("structure")
                .syntax(StructureTestLanguage.SYNTAX)
                .semanticHighlighting((context, range, sink) -> captured.set(sink))
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///sink.st");
            final FileId file = StructureTestLanguage.open(host, path, "a");
            host.snapshot().highlights(file, null, Cancellation.NONE);

            assertThatIllegalStateException().isThrownBy(() -> Objects.requireNonNull(captured.get())
                    .token(0, 1, HighlightKind.TYPE, 0));
        }
    }

    @Test
    @DisplayName("distinguishes requested cancellation from a provider's stray cancellation")
    void mapsCancellationByActiveToken() {
        final LanguageFeatures stray = LanguageFeatures.builder("structure")
                .syntax(StructureTestLanguage.SYNTAX)
                .semanticHighlighting((context, range, sink) -> {
                    throw CancelledException.shared();
                })
                .build();
        assertHighlightFailure(stray, CancelledException.class);

        try (CancellationSource source = CancellationSource.create()) {
            final LanguageFeatures requested = LanguageFeatures.builder("structure")
                    .syntax(StructureTestLanguage.SYNTAX)
                    .semanticHighlighting((context, range, sink) -> {
                        source.cancel();
                        context.cancellation().checkCancelled();
                    })
                    .build();
            try (AnalysisHost host = StructureTestLanguage.host(requested)) {
                final VfsPath path = VfsPath.of("mem:///cancel.st");
                final FileId file = StructureTestLanguage.open(host, path, "a");

                assertThatThrownBy(() -> host.snapshot().highlights(file, null, source.token()))
                        .isInstanceOfSatisfying(QueryCancelledException.class,
                                exception -> assertThat(exception.reason()).isEqualTo(CancelReason.REQUESTED));
            }
        }
    }

    @Test
    @DisplayName("sink polling cancels a provider that emits without polling")
    void sinkPollsCancellation() {
        final AtomicBoolean armed = new AtomicBoolean();
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> armed.get() && polls.incrementAndGet() > 2;
        final LanguageFeatures features = semantic((context, range, sink) -> {
            armed.set(true);
            for (int index = 0; index < 3_000; index++) {
                sink.token(0, 1, HighlightKind.TYPE, 0);
            }
        });
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///sink-cancel.st");
            final FileId file = StructureTestLanguage.open(host, path, "a");

            assertThatThrownBy(() -> host.snapshot().highlights(file, null, cancellation))
                    .isInstanceOfSatisfying(QueryCancelledException.class,
                            exception -> assertThat(exception.reason()).isSameAs(CancelReason.REQUESTED));
            assertThat(polls).hasValueGreaterThan(2);
        }
    }

    @Test
    @DisplayName("maps revision cancellation observed directly by a request provider")
    void mapsRevisionCancellationOutsideQueryRoot() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final LanguageFeatures features = LanguageFeatures.builder("structure")
                .syntax(StructureTestLanguage.SYNTAX)
                .semanticHighlighting((context, range, sink) -> {
                    entered.countDown();
                    final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                    while (!context.cancellation().isCancelled() && System.nanoTime() < deadline) {
                        LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
                    }
                    if (!context.cancellation().isCancelled()) {
                        throw new AssertionError("revision cancellation was not observed within 2 seconds");
                    }
                    context.cancellation().checkCancelled();
                })
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features);
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final VfsPath path = VfsPath.of("mem:///revision-cancel.st");
            final FileId file = StructureTestLanguage.open(host, path, "a");
            final Analysis analysis = host.snapshot();
            final Future<?> reader = executor.submit(() ->
                    analysis.highlights(file, null, Cancellation.NONE));
            assertThat(entered.await(60, TimeUnit.SECONDS)).as("provider did not start").isTrue();
            final Future<?> writer = executor.submit(() -> host.apply(
                    WorkspaceChange.builder().setOverlay(path, "b", List.of()).build()));

            assertThat(failure(reader)).isInstanceOfSatisfying(QueryCancelledException.class,
                    exception -> assertThat(exception.reason()).isSameAs(CancelReason.NEW_REVISION));
            writer.get(60, TimeUnit.SECONDS);
            assertThat(host.openSnapshots()).isZero();
        }
    }

    @Test
    @DisplayName("rejects nested analysis computation from a provider without deadlocking")
    void rejectsNestedComputation() {
        final LanguageFeatures features = LanguageFeatures.builder("structure")
                .syntax(StructureTestLanguage.SYNTAX)
                .semanticHighlighting((context, range, sink) ->
                        context.analysis().parse(context.file(), Cancellation.NONE))
                .build();

        assertHighlightFailure(features, IllegalStateException.class);
    }

    @Test
    @DisplayName("a filtered range request equals the filtered whole result cut to the range")
    void filtersRangeAndWholeResultsAlike() {
        final AtomicReference<List<TextRange>> semanticRanges = new AtomicReference<>(List.of());
        final AtomicReference<List<TextRange>> hidden = new AtomicReference<>(List.of());
        final LanguageFeatures features = rangePropertyBuilder(semanticRanges)
                .highlighting(everyKindClassifier(), (context, range) -> hidden.get().stream()
                        .filter(candidate -> range == null || candidate.intersects(range))
                        .toList())
                .build();
        final SplittableRandom random = new SplittableRandom(0xF117E5L);
        final VfsPath path = VfsPath.of("mem:///filter-property.st");
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(host, path, "a");
            for (int sample = 0; sample < 1_000; sample++) {
                final String text = randomText(random);
                semanticRanges.set(randomSemanticRanges(random, text.length()));
                hidden.set(randomSemanticRanges(random, text.length()));
                host.apply(WorkspaceChange.builder().setOverlay(path, text, List.of()).build());
                final Analysis analysis = host.snapshot();
                final TextRange request = randomRange(random, text.length());
                final List<HighlightToken> complete = analysis.highlights(file, null, Cancellation.NONE);

                assertThat(analysis.highlights(file, request, Cancellation.NONE))
                        .as("sample %s for %s without %s in %s", sample, request, hidden.get(), text)
                        .containsExactlyElementsOf(intersecting(complete, request));
            }
        }
    }

    @Test
    @DisplayName("a filter removes exactly the classified tokens that share a character with a range")
    void removesExactlyTouchedTokens() {
        final AtomicReference<List<TextRange>> hidden = new AtomicReference<>(List.of());
        final LanguageFeatures filtered = LanguageFeatures.builder("structure").syntax(StructureTestLanguage.SYNTAX)
                .highlighting(everyKindClassifier(), (context, range) -> hidden.get())
                .build();
        final SplittableRandom random = new SplittableRandom(0x5C1DE5L);
        final VfsPath path = VfsPath.of("mem:///filter-oracle.st");
        try (AnalysisHost filteredHost = StructureTestLanguage.host(filtered);
             AnalysisHost plainHost = StructureTestLanguage.host(features(everyKindClassifier()))) {
            for (int sample = 0; sample < 300; sample++) {
                final String text = randomText(random);
                hidden.set(randomSemanticRanges(random, text.length()));
                final FileId filteredFile = StructureTestLanguage.open(filteredHost, path, text);
                final FileId plainFile = StructureTestLanguage.open(plainHost, path, text);
                final List<HighlightToken> expected = new ArrayList<>(
                        plainHost.snapshot().highlights(plainFile, null, Cancellation.NONE));
                expected.removeIf(token -> hidden.get().stream().anyMatch(
                        range -> token.start() < range.end() && token.end() > range.start()));

                assertThat(filteredHost.snapshot().highlights(filteredFile, null, Cancellation.NONE))
                        .as("sample %s without %s in %s", sample, hidden.get(), text)
                        .containsExactlyElementsOf(expected);
            }
        }
    }

    @Test
    @DisplayName("a filter skips whole tokens and comments, also at the end of the file, and nothing it only touches")
    void skipsWholePieces() {
        assertThat(filteredTokens(TextRange.of(35, 36), TextRange.of(5, 7), TextRange.of(6, 9),
                TextRange.of(1, 2), TextRange.of(12, 13), TextRange.of(19, 19), TextRange.of(39, 39)))
                .containsExactly(
                        token(0, 1, HighlightKind.VARIABLE),
                        token(2, 3, HighlightKind.OPERATOR),
                        token(11, 12, HighlightKind.VARIABLE),
                        token(13, 14, HighlightKind.OPERATOR),
                        token(17, 18, HighlightKind.OPERATOR),
                        token(19, 20, HighlightKind.OPERATOR),
                        token(21, 31, HighlightKind.COMMENT));
        assertThat(filteredTokens(TextRange.of(0, 39))).isEmpty();
        assertThat(filteredTokens()).hasSize(9);
    }

    @Test
    @DisplayName("a filter leaves semantic tokens alone")
    void keepsSemanticTokens() {
        final LanguageFeatures features = LanguageFeatures.builder("structure").syntax(StructureTestLanguage.SYNTAX)
                .highlighting(classifier(), (context, range) -> List.of(TextRange.of(0, 10)))
                .semanticHighlighting((context, range, sink) -> sink.token(2, 8, HighlightKind.PARAMETER, 0))
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///semantic.st"), "abcdefghij");

            assertThat(host.snapshot().highlights(file, null, Cancellation.NONE))
                    .containsExactly(token(2, 8, HighlightKind.PARAMETER));
        }
    }

    @Test
    @DisplayName("a filter runs once for each request with a range that holds every affected token completely")
    void callsFilterOnceWithWholeTokens() {
        final List<Object> requested = new ArrayList<>();
        final AtomicReference<FeatureContext> kept = new AtomicReference<>();
        final LanguageFeatures features = LanguageFeatures.builder("structure").syntax(StructureTestLanguage.SYNTAX)
                .highlighting(classifier(), (context, range) -> {
                    kept.set(context);
                    requested.add(range == null ? "whole file" : range);
                    return List.of();
                })
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(
                    host, VfsPath.of("mem:///hint.st"), "abc defg hi");
            final Analysis analysis = host.snapshot();

            analysis.highlights(file, null, Cancellation.NONE);
            analysis.highlights(file, TextRange.of(5, 6), Cancellation.NONE);
            analysis.highlights(file, TextRange.of(5, 5), Cancellation.NONE);

            assertThat(requested).hasSize(2);
            assertThat(requested.getFirst()).isEqualTo("whole file");
            assertThat(requested.getLast()).isInstanceOfSatisfying(TextRange.class,
                    range -> assertThat(range.contains(TextRange.of(4, 8))).isTrue());
            assertThatIllegalStateException().isThrownBy(() -> kept.get().text())
                    .withMessage("the feature context is no longer active");
        }
    }

    @Test
    @DisplayName("filter contract violations are labelled query failures")
    void wrapsFilterViolations() {
        assertHighlightFailure(filtered((context, range) -> List.of(TextRange.of(0, 2))),
                IllegalArgumentException.class);
        assertHighlightFailure(filtered((context, range) -> null), NullPointerException.class);
        assertHighlightFailure(filtered((context, range) -> Arrays.asList(TextRange.of(0, 1), null)),
                NullPointerException.class);
        assertHighlightFailure(filtered((context, range) -> {
            throw new UnsupportedOperationException("filter");
        }), UnsupportedOperationException.class);
        assertHighlightFailure(filtered((context, range) -> {
            context.analysis().parse(context.file(), Cancellation.NONE);
            return List.of();
        }), IllegalStateException.class);
    }

    /**
     * Highlights the canonical fixture with the ordinary classifier and a filter that returns fixed ranges.
     *
     * @param hidden the ranges the filter returns
     * @return the highlights of the whole file
     */
    @NotNull
    private static List<HighlightToken> filteredTokens(@NotNull final TextRange @NotNull ... hidden) {
        try (AnalysisHost host = StructureTestLanguage.host(filtered((context, range) -> List.of(hidden)))) {
            final FileId file = StructureTestLanguage.open(
                    host, VfsPath.of("mem:///filtered.st"), StructureTestLanguage.TEXT);
            return host.snapshot().highlights(file, null, Cancellation.NONE);
        }
    }

    /**
     * Creates syntax features with the ordinary classifier and one filter.
     *
     * @param filter the filter to register
     * @return immutable language features
     */
    @NotNull
    private static LanguageFeatures filtered(@NotNull final HighlightFilter filter) {
        return LanguageFeatures.builder("structure")
                .syntax(StructureTestLanguage.SYNTAX)
                .highlighting(classifier(), filter)
                .build();
    }

    /**
     * Creates features that classify ordinary syntax and emit per-sample semantic spans.
     *
     * @param semanticRanges mutable ranges read by the synchronous provider
     * @return immutable language features
     */
    @NotNull
    private static LanguageFeatures rangePropertyFeatures(
            @NotNull final AtomicReference<List<TextRange>> semanticRanges) {
        return rangePropertyBuilder(semanticRanges).highlighting(everyKindClassifier()).build();
    }

    /**
     * Creates a builder that emits per-sample semantic spans and has no classifier yet.
     *
     * @param semanticRanges mutable ranges read by the synchronous provider
     * @return a builder for further registrations
     */
    @NotNull
    private static LanguageFeatures.Builder rangePropertyBuilder(
            @NotNull final AtomicReference<List<TextRange>> semanticRanges) {
        return LanguageFeatures.builder("structure")
                .syntax(StructureTestLanguage.SYNTAX)
                .semanticHighlighting((context, range, sink) -> {
                    for (final TextRange semanticRange : semanticRanges.get()) {
                        sink.token(semanticRange, HighlightKind.TYPE, 0);
                    }
                });
    }

    /**
     * Creates a classifier that also colours spaces, so that adjacent pieces have different kinds.
     *
     * @return an immutable exact-kind classifier
     */
    @NotNull
    private static TokenClassifier everyKindClassifier() {
        return TokenClassifier.builder()
                .map(StructureTestLanguage.kind(StructureTestLanguage.TestKind.WORD), HighlightKind.VARIABLE)
                .map(StructureTestLanguage.kind(StructureTestLanguage.TestKind.SPACE), HighlightKind.MODIFIER)
                .map(StructureTestLanguage.kind(StructureTestLanguage.TestKind.COMMENT), HighlightKind.COMMENT)
                .map(StructureTestLanguage.kind(StructureTestLanguage.TestKind.LBRACE), HighlightKind.OPERATOR)
                .map(StructureTestLanguage.kind(StructureTestLanguage.TestKind.RBRACE), HighlightKind.OPERATOR)
                .build();
    }

    /**
     * Generates one non-empty malformed block-language input from a fixed alphabet.
     *
     * @param random deterministic test randomness
     * @return a non-empty input text
     */
    @NotNull
    private static String randomText(@NotNull final SplittableRandom random) {
        final char[] alphabet = {'a', 'b', ' ', '{', '}', '#', '\n'};
        final int length = random.nextInt(1, 81);
        final StringBuilder text = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            text.append(alphabet[random.nextInt(alphabet.length)]);
        }
        return text.toString();
    }

    /**
     * Generates zero through three valid semantic spans for one text.
     *
     * @param random deterministic test randomness
     * @param length the non-zero text length
     * @return valid semantic ranges in emission order
     */
    @NotNull
    private static List<TextRange> randomSemanticRanges(@NotNull final SplittableRandom random, final int length) {
        final ArrayList<TextRange> ranges = new ArrayList<>();
        for (int index = 0, count = random.nextInt(4); index < count; index++) {
            final int start = random.nextInt(length);
            final int end = random.nextInt(start + 1, length + 1);
            ranges.add(TextRange.of(start, end));
        }
        return List.copyOf(ranges);
    }

    /**
     * Generates one non-empty range within a text.
     *
     * @param random deterministic test randomness
     * @param length the non-zero text length
     * @return a valid non-empty range
     */
    @NotNull
    private static TextRange randomRange(@NotNull final SplittableRandom random, final int length) {
        final int start = random.nextInt(length);
        return TextRange.of(start, random.nextInt(start + 1, length + 1));
    }

    /**
     * Filters complete results according to the public non-clipping range contract.
     *
     * @param complete complete normalized results
     * @param request the non-empty request range
     * @return complete tokens that intersect the request, without clipping
     */
    @NotNull
    private static List<HighlightToken> intersecting(@NotNull final List<HighlightToken> complete,
                                                      @NotNull final TextRange request) {
        final ArrayList<HighlightToken> expected = new ArrayList<>();
        for (final HighlightToken token : complete) {
            if (token.start() < request.end() && token.end() > request.start()) {
                expected.add(token);
            }
        }
        return List.copyOf(expected);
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
     * Creates syntax features with one semantic highlighting provider.
     *
     * @param provider the provider to register
     * @return immutable language features
     */
    @NotNull
    private static LanguageFeatures semantic(@NotNull final HighlightProvider provider) {
        return LanguageFeatures.builder("structure")
                .syntax(StructureTestLanguage.SYNTAX)
                .semanticHighlighting(provider)
                .build();
    }

    /**
     * Creates the ordinary token-and-comment classifier.
     *
     * @return an immutable exact-kind classifier
     */
    @NotNull
    private static TokenClassifier classifier() {
        return TokenClassifier.builder()
                .map(StructureTestLanguage.kind(StructureTestLanguage.TestKind.WORD), HighlightKind.VARIABLE)
                .map(StructureTestLanguage.kind(StructureTestLanguage.TestKind.COMMENT), HighlightKind.COMMENT)
                .map(StructureTestLanguage.kind(StructureTestLanguage.TestKind.LBRACE), HighlightKind.OPERATOR)
                .map(StructureTestLanguage.kind(StructureTestLanguage.TestKind.RBRACE), HighlightKind.OPERATOR)
                .build();
    }

    /**
     * Creates syntax features with one classifier.
     *
     * @param classifier the classifier to register
     * @return immutable language features
     */
    @NotNull
    private static LanguageFeatures features(@NotNull final TokenClassifier classifier) {
        return LanguageFeatures.builder("structure")
                .syntax(StructureTestLanguage.SYNTAX)
                .highlighting(classifier)
                .build();
    }

    /**
     * Creates one expected unmodified token.
     *
     * @param start the start offset
     * @param end the end offset
     * @param kind the highlight kind
     * @return the expected token
     */
    @NotNull
    private static HighlightToken token(final int start, final int end, @NotNull final HighlightKind kind) {
        return new HighlightToken(start, end, kind, 0);
    }

    /**
     * Requires one configuration to fail with the highlight operation frame and requested cause type.
     *
     * @param features the invalid feature registration
     * @param causeType the expected cause type
     */
    private static void assertHighlightFailure(@NotNull final LanguageFeatures features,
                                               @NotNull final Class<? extends Throwable> causeType) {
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///failure.st");
            final FileId file = StructureTestLanguage.open(host, path, "a");

            assertThatThrownBy(() -> host.snapshot().highlights(file, null, Cancellation.NONE))
                    .isInstanceOfSatisfying(QueryFailedException.class, exception -> {
                        assertThat(exception.failedFrame().query()).isSameAs(FeatureOperations.HIGHLIGHTS);
                        final String expectedDescription = "ide.highlights of mem:///failure.st";
                        assertThat(exception.failedFrame().description()).isEqualTo(expectedDescription);
                        assertThat(exception.getCause()).isInstanceOf(causeType);
                    });
        }
    }
}
