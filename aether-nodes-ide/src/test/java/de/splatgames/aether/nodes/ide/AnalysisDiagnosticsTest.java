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
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.ide.diagnostics.DiagnosticsProvider;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryException;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies diagnostic accumulation, provider firewalls and source mapping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class AnalysisDiagnosticsTest {

    /**
     * Failing dependency used to verify swallowed query-signal detection.
     */
    private static final QueryDef<String, String> FAILING_QUERY = QueryDef.of("diagnostic-failure",
            (context, key) -> {
                throw new IllegalStateException("nested failure");
            });

    @Test
    @DisplayName("maps included-file diagnostics and sorts them by canonical path")
    void mapsIncludedFileDiagnostics() {
        final VfsPath mainPath = VfsPath.of("mem:///a-main.tiny");
        final VfsPath includedPath = VfsPath.of("mem:///b.tiny");
        final FileLoader loader = (path, cancellation) -> path.equals(includedPath)
                ? new LoadedFile(SourceText.of(path.value(), "bad"), List.of()) : null;
        final DiagnosticsProvider provider = (context, diagnostics) -> {
            diagnostics.emit(Diagnostic.warning(context.unit().span(0, 1), "main"));
            final ResourceLookup.Found found = (ResourceLookup.Found) context.resolver()
                    .resolve("b.tiny", context.path().resource());
            final LoadResult.Loaded loaded = (LoadResult.Loaded) context.resolver()
                    .load(found.resource(), context.cancellation());
            final SourceUnit included = context.unit().map().addIncluded(
                    context.unit().span(0, 1), loaded.text(), found.resource());
            diagnostics.emit(Diagnostic.warning(included.span(0, 3), "included"));
        };
        try (AnalysisHost host = AnalysisHost.builder(features(provider)).fileLoader(loader).build()) {
            final FileId mainFile = open(host, mainPath, "i");

            final List<FileDiagnostic> result = host.snapshot().diagnostics(mainFile, Cancellation.NONE);

            assertThat(result).extracting(item -> item.diagnostic().message().toPlainString())
                    .containsExactly("main", "included");
            assertThat(result.getFirst().file()).isEqualTo(mainFile);
            final FileId includedFile = Objects.requireNonNull(host.snapshot().fileId(includedPath));
            assertThat(result.getLast().file()).isEqualTo(includedFile);
            assertThat(result.getLast().range()).isEqualTo(TextRange.of(0, 3));
            assertThat(host.snapshot().path(includedFile)).isEqualTo(includedPath);
        }
    }

    @Test
    @DisplayName("reanchors synthetic and unknown spans with one warning each")
    void reportsUnmappableLocations() {
        final DiagnosticsProvider provider = (context, diagnostics) -> {
            final SourceUnit synthetic = context.unit().map().addSynthetic(
                    SourceText.of("generated", "x"), "generated", null);
            diagnostics.emit(Diagnostic.warning(synthetic.span(0, 1), "synthetic"));
            diagnostics.emit(Diagnostic.warning(Span.of(1_000_000, 0, 0), "unknown"));
        };
        final VfsPath path = VfsPath.of("mem:///unmapped.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features(provider)).build()) {
            final FileId file = open(host, path, "a");

            final List<FileDiagnostic> result = host.snapshot().diagnostics(file, Cancellation.NONE);

            assertThat(result).hasSize(4);
            assertThat(result).extracting(FileDiagnostic::range)
                    .containsExactly(TextRange.of(0, 0), TextRange.of(0, 0),
                            TextRange.of(0, 0), TextRange.of(0, 0));
            assertThat(result).extracting(item -> item.diagnostic().code())
                    .containsExactly(null, IdeCodes.UNMAPPED_LOCATION, null, IdeCodes.UNMAPPED_LOCATION);
            assertThat(result).extracting(item -> item.diagnostic().message().toPlainString())
                    .containsExactly(
                            "synthetic",
                            "diagnostic location in generated does not belong to a workspace file",
                            "unknown",
                            "diagnostic location in #1000000 does not belong to a workspace file");
        }
    }

    @Test
    @DisplayName("accepts a locationless provider diagnostic without adding a warning")
    void acceptsLocationlessDiagnostics() {
        final DiagnosticsProvider provider = (context, diagnostics) -> diagnostics.emit(
                Diagnostic.builder(Severity.WARNING, Message.text("workspace warning")).build());
        final VfsPath path = VfsPath.of("mem:///locationless.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features(provider)).build()) {
            final FileId file = open(host, path, "a");

            final List<FileDiagnostic> result = host.snapshot().diagnostics(file, Cancellation.NONE);

            assertThat(result).singleElement().satisfies(item -> {
                assertThat(item.file()).isEqualTo(file);
                assertThat(item.range()).isEqualTo(TextRange.of(0, 0));
                assertThat(item.diagnostic().message().toPlainString()).isEqualTo("workspace warning");
                assertThat(item.diagnostic().code()).isNull();
            });
        }
    }

    @Test
    @DisplayName("includes parse diagnostics exactly once across edits")
    void includesParseDiagnosticsOnce() {
        final DiagnosticsProvider provider = (context, diagnostics) -> diagnostics.emit(
                Diagnostic.warning(context.unit().span(0, 0), "provider"));
        final VfsPath path = VfsPath.of("mem:///parse.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features(provider)).build()) {
            final FileId file = open(host, path, "!");

            final List<FileDiagnostic> erroneous = host.snapshot().diagnostics(file, Cancellation.NONE);
            assertThat(erroneous).hasSize(2);
            assertThat(erroneous).extracting(item -> item.diagnostic().message().toPlainString())
                    .contains("provider");
            assertThat(erroneous).filteredOn(item -> item.diagnostic().code() != null).hasSize(1);
            assertThat(IdeQueries.PARSE.backdates()).isFalse();

            host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
            final List<FileDiagnostic> fixed = host.snapshot().diagnostics(file, Cancellation.NONE);
            assertThat(fixed).singleElement().satisfies(item ->
                    assertThat(item.diagnostic().message().toPlainString()).isEqualTo("provider"));
        }
    }

    @Test
    @DisplayName("reports over-limit documents without calling the syntax provider")
    void reportsOversizedDocument() {
        final AtomicInteger parses = new AtomicInteger();
        final SyntaxProvider syntax = (text, sources, unit, diagnostics, cancellation) -> {
            parses.incrementAndGet();
            return HostTestLanguage.SYNTAX.parse(text, sources, unit, diagnostics, cancellation);
        };
        final LanguageFeatures features = LanguageFeatures.builder("tiny").syntax(syntax).build();
        final IdeLimits limits = IdeLimits.defaults().withMaxDocumentLength(10);
        final VfsPath path = VfsPath.of("mem:///big.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features).limits(limits).build()) {
            final FileId file = open(host, path, "12345678901");
            final Analysis oversized = host.snapshot();

            assertThat(oversized.parse(file, Cancellation.NONE)).isNull();
            assertThat(oversized.diagnostics(file, Cancellation.NONE)).singleElement().satisfies(item -> {
                assertThat(item.range()).isEqualTo(TextRange.of(0, 0));
                assertThat(item.diagnostic().code()).isSameAs(IdeCodes.DOCUMENT_TOO_LARGE);
                assertThat(item.diagnostic().message().toPlainString()).isEqualTo(
                        "mem:///big.tiny has 11 characters, more than the limit of 10; "
                                + "language features are disabled");
            });
            assertThat(parses).hasValue(0);

            host.apply(WorkspaceChange.builder().setOverlay(path, "1234567890", List.of()).build());
            assertThat(host.snapshot().parse(file, Cancellation.NONE)).isNotNull();
            assertThat(parses).hasValue(1);
        }
    }

    @Test
    @DisplayName("converts syntax failures at the diagnostics boundary and later recovers")
    void handlesSyntaxProviderFailures() {
        final AtomicBoolean fail = new AtomicBoolean(true);
        final SyntaxProvider syntax = (text, sources, unit, diagnostics, cancellation) -> {
            if (fail.get()) {
                throw new IllegalStateException("boom");
            }
            return HostTestLanguage.SYNTAX.parse(text, sources, unit, diagnostics, cancellation);
        };
        final LanguageFeatures features = LanguageFeatures.builder("tiny").syntax(syntax).build();
        final VfsPath path = VfsPath.of("mem:///provider.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final FileId file = open(host, path, "a");

            assertThatThrownBy(() -> host.snapshot().parse(file, Cancellation.NONE))
                    .isInstanceOfSatisfying(QueryFailedException.class,
                            exception -> assertThat(exception.getCause())
                                    .isInstanceOf(IllegalStateException.class)
                                    .hasMessage("boom"));
            assertThat(host.snapshot().diagnostics(file, Cancellation.NONE)).singleElement().satisfies(item -> {
                assertThat(item.diagnostic().code()).isSameAs(IdeCodes.PROVIDER_FAILED);
                assertThat(item.range()).isEqualTo(TextRange.of(0, 0));
                assertThat(item.diagnostic().message().toPlainString()).isEqualTo(
                        "diagnostics provider failed for mem:///provider.tiny: "
                                + "java.lang.IllegalStateException: boom");
            });

            fail.set(false);
            host.apply(WorkspaceChange.builder().setOverlay(path, "b", List.of()).build());
            assertThat(host.snapshot().parse(file, Cancellation.NONE)).isNotNull();
            assertThat(host.snapshot().diagnostics(file, Cancellation.NONE)).isEmpty();
        }
    }

    @Test
    @DisplayName("converts unexpected cancellation from user code into provider failures")
    void convertsUnexpectedUserCancellation() {
        final VfsPath diagnosticsPath = VfsPath.of("mem:///diagnostics-cancelled.tiny");
        final AtomicInteger diagnosticsCalls = new AtomicInteger();
        final DiagnosticsProvider diagnosticsProvider = (context, diagnostics) -> {
            diagnosticsCalls.incrementAndGet();
            throw CancelledException.shared();
        };
        try (AnalysisHost host = AnalysisHost.builder(features(diagnosticsProvider)).build()) {
            final FileId file = open(host, diagnosticsPath, "a");

            assertThat(host.snapshot().diagnostics(file, Cancellation.NONE)).singleElement().satisfies(item -> {
                assertThat(item.diagnostic().code()).isSameAs(IdeCodes.PROVIDER_FAILED);
                assertThat(item.diagnostic().message().toPlainString())
                        .contains("de.splatgames.aether.nodes.control.CancelledException");
            });
            assertThat(host.snapshot().diagnostics(file, Cancellation.NONE)).isNotEmpty();
            assertThat(diagnosticsCalls).hasValue(1);
        }

        final VfsPath syntaxPath = VfsPath.of("mem:///syntax-cancelled.tiny");
        final SyntaxProvider syntaxProvider = (text, sources, unit, diagnostics, cancellation) -> {
            throw CancelledException.shared();
        };
        try (AnalysisHost host = AnalysisHost.builder(
                LanguageFeatures.builder("tiny").syntax(syntaxProvider).build()).build()) {
            final FileId file = open(host, syntaxPath, "a");

            assertThatThrownBy(() -> host.snapshot().parse(file, Cancellation.NONE))
                    .isInstanceOfSatisfying(QueryFailedException.class,
                            exception -> assertThat(exception.getCause()).isSameAs(CancelledException.shared()));
            assertThat(host.snapshot().diagnostics(file, Cancellation.NONE)).singleElement().satisfies(item -> {
                assertThat(item.diagnostic().code()).isSameAs(IdeCodes.PROVIDER_FAILED);
                assertThat(item.diagnostic().message().toPlainString())
                        .contains("de.splatgames.aether.nodes.control.CancelledException");
            });
        }

        final VfsPath loaderPath = VfsPath.of("file:///workspace/loader-cancelled.tiny");
        final FileLoader loader = (path, cancellation) -> {
            throw CancelledException.shared();
        };
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).fileLoader(loader).build()) {
            host.apply(WorkspaceChange.builder().diskChanged(loaderPath).build());
            final FileId file = Objects.requireNonNull(host.snapshot().fileId(loaderPath));

            assertThatThrownBy(() -> host.snapshot().parse(file, Cancellation.NONE))
                    .isInstanceOfSatisfying(QueryFailedException.class,
                            exception -> assertThat(exception.getCause()).isSameAs(CancelledException.shared()));
            assertThat(host.snapshot().diagnostics(file, Cancellation.NONE)).singleElement().satisfies(item -> {
                assertThat(item.diagnostic().code()).isSameAs(IdeCodes.PROVIDER_FAILED);
                assertThat(item.diagnostic().message().toPlainString())
                        .contains("de.splatgames.aether.nodes.control.CancelledException");
            });
        }
    }

    @Test
    @DisplayName("rejects syntax results for different text and source units")
    void rejectsInvalidSyntaxResults() {
        final VfsPath textPath = VfsPath.of("mem:///wrong-text.tiny");
        final SyntaxProvider wrongText = (text, sources, unit, diagnostics, cancellation) ->
                new ParsedFile(SourceText.of("other", text.asString()),
                        HostTestLanguage.LANGUAGE.parse(unit, diagnostics, cancellation));
        try (AnalysisHost host = AnalysisHost.builder(
                LanguageFeatures.builder("tiny").syntax(wrongText).build()).build()) {
            final FileId file = open(host, textPath, "a");
            assertInvalidParse(host, file, "the syntax provider returned a parsed file for different text");
        }

        final VfsPath unitPath = VfsPath.of("mem:///wrong-unit.tiny");
        final SyntaxProvider wrongUnit = (text, sources, unit, diagnostics, cancellation) -> {
            final SourceUnit other = sources.addRoot(text);
            return new ParsedFile(text, HostTestLanguage.LANGUAGE.parse(other, diagnostics, cancellation));
        };
        try (AnalysisHost host = AnalysisHost.builder(
                LanguageFeatures.builder("tiny").syntax(wrongUnit).build()).build()) {
            final FileId file = open(host, unitPath, "a");
            assertInvalidParse(host, file,
                    "the syntax provider returned a tree that is not attached to the file's unit");
        }
    }

    @Test
    @DisplayName("keeps emitted diagnostics before a provider failure and memoizes the result")
    void keepsDiagnosticsBeforeProviderFailure() {
        final AtomicInteger calls = new AtomicInteger();
        final DiagnosticsProvider provider = (context, diagnostics) -> {
            calls.incrementAndGet();
            diagnostics.emit(Diagnostic.warning(context.unit().span(0, 0), "before failure"));
            throw new IllegalArgumentException("provider boom");
        };
        final VfsPath path = VfsPath.of("mem:///diagnostics-failure.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features(provider)).build()) {
            final FileId file = open(host, path, "!");
            final Analysis analysis = host.snapshot();

            final List<FileDiagnostic> first = analysis.diagnostics(file, Cancellation.NONE);
            final List<FileDiagnostic> second = analysis.diagnostics(file, Cancellation.NONE);

            assertThat(first).isEqualTo(second).hasSize(3);
            assertThat(first).extracting(item -> item.diagnostic().message().toPlainString())
                    .contains("before failure",
                            "diagnostics provider failed for mem:///diagnostics-failure.tiny: "
                                    + "java.lang.IllegalArgumentException: provider boom");
            assertThat(first).filteredOn(item -> item.diagnostic().code() == IdeCodes.PROVIDER_FAILED).hasSize(1);
            assertThat(calls).hasValue(1);
        }
    }

    @Test
    @DisplayName("discards partial diagnostics when a provider swallows a query signal")
    void detectsSwallowedQueryFailures() {
        final DiagnosticsProvider provider = (context, diagnostics) -> {
            diagnostics.emit(Diagnostic.warning(context.unit().span(0, 0), "partial"));
            try {
                context.query(FAILING_QUERY, "key");
            } catch (final QueryException ignored) {
                // Deliberately violates the provider contract; the engine must preserve the signal.
            }
        };
        final VfsPath path = VfsPath.of("mem:///swallowed.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features(provider)).build()) {
            final FileId file = open(host, path, "a");

            final List<FileDiagnostic> result = host.snapshot().diagnostics(file, Cancellation.NONE);

            assertThat(result).singleElement().satisfies(item -> {
                assertThat(item.diagnostic().code()).isSameAs(IdeCodes.PROVIDER_FAILED);
                assertThat(item.diagnostic().message().toPlainString())
                        .doesNotContain("partial")
                        .contains("java.lang.IllegalStateException: nested failure");
            });
        }
    }

    @Test
    @DisplayName("anchors locationless load diagnostics at the loaded file start")
    void anchorsLoadDiagnostics() {
        final Diagnostic loadWarning = Diagnostic.builder(Severity.WARNING, Message.text("decoded with fallback"))
                .build();
        final VfsPath path = VfsPath.of("file:///workspace/load.tiny");
        final FileLoader loader = (requested, cancellation) -> new LoadedFile(
                SourceText.of("other", "a"), List.of(loadWarning));
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).fileLoader(loader).build()) {
            host.apply(WorkspaceChange.builder().diskChanged(path).build());
            final FileId file = Objects.requireNonNull(host.snapshot().fileId(path));

            assertThat(host.snapshot().diagnostics(file, Cancellation.NONE)).singleElement().satisfies(item -> {
                assertThat(item.range()).isEqualTo(TextRange.of(0, 0));
                assertThat(item.diagnostic().message().toPlainString()).isEqualTo("decoded with fallback");
            });
        }
    }

    @Test
    @DisplayName("retries loader failures and converts them at the diagnostics boundary")
    void retriesLoaderFailures() {
        final AtomicInteger calls = new AtomicInteger();
        final VfsPath path = VfsPath.of("file:///workspace/failure.tiny");
        final FileLoader loader = (requested, cancellation) -> {
            calls.incrementAndGet();
            throw new IllegalStateException("disk unavailable");
        };
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).fileLoader(loader).build()) {
            host.apply(WorkspaceChange.builder().diskChanged(path).build());
            final FileId file = Objects.requireNonNull(host.snapshot().fileId(path));

            assertThatThrownBy(() -> host.snapshot().parse(file, Cancellation.NONE))
                    .isInstanceOf(QueryFailedException.class);
            assertThatThrownBy(() -> host.snapshot().parse(file, Cancellation.NONE))
                    .isInstanceOf(QueryFailedException.class);
            assertThat(calls).hasValue(2);
            assertThat(host.snapshot().diagnostics(file, Cancellation.NONE)).singleElement().satisfies(item -> {
                assertThat(item.diagnostic().code()).isSameAs(IdeCodes.PROVIDER_FAILED);
                assertThat(item.diagnostic().message().toPlainString())
                        .isEqualTo("diagnostics provider failed for file:///workspace/failure.tiny: "
                                + "java.lang.IllegalStateException: disk unavailable");
            });
            assertThat(calls).hasValue(3);
        }
    }

    @Test
    @DisplayName("keeps CRLF and UTF-16 surrogate-pair offsets exact")
    void preservesUtf16Offsets() {
        final DiagnosticsProvider provider = (context, diagnostics) ->
                diagnostics.emit(Diagnostic.warning(context.unit().span(4, 6), "astral"));
        final VfsPath path = VfsPath.of("mem:///unicode.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features(provider)).build()) {
            final FileId file = open(host, path, "a\r\nb𐐀");
            final Analysis analysis = host.snapshot();

            assertThat(analysis.text(file).asString()).isEqualTo("a\r\nb𐐀");
            assertThat(analysis.diagnostics(file, Cancellation.NONE))
                    .filteredOn(item -> item.diagnostic().message().toPlainString().equals("astral"))
                    .singleElement()
                    .satisfies(item -> assertThat(item.range()).isEqualTo(TextRange.of(4, 6)));
        }
    }

    /**
     * Creates ordinary test features with one diagnostics provider.
     *
     * @param provider the provider to install
     * @return fresh immutable test features
     */
    @NotNull
    private static LanguageFeatures features(@NotNull final DiagnosticsProvider provider) {
        return LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .diagnostics(provider)
                .build();
    }

    /**
     * Opens one overlay and returns its assigned id.
     *
     * @param host the host to update
     * @param path the overlay path
     * @param text the complete overlay text
     * @return the assigned file id
     */
    @NotNull
    private static FileId open(@NotNull final AnalysisHost host, @NotNull final VfsPath path,
                               @NotNull final String text) {
        host.apply(WorkspaceChange.builder().setOverlay(path, text, List.of()).build());
        return Objects.requireNonNull(host.snapshot().fileId(path));
    }

    /**
     * Requires parse failure with one exact provider-contract cause message.
     *
     * @param host the host under test
     * @param file the open file
     * @param message the expected cause message
     */
    private static void assertInvalidParse(@NotNull final AnalysisHost host, @NotNull final FileId file,
                                           @NotNull final String message) {
        assertThatThrownBy(() -> host.snapshot().parse(file, Cancellation.NONE))
                .isInstanceOfSatisfying(QueryFailedException.class,
                        exception -> assertThat(exception.getCause())
                                .isInstanceOf(IllegalStateException.class)
                                .hasMessage(message));
        assertThat(host.snapshot().diagnostics(file, Cancellation.NONE)).singleElement().satisfies(item -> {
            assertThat(item.diagnostic().code()).isSameAs(IdeCodes.PROVIDER_FAILED);
            assertThat(item.diagnostic().message().toPlainString()).contains(message);
        });
    }
}
