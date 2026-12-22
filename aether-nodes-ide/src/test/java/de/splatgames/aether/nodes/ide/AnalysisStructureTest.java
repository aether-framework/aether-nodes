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
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.TokenClassifier;
import de.splatgames.aether.nodes.ide.internal.FeatureOperations;
import de.splatgames.aether.nodes.ide.structure.DocumentLink;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.Folding;
import de.splatgames.aether.nodes.ide.structure.FoldingKind;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.nodes.ide.structure.SelectionChain;
import de.splatgames.aether.nodes.ide.structure.SymbolKind;
import de.splatgames.aether.nodes.ide.structure.Symbols;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.text.TextRange;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies folding, symbol, selection-range and document-link analysis boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class AnalysisStructureTest {

    @Test
    @DisplayName("sorts and deduplicates folding ranges")
    void normalizesFoldingRanges() {
        final FoldingRange shortRange = new FoldingRange(0, 5, FoldingKind.OTHER, null);
        final FoldingRange differentKind = new FoldingRange(0, 5, FoldingKind.COMMENT, null);
        final FoldingRange longRange = new FoldingRange(0, 7, FoldingKind.OTHER, null);
        final LanguageFeatures features = base()
                .folding(context -> List.of(shortRange, differentKind, shortRange, longRange))
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///folding.st");
            final FileId file = StructureTestLanguage.open(host, path, "a { b }");

            assertThat(host.snapshot().folding(file, Cancellation.NONE))
                    .containsExactly(longRange, shortRange, differentKind);
        }
    }

    @Test
    @DisplayName("preserves document-symbol order and stably sorts links")
    void validatesSymbolsAndSortsLinks() {
        final DocumentSymbol first = DocumentSymbol.builder(
                "a", SymbolKind.CLASS, TextRange.of(0, 5), TextRange.of(0, 1)).build();
        final DocumentSymbol second = DocumentSymbol.builder(
                "b", SymbolKind.CLASS, TextRange.of(2, 4), TextRange.of(2, 3)).build();
        final DocumentLink late = new DocumentLink(TextRange.of(3, 4), null, "https://example.org/late", null);
        final DocumentLink wide = new DocumentLink(TextRange.of(0, 4), null, "https://example.org/wide", null);
        final DocumentLink sameRange = new DocumentLink(
                TextRange.of(0, 4), null, "https://example.org/same-range", null);
        final DocumentLink early = new DocumentLink(TextRange.of(0, 1), null, "https://example.org/early", null);
        final LanguageFeatures features = base()
                .symbols(context -> List.of(first, second))
                .links(context -> List.of(late, wide, early, sameRange))
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///structure.st");
            final FileId file = StructureTestLanguage.open(host, path, "a b c");
            final Analysis analysis = host.snapshot();

            assertThat(analysis.symbols(file, Cancellation.NONE)).containsExactly(first, second).isUnmodifiable();
            assertThat(analysis.links(file, Cancellation.NONE))
                    .containsExactly(early, wide, sameRange, late)
                    .isUnmodifiable();
        }
    }

    @Test
    @DisplayName("derives one selection chain for every offset in input order")
    void derivesSelectionRanges() {
        final LanguageFeatures features = base().build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///selection.st");
            final FileId file = StructureTestLanguage.open(host, path, StructureTestLanguage.TEXT);
            final int[] offsets = {5, 12, 5};
            final List<SelectionChain> chains = host.snapshot().selectionRanges(file, offsets, Cancellation.NONE);
            offsets[0] = 39;

            assertThat(chains).extracting(SelectionChain::offset).containsExactly(5, 12, 5);
            assertThat(chains.get(0).ranges()).containsExactly(
                    TextRange.of(4, 8), TextRange.of(0, 20), TextRange.of(0, 39));
            assertThatIllegalArgumentException().isThrownBy(() ->
                    host.snapshot().selectionRanges(file, new int[]{-1}, Cancellation.NONE));
            assertThatIllegalArgumentException().isThrownBy(() ->
                    host.snapshot().selectionRanges(file, new int[]{40}, Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("copies selection offsets before syntax computation starts")
    void copiesSelectionOffsetsAtEntry() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final SyntaxProvider syntax = (text, sources, unit, diagnostics, cancellation) -> {
            entered.countDown();
            try {
                if (!release.await(60, TimeUnit.SECONDS)) {
                    throw new AssertionError("selection parse was not released within 2 seconds");
                }
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("selection parse was interrupted", exception);
            }
            return new ParsedFile(text, StructureTestLanguage.LANGUAGE.parse(unit, diagnostics, cancellation));
        };
        final LanguageFeatures features = LanguageFeatures.builder("selection-copy")
                .syntax(syntax)
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features);
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final VfsPath path = VfsPath.of("mem:///selection-copy.st");
            final FileId file = StructureTestLanguage.open(host, path, StructureTestLanguage.TEXT);
            final Analysis analysis = host.snapshot();
            final int[] offsets = {5};
            final Future<List<SelectionChain>> result = executor.submit(() ->
                    analysis.selectionRanges(file, offsets, Cancellation.NONE));
            assertThat(entered.await(60, TimeUnit.SECONDS)).as("syntax provider did not start").isTrue();
            offsets[0] = 12;
            release.countDown();

            assertThat(result.get(60, TimeUnit.SECONDS)).extracting(SelectionChain::offset).containsExactly(5);
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("labels null and out-of-bounds provider results as query failures")
    void wrapsProviderFailures() {
        final LanguageFeatures nullFolding = base().folding(context -> null).build();
        final LanguageFeatures invalidFolding = base().folding(context -> List.of(
                new FoldingRange(0, 2, FoldingKind.OTHER, null))).build();
        final LanguageFeatures nullSymbols = base().symbols(context -> null).build();
        final LanguageFeatures invalidSymbols = base().symbols(context -> List.of(DocumentSymbol.builder(
                "x", SymbolKind.CLASS, TextRange.of(0, 2), TextRange.of(0, 1)).build())).build();
        final LanguageFeatures nullLinks = base().links(context -> null).build();
        final LanguageFeatures invalidLinks = base().links(context -> List.of(new DocumentLink(
                TextRange.of(0, 2), null, "https://example.org", null))).build();

        assertFailure(nullFolding, FeatureOperations.FOLDING, NullPointerException.class);
        assertFailure(invalidFolding, FeatureOperations.FOLDING, IllegalArgumentException.class);
        assertFailure(nullSymbols, FeatureOperations.SYMBOLS, NullPointerException.class);
        assertFailure(invalidSymbols, FeatureOperations.SYMBOLS, IllegalArgumentException.class);
        assertFailure(nullLinks, FeatureOperations.LINKS, NullPointerException.class);
        assertFailure(invalidLinks, FeatureOperations.LINKS, IllegalArgumentException.class);
    }

    @Test
    @DisplayName("rejects unknown file ids before every syntax computation")
    void rejectsUnknownFiles() {
        try (AnalysisHost host = StructureTestLanguage.host(base().build())) {
            final Analysis analysis = host.snapshot();
            final FileId unknown = new FileId(999);

            assertThatIllegalArgumentException().isThrownBy(() ->
                    analysis.highlights(unknown, null, Cancellation.NONE));
            assertThatIllegalArgumentException().isThrownBy(() ->
                    analysis.folding(unknown, Cancellation.NONE));
            assertThatIllegalArgumentException().isThrownBy(() ->
                    analysis.symbols(unknown, Cancellation.NONE));
            assertThatIllegalArgumentException().isThrownBy(() ->
                    analysis.selectionRanges(unknown, new int[]{0}, Cancellation.NONE));
            assertThatIllegalArgumentException().isThrownBy(() ->
                    analysis.links(unknown, Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("skips every feature and provider for an over-limit document")
    void skipsOverLimitDocuments() {
        final AtomicInteger calls = new AtomicInteger();
        final LanguageFeatures features = base()
                .semanticHighlighting((context, range, sink) -> calls.incrementAndGet())
                .folding(context -> {
                    calls.incrementAndGet();
                    return List.of();
                })
                .symbols(context -> {
                    calls.incrementAndGet();
                    return List.of();
                })
                .links(context -> {
                    calls.incrementAndGet();
                    return List.of();
                })
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features)
                .limits(IdeLimits.defaults().withMaxDocumentLength(3))
                .build()) {
            final VfsPath path = VfsPath.of("mem:///large.st");
            final FileId file = StructureTestLanguage.open(host, path, "a b c");
            final Analysis analysis = host.snapshot();

            assertThat(analysis.highlights(file, null, Cancellation.NONE)).isEmpty();
            assertThat(analysis.folding(file, Cancellation.NONE)).isEmpty();
            assertThat(analysis.symbols(file, Cancellation.NONE)).isEmpty();
            assertThat(analysis.selectionRanges(file, new int[]{0}, Cancellation.NONE)).isEmpty();
            assertThat(analysis.links(file, Cancellation.NONE)).isEmpty();
            assertThat(calls).hasValue(0);
        }
    }

    @Test
    @DisplayName("returns empty feature results when a registered disk file is absent")
    void skipsAbsentFiles() {
        final LanguageFeatures features = base()
                .semanticHighlighting((context, range, sink) -> {
                    throw new AssertionError("provider must not run for absent text");
                })
                .folding(context -> {
                    throw new AssertionError("provider must not run for absent text");
                })
                .symbols(context -> {
                    throw new AssertionError("provider must not run for absent text");
                })
                .links(context -> {
                    throw new AssertionError("provider must not run for absent text");
                })
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features)
                .fileLoader((path, cancellation) -> null)
                .build()) {
            final VfsPath path = VfsPath.of("file:///absent.st");
            host.apply(WorkspaceChange.builder().diskChanged(path).build());
            final FileId file = Objects.requireNonNull(host.snapshot().fileId(path));
            final Analysis analysis = host.snapshot();

            assertThat(analysis.highlights(file, null, Cancellation.NONE)).isEmpty();
            assertThat(analysis.folding(file, Cancellation.NONE)).isEmpty();
            assertThat(analysis.symbols(file, Cancellation.NONE)).isEmpty();
            assertThat(analysis.selectionRanges(file, new int[]{0}, Cancellation.NONE)).isEmpty();
            assertThat(analysis.links(file, Cancellation.NONE)).isEmpty();
        }
    }

    @Test
    @DisplayName("two hosts produce equal syntax feature results for equal input")
    void producesDeterministicResults() {
        final TokenClassifier classifier = TokenClassifier.builder()
                .map(StructureTestLanguage.kind(StructureTestLanguage.TestKind.WORD), HighlightKind.VARIABLE)
                .build();
        final LanguageFeatures features = base()
                .highlighting(classifier)
                .folding(Folding.byNodeKinds(
                        KindSet.of(StructureTestLanguage.kind(StructureTestLanguage.TestKind.BLOCK)),
                        KindSet.of(StructureTestLanguage.kind(StructureTestLanguage.TestKind.RBRACE))))
                .symbols(Symbols.byNodeKinds(
                        Map.of(StructureTestLanguage.kind(StructureTestLanguage.TestKind.BLOCK), SymbolKind.NAMESPACE),
                        KindSet.of(StructureTestLanguage.kind(StructureTestLanguage.TestKind.WORD))))
                .links(context -> List.of(new DocumentLink(
                        TextRange.of(0, 1), VfsPath.of("mem:///target.st"), null, null)))
                .build();
        try (AnalysisHost leftHost = StructureTestLanguage.host(features);
             AnalysisHost rightHost = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///deterministic.st");
            final FileId leftFile = StructureTestLanguage.open(leftHost, path, StructureTestLanguage.TEXT);
            final FileId rightFile = StructureTestLanguage.open(rightHost, path, StructureTestLanguage.TEXT);
            final Analysis left = leftHost.snapshot();
            final Analysis right = rightHost.snapshot();

            assertThat(left.highlights(leftFile, null, Cancellation.NONE))
                    .isEqualTo(right.highlights(rightFile, null, Cancellation.NONE));
            assertThat(left.folding(leftFile, Cancellation.NONE))
                    .isEqualTo(right.folding(rightFile, Cancellation.NONE));
            assertThat(left.symbols(leftFile, Cancellation.NONE))
                    .isEqualTo(right.symbols(rightFile, Cancellation.NONE));
            assertThat(left.selectionRanges(leftFile, new int[]{12}, Cancellation.NONE))
                    .isEqualTo(right.selectionRanges(rightFile, new int[]{12}, Cancellation.NONE));
            assertThat(left.links(leftFile, Cancellation.NONE))
                    .isEqualTo(right.links(rightFile, Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("maps revision cancellation observed by the selection traversal")
    void mapsRevisionCancellationFromSelectionTraversal() throws Exception {
        final int depth = 50_000;
        final CountDownLatch triggerWriter = new CountDownLatch(1);
        final CountDownLatch writerStarted = new CountDownLatch(1);
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> {
            if (polls.incrementAndGet() == 5) {
                triggerWriter.countDown();
                try {
                    if (!writerStarted.await(60, TimeUnit.SECONDS)) {
                        throw new AssertionError("revision writer did not start within 2 seconds");
                    }
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("selection cancellation coordination was interrupted", exception);
                }
            }
            return false;
        };
        final LanguageFeatures features = LanguageFeatures.builder("selection-revision")
                .syntax(StructureTestLanguage.deepSyntax())
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features);
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final VfsPath path = VfsPath.of("mem:///selection-revision.st");
            final String text = "a{".repeat(depth) + "}".repeat(depth);
            final FileId file = StructureTestLanguage.open(host, path, text);
            final Analysis analysis = host.snapshot();
            analysis.parse(file, Cancellation.NONE);
            final Future<?> writer = executor.submit(() -> {
                try {
                    if (!triggerWriter.await(60, TimeUnit.SECONDS)) {
                        throw new AssertionError(
                                "selection traversal did not request a revision writer within 2 seconds");
                    }
                    writerStarted.countDown();
                    host.apply(WorkspaceChange.builder().setOverlay(path, "b", List.of()).build());
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("revision writer coordination was interrupted", exception);
                }
            });
            final Future<List<SelectionChain>> reader = executor.submit(() ->
                    analysis.selectionRanges(file, new int[]{(depth - 1) * 2}, cancellation));

            assertThat(failure(reader)).isInstanceOfSatisfying(QueryCancelledException.class,
                    exception -> assertThat(exception.reason()).isSameAs(CancelReason.NEW_REVISION));
            writer.get(60, TimeUnit.SECONDS);
            assertThat(triggerWriter.getCount()).isZero();
            assertThat(writerStarted.getCount()).isZero();
            assertThat(polls).hasValueGreaterThanOrEqualTo(5);
            assertThat(host.openSnapshots()).isZero();
        }
    }

    @Test
    @DisplayName("cancels every syntax feature on a superseded analysis handle")
    void cancelsSupersededHandles() {
        final LanguageFeatures features = base()
                .semanticHighlighting((context, range, sink) -> {
                    // No semantic token is needed.
                })
                .folding(context -> List.of())
                .symbols(context -> List.of())
                .links(context -> List.of())
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///old.st");
            final FileId file = StructureTestLanguage.open(host, path, "a");
            final Analysis old = host.snapshot();
            host.apply(WorkspaceChange.builder().setOverlay(path, "b", List.of()).build());

            assertCancelled(() -> old.highlights(file, null, Cancellation.NONE));
            assertCancelled(() -> old.folding(file, Cancellation.NONE));
            assertCancelled(() -> old.symbols(file, Cancellation.NONE));
            assertCancelled(() -> old.selectionRanges(file, new int[]{0}, Cancellation.NONE));
            assertCancelled(() -> old.links(file, Cancellation.NONE));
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
     * Starts a common language-feature builder.
     *
     * @return a builder with the structure syntax provider
     */
    @NotNull
    private static LanguageFeatures.Builder base() {
        return LanguageFeatures.builder("structure").syntax(StructureTestLanguage.SYNTAX);
    }

    /**
     * Requires one provider feature to fail under its operation frame.
     *
     * @param features the invalid features
     * @param operation the expected operation frame
     * @param causeType the expected provider or validation cause type
     */
    private static void assertFailure(@NotNull final LanguageFeatures features,
                                      @NotNull final QueryDef<FileId, ?> operation,
                                      @NotNull final Class<? extends Throwable> causeType) {
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///failure.st");
            final FileId file = StructureTestLanguage.open(host, path, "a");
            final Analysis analysis = host.snapshot();

            final Runnable call;
            if (operation == FeatureOperations.FOLDING) {
                call = () -> analysis.folding(file, Cancellation.NONE);
            } else if (operation == FeatureOperations.SYMBOLS) {
                call = () -> analysis.symbols(file, Cancellation.NONE);
            } else {
                call = () -> analysis.links(file, Cancellation.NONE);
            }
            assertThatThrownBy(call::run).isInstanceOfSatisfying(QueryFailedException.class, exception -> {
                assertThat(exception.failedFrame().query()).isSameAs(operation);
                assertThat(exception.getCause()).isInstanceOf(causeType);
            });
        }
    }

    /**
     * Requires a computation to report new-revision cancellation.
     *
     * @param call the superseded computation
     */
    private static void assertCancelled(@NotNull final Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(QueryCancelledException.class,
                exception -> assertThat(exception.reason()).isEqualTo(CancelReason.NEW_REVISION));
    }
}
