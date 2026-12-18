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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Deduplication;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceLimit;
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.MalformedInputPolicy;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies source-value conversion into diagnostics, notes, anchors and proofs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceReportsTest {

    @Test
    @DisplayName("loadFailed reports an I/O problem as AN0001 without an anchor")
    void loadFailedReportsIoAsAn0001() {
        final Diagnostics diagnostics = Diagnostics.create();
        final ErrorReported proof = SourceReports.loadFailed(diagnostics,
                new LoadProblem("app.cfg", LoadProblem.Kind.IO, -1, "no such file"), null);
        final Diagnostic diagnostic = only(diagnostics.finish());

        assertAll(
                () -> assertThat(proof).isNotNull(),
                () -> assertThat(diagnostic.code()).isSameAs(SourceCodes.CANNOT_READ),
                () -> assertThat(diagnostic.severity()).isEqualTo(Severity.ERROR),
                () -> assertThat(diagnostic.anchorSpan()).isNull(),
                () -> assertThat(diagnostic.labels()).isEmpty(),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("cannot read app.cfg: no such file"));
    }

    @Test
    @DisplayName("loadFailed uses the reason rather than the ambiguous size offset for AN0002")
    void loadFailedReportsSizeAsAn0002() {
        assertAll(
                () -> assertThat(loadMessage(new LoadProblem(
                        "x", LoadProblem.Kind.TOO_LARGE, 2, "more than 2 bytes")))
                        .isEqualTo("x is too large: more than 2 bytes"),
                () -> assertThat(loadMessage(new LoadProblem(
                        "x", LoadProblem.Kind.TOO_LARGE, 4_096,
                        "decoded text exceeds maximum supported length")))
                        .isEqualTo("x is too large: decoded text exceeds maximum supported length"));
    }

    @Test
    @DisplayName("loadFailed reports a real malformed UTF-8 input as AN0003")
    void loadFailedReportsMalformedInputAsAn0003() {
        final LoadResult result = SourceLoader.strict().decode(
                "app.cfg", new byte[]{'a', (byte) 0xC3, 'b'});
        final LoadProblem problem = ((LoadResult.Failed) result).problem();
        final Diagnostics diagnostics = Diagnostics.create();

        SourceReports.loadFailed(diagnostics, problem, null);
        final Diagnostic diagnostic = only(diagnostics.finish());

        assertAll(
                () -> assertThat(diagnostic.code()).isSameAs(SourceCodes.MALFORMED_INPUT),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("app.cfg contains malformed input at byte 1: C3"));
    }

    @Test
    @DisplayName("loadFailed preserves a resolver's negative malformed-input byte offset")
    void loadFailedPreservesNegativeMalformedInputOffset() {
        final String message = loadMessage(new LoadProblem(
                "app.cfg", LoadProblem.Kind.MALFORMED_INPUT, -1, "offset unavailable"));

        assertThat(message).isEqualTo("app.cfg contains malformed input at byte -1: offset unavailable");
    }

    @Test
    @DisplayName("loadFailed reports an unmappable character as AN0004")
    void loadFailedReportsUnmappableCharacterAsAn0004() {
        final Diagnostics diagnostics = Diagnostics.create();
        SourceReports.loadFailed(diagnostics,
                new LoadProblem("app.cfg", LoadProblem.Kind.UNMAPPABLE_CHARACTER, 0, "A1 FF"), null);
        final Diagnostic diagnostic = only(diagnostics.finish());

        assertAll(
                () -> assertThat(diagnostic.code()).isSameAs(SourceCodes.UNMAPPABLE_CHARACTER),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "app.cfg contains a character that cannot be decoded at byte 0: A1 FF"));
    }

    @Test
    @DisplayName("Big5 decoding reports the platform's unmappable character through AN0004 when Big5 is available")
    void loadFailedReportsBig5UnmappableCharacterEndToEnd() {
        assumeTrue(Charset.isSupported("Big5"), "Big5 is needed for the unmappable-character decode path");
        final LoadResult result = SourceLoader.strict()
                .withCharset(Charset.forName("Big5"))
                .decode("app.cfg", new byte[]{(byte) 0xA1, (byte) 0xFF});
        final LoadProblem problem = ((LoadResult.Failed) result).problem();

        assertThat(loadMessage(problem))
                .isEqualTo("app.cfg contains a character that cannot be decoded at byte 0: A1 FF");
    }

    @Test
    @DisplayName("loadFailed reports a contradictory byte-order mark as AN0006 with help")
    void loadFailedReportsByteOrderMarkAsAn0006WithHelp() {
        final LoadResult result = SourceLoader.strict().decode(
                "app.cfg", new byte[]{(byte) 0xFF, (byte) 0xFE, 'a', 0});
        final LoadProblem problem = ((LoadResult.Failed) result).problem();
        final Diagnostics diagnostics = Diagnostics.create();

        SourceReports.loadFailed(diagnostics, problem, null);
        final Diagnostic diagnostic = only(diagnostics.finish());

        assertAll(
                () -> assertThat(diagnostic.code()).isSameAs(SourceCodes.UNEXPECTED_BYTE_ORDER_MARK),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "app.cfg starts with an unexpected byte order mark: "
                                + "UTF-16LE byte order mark, but decoding as UTF-8"),
                () -> assertThat(diagnostic.notes()).singleElement().satisfies(note -> {
                    assertThat(note.kind()).isEqualTo(NoteKind.HELP);
                    assertThat(note.message().toPlainString()).isEqualTo(
                            "save the file in the configured charset, or configure the charset named by the mark");
                }));
    }

    @Test
    @DisplayName("loadFailed anchors the diagnostic at the supplied span")
    void loadFailedAnchorsAtTheGivenSite() {
        final Span site = sourceSpan();
        final Diagnostics diagnostics = Diagnostics.create();

        SourceReports.loadFailed(diagnostics,
                new LoadProblem("app.cfg", LoadProblem.Kind.IO, -1, "unreadable"), site);
        final Diagnostic diagnostic = only(diagnostics.finish());

        assertAll(
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(site),
                () -> assertThat(diagnostic.labels()).hasSize(1),
                () -> assertThat(diagnostic.labels().getFirst().isPrimary()).isTrue());
    }

    @Test
    @DisplayName("loadFailed normalizes blank and multiline text without altering braces or surrogate pairs")
    void loadFailedNormalizesBlankAndMultiLineText() {
        assertAll(
                () -> assertThat(loadMessage(new LoadProblem(
                        "x", LoadProblem.Kind.IO, -1, "")))
                        .isEqualTo("cannot read x: no detail"),
                () -> assertThat(loadMessage(new LoadProblem(
                        " \t", LoadProblem.Kind.IO, -1, "reason")))
                        .isEqualTo("cannot read <unnamed>: reason"),
                () -> assertThat(loadMessage(new LoadProblem(
                        "a.cfg", LoadProblem.Kind.IO, -1, "IOException: /a/b\n  caused by: /c")))
                        .isEqualTo("cannot read a.cfg: IOException: /a/b   caused by: /c"),
                () -> assertThat(loadMessage(new LoadProblem(
                        "a.cfg", LoadProblem.Kind.IO, -1, "a{b}c")))
                        .isEqualTo("cannot read a.cfg: a{b}c"),
                () -> assertThat(loadMessage(new LoadProblem(
                        "caf💩.cfg", LoadProblem.Kind.IO, -1, "reason💩")))
                        .isEqualTo("cannot read caf💩.cfg: reason💩"));
    }

    @Test
    @DisplayName("terminal line terminators do not leave headline or note whitespace")
    void terminalLineTerminatorsDoNotLeaveWhitespace() {
        final Diagnostics diagnostics = Diagnostics.create();

        SourceReports.lookupFailed(diagnostics,
                new ResourceLookup.NotFound(List.of("candidate\n")), "request\n", null);
        final Diagnostic lookup = only(diagnostics.finish());

        assertAll(
                () -> assertThat(loadMessage(new LoadProblem(
                        "a.cfg\n", LoadProblem.Kind.IO, -1, "boom\n")))
                        .isEqualTo("cannot read a.cfg: boom"),
                () -> assertThat(lookup.message().toPlainString()).isEqualTo("cannot find request"),
                () -> assertThat(lookup.notes().getFirst().message().toPlainString())
                        .isEqualTo("tried: candidate"));
    }

    @Test
    @DisplayName("loaded reports replacement as AN0005 with the canonical charset name")
    void loadedReportsReplacementAsAn0005() {
        final LoadResult.Loaded loaded = replacementLoaded();
        final Diagnostics diagnostics = Diagnostics.create();

        final ErrorReported proof = SourceReports.loaded(diagnostics, loaded, null);
        final Diagnostic diagnostic = only(diagnostics.finish());

        assertAll(
                () -> assertThat(proof).isNull(),
                () -> assertThat(diagnostic.code()).isSameAs(SourceCodes.MALFORMED_INPUT_REPLACED),
                () -> assertThat(diagnostic.severity()).isEqualTo(Severity.WARNING),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("app.cfg contains malformed `UTF-8` input that was replaced"));
    }

    @Test
    @DisplayName("each explicit site becomes the diagnostic's primary anchor")
    void sourceConversionsAnchorEachExplicitSite() {
        final Span site = sourceSpan();
        final Diagnostics loadedDiagnostics = Diagnostics.create();
        final Diagnostics lookupDiagnostics = Diagnostics.create();
        final Diagnostics listingDiagnostics = Diagnostics.create();
        final Diagnostics environmentDiagnostics = Diagnostics.create();

        SourceReports.loaded(loadedDiagnostics, replacementLoaded(), site);
        SourceReports.lookupFailed(lookupDiagnostics, new ResourceLookup.NotFound(List.of()), "missing", site);
        SourceReports.listingFailed(listingDiagnostics, new ListingResult.Failed("unavailable"),
                ResourceId.parse("mem:/directory"), site);
        SourceReports.environmentDenied(environmentDiagnostics, new EnvironmentValue.Denied("disallowed"), "HOME",
                site);

        assertAll(
                () -> assertPrimaryAnchor(only(loadedDiagnostics.finish()), site),
                () -> assertPrimaryAnchor(only(lookupDiagnostics.finish()), site),
                () -> assertPrimaryAnchor(only(listingDiagnostics.finish()), site),
                () -> assertPrimaryAnchor(only(environmentDiagnostics.finish()), site));
    }

    @Test
    @DisplayName("builder-based conversions retain the supplied primary anchor")
    void builderConversionsAnchorAtTheGivenSite() {
        final Span site = sourceSpan();
        final Diagnostics loadDiagnostics = Diagnostics.create();
        final Diagnostics limitDiagnostics = Diagnostics.create();
        final Diagnostics lookupDiagnostics = Diagnostics.create();

        SourceReports.loadFailed(loadDiagnostics, new LoadProblem(
                "app.cfg", LoadProblem.Kind.UNEXPECTED_BYTE_ORDER_MARK, -1, "unexpected mark"), site);
        SourceReports.limitExceeded(limitDiagnostics,
                new SourceLimitException(SourceLimit.ALLOCATED_IDS, 2, 3, site));
        SourceReports.lookupFailed(lookupDiagnostics,
                new ResourceLookup.NotFound(List.of("candidate")), "missing", site);

        assertAll(
                () -> assertPrimaryAnchor(only(loadDiagnostics.finish()), site),
                () -> assertPrimaryAnchor(only(limitDiagnostics.finish()), site),
                () -> assertPrimaryAnchor(only(lookupDiagnostics.finish()), site));
    }

    @Test
    @DisplayName("loaded emits nothing when decoding replaced no input")
    void loadedIsSilentWithoutReplacement() {
        final LoadResult.Loaded loaded = new LoadResult.Loaded(
                SourceText.of("app.cfg", "ok"), StandardCharsets.UTF_8, false);
        final Diagnostics diagnostics = Diagnostics.create();

        final ErrorReported proof = SourceReports.loaded(diagnostics, loaded, null);

        assertAll(
                () -> assertThat(proof).isNull(),
                () -> assertThat(diagnostics.finish()).isEmpty());
    }

    @Test
    @DisplayName("loaded returns a proof when warnings are promoted to errors")
    void loadedReturnsAProofWhenWarningsAreErrors() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder().warningsAsErrors(true).build();
        final Diagnostics diagnostics = Diagnostics.create(policy);

        final ErrorReported proof = SourceReports.loaded(diagnostics, replacementLoaded(), null);
        final Diagnostic diagnostic = only(diagnostics.finish());

        assertAll(
                () -> assertThat(proof).isNotNull(),
                () -> assertThat(diagnostic.severity()).isEqualTo(Severity.ERROR));
    }

    @Test
    @DisplayName("loaded returns null when warning policy does not promote the emitted warning")
    void loadedReturnsNullWhenWarningIsNotPromoted() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder().minimumSeverity(Severity.WARNING).build();
        final Diagnostics diagnostics = Diagnostics.create(policy);

        final ErrorReported proof = SourceReports.loaded(diagnostics, replacementLoaded(), null);
        final Diagnostic diagnostic = only(diagnostics.finish());

        assertAll(
                () -> assertThat(proof).isNull(),
                () -> assertThat(diagnostic.severity()).isEqualTo(Severity.WARNING));
    }

    @Test
    @DisplayName("limitExceeded reports all six source dimensions with literal messages")
    void limitExceededReportsEachDimension() {
        assertAll(
                () -> assertThat(limitMessage(SourceLimit.UNITS, 1_048_576, 1_048_577))
                        .isEqualTo("too many source units (limit 1048576)"),
                () -> assertThat(limitMessage(SourceLimit.UNIT_LENGTH, 134_217_728, 200_000_000))
                        .isEqualTo("source unit is too long (200000000 characters, limit 134217728)"),
                () -> assertThat(limitMessage(SourceLimit.TOTAL_LENGTH, 1_073_741_824, 1_073_741_825))
                        .isEqualTo("total source text is too long (1073741825 characters, limit 1073741824)"),
                () -> assertThat(limitMessage(SourceLimit.INCLUDE_DEPTH, 200, 201))
                        .isEqualTo("include depth limit of 200 reached"),
                () -> assertThat(limitMessage(SourceLimit.EXPANSION_DEPTH, 256, 257))
                        .isEqualTo("expansion depth limit of 256 reached"),
                () -> assertThat(limitMessage(SourceLimit.ALLOCATED_IDS, 4_294_967_296L, 4_294_967_297L))
                        .isEqualTo("source unit ids exhausted: 4294967296 ids allocated in this source map"));
    }

    @Test
    @DisplayName("unit-id exhaustion adds help to start a new lineage")
    void limitExceededAddsHelpForExhaustedIds() {
        final Diagnostics diagnostics = Diagnostics.create();
        SourceReports.limitExceeded(diagnostics,
                new SourceLimitException(SourceLimit.ALLOCATED_IDS, 42, 43, null));
        final Diagnostic diagnostic = only(diagnostics.finish());

        assertThat(diagnostic.notes()).singleElement().satisfies(note -> {
            assertThat(note.kind()).isEqualTo(NoteKind.HELP);
            assertThat(note.message().toPlainString()).isEqualTo("start a new source map lineage");
        });
    }

    @Test
    @DisplayName("limitExceeded uses the exception site verbatim")
    void limitExceededAnchorsAtTheExceptionSite() {
        final Span site = sourceSpan();
        final Diagnostics diagnostics = Diagnostics.create();

        SourceReports.limitExceeded(diagnostics,
                new SourceLimitException(SourceLimit.UNIT_LENGTH, 5, 6, site));

        assertThat(only(diagnostics.finish()).anchorSpan()).isEqualTo(site);
    }

    @Test
    @DisplayName("limitExceeded accepts a null site and emits no label")
    void limitExceededWithoutSiteHasNoLabel() {
        final Diagnostics diagnostics = Diagnostics.create();

        SourceReports.limitExceeded(diagnostics,
                new SourceLimitException(SourceLimit.UNITS, 1, 2, null));
        final Diagnostic diagnostic = only(diagnostics.finish());

        assertAll(
                () -> assertThat(diagnostic.anchorSpan()).isNull(),
                () -> assertThat(diagnostic.labels()).isEmpty());
    }

    @Test
    @DisplayName("a real source-map limit failure converts to AN0010")
    void limitExceededFromARealSourceMap() {
        final SourceMap sources = SourceMap.create(SourceLimits.defaults().withMaxUnits(1));
        sources.addRoot(SourceText.of("first", "a"));
        final Diagnostics diagnostics = Diagnostics.create();

        try {
            sources.addRoot(SourceText.of("second", "b"));
            throw new AssertionError("the source map accepted a second live unit");
        } catch (final SourceLimitException failure) {
            SourceReports.limitExceeded(diagnostics, failure);
        }

        assertThat(only(diagnostics.finish()).code()).isSameAs(SourceCodes.TOO_MANY_SOURCE_UNITS);
    }

    @Test
    @DisplayName("lookupFailed preserves candidate order in one note")
    void lookupFailedReportsNotFoundWithCandidates() {
        final Diagnostics diagnostics = Diagnostics.create();

        SourceReports.lookupFailed(diagnostics,
                new ResourceLookup.NotFound(List.of("a", "b")), "config/app.cfg", null);
        final Diagnostic diagnostic = only(diagnostics.finish());

        assertAll(
                () -> assertThat(diagnostic.code()).isSameAs(SourceCodes.RESOURCE_NOT_FOUND),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo("cannot find config/app.cfg"),
                () -> assertThat(diagnostic.notes()).singleElement().satisfies(note -> {
                    assertThat(note.kind()).isEqualTo(NoteKind.NOTE);
                    assertThat(note.message().toPlainString()).isEqualTo("tried: a, b");
                }));
    }

    @Test
    @DisplayName("lookupFailed omits the candidate note for an empty probe list")
    void lookupFailedReportsNotFoundWithoutCandidates() {
        final Diagnostics diagnostics = Diagnostics.create();

        SourceReports.lookupFailed(diagnostics, new ResourceLookup.NotFound(List.of()), "missing.cfg", null);
        final Diagnostic diagnostic = only(diagnostics.finish());

        assertAll(
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo("cannot find missing.cfg"),
                () -> assertThat(diagnostic.notes()).isEmpty());
    }

    @Test
    @DisplayName("lookupFailed normalizes candidate note text")
    void lookupFailedNormalizesCandidateText() {
        final Diagnostics diagnostics = Diagnostics.create();

        SourceReports.lookupFailed(diagnostics,
                new ResourceLookup.NotFound(List.of("a\r\nb", "\t")), " ", null);
        final Diagnostic diagnostic = only(diagnostics.finish());

        assertAll(
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo("cannot find <unknown>"),
                () -> assertThat(diagnostic.notes().getFirst().message().toPlainString())
                        .isEqualTo("tried: a b, <unknown>"));
    }

    @Test
    @DisplayName("lookupFailed maps denied and invalid outcomes to their dedicated codes")
    void lookupFailedReportsDeniedAndInvalid() {
        final Diagnostics deniedDiagnostics = Diagnostics.create();
        final Diagnostics invalidDiagnostics = Diagnostics.create();

        SourceReports.lookupFailed(deniedDiagnostics,
                new ResourceLookup.Denied("outside the allowed roots"), "config/app.cfg", null);
        SourceReports.lookupFailed(invalidDiagnostics,
                new ResourceLookup.Invalid("relative request without a base"), "../x", null);

        assertAll(
                () -> assertThat(only(deniedDiagnostics.finish()).message().toPlainString())
                        .isEqualTo("access to config/app.cfg is denied: outside the allowed roots"),
                () -> assertThat(only(invalidDiagnostics.finish()).message().toPlainString())
                        .isEqualTo("invalid resource request ../x: relative request without a base"));
    }

    @Test
    @DisplayName("lookupFailed rejects a successful lookup without emitting")
    void lookupFailedRejectsFound() {
        final Diagnostics diagnostics = Diagnostics.create();
        final ResourceLookup.Found found = new ResourceLookup.Found(ResourceId.parse("mem:/app.cfg"));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> SourceReports.lookupFailed(diagnostics, found, "app.cfg", null))
                .withMessage("lookupFailed requires a failed lookup, got Found: mem:/app.cfg");
        assertThat(diagnostics.finish()).isEmpty();
    }

    @Test
    @DisplayName("listingFailed rejects a successful listing without emitting")
    void listingFailedRejectsListed() {
        final Diagnostics diagnostics = Diagnostics.create();
        final ListingResult.Listed listed = new ListingResult.Listed(List.of());

        assertThatIllegalArgumentException()
                .isThrownBy(() -> SourceReports.listingFailed(
                        diagnostics, listed, ResourceId.parse("mem:/directory"), null))
                .withMessage("listingFailed requires a failed listing, got Listed with 0 entries");
        assertThat(diagnostics.finish()).isEmpty();
    }

    @Test
    @DisplayName("listingFailed reports failed and denied listings with the canonical directory identity")
    void listingFailedReportsFailedAndDenied() {
        final ResourceId directory = ResourceId.parse("file:///project/config");
        final Diagnostics failedDiagnostics = Diagnostics.create();
        final Diagnostics deniedDiagnostics = Diagnostics.create();

        SourceReports.listingFailed(failedDiagnostics,
                new ListingResult.Failed("more than 64 entries"), directory, null);
        SourceReports.listingFailed(deniedDiagnostics,
                new ListingResult.Denied("listing is disabled"), directory, null);

        assertAll(
                () -> assertThat(only(failedDiagnostics.finish()).message().toPlainString())
                        .isEqualTo("cannot list file:///project/config: more than 64 entries"),
                () -> assertThat(only(deniedDiagnostics.finish()).message().toPlainString())
                        .isEqualTo("listing file:///project/config is denied: listing is disabled"));
    }

    @Test
    @DisplayName("failed conversions use no reason given for blank reasons")
    void failedConversionsUseNoReasonGivenForBlankReasons() {
        final Diagnostics deniedLookupDiagnostics = Diagnostics.create();
        final Diagnostics invalidLookupDiagnostics = Diagnostics.create();
        final Diagnostics failedListingDiagnostics = Diagnostics.create();
        final Diagnostics deniedListingDiagnostics = Diagnostics.create();
        final Diagnostics environmentDiagnostics = Diagnostics.create();
        final ResourceId directory = ResourceId.parse("mem:/directory");

        SourceReports.lookupFailed(deniedLookupDiagnostics, new ResourceLookup.Denied(" "), "request", null);
        SourceReports.lookupFailed(invalidLookupDiagnostics, new ResourceLookup.Invalid("\t"), "request", null);
        SourceReports.listingFailed(failedListingDiagnostics, new ListingResult.Failed("\n"), directory, null);
        SourceReports.listingFailed(deniedListingDiagnostics, new ListingResult.Denied("\r\n"), directory, null);
        SourceReports.environmentDenied(environmentDiagnostics, new EnvironmentValue.Denied(""), "HOME", null);

        assertAll(
                () -> assertThat(only(deniedLookupDiagnostics.finish()).message().toPlainString())
                        .isEqualTo("access to request is denied: no reason given"),
                () -> assertThat(only(invalidLookupDiagnostics.finish()).message().toPlainString())
                        .isEqualTo("invalid resource request request: no reason given"),
                () -> assertThat(only(failedListingDiagnostics.finish()).message().toPlainString())
                        .isEqualTo("cannot list mem:/directory: no reason given"),
                () -> assertThat(only(deniedListingDiagnostics.finish()).message().toPlainString())
                        .isEqualTo("listing mem:/directory is denied: no reason given"),
                () -> assertThat(only(environmentDiagnostics.finish()).message().toPlainString())
                        .isEqualTo("environment variable `HOME` is not accessible: no reason given"));
    }

    @Test
    @DisplayName("loaded and environmentDenied use unnamed for blank names")
    void loadedAndEnvironmentDeniedUseUnnamedForBlankNames() {
        final Diagnostics loadedDiagnostics = Diagnostics.create();
        final Diagnostics environmentDiagnostics = Diagnostics.create();
        final LoadResult.Loaded loaded = new LoadResult.Loaded(
                SourceText.of("", "decoded"), StandardCharsets.UTF_8, true);

        SourceReports.loaded(loadedDiagnostics, loaded, null);
        SourceReports.environmentDenied(environmentDiagnostics, new EnvironmentValue.Denied("disallowed"), "\t", null);

        assertAll(
                () -> assertThat(only(loadedDiagnostics.finish()).message().toPlainString())
                        .isEqualTo("<unnamed> contains malformed `UTF-8` input that was replaced"),
                () -> assertThat(only(environmentDiagnostics.finish()).message().toPlainString())
                        .isEqualTo("environment variable `<unnamed>` is not accessible: disallowed"));
    }

    @Test
    @DisplayName("environmentDenied reports AN0025 with a code-styled variable name")
    void environmentDeniedReportsAn0025() {
        final Diagnostics diagnostics = Diagnostics.create();

        SourceReports.environmentDenied(diagnostics,
                new EnvironmentValue.Denied("environment access is not granted"), "HOME", null);
        final Diagnostic diagnostic = only(diagnostics.finish());

        assertAll(
                () -> assertThat(diagnostic.code()).isSameAs(SourceCodes.ENVIRONMENT_DENIED),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "environment variable `HOME` is not accessible: environment access is not granted"));
    }

    @Test
    @DisplayName("conversions that add notes leave no unemitted builders")
    void conversionsLeaveNoUnemittedBuilders() {
        final Diagnostics diagnostics = Diagnostics.create();

        SourceReports.lookupFailed(diagnostics,
                new ResourceLookup.NotFound(List.of("a", "b")), "missing", null);
        final DiagnosticList result = diagnostics.finish();

        assertAll(
                () -> assertThat(result.codeIds()).containsExactly("AN0020"),
                () -> assertThat(result.codeIds()).doesNotContain("AN1110"));
    }

    @Test
    @DisplayName("duplicate errors deduplicate while both calls return proofs")
    void duplicateReportsDeduplicate() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder()
                .deduplication(Deduplication.EXACT)
                .build();
        final Diagnostics diagnostics = Diagnostics.create(policy);
        final LoadProblem problem = new LoadProblem("app.cfg", LoadProblem.Kind.IO, -1, "missing");

        final ErrorReported first = SourceReports.loadFailed(diagnostics, problem, null);
        final ErrorReported second = SourceReports.loadFailed(diagnostics, problem, null);

        assertAll(
                () -> assertThat(first).isNotNull(),
                () -> assertThat(second).isNotNull(),
                () -> assertThat(diagnostics.finish()).hasSize(1));
    }

    @Test
    @DisplayName("an error hidden by the visible limit still returns a proof")
    void errorLimitStillMintsAProof() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder().errorLimit(1).build();
        final Diagnostics diagnostics = Diagnostics.create(policy);
        SourceReports.loadFailed(diagnostics,
                new LoadProblem("first", LoadProblem.Kind.IO, -1, "missing"), null);

        final ErrorReported second = SourceReports.loadFailed(diagnostics,
                new LoadProblem("second", LoadProblem.Kind.IO, -1, "missing"), null);

        assertThat(second).isNotNull();
        assertThat(diagnostics.finish().codeIds()).containsExactly("AN0001", "AN1101");
    }

    @Test
    @DisplayName("a finished collector rejects a conversion")
    void finishedCollectorRejectsConversion() {
        final Diagnostics diagnostics = Diagnostics.create();
        diagnostics.finish();

        assertThatThrownBy(() -> SourceReports.loadFailed(diagnostics,
                new LoadProblem("app.cfg", LoadProblem.Kind.IO, -1, "missing"), null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("every non-null SourceReports parameter rejects null by name")
    @SuppressWarnings("DataFlowIssue")
    void conversionsRejectNulls() {
        final Diagnostics diagnostics = Diagnostics.create();
        final LoadProblem problem = new LoadProblem("x", LoadProblem.Kind.IO, -1, "reason");
        final LoadResult.Loaded loaded = new LoadResult.Loaded(
                SourceText.of("x", "text"), StandardCharsets.UTF_8, false);
        final SourceLimitException limit = new SourceLimitException(SourceLimit.UNITS, 1, 2, null);
        final ResourceLookup lookup = new ResourceLookup.NotFound(List.of());
        final ListingResult listing = new ListingResult.Failed("reason");
        final ResourceId directory = ResourceId.parse("mem:/directory");
        final EnvironmentValue.Denied denied = new EnvironmentValue.Denied("reason");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceReports.loadFailed(null, problem, null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceReports.loadFailed(diagnostics, null, null))
                        .withMessage("problem"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceReports.loaded(null, loaded, null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceReports.loaded(diagnostics, null, null))
                        .withMessage("loaded"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceReports.limitExceeded(null, limit))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceReports.limitExceeded(diagnostics, null))
                        .withMessage("failure"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceReports.lookupFailed(null, lookup, "request", null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceReports.lookupFailed(diagnostics, null, "request", null))
                        .withMessage("lookup"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceReports.lookupFailed(diagnostics, lookup, null, null))
                        .withMessage("request"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceReports.listingFailed(null, listing, directory, null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceReports.listingFailed(diagnostics, null, directory, null))
                        .withMessage("listing"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceReports.listingFailed(diagnostics, listing, null, null))
                        .withMessage("directory"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceReports.environmentDenied(null, denied, "HOME", null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceReports.environmentDenied(diagnostics, null, "HOME", null))
                        .withMessage("denied"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceReports.environmentDenied(diagnostics, denied, null, null))
                        .withMessage("name"));
    }

    /**
     * Verifies that a diagnostic retains a supplied primary anchor.
     *
     * @param diagnostic the emitted diagnostic
     * @param site the supplied source span
     */
    private static void assertPrimaryAnchor(@NotNull final Diagnostic diagnostic, @NotNull final Span site) {
        assertAll(
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(site),
                () -> assertThat(diagnostic.labels()).singleElement().satisfies(label ->
                        assertThat(label.isPrimary()).isTrue()));
    }

    /**
     * Converts one load problem and returns its only plain headline.
     *
     * @param problem the loading problem to report
     * @return the emitted plain headline
     */
    @NotNull
    private static String loadMessage(@NotNull final LoadProblem problem) {
        final Diagnostics diagnostics = Diagnostics.create();
        SourceReports.loadFailed(diagnostics, problem, null);
        return only(diagnostics.finish()).message().toPlainString();
    }

    /**
     * Converts one source-limit failure without a site and returns its plain headline.
     *
     * @param limit the exceeded dimension
     * @param maximum the configured maximum
     * @param actual the rejected value
     * @return the emitted plain headline
     */
    @NotNull
    private static String limitMessage(@NotNull final SourceLimit limit, final long maximum, final long actual) {
        final Diagnostics diagnostics = Diagnostics.create();
        SourceReports.limitExceeded(diagnostics, new SourceLimitException(limit, maximum, actual, null));
        return only(diagnostics.finish()).message().toPlainString();
    }

    /**
     * Decodes one malformed UTF-8 input under replacement policy.
     *
     * @return the successful result with its replacement flag set
     */
    @NotNull
    private static LoadResult.Loaded replacementLoaded() {
        return (LoadResult.Loaded) SourceLoader.strict()
                .withMalformedInput(MalformedInputPolicy.REPLACE)
                .decode("app.cfg", new byte[]{'a', (byte) 0xC3, 'b'});
    }

    /**
     * Creates a span backed by a real source-map unit.
     *
     * @return the first character of a source unit
     */
    @NotNull
    private static Span sourceSpan() {
        final SourceMap sources = SourceMap.create();
        return sources.addRoot(SourceText.of("main.cfg", "line one\nline two\n")).span(0, 1);
    }

    /**
     * Extracts the sole diagnostic from a finished list.
     *
     * @param diagnostics the finished result expected to contain one value
     * @return the sole diagnostic
     * @throws AssertionError if the list does not contain exactly one diagnostic
     */
    @NotNull
    private static Diagnostic only(@NotNull final DiagnosticList diagnostics) {
        assertThat(diagnostics).hasSize(1);
        return diagnostics.all().getFirst();
    }
}
