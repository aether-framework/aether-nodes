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
import de.splatgames.aether.nodes.ide.internal.FeatureOperations;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlight;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlightKind;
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
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies document highlights from a registered provider and derived from references.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class AnalysisDocumentHighlightTest {

    @Test
    @DisplayName("derives textual highlights from references in the requested document, declaration included")
    void derivesFromReferences() {
        final AtomicReference<FileId> otherFile = new AtomicReference<>();
        final AtomicBoolean includedDeclaration = new AtomicBoolean();
        final AtomicInteger offsets = new AtomicInteger(-1);
        final LanguageFeatures features = base()
                .references((context, offset, includeDeclaration) -> {
                    includedDeclaration.set(includeDeclaration);
                    offsets.set(offset);
                    return List.of(
                            new FileRange(Objects.requireNonNull(otherFile.get()), TextRange.of(40, 45)),
                            new FileRange(context.file(), TextRange.of(11, 12)),
                            new FileRange(context.file(), TextRange.of(0, 1)),
                            new FileRange(context.file(), TextRange.of(0, 1)));
                })
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            otherFile.set(StructureTestLanguage.open(host, VfsPath.of("mem:///q.st"), "x".repeat(50)));
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///p.st"), StructureTestLanguage.TEXT);

            final List<DocumentHighlight> highlights =
                    host.snapshot().documentHighlights(new FilePosition(file, 11), Cancellation.NONE);

            assertThat(highlights).containsExactly(
                    DocumentHighlight.text(TextRange.of(0, 1)),
                    DocumentHighlight.text(TextRange.of(11, 12)));
            assertThat(includedDeclaration).isTrue();
            assertThat(offsets).hasValue(11);
            assertThat(features.supports(LanguageFeatures.Feature.DOCUMENT_HIGHLIGHTS)).isTrue();
            assertThat(features.documentHighlightProvider()).isNull();
        }
    }

    @Test
    @DisplayName("a reference into an unregistered file fails the request under the highlight frame")
    void rejectsUnregisteredReferenceFile() {
        assertFailure(base().references((context, offset, declaration) -> List.of(
                        new FileRange(context.file(), TextRange.of(0, 1)),
                        new FileRange(new FileId(999), TextRange.of(500, 600)))).build(),
                IllegalArgumentException.class, "document highlight reference names unknown file FileId[index=999]");
    }

    @Test
    @DisplayName("a failing references provider keeps the highlight frame and its original cause")
    void keepsReferencesFailureCause() {
        final IllegalStateException failure = new IllegalStateException("references exploded");
        final LanguageFeatures features = base().references((context, offset, declaration) -> {
            throw failure;
        }).build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///p.st"), StructureTestLanguage.TEXT);

            assertThatThrownBy(() -> host.snapshot().documentHighlights(new FilePosition(file, 0), Cancellation.NONE))
                    .isInstanceOfSatisfying(QueryFailedException.class, exception -> {
                        assertThat(exception.failedFrame().query()).isSameAs(FeatureOperations.DOCUMENT_HIGHLIGHTS);
                        assertThat(exception.failedFrame().description())
                                .isEqualTo("ide.documentHighlights of mem:///p.st");
                        assertThat(exception.getCause()).isSameAs(failure);
                    });
        }
    }

    @Test
    @DisplayName("a registered but never opened file in a reference is dropped without loading it")
    void dropsRegisteredOtherFileWithoutLoading() {
        final AtomicInteger loads = new AtomicInteger();
        final VfsPath targetPath = VfsPath.of("file:///target.st");
        final FileLoader loader = (path, cancellation) -> {
            loads.incrementAndGet();
            return null;
        };
        final AtomicReference<FileId> target = new AtomicReference<>();
        final LanguageFeatures features = base()
                .references((context, offset, declaration) -> List.of(
                        new FileRange(Objects.requireNonNull(target.get()), TextRange.of(0, 3)),
                        new FileRange(context.file(), TextRange.of(0, 1))))
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).fileLoader(loader).build()) {
            host.apply(WorkspaceChange.builder().diskChanged(targetPath).build());
            target.set(Objects.requireNonNull(host.snapshot().fileId(targetPath)));
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///p.st"), StructureTestLanguage.TEXT);
            loads.set(0);

            assertThat(host.snapshot().documentHighlights(new FilePosition(file, 0), Cancellation.NONE))
                    .containsExactly(DocumentHighlight.text(TextRange.of(0, 1)));
            assertThat(loads).hasValue(0);
        }
    }

    @Test
    @DisplayName("a registered provider replaces the derivation and keeps the most specific kind per range")
    void usesRegisteredProvider() {
        final AtomicInteger referenceCalls = new AtomicInteger();
        final LanguageFeatures features = base()
                .references((context, offset, includeDeclaration) -> {
                    referenceCalls.incrementAndGet();
                    return List.of(new FileRange(context.file(), TextRange.of(20, 21)));
                })
                .documentHighlights((context, offset) -> List.of(
                        new DocumentHighlight(TextRange.of(11, 12), DocumentHighlightKind.READ),
                        DocumentHighlight.text(TextRange.of(0, 1)),
                        new DocumentHighlight(TextRange.of(0, 1), DocumentHighlightKind.WRITE),
                        DocumentHighlight.text(TextRange.of(11, 12)),
                        new DocumentHighlight(TextRange.of(0, 1), DocumentHighlightKind.READ),
                        DocumentHighlight.text(TextRange.of(5, 5)),
                        DocumentHighlight.text(TextRange.of(0, 2))))
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///p.st"), StructureTestLanguage.TEXT);

            assertThat(host.snapshot().documentHighlights(new FilePosition(file, 0), Cancellation.NONE))
                    .containsExactly(
                            new DocumentHighlight(TextRange.of(0, 1), DocumentHighlightKind.WRITE),
                            DocumentHighlight.text(TextRange.of(0, 2)),
                            DocumentHighlight.text(TextRange.of(5, 5)),
                            new DocumentHighlight(TextRange.of(11, 12), DocumentHighlightKind.READ));
            assertThat(referenceCalls).hasValue(0);
        }
    }

    @Test
    @DisplayName("a provider without references is enough, and neither provider means no feature and no parse")
    void reportsAvailability() {
        final AtomicInteger parses = new AtomicInteger();
        final SyntaxProvider syntax = (text, sources, unit, diagnostics, cancellation) -> {
            parses.incrementAndGet();
            return StructureTestLanguage.SYNTAX.parse(text, sources, unit, diagnostics, cancellation);
        };
        final LanguageFeatures none = LanguageFeatures.builder("none").syntax(syntax).build();
        try (AnalysisHost host = StructureTestLanguage.host(none)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///none.st"), "a");

            assertThat(host.snapshot().documentHighlights(new FilePosition(file, 0), Cancellation.NONE)).isEmpty();
            assertThat(parses).hasValue(0);
            assertThat(none.supports(LanguageFeatures.Feature.DOCUMENT_HIGHLIGHTS)).isFalse();
        }

        final LanguageFeatures highlightsOnly = base()
                .documentHighlights((context, offset) -> List.of(DocumentHighlight.text(TextRange.of(0, 1))))
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(highlightsOnly)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///only.st"), "a");

            assertThat(highlightsOnly.supports(LanguageFeatures.Feature.DOCUMENT_HIGHLIGHTS)).isTrue();
            assertThat(highlightsOnly.supports(LanguageFeatures.Feature.REFERENCES)).isFalse();
            assertThat(host.snapshot().documentHighlights(new FilePosition(file, 1), Cancellation.NONE))
                    .containsExactly(DocumentHighlight.text(TextRange.of(0, 1)));
        }

        try (AnalysisHost limited = AnalysisHost.builder(highlightsOnly)
                .limits(IdeLimits.defaults().withMaxDocumentLength(3))
                .build()) {
            final FileId file = StructureTestLanguage.open(limited, VfsPath.of("mem:///large.st"), "a b c");

            assertThat(limited.snapshot().documentHighlights(new FilePosition(file, 40), Cancellation.NONE))
                    .isEmpty();
        }
    }

    @Test
    @DisplayName("accepts the end caret and rejects invalid positions and arguments")
    void validatesArguments() {
        final LanguageFeatures features = base()
                .documentHighlights((context, offset) -> List.of())
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///p.st"), StructureTestLanguage.TEXT);
            final Analysis analysis = host.snapshot();

            assertThat(analysis.documentHighlights(new FilePosition(file, 39), Cancellation.NONE)).isEmpty();
            assertThatIllegalArgumentException().isThrownBy(() ->
                            analysis.documentHighlights(new FilePosition(file, 40), Cancellation.NONE))
                    .withMessage("document highlight offset 40 is outside text length 39");
            assertThatIllegalArgumentException().isThrownBy(() ->
                            analysis.documentHighlights(new FilePosition(new FileId(999), 0), Cancellation.NONE))
                    .withMessage("unknown file FileId[index=999]");
            assertThatNullPointerException().isThrownBy(() -> analysis.documentHighlights(null, Cancellation.NONE))
                    .withMessage("position");
            assertThatNullPointerException().isThrownBy(() ->
                            analysis.documentHighlights(new FilePosition(file, 0), null))
                    .withMessage("cancellation");
        }
    }

    @Test
    @DisplayName("labels invalid ranges, null results and null elements of either source as highlight failures")
    void wrapsProviderFailures() {
        assertFailure(base().documentHighlights((context, offset) ->
                        List.of(DocumentHighlight.text(TextRange.of(0, 40)))).build(),
                IllegalArgumentException.class, "document highlight [0, 40) ends beyond text length 39");
        assertFailure(base().references((context, offset, declaration) ->
                        List.of(new FileRange(context.file(), TextRange.of(38, 41)))).build(),
                IllegalArgumentException.class, "document highlight [38, 41) ends beyond text length 39");
        assertFailure(base().documentHighlights((context, offset) -> null).build(),
                NullPointerException.class, "document highlight provider result");
        assertFailure(base().documentHighlights((context, offset) -> listWithNull()).build(),
                NullPointerException.class, null);
        assertFailure(base().references((context, offset, declaration) -> null).build(),
                NullPointerException.class, "references provider result");
        assertFailure(base().references((context, offset, declaration) -> listWithNull()).build(),
                NullPointerException.class, null);
        assertFailure(base().documentHighlights((context, offset) -> {
                    throw new IllegalStateException("boom");
                }).build(),
                IllegalStateException.class, "boom");
    }

    @Test
    @DisplayName("maps requested cancellation in a registered provider and in the derivation from references")
    void mapsRequestedCancellation() {
        try (CancellationSource requested = CancellationSource.create()) {
            final LanguageFeatures registered = base().documentHighlights((context, offset) -> {
                requested.cancel();
                context.cancellation().checkCancelled();
                return List.of();
            }).build();
            assertRequestedCancellation(registered, requested);
        }
        try (CancellationSource requested = CancellationSource.create()) {
            final LanguageFeatures derived = base().references((context, offset, declaration) -> {
                requested.cancel();
                context.cancellation().checkCancelled();
                return List.of();
            }).build();
            assertRequestedCancellation(derived, requested);
        }
    }

    @Test
    @DisplayName("a superseded handle cancels document highlights")
    void cancelsSupersededHandle() {
        final LanguageFeatures features = base()
                .references((context, offset, declaration) -> List.of())
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///old.st");
            final FileId file = StructureTestLanguage.open(host, path, "a");
            final Analysis old = host.snapshot();
            host.apply(WorkspaceChange.builder().setOverlay(path, "b", List.of()).build());

            assertThatThrownBy(() -> old.documentHighlights(new FilePosition(file, 0), Cancellation.NONE))
                    .isInstanceOfSatisfying(QueryCancelledException.class,
                            exception -> assertThat(exception.reason()).isSameAs(CancelReason.NEW_REVISION));
        }
    }

    @Test
    @DisplayName("ranges are UTF-16 offsets, so a highlight may cover a surrogate pair")
    void acceptsSurrogatePairRanges() {
        final LanguageFeatures features = base()
                .references((context, offset, declaration) -> List.of(
                        new FileRange(context.file(), TextRange.of(0, 2)),
                        new FileRange(context.file(), TextRange.of(3, 5))))
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(
                    host, VfsPath.of("mem:///pair.st"), "\uD801\uDC00 \uD801\uDC00");

            assertThat(host.snapshot().documentHighlights(new FilePosition(file, 5), Cancellation.NONE))
                    .containsExactly(
                            DocumentHighlight.text(TextRange.of(0, 2)),
                            DocumentHighlight.text(TextRange.of(3, 5)));
        }
    }

    /**
     * Starts a common language-feature builder.
     *
     * @return a builder with the structure syntax provider
     */
    @NotNull
    private static LanguageFeatures.Builder base() {
        return LanguageFeatures.builder("highlights").syntax(StructureTestLanguage.SYNTAX);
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
     * Requires a highlight request on the canonical fixture to fail under the document-highlight frame.
     *
     * @param features invalid feature registration
     * @param cause expected cause type
     * @param message expected cause message, or {@code null} when it is not checked
     */
    private static void assertFailure(@NotNull final LanguageFeatures features,
                                      @NotNull final Class<? extends Throwable> cause,
                                      @Nullable final String message) {
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///p.st"), StructureTestLanguage.TEXT);

            assertThatThrownBy(() -> host.snapshot().documentHighlights(new FilePosition(file, 0), Cancellation.NONE))
                    .isInstanceOfSatisfying(QueryFailedException.class, exception -> {
                        assertThat(exception.failedFrame().query()).isSameAs(FeatureOperations.DOCUMENT_HIGHLIGHTS);
                        assertThat(exception.failedFrame().description())
                                .isEqualTo("ide.documentHighlights of mem:///p.st");
                        assertThat(exception.getCause()).isInstanceOf(cause);
                        if (message != null) {
                            assertThat(exception.getCause()).hasMessage(message);
                        }
                    });
        }
    }

    /**
     * Requires a highlight request whose provider cancels its own token to report requested cancellation.
     *
     * @param features registration whose provider cancels {@code requested}
     * @param requested the request cancellation source
     */
    private static void assertRequestedCancellation(@NotNull final LanguageFeatures features,
                                                    @NotNull final CancellationSource requested) {
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///cancel.st"), "a");

            assertThatThrownBy(() -> host.snapshot().documentHighlights(
                    new FilePosition(file, 0), requested.token()))
                    .isInstanceOfSatisfying(QueryCancelledException.class,
                            exception -> assertThat(exception.reason()).isSameAs(CancelReason.REQUESTED));
        }
    }
}
