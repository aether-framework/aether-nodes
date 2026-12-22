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
import de.splatgames.aether.nodes.ide.format.FormattingOptions;
import de.splatgames.aether.nodes.ide.format.FormattingProvider;
import de.splatgames.aether.nodes.ide.internal.FeatureOperations;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies whole-document and range formatting analysis boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class AnalysisFormatTest {

    @Test
    @DisplayName("returns minimal line-aligned replacements that reproduce formatted text")
    void computesMinimalReplacements() {
        assertFormatted("a {\nb\n  c\n}\n", "a {\n  b\n  c\n}\n",
                List.of(new TextReplacement(TextRange.of(4, 6), "  b\n")));
        assertFormatted("a\r\nb", "a\nb",
                List.of(new TextReplacement(TextRange.of(0, 3), "a\n")));
        assertFormatted("", "a\n",
                List.of(new TextReplacement(TextRange.of(0, 0), "a\n")));
        assertFormatted("same\n", "same\n", List.of());
    }

    @Test
    @DisplayName("uses default range formatting and keeps only hunks touching selected lines")
    void derivesRangeFormatting() {
        final AtomicInteger calls = new AtomicInteger();
        final LanguageFeatures features = base()
                .formatting((context, options) -> {
                    calls.incrementAndGet();
                    return "X\ny\nZ\n";
                })
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///range.st"), "x\ny\nz\n");

            assertThat(host.snapshot().format(
                    file, TextRange.of(4, 5), FormattingOptions.defaults(), Cancellation.NONE))
                    .containsExactly(new TextReplacement(TextRange.of(4, 6), "Z\n"));
            assertThat(calls).hasValue(1);
            assertThat(features.supports(LanguageFeatures.Feature.RANGE_FORMATTING)).isTrue();
        }
    }

    @Test
    @DisplayName("retains insertion replacements at caret ranges through the analysis host")
    void retainsInsertionReplacementsAtCaretRanges() {
        assertRangeFormatted("x\n", "x\n\n", TextRange.of(2, 2),
                List.of(new TextReplacement(TextRange.of(2, 2), "\n")));
        assertRangeFormatted("x\ny", "x\ny\n", TextRange.of(3, 3),
                List.of(new TextReplacement(TextRange.of(2, 3), "y\n")));
        assertRangeFormatted("", "a\n", TextRange.of(0, 0),
                List.of(new TextReplacement(TextRange.of(0, 0), "a\n")));
    }

    @Test
    @DisplayName("calls a range override with the exact range and options")
    void callsRangeOverride() {
        final RecordingFormatter formatter = new RecordingFormatter();
        final FormattingOptions options = FormattingOptions.defaults()
                .withTrimTrailingWhitespace(true)
                .withInsertFinalNewline(true)
                .withTrimFinalNewlines(true);
        final LanguageFeatures features = base().formatting(formatter).build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///override.st"), "x\ny\nz\n");
            final TextRange range = TextRange.of(4, 5);

            assertThat(host.snapshot().format(file, range, options, Cancellation.NONE))
                    .containsExactly(new TextReplacement(TextRange.of(4, 6), "Z\n"));
            assertThat(formatter.range).hasValue(range);
            assertThat(formatter.options).hasValue(options);
            assertThat(formatter.wholeCalls).hasValue(0);
        }
    }

    @Test
    @DisplayName("returns empty results without parsing for missing, absent and over-limit formatting")
    void skipsUnavailableFormatting() {
        final AtomicInteger parses = new AtomicInteger();
        final AtomicInteger calls = new AtomicInteger();
        final SyntaxProvider syntax = (text, sources, unit, diagnostics, cancellation) -> {
            parses.incrementAndGet();
            return StructureTestLanguage.SYNTAX.parse(text, sources, unit, diagnostics, cancellation);
        };
        final LanguageFeatures none = LanguageFeatures.builder("none").syntax(syntax).build();
        try (AnalysisHost host = StructureTestLanguage.host(none)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///none.st"), "a");

            assertThat(host.snapshot().format(
                    file, null, FormattingOptions.defaults(), Cancellation.NONE)).isEmpty();
            assertThat(parses).hasValue(0);
            assertThatIllegalArgumentException().isThrownBy(() -> host.snapshot().format(
                    file, TextRange.of(0, 2), FormattingOptions.defaults(), Cancellation.NONE));
            assertThat(parses).hasValue(0);
        }

        final LanguageFeatures formatter = base().formatting((context, options) -> {
            calls.incrementAndGet();
            return context.text().asString();
        }).build();
        try (AnalysisHost absent = AnalysisHost.builder(formatter)
                .fileLoader((path, cancellation) -> null)
                .build()) {
            final VfsPath path = VfsPath.of("file:///absent.st");
            absent.apply(WorkspaceChange.builder().diskChanged(path).build());
            final FileId file = Objects.requireNonNull(absent.snapshot().fileId(path));
            assertThat(absent.snapshot().format(
                    file, TextRange.of(0, 100), FormattingOptions.defaults(), Cancellation.NONE)).isEmpty();
        }
        try (AnalysisHost limited = AnalysisHost.builder(formatter)
                .limits(IdeLimits.defaults().withMaxDocumentLength(3))
                .build()) {
            final FileId file = StructureTestLanguage.open(limited, VfsPath.of("mem:///large.st"), "a b c");
            assertThat(limited.snapshot().format(
                    file, TextRange.of(0, 100), FormattingOptions.defaults(), Cancellation.NONE)).isEmpty();
        }
        assertThat(calls).hasValue(0);
    }

    @Test
    @DisplayName("validates range and null arguments without wrapping caller misuse")
    void validatesArguments() {
        final LanguageFeatures features = base()
                .formatting((context, options) -> context.text().asString())
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///args.st"), "abcdef");
            final Analysis analysis = host.snapshot();

            assertThatIllegalArgumentException().isThrownBy(() -> analysis.format(
                            file, TextRange.of(0, 7), FormattingOptions.defaults(), Cancellation.NONE))
                    .withMessage("format range ends beyond text length: 7 > 6");
            assertThatIllegalArgumentException().isThrownBy(() -> analysis.format(
                            new FileId(999), null, FormattingOptions.defaults(), Cancellation.NONE))
                    .withMessage("unknown file FileId[index=999]");
            assertThatNullPointerException().isThrownBy(() ->
                            analysis.format(file, null, null, Cancellation.NONE))
                    .withMessage("options");
            assertThatNullPointerException().isThrownBy(() ->
                            analysis.format(file, null, FormattingOptions.defaults(), null))
                    .withMessage("cancellation");
        }
    }

    @Test
    @DisplayName("treats null or over-limit formatted text according to provider contracts")
    void handlesProviderTextContracts() {
        final LanguageFeatures unavailable = base().formatting((context, options) -> null).build();
        try (AnalysisHost host = StructureTestLanguage.host(unavailable)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///null.st"), "a");
            assertThat(host.snapshot().format(
                    file, null, FormattingOptions.defaults(), Cancellation.NONE)).isEmpty();
        }

        final LanguageFeatures tooLarge = base().formatting((context, options) -> "123456789").build();
        try (AnalysisHost host = AnalysisHost.builder(tooLarge)
                .limits(IdeLimits.defaults().withMaxDocumentLength(8))
                .build()) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///limit.st"), "a b");
            assertThatThrownBy(() -> host.snapshot().format(
                    file, null, FormattingOptions.defaults(), Cancellation.NONE))
                    .isInstanceOfSatisfying(QueryFailedException.class, exception -> {
                        assertThat(exception.failedFrame().query()).isSameAs(FeatureOperations.FORMAT);
                        assertThat(exception.getCause()).isInstanceOf(IllegalArgumentException.class)
                                .hasMessage("formatted text exceeds the document limit: 9 > 8");
                    });
        }
    }

    @Test
    @DisplayName("collapses more than one thousand changed lines into one replacement")
    void capsDiffOperations() {
        final String current = "x\n".repeat(2_002);
        final String formatted = "y\n".repeat(2_002);
        final LanguageFeatures features = base().formatting((context, options) -> formatted).build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///cap.st"), current);

            assertThat(host.snapshot().format(file, null, FormattingOptions.defaults(), Cancellation.NONE))
                    .containsExactly(new TextReplacement(TextRange.of(0, 4_004), formatted));
        }
    }

    @Test
    @DisplayName("retains a complete adjacent-line hunk when the range touches its second line")
    void keepsCrossBoundaryHunkWhole() {
        final String formatted = "a b\nc d\n";
        final LanguageFeatures features = base().formatting((context, options) -> formatted).build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///hunk.st"), "a  b\nc  d\n");

            assertThat(host.snapshot().format(
                    file, TextRange.of(6, 7), FormattingOptions.defaults(), Cancellation.NONE))
                    .containsExactly(new TextReplacement(TextRange.of(0, 10), formatted));
        }
    }

    @Test
    @DisplayName("cancels a running formatter when a newer revision is applied")
    void cancelsRunningFormatOnRevision() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch writerStarted = new CountDownLatch(1);
        final LanguageFeatures features = base().formatting((context, options) -> {
            entered.countDown();
            try {
                if (!writerStarted.await(60, TimeUnit.SECONDS)) {
                    throw new AssertionError("revision writer did not start within 2 seconds");
                }
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("format cancellation coordination was interrupted", exception);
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
            final Future<List<TextReplacement>> reader = executor.submit(() ->
                    analysis.format(file, null, FormattingOptions.defaults(), Cancellation.NONE));
            assertThat(entered.await(60, TimeUnit.SECONDS)).as("formatter did not start").isTrue();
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
    @DisplayName("superseded handles cancel formatting and equal hosts return equal edits")
    void cancelsSupersededAndStaysDeterministic() {
        final LanguageFeatures features = base().formatting((context, options) -> "A\n").build();
        try (AnalysisHost leftHost = StructureTestLanguage.host(features);
             AnalysisHost rightHost = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///same.st");
            final FileId leftFile = StructureTestLanguage.open(leftHost, path, "a\n");
            final FileId rightFile = StructureTestLanguage.open(rightHost, path, "a\n");
            final Analysis left = leftHost.snapshot();
            final Analysis right = rightHost.snapshot();

            assertThat(left.format(leftFile, null, FormattingOptions.defaults(), Cancellation.NONE))
                    .isEqualTo(right.format(rightFile, null, FormattingOptions.defaults(), Cancellation.NONE));
            leftHost.apply(WorkspaceChange.builder().setOverlay(path, "b\n", List.of()).build());
            assertThatThrownBy(() -> left.format(
                    leftFile, null, FormattingOptions.defaults(), Cancellation.NONE))
                    .isInstanceOfSatisfying(QueryCancelledException.class,
                            exception -> assertThat(exception.reason()).isSameAs(CancelReason.NEW_REVISION));
            assertThat(leftHost.openSnapshots()).isZero();
        }
    }

    /**
     * Runs one range-formatting fixture through the analysis host and checks its literal expected edits.
     *
     * @param current current text
     * @param formatted provider text
     * @param range current-text range sent to the provider
     * @param expected literal expected replacements
     */
    private static void assertRangeFormatted(@NotNull final String current,
                                             @NotNull final String formatted,
                                             @NotNull final TextRange range,
                                             @NotNull final List<TextReplacement> expected) {
        final LanguageFeatures features = base().formatting((context, options) -> formatted).build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///range-insertion.st"), current);

            assertThat(host.snapshot().format(file, range, FormattingOptions.defaults(), Cancellation.NONE))
                    .containsExactlyElementsOf(expected);
        }
    }

    /**
     * Runs one whole-document formatting fixture and checks application of its literal expected edits.
     *
     * @param current current text
     * @param formatted provider text
     * @param expected literal expected replacements
     */
    private static void assertFormatted(@NotNull final String current,
                                        @NotNull final String formatted,
                                        @NotNull final List<TextReplacement> expected) {
        final LanguageFeatures features = base().formatting((context, options) -> formatted).build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final FileId file = StructureTestLanguage.open(host, VfsPath.of("mem:///fixture.st"), current);
            final List<TextReplacement> replacements = host.snapshot().format(
                    file, null, FormattingOptions.defaults(), Cancellation.NONE);

            assertThat(replacements).containsExactlyElementsOf(expected).isUnmodifiable();
            assertThat(apply(current, replacements)).isEqualTo(formatted);
        }
    }

    /**
     * Applies old-coordinate replacements from last to first.
     *
     * @param text current text
     * @param replacements sorted non-overlapping replacements
     * @return transformed text
     */
    @NotNull
    private static String apply(@NotNull final String text,
                                @NotNull final List<TextReplacement> replacements) {
        final StringBuilder result = new StringBuilder(text);
        for (int index = replacements.size() - 1; index >= 0; index--) {
            final TextReplacement replacement = replacements.get(index);
            result.replace(replacement.range().start(), replacement.range().end(), replacement.newText());
        }
        return result.toString();
    }

    /**
     * Starts a common language-feature builder.
     *
     * @return a builder with the structure syntax provider
     */
    @NotNull
    private static LanguageFeatures.Builder base() {
        return LanguageFeatures.builder("format").syntax(StructureTestLanguage.SYNTAX);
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
     * Records which formatting entry point and values the host invokes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingFormatter implements FormattingProvider {

        /**
         * Whole-document invocation count.
         */
        @NotNull
        private final AtomicInteger wholeCalls = new AtomicInteger();

        /**
         * Exact range received by range formatting.
         */
        @NotNull
        private final AtomicReference<TextRange> range = new AtomicReference<>();

        /**
         * Exact options received by range formatting.
         */
        @NotNull
        private final AtomicReference<FormattingOptions> options = new AtomicReference<>();

        /**
         * Records an unexpected whole-document call.
         *
         * @param context active request context
         * @param options client formatting preferences
         * @return unchanged current text
         */
        @NotNull
        @Override
        public String format(@NotNull final FeatureContext context,
                             @NotNull final FormattingOptions options) {
            this.wholeCalls.incrementAndGet();
            return context.text().asString();
        }

        /**
         * Records the exact range request and returns complete formatted text.
         *
         * @param context active request context
         * @param range requested current-text range
         * @param options client formatting preferences
         * @return complete text with first and third lines changed
         */
        @Nullable
        @Override
        public String formatRange(@NotNull final FeatureContext context,
                                  @NotNull final TextRange range,
                                  @NotNull final FormattingOptions options) {
            this.range.set(range);
            this.options.set(options);
            return "X\ny\nZ\n";
        }
    }
}
