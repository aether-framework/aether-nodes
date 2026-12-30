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
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.ide.navigation.References;
import de.splatgames.aether.nodes.ide.navigation.ReferencesProvider;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies hover, definition and references analysis boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class AnalysisNavigationTest {

    @Test
    @DisplayName("returns hover and normalizes definition and reference results")
    void computesNavigationResults() {
        final AtomicReference<FileId> otherFile = new AtomicReference<>();
        final AtomicBoolean includedDeclaration = new AtomicBoolean();
        final Hover expectedHover = new Hover(TextRange.of(11, 12), Markup.plaintext("word b"));
        final LanguageFeatures features = base()
                .hover((context, offset) -> expectedHover)
                .definition((context, offset) -> {
                    final NavigationTarget second = NavigationTarget.of(context.file(), TextRange.of(11, 12));
                    final NavigationTarget first = NavigationTarget.of(context.file(), TextRange.of(0, 1));
                    final NavigationTarget other = NavigationTarget.of(
                            Objects.requireNonNull(otherFile.get()), TextRange.of(40, 45));
                    return List.of(second, first, other, second);
                })
                .references((context, offset, includeDeclaration) -> {
                    includedDeclaration.set(includeDeclaration);
                    return List.of(
                            new FileRange(Objects.requireNonNull(otherFile.get()), TextRange.of(40, 45)),
                            new FileRange(context.file(), TextRange.of(11, 12)),
                            new FileRange(context.file(), TextRange.of(0, 1)),
                            new FileRange(context.file(), TextRange.of(0, 1)));
                })
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId other = StructureTestLanguage.open(
                    host, VfsPath.of("mem:///q.st"), "xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx");
            otherFile.set(other);
            final VfsPath path = VfsPath.of("mem:///p.st");
            final FileId file = StructureTestLanguage.open(host, path, StructureTestLanguage.TEXT);
            final Analysis analysis = host.snapshot();

            assertThat(analysis.hover(new FilePosition(file, 5), Cancellation.NONE)).isSameAs(expectedHover);
            assertThat(analysis.definition(new FilePosition(file, 5), Cancellation.NONE)).containsExactly(
                    NavigationTarget.of(file, TextRange.of(11, 12)),
                    NavigationTarget.of(file, TextRange.of(0, 1)),
                    NavigationTarget.of(other, TextRange.of(40, 45)));
            assertThat(analysis.references(new FilePosition(file, 5), true, Cancellation.NONE)).containsExactly(
                    new FileRange(file, TextRange.of(0, 1)),
                    new FileRange(file, TextRange.of(11, 12)),
                    new FileRange(other, TextRange.of(40, 45)));
            assertThat(includedDeclaration).isTrue();
            assertThat(analysis.references(new FilePosition(file, 5), false, Cancellation.NONE)).isNotNull();
            assertThat(includedDeclaration).isFalse();
        }
    }

    @Test
    @DisplayName("passes the notice of a references provider on, with sorted places or none")
    void passesReferencesNoticeOn() {
        final AtomicBoolean finds = new AtomicBoolean(true);
        final ReferencesProvider provider = new ReferencesProvider() {

            /**
             * Finds two places in descending order, one of them twice, or none.
             *
             * @param context the request context
             * @param offset ignored caret
             * @param includeDeclaration ignored flag
             * @return the places
             */
            @NotNull
            @Override
            public List<FileRange> references(@NotNull final FeatureContext context, final int offset,
                                              final boolean includeDeclaration) {
                final FileRange first = new FileRange(context.file(), TextRange.of(0, 1));
                return finds.get() ? List.of(new FileRange(context.file(), TextRange.of(11, 12)), first, first)
                        : List.of();
            }

            /**
             * Adds a notice.
             *
             * @param context the request context
             * @param offset the caret
             * @param includeDeclaration the flag
             * @return the places with the notice
             */
            @NotNull
            @Override
            public References find(@NotNull final FeatureContext context, final int offset,
                                   final boolean includeDeclaration) {
                return References.of(this.references(context, offset, includeDeclaration)).withNotice("not the code");
            }
        };
        try (AnalysisHost host = StructureTestLanguage.host(base().references(provider).build());
             AnalysisHost plain = StructureTestLanguage.host(
                     base().references((context, offset, declaration) -> List.of()).build());
             AnalysisHost without = StructureTestLanguage.host(base().build())) {
            final VfsPath path = VfsPath.of("mem:///p.st");
            final FilePosition caret = new FilePosition(
                    StructureTestLanguage.open(host, path, StructureTestLanguage.TEXT), 0);
            final FileRange first = new FileRange(caret.file(), TextRange.of(0, 1));
            final FileRange second = new FileRange(caret.file(), TextRange.of(11, 12));

            assertThat(host.snapshot().findReferences(caret, true, Cancellation.NONE))
                    .isEqualTo(References.of(List.of(first, second)).withNotice("not the code"));
            assertThat(host.snapshot().references(caret, true, Cancellation.NONE)).containsExactly(first, second);
            assertThat(host.snapshot().documentHighlights(caret, Cancellation.NONE)).hasSize(2);
            finds.set(false);
            assertThat(host.snapshot().findReferences(caret, true, Cancellation.NONE))
                    .isEqualTo(References.of(List.of()).withNotice("not the code"));

            for (final AnalysisHost other : List.of(plain, without)) {
                final FileId file = StructureTestLanguage.open(other, path, StructureTestLanguage.TEXT);
                assertThat(other.snapshot().findReferences(new FilePosition(file, 0), true, Cancellation.NONE))
                        .isEqualTo(References.of(List.of()));
            }
        }
    }

    @Test
    @DisplayName("names the references provider when it returns nothing, also behind its default for notices")
    void namesReferencesProviderWithoutResult() {
        try (AnalysisHost host = StructureTestLanguage.host(
                base().references((context, offset, declaration) -> null).build())) {
            final FileId file = StructureTestLanguage.open(
                    host, VfsPath.of("mem:///p.st"), StructureTestLanguage.TEXT);

            assertThatThrownBy(() -> host.snapshot().references(new FilePosition(file, 0), true, Cancellation.NONE))
                    .isInstanceOf(QueryFailedException.class)
                    .cause().isInstanceOf(NullPointerException.class).hasMessage("references provider result");
        }
    }

    @Test
    @DisplayName("accepts end carets and rejects invalid arguments before provider calls")
    void validatesPositionsAndArguments() {
        final AtomicInteger calls = new AtomicInteger();
        final LanguageFeatures features = base()
                .hover((context, offset) -> {
                    calls.incrementAndGet();
                    return null;
                })
                .definition((context, offset) -> {
                    calls.incrementAndGet();
                    return List.of();
                })
                .references((context, offset, declaration) -> {
                    calls.incrementAndGet();
                    return List.of();
                })
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(
                    host, VfsPath.of("mem:///p.st"), StructureTestLanguage.TEXT);
            final Analysis analysis = host.snapshot();

            assertThat(analysis.hover(new FilePosition(file, 39), Cancellation.NONE)).isNull();
            assertThat(analysis.definition(new FilePosition(file, 39), Cancellation.NONE)).isEmpty();
            assertThat(analysis.references(new FilePosition(file, 39), true, Cancellation.NONE)).isEmpty();
            assertThat(calls).hasValue(3);
            assertThatIllegalArgumentException().isThrownBy(() ->
                            analysis.hover(new FilePosition(file, 40), Cancellation.NONE))
                    .withMessage("hover offset 40 is outside text length 39");
            assertThatIllegalArgumentException().isThrownBy(() ->
                            analysis.definition(new FilePosition(file, 40), Cancellation.NONE))
                    .withMessage("definition offset 40 is outside text length 39");
            assertThatIllegalArgumentException().isThrownBy(() ->
                            analysis.references(new FilePosition(file, 40), true, Cancellation.NONE))
                    .withMessage("references offset 40 is outside text length 39");
            assertThatIllegalArgumentException().isThrownBy(() ->
                            analysis.hover(new FilePosition(new FileId(999), 0), Cancellation.NONE))
                    .withMessage("unknown file FileId[index=999]");
            assertThatIllegalArgumentException().isThrownBy(() -> new FilePosition(file, -1));
            assertThatNullPointerException().isThrownBy(() -> analysis.hover(null, Cancellation.NONE))
                    .withMessage("position");
            assertThatNullPointerException().isThrownBy(() ->
                            analysis.definition(new FilePosition(file, 0), null))
                    .withMessage("cancellation");
        }
    }

    @Test
    @DisplayName("skips parsing and providers when unavailable, absent or over the document limit")
    void skipsUnavailableNavigation() {
        final AtomicInteger parses = new AtomicInteger();
        final AtomicInteger calls = new AtomicInteger();
        final SyntaxProvider syntax = (text, sources, unit, diagnostics, cancellation) -> {
            parses.incrementAndGet();
            return StructureTestLanguage.SYNTAX.parse(text, sources, unit, diagnostics, cancellation);
        };
        final LanguageFeatures none = LanguageFeatures.builder("none").syntax(syntax).build();
        try (AnalysisHost host = StructureTestLanguage.host(none)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///none.st"), "a");
            final Analysis analysis = host.snapshot();

            assertThat(analysis.hover(new FilePosition(file, 0), Cancellation.NONE)).isNull();
            assertThat(analysis.definition(new FilePosition(file, 0), Cancellation.NONE)).isEmpty();
            assertThat(analysis.references(new FilePosition(file, 0), false, Cancellation.NONE)).isEmpty();
            assertThat(parses).hasValue(0);
            assertThatIllegalArgumentException().isThrownBy(() ->
                    analysis.hover(new FilePosition(file, 2), Cancellation.NONE));
            assertThat(parses).hasValue(0);
        }

        final LanguageFeatures providers = LanguageFeatures.builder("unavailable")
                .syntax(StructureTestLanguage.SYNTAX)
                .hover((context, offset) -> {
                    calls.incrementAndGet();
                    return null;
                })
                .definition((context, offset) -> {
                    calls.incrementAndGet();
                    return List.of();
                })
                .references((context, offset, declaration) -> {
                    calls.incrementAndGet();
                    return List.of();
                })
                .build();
        try (AnalysisHost absent = AnalysisHost.builder(providers)
                .fileLoader((path, cancellation) -> null)
                .build()) {
            final VfsPath path = VfsPath.of("file:///absent.st");
            absent.apply(WorkspaceChange.builder().diskChanged(path).build());
            final FileId file = Objects.requireNonNull(absent.snapshot().fileId(path));
            final Analysis analysis = absent.snapshot();

            assertThat(analysis.hover(new FilePosition(file, 40), Cancellation.NONE)).isNull();
            assertThat(analysis.definition(new FilePosition(file, 40), Cancellation.NONE)).isEmpty();
            assertThat(analysis.references(new FilePosition(file, 40), true, Cancellation.NONE)).isEmpty();
        }
        try (AnalysisHost limited = AnalysisHost.builder(providers)
                .limits(IdeLimits.defaults().withMaxDocumentLength(3))
                .build()) {
            final FileId file = StructureTestLanguage.open(limited, VfsPath.of("mem:///large.st"), "a b c");
            final Analysis analysis = limited.snapshot();

            assertThat(analysis.hover(new FilePosition(file, 40), Cancellation.NONE)).isNull();
            assertThat(analysis.definition(new FilePosition(file, 40), Cancellation.NONE)).isEmpty();
            assertThat(analysis.references(new FilePosition(file, 40), true, Cancellation.NONE)).isEmpty();
        }
        assertThat(calls).hasValue(0);
    }

    @Test
    @DisplayName("labels invalid hover, null collections and null elements as provider failures")
    void wrapsProviderCollectionFailures() {
        final LanguageFeatures invalidHover = base()
                .hover((context, offset) -> new Hover(TextRange.of(0, 40), Markup.plaintext("invalid")))
                .build();
        final LanguageFeatures nullDefinition = base().definition((context, offset) -> null).build();
        final LanguageFeatures nullDefinitionElement = base()
                .definition((context, offset) -> listWithNull())
                .build();
        final LanguageFeatures nullReferences = base()
                .references((context, offset, declaration) -> null)
                .build();
        final LanguageFeatures nullReferenceElement = base()
                .references((context, offset, declaration) -> listWithNull())
                .build();

        assertFailure(invalidHover, FeatureOperations.HOVER, IllegalArgumentException.class);
        assertFailure(nullDefinition, FeatureOperations.DEFINITION, NullPointerException.class);
        assertFailure(nullDefinitionElement, FeatureOperations.DEFINITION, NullPointerException.class);
        assertFailure(nullReferences, FeatureOperations.REFERENCES, NullPointerException.class);
        assertFailure(nullReferenceElement, FeatureOperations.REFERENCES, NullPointerException.class);
    }

    @Test
    @DisplayName("rejects targets naming unknown, absent or too-short files")
    void validatesTargetFiles() {
        final AtomicReference<FileId> target = new AtomicReference<>(new FileId(999));
        final AtomicReference<TextRange> range = new AtomicReference<>(TextRange.of(0, 0));
        final LanguageFeatures features = base()
                .definition((context, offset) -> List.of(
                        NavigationTarget.of(Objects.requireNonNull(target.get()), range.get())))
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features)
                .fileLoader((path, cancellation) -> null)
                .build()) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///p.st"), "abc");
            final Analysis analysis = host.snapshot();

            assertQueryFailure(() -> analysis.definition(new FilePosition(file, 0), Cancellation.NONE),
                    FeatureOperations.DEFINITION, IllegalArgumentException.class);

            final VfsPath absentPath = VfsPath.of("file:///absent.st");
            host.apply(WorkspaceChange.builder().diskChanged(absentPath).build());
            target.set(Objects.requireNonNull(host.snapshot().fileId(absentPath)));
            assertQueryFailure(() -> host.snapshot().definition(
                            new FilePosition(file, 0), Cancellation.NONE),
                    FeatureOperations.DEFINITION, IllegalArgumentException.class);

            final FileId shortFile = StructureTestLanguage.open(host, VfsPath.of("mem:///short.st"), "x");
            target.set(shortFile);
            range.set(TextRange.of(0, 2));
            assertQueryFailure(() -> host.snapshot().definition(
                            new FilePosition(file, 0), Cancellation.NONE),
                    FeatureOperations.DEFINITION, IllegalArgumentException.class);
        }
    }

    @Test
    @DisplayName("frames target-file loader failures as the requesting feature and retries them")
    void framesTargetFileLoaderFailures() {
        final AtomicInteger loads = new AtomicInteger();
        final IllegalStateException failure = new IllegalStateException("target disk failure");
        final AtomicReference<FileId> target = new AtomicReference<>();
        final VfsPath targetPath = VfsPath.of("file:///target.st");
        final FileLoader loader = (path, cancellation) -> {
            if (path.equals(targetPath)) {
                loads.incrementAndGet();
                throw failure;
            }
            return null;
        };
        final LanguageFeatures features = base()
                .references((context, offset, includeDeclaration) -> List.of(
                        new FileRange(Objects.requireNonNull(target.get()), TextRange.of(0, 3))))
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).fileLoader(loader).build()) {
            host.apply(WorkspaceChange.builder().diskChanged(targetPath).build());
            target.set(Objects.requireNonNull(host.snapshot().fileId(targetPath)));
            final FileId requested = StructureTestLanguage.open(host, VfsPath.of("mem:///request.st"), "request");
            final Runnable call = () -> host.snapshot().references(
                    new FilePosition(requested, 0), true, Cancellation.NONE);

            assertTargetLoadFailure(call, failure);
            assertTargetLoadFailure(call, failure);
            assertThat(loads).hasValue(2);
        }
    }

    @Test
    @DisplayName("locates a loader-backed target span through a definition provider")
    void locatesLoaderBackedTargetSpans() {
        final AtomicReference<FileId> target = new AtomicReference<>();
        final VfsPath targetPath = VfsPath.of("file:///target.st");
        final FileLoader loader = (path, cancellation) -> path.equals(targetPath)
                ? new LoadedFile(SourceText.of(path.value(), "target"), List.of()) : null;
        final LanguageFeatures features = base().definition((context, offset) -> {
            final ParsedFile parsed = context.query(IdeQueries.PARSE, Objects.requireNonNull(target.get()));
            final FileRange located = Objects.requireNonNull(context.locate(parsed.tree().root().span()));
            return List.of(
                    NavigationTarget.of(located.file(), located.range()),
                    NavigationTarget.of(context.file(), TextRange.of(0, 1)));
        }).build();
        try (AnalysisHost host = AnalysisHost.builder(features).fileLoader(loader).build()) {
            host.apply(WorkspaceChange.builder().diskChanged(targetPath).build());
            final FileId targetFile = Objects.requireNonNull(host.snapshot().fileId(targetPath));
            target.set(targetFile);
            final FileId requestFile = StructureTestLanguage.open(host, VfsPath.of("mem:///request.st"), "a");

            assertThat(host.snapshot().definition(new FilePosition(requestFile, 0), Cancellation.NONE)).containsExactly(
                    NavigationTarget.of(targetFile, TextRange.of(0, 6)),
                    NavigationTarget.of(requestFile, TextRange.of(0, 1)));
        }
    }

    @Test
    @DisplayName("maps requested cancellation and contains unexpected or nested-call failures")
    void mapsCancellationAndNestedCalls() {
        try (CancellationSource requested = CancellationSource.create()) {
            final LanguageFeatures cancelling = base().hover((context, offset) -> {
                requested.cancel();
                context.cancellation().checkCancelled();
                return null;
            }).build();
            try (AnalysisHost host = StructureTestLanguage.host(cancelling)) {
                final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///cancel.st"), "a");

                assertThatThrownBy(() -> host.snapshot().hover(
                        new FilePosition(file, 0), requested.token()))
                        .isInstanceOfSatisfying(QueryCancelledException.class,
                                exception -> assertThat(exception.reason()).isSameAs(CancelReason.REQUESTED));
            }
        }

        final LanguageFeatures unexpected = base()
                .definition((context, offset) -> {
                    throw CancelledException.shared();
                })
                .build();
        assertFailure(unexpected, FeatureOperations.DEFINITION, CancelledException.class);

        final LanguageFeatures nested = base().hover((context, offset) -> {
            context.analysis().parse(context.file(), Cancellation.NONE);
            return null;
        }).build();
        assertFailure(nested, FeatureOperations.HOVER, IllegalStateException.class);
    }

    @Test
    @DisplayName("cancels a running hover when a newer revision is applied")
    void cancelsRunningHoverOnRevision() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch writerStarted = new CountDownLatch(1);
        final LanguageFeatures features = base().hover((context, offset) -> {
            entered.countDown();
            try {
                if (!writerStarted.await(60, TimeUnit.SECONDS)) {
                    throw new AssertionError("revision writer did not start within 2 seconds");
                }
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("hover cancellation coordination was interrupted", exception);
            }
            while (true) {
                context.cancellation().checkCancelled();
            }
        }).build();
        try (AnalysisHost host = StructureTestLanguage.host(features);
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final VfsPath path = VfsPath.of("mem:///revision.st");
            final FileId file = StructureTestLanguage.open(host, path, "a");
            final Analysis analysis = host.snapshot();
            final Future<Hover> reader = executor.submit(() ->
                    analysis.hover(new FilePosition(file, 0), Cancellation.NONE));
            assertThat(entered.await(60, TimeUnit.SECONDS)).as("hover provider did not start").isTrue();
            final Future<?> writer = executor.submit(() -> {
                writerStarted.countDown();
                host.apply(WorkspaceChange.builder().setOverlay(path, "b", List.of()).build());
            });

            assertThat(failure(reader)).isInstanceOfSatisfying(QueryCancelledException.class,
                    exception -> assertThat(exception.reason()).isSameAs(CancelReason.NEW_REVISION));
            writer.get(60, TimeUnit.SECONDS);
            assertThat(host.openSnapshots()).isZero();
        } finally {
            writerStarted.countDown();
        }
    }

    @Test
    @DisplayName("superseded handles cancel every navigation operation")
    void cancelsSupersededHandles() {
        final LanguageFeatures features = base()
                .hover((context, offset) -> null)
                .definition((context, offset) -> List.of())
                .references((context, offset, declaration) -> List.of())
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///old.st");
            final FileId file = StructureTestLanguage.open(host, path, "a");
            final Analysis old = host.snapshot();
            host.apply(WorkspaceChange.builder().setOverlay(path, "b", List.of()).build());

            assertCancelled(() -> old.hover(new FilePosition(file, 0), Cancellation.NONE));
            assertCancelled(() -> old.definition(new FilePosition(file, 0), Cancellation.NONE));
            assertCancelled(() -> old.references(new FilePosition(file, 0), true, Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("two hosts produce equal navigation results for equal input")
    void producesDeterministicResults() {
        final LanguageFeatures features = base()
                .hover((context, offset) -> new Hover(TextRange.of(0, 1), Markup.markdown("a")))
                .definition((context, offset) -> List.of(
                        NavigationTarget.of(context.file(), TextRange.of(0, 1))))
                .references((context, offset, declaration) -> List.of(
                        new FileRange(context.file(), TextRange.of(0, 1))))
                .build();
        try (AnalysisHost leftHost = StructureTestLanguage.host(features);
             AnalysisHost rightHost = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///same.st");
            final FileId leftFile = StructureTestLanguage.open(leftHost, path, "a");
            final FileId rightFile = StructureTestLanguage.open(rightHost, path, "a");
            final Analysis left = leftHost.snapshot();
            final Analysis right = rightHost.snapshot();

            assertThat(left.hover(new FilePosition(leftFile, 0), Cancellation.NONE))
                    .isEqualTo(right.hover(new FilePosition(rightFile, 0), Cancellation.NONE));
            assertThat(left.definition(new FilePosition(leftFile, 0), Cancellation.NONE))
                    .isEqualTo(right.definition(new FilePosition(rightFile, 0), Cancellation.NONE));
            assertThat(left.references(new FilePosition(leftFile, 0), true, Cancellation.NONE))
                    .isEqualTo(right.references(new FilePosition(rightFile, 0), true, Cancellation.NONE));
        }
    }

    /**
     * Starts a common language-feature builder.
     *
     * @return a builder with the structure syntax provider
     */
    @NotNull
    private static LanguageFeatures.Builder base() {
        return LanguageFeatures.builder("navigation").syntax(StructureTestLanguage.SYNTAX);
    }

    /**
     * Creates a typed list containing one null element for result-contract testing.
     *
     * @param <T> element type
     * @return a mutable singleton-shaped list whose element is null
     */
    @NotNull
    private static <T> List<T> listWithNull() {
        final ArrayList<T> values = new ArrayList<>();
        values.add(null);
        return values;
    }

    /**
     * Runs one feature against the canonical fixture and checks its failure frame.
     *
     * @param features invalid feature registration
     * @param operation expected failure operation
     * @param cause expected cause type
     */
    private static void assertFailure(@NotNull final LanguageFeatures features,
                                      @NotNull final QueryDef<FileId, ?> operation,
                                      @NotNull final Class<? extends Throwable> cause) {
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///p.st");
            final FileId file = StructureTestLanguage.open(host, path, StructureTestLanguage.TEXT);
            final Runnable call;
            if (operation == FeatureOperations.HOVER) {
                call = () -> host.snapshot().hover(new FilePosition(file, 0), Cancellation.NONE);
            } else if (operation == FeatureOperations.DEFINITION) {
                call = () -> host.snapshot().definition(new FilePosition(file, 0), Cancellation.NONE);
            } else {
                call = () -> host.snapshot().references(new FilePosition(file, 0), true, Cancellation.NONE);
            }
            assertQueryFailure(call, operation, cause);
        }
    }

    /**
     * Requires one target-file loader failure to retain the requesting references frame and exact cause.
     *
     * @param call expected failing references call
     * @param failure the loader failure expected as the query failure cause
     */
    private static void assertTargetLoadFailure(@NotNull final Runnable call,
                                                @NotNull final IllegalStateException failure) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(QueryFailedException.class, exception -> {
            assertThat(exception.failedFrame().query()).isSameAs(FeatureOperations.REFERENCES);
            assertThat(exception.failedFrame().description()).isEqualTo("ide.references of mem:///request.st");
            assertThat(exception.getCause()).isSameAs(failure);
        });
    }

    /**
     * Requires one call to fail under an operation frame.
     *
     * @param call expected failing call
     * @param operation expected failure operation
     * @param cause expected cause type
     */
    private static void assertQueryFailure(@NotNull final Runnable call,
                                           @NotNull final QueryDef<FileId, ?> operation,
                                           @NotNull final Class<? extends Throwable> cause) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(QueryFailedException.class, exception -> {
            assertThat(exception.failedFrame().query()).isSameAs(operation);
            assertThat(exception.failedFrame().description()).isEqualTo(
                    operation.name() + " of mem:///p.st");
            assertThat(exception.getCause()).isInstanceOf(cause);
        });
    }

    /**
     * Returns a failed future's cause within a bounded interval.
     *
     * @param future expected failed future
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
     * Requires a computation to report new-revision cancellation.
     *
     * @param call superseded computation
     */
    private static void assertCancelled(@NotNull final Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(QueryCancelledException.class,
                exception -> assertThat(exception.reason()).isSameAs(CancelReason.NEW_REVISION));
    }
}
