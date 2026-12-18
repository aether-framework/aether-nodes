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

package de.splatgames.aether.nodes.examples.conf.ide;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.format.FormattingOptions;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.MarkupKind;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.ide.structure.DocumentLink;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.FoldingKind;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.nodes.ide.structure.SymbolKind;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the configuration language's protocol-independent IDE providers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfFeaturesTest {

    /**
     * Plain-language diagnostics fixture containing two language codes and one schema error.
     */
    private static final String LANGUAGE_ERRORS =
            "host = a\n[server] @define X 1\nhost=b\n   port   =   70000   \n";

    @Test
    @DisplayName("reports an unknown key at its physical range")
    void reportsUnknownKeyAtItsPhysicalRange() {
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files(
                    "defaults.conf", ConfIdeFixtures.DEFAULTS,
                    "app.conf", ConfIdeFixtures.APP));
            final FileId defaults = ConfIdeFixtures.file(analysis, "defaults.conf");
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            final List<FileDiagnostic> diagnostics = analysis.diagnostics(app, Cancellation.NONE);

            assertAll(
                    () -> assertEquals(1, diagnostics.size()),
                    () -> assertEquals(app, diagnostics.getFirst().file()),
                    () -> assertEquals(TextRange.of(67, 71), diagnostics.getFirst().range()),
                    () -> assertEquals("AN1040", code(diagnostics.getFirst())),
                    () -> assertEquals("unknown key `hots` in `server`", message(diagnostics.getFirst())),
                    () -> assertTrue(analysis.diagnostics(defaults, Cancellation.NONE).isEmpty()));
        }
    }

    @Test
    @DisplayName("accepts a macro-expanded section name without physical parse errors")
    void macroInHeaderNameIsNotAnError() {
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files(
                    "app.conf", "@define S server\n[${S}]\nhost = a\n"));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            assertTrue(analysis.diagnostics(app, Cancellation.NONE).isEmpty());
        }
    }

    @Test
    @DisplayName("reports expansion syntax errors once")
    void reportsSyntaxErrorsOnce() {
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files(
                    "app.conf", "[server\nport 80\nhost = x"));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            final List<FileDiagnostic> diagnostics = analysis.diagnostics(app, Cancellation.NONE);

            assertEquals(List.of(
                    "AN0200@[7,7)",
                    "AN0200@[12,12)",
                    "AN0100@[13,14)",
                    "AN0100@[14,15)"), diagnosticLocations(diagnostics));
        }
    }

    @Test
    @DisplayName("reports language and schema codes at physical ranges")
    void reportsLanguageCodes() {
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", LANGUAGE_ERRORS));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            final List<FileDiagnostic> diagnostics = analysis.diagnostics(app, Cancellation.NONE);

            assertEquals(List.of(
                    "CF0001@[0,4)",
                    "CF0002@[18,29)",
                    "AN1043@[51,56)"), diagnosticLocations(diagnostics));
        }
    }

    @Test
    @DisplayName("reports a missing include at its argument")
    void reportsMissingInclude() {
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", ConfIdeFixtures.APP));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            final List<FileDiagnostic> diagnostics = analysis.diagnostics(app, Cancellation.NONE);
            final FileDiagnostic missing = requireCode(diagnostics, "AN0400");

            assertAll(
                    () -> assertEquals(TextRange.of(27, 42), missing.range()),
                    () -> assertEquals("cannot find include defaults.conf", message(missing)),
                    () -> assertFalse(hasCode(diagnostics, "AN0950")),
                    () -> assertTrue(hasCode(diagnostics, "AN1040")),
                    () -> assertTrue(hasCode(diagnostics, "AN1041")));
        }
    }

    @Test
    @DisplayName("locates errors from included files with include provenance")
    void locatesErrorsOfIncludedFiles() {
        final String defaultsText = "[server]\nhost = example.org\nprot = 9\n";
        final String appText = "@include \"defaults.conf\"\n[server]\nport = 1\n";
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files(
                    "defaults.conf", defaultsText,
                    "app.conf", appText));
            final FileId defaults = ConfIdeFixtures.file(analysis, "defaults.conf");
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            final FileDiagnostic included = requireCode(
                    analysis.diagnostics(app, Cancellation.NONE), "AN1040");

            assertAll(
                    () -> assertEquals(defaults, included.file()),
                    () -> assertEquals(TextRange.of(28, 32), included.range()),
                    () -> assertEquals(List.of(new FileRange(app, TextRange.of(0, 24))), included.includedFrom()));
        }
    }

    @Test
    @DisplayName("outlines sections with their keys")
    void outlinesSectionsWithTheirKeys() {
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", ConfIdeFixtures.APP));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            final List<DocumentSymbol> symbols = analysis.symbols(app, Cancellation.NONE);

            assertEquals(1, symbols.size());
            final DocumentSymbol section = symbols.getFirst();
            assertAll(
                    () -> assertEquals("server", section.name()),
                    () -> assertEquals(SymbolKind.NAMESPACE, section.kind()),
                    () -> assertEquals(TextRange.of(43, 92), section.range()),
                    () -> assertEquals(TextRange.of(44, 50), section.selectionRange()),
                    () -> assertNull(section.detail()),
                    () -> assertEquals(2, section.children().size()),
                    () -> assertSymbol(
                            section.children().get(0), "port", TextRange.of(52, 66),
                            TextRange.of(52, 56), "${PORT}"),
                    () -> assertSymbol(
                            section.children().get(1), "hots", TextRange.of(67, 92),
                            TextRange.of(67, 71), "backup.example.org"));
        }
    }

    @Test
    @DisplayName("outline skips entries without a named section")
    void outlineSkipsWhatHasNoName() {
        final String text = "x = 1\n[]\ny = 2\n[a]\nz\n[b]\n";
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", text));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            final List<DocumentSymbol> symbols = analysis.symbols(app, Cancellation.NONE);

            assertEquals(2, symbols.size());
            assertAll(
                    () -> assertEquals("a", symbols.get(0).name()),
                    () -> assertEquals(TextRange.of(15, 20), symbols.get(0).range()),
                    () -> assertEquals(1, symbols.get(0).children().size()),
                    () -> assertSymbol(
                            symbols.get(0).children().getFirst(), "z", TextRange.of(19, 20),
                            TextRange.of(19, 20), null),
                    () -> assertEquals("b", symbols.get(1).name()),
                    () -> assertEquals(TextRange.of(21, 24), symbols.get(1).range()),
                    () -> assertTrue(symbols.get(1).children().isEmpty()));
        }
    }

    @Test
    @DisplayName("keeps macro-expanded section names out of physical symbols and hovers")
    void macroExpandedSectionNamesHaveNoPhysicalSymbolsOrHovers() {
        final String text = "@define S server\n[${S}]\nhost = a\nport = 1\n";
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", text));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            assertAll(
                    () -> assertTrue(analysis.symbols(app, Cancellation.NONE).isEmpty()),
                    () -> assertNull(analysis.hover(new FilePosition(app, 24), Cancellation.NONE)),
                    () -> assertNull(analysis.hover(new FilePosition(app, 33), Cancellation.NONE)));
        }
    }

    @Test
    @DisplayName("folds physical sections that contain entries")
    void foldsSectionsWithEntries() {
        final String edgeText = "x = 1\n[]\ny = 2\n[a]\nz\n[b]\n";
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis appAnalysis = ConfIdeFixtures.open(host, files("app.conf", ConfIdeFixtures.APP));
            final FileId app = ConfIdeFixtures.file(appAnalysis, "app.conf");
            assertEquals(
                    List.of(new FoldingRange(51, 92, FoldingKind.REGION, null)),
                    appAnalysis.folding(app, Cancellation.NONE));

            host.apply(WorkspaceChange.builder()
                    .setOverlay(VfsPath.of("mem:///ws/app.conf"), edgeText, List.of())
                    .build());
            final Analysis edgeAnalysis = host.snapshot();
            assertEquals(List.of(
                    new FoldingRange(8, 14, FoldingKind.REGION, null),
                    new FoldingRange(18, 20, FoldingKind.REGION, null)),
                    edgeAnalysis.folding(app, Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("classifies directives, names, values and comments")
    void classifiesTokens() {
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", ConfIdeFixtures.APP));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            assertEquals(List.of(
                    new HighlightToken(0, 17, HighlightKind.MACRO, 0),
                    new HighlightToken(18, 42, HighlightKind.MACRO, 0),
                    new HighlightToken(44, 50, HighlightKind.PROPERTY, 0),
                    new HighlightToken(52, 56, HighlightKind.PROPERTY, 0),
                    new HighlightToken(59, 66, HighlightKind.STRING, 0),
                    new HighlightToken(67, 71, HighlightKind.PROPERTY, 0),
                    new HighlightToken(74, 92, HighlightKind.STRING, 0)),
                    analysis.highlights(app, null, Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("links only successfully resolved includes from the current file")
    void linksResolvedIncludes() {
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files(
                    "defaults.conf", ConfIdeFixtures.DEFAULTS,
                    "app.conf", ConfIdeFixtures.L));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            assertEquals(List.of(
                    new DocumentLink(
                            TextRange.of(19, 39), VfsPath.of("mem:///ws/defaults.conf"), null,
                            "open defaults.conf"),
                    new DocumentLink(
                            TextRange.of(61, 83), VfsPath.of("mem:///ws/defaults.conf"), null,
                            "open defaults.conf")),
                    analysis.links(app, Cancellation.NONE));

            host.apply(WorkspaceChange.builder()
                    .setOverlay(VfsPath.of("mem:///ws/app.conf"), ConfIdeFixtures.APP, List.of())
                    .build());
            assertEquals(List.of(new DocumentLink(
                            TextRange.of(18, 42), VfsPath.of("mem:///ws/defaults.conf"), null,
                            "open defaults.conf")),
                    host.snapshot().links(app, Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("links omit failed includes with a resolved cycle target")
    void linksExcludeFailedIncludesWithResolvedTargets() {
        final String text = "@include \"app.conf\"\n[server]\nhost = a\n";
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", text));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            assertTrue(analysis.links(app, Cancellation.NONE).isEmpty());
        }
    }

    @Test
    @DisplayName("links omit includes that belong to an included file")
    void linksExcludeNestedIncludes() {
        final String base = "[server]\nhost = base\n";
        final String defaults = "@include \"base.conf\"\n";
        final String app = "@include \"defaults.conf\"\n[server]\nport = 1\n";
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files(
                    "base.conf", base,
                    "defaults.conf", defaults,
                    "app.conf", app));
            final FileId appFile = ConfIdeFixtures.file(analysis, "app.conf");

            assertEquals(List.of(new DocumentLink(
                            TextRange.of(0, 24), VfsPath.of("mem:///ws/defaults.conf"), null,
                            "open defaults.conf")),
                    analysis.links(appFile, Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("links preserve an include request with dot segments")
    void linksPreserveDotSegmentIncludeRequests() {
        final VfsPath basePath = VfsPath.of("mem:///ws/base.conf");
        final VfsPath appPath = VfsPath.of("mem:///ws/app.conf");
        final String app = "@include \"../ws/sub/../base.conf\"\n[server]\nport = 1\n";
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            host.apply(WorkspaceChange.builder()
                    .setOverlay(basePath, "[server]\nhost = base\n", List.of())
                    .setOverlay(appPath, app, List.of())
                    .build());
            final Analysis analysis = host.snapshot();
            final FileId appFile = Objects.requireNonNull(analysis.fileId(appPath), "opened file");

            assertEquals(List.of(new DocumentLink(
                            TextRange.of(0, 33), basePath, null,
                            "open ../ws/sub/../base.conf")),
                    analysis.links(appFile, Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("hover shows where a resolved value comes from")
    void hoverShowsWhereAValueComesFrom() {
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files(
                    "defaults.conf", ConfIdeFixtures.DEFAULTS,
                    "app.conf", ConfIdeFixtures.APP));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");
            final String portText = "set at mem:///ws/app.conf:4:1 (layer default, priority NORMAL(0))\n"
                    + "overrides (layer schema defaults, priority DEFAULT): schema default";

            for (final int offset : List.of(52, 54, 56)) {
                final Hover hover = analysis.hover(new FilePosition(app, offset), Cancellation.NONE);
                assertNotNull(hover);
                assertAll(
                        () -> assertEquals(TextRange.of(52, 56), hover.range()),
                        () -> assertEquals(MarkupKind.PLAINTEXT, hover.contents().kind()),
                        () -> assertEquals(portText, hover.contents().value()));
            }
            final Hover hots = analysis.hover(new FilePosition(app, 67), Cancellation.NONE);
            assertNotNull(hots);
            assertEquals("set at mem:///ws/app.conf:5:1 (layer default, priority NORMAL(0))",
                    hots.contents().value());
            for (final int offset : List.of(30, 44, 62, 92)) {
                assertNull(analysis.hover(new FilePosition(app, offset), Cancellation.NONE));
            }
        }
    }

    @Test
    @DisplayName("hover skips keys outside named sections and comments")
    void hoverSkipsUnnamedContextsAndComments() {
        final String text = "host = a\n[]\nport = 1\n# comment\n[server]\nhost = a\n";
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", text));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            assertAll(
                    () -> assertNull(analysis.hover(new FilePosition(app, 0), Cancellation.NONE)),
                    () -> assertNull(analysis.hover(new FilePosition(app, 12), Cancellation.NONE)),
                    () -> assertNull(analysis.hover(new FilePosition(app, 22), Cancellation.NONE)));
        }
    }

    @Test
    @DisplayName("providers retain UTF-16 ranges for CRLF configuration files")
    void providersHandleCrLfDocuments() {
        final String defaults = "[server]\r\nhost = defaults\r\n";
        final String app = "@include \"defaults.conf\"\r\n[server]\r\nhost=example.org\r\nport=8080\r\n";
        final String formatted = "@include \"defaults.conf\"\n[server]\nhost = example.org\nport = 8080\n";
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files(
                    "defaults.conf", defaults,
                    "app.conf", app));
            final FileId appFile = ConfIdeFixtures.file(analysis, "app.conf");
            final List<DocumentSymbol> symbols = analysis.symbols(appFile, Cancellation.NONE);
            final Hover hover = analysis.hover(new FilePosition(appFile, 36), Cancellation.NONE);

            assertAll(
                    () -> assertEquals(List.of(new FoldingRange(34, 63, FoldingKind.REGION, null)),
                            analysis.folding(appFile, Cancellation.NONE)),
                    () -> assertEquals(List.of(new DocumentLink(
                                    TextRange.of(0, 24), VfsPath.of("mem:///ws/defaults.conf"), null,
                                    "open defaults.conf")),
                            analysis.links(appFile, Cancellation.NONE)),
                    () -> assertEquals(1, symbols.size()),
                    () -> assertEquals(TextRange.of(26, 63), symbols.getFirst().range()),
                    () -> assertEquals(TextRange.of(27, 33), symbols.getFirst().selectionRange()),
                    () -> assertNotNull(hover),
                    () -> assertEquals(TextRange.of(36, 40), hover.range()),
                    () -> assertEquals("set at mem:///ws/app.conf:3:1 (layer default, priority NORMAL(0))\n"
                                    + "overrides at mem:///ws/defaults.conf:2:1 (layer default, priority NORMAL(0))",
                            hover.contents().value()),
                    () -> assertEquals(List.of(new TextReplacement(TextRange.of(0, 65), formatted)),
                            analysis.format(appFile, null, FormattingOptions.of(4, true), Cancellation.NONE)));
        }
    }

    @Test
    @DisplayName("definition finds an alias macro whose expansion is fully rescanned")
    void definitionFindsAliasMacroAfterRescan() {
        final String text = "@define B 1\n@define A ${B}\n[server]\nhost = ${A}\n";
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", text));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");
            final List<NavigationTarget> expected = List.of(
                    new NavigationTarget(app, TextRange.of(12, 26), TextRange.of(12, 26)));

            assertAll(
                    () -> assertEquals(expected, analysis.definition(new FilePosition(app, 43), Cancellation.NONE)),
                    () -> assertEquals(expected, analysis.definition(new FilePosition(app, 45), Cancellation.NONE)));
        }
    }

    @Test
    @DisplayName("definition finds an empty macro with no output segment")
    void definitionFindsEmptyMacro() {
        final String text = "@define E\n[server]\nhost = x${E}\n";
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", text));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            assertEquals(List.of(new NavigationTarget(
                            app, TextRange.of(0, 9), TextRange.of(0, 9))),
                    analysis.definition(new FilePosition(app, 29), Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("definition finds a macro used in an include argument")
    void definitionFindsMacroUsedInIncludeArgument() {
        final String text = "@define D defaults\n@include ${D}.conf\n[server]\nport = 1\n";
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files(
                    "defaults.conf", ConfIdeFixtures.DEFAULTS,
                    "app.conf", text));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            assertEquals(List.of(new NavigationTarget(
                            app, TextRange.of(0, 18), TextRange.of(0, 18))),
                    analysis.definition(new FilePosition(app, 30), Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("definition finds the defining directive at every macro boundary")
    void definitionFindsTheDefine() {
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files(
                    "defaults.conf", ConfIdeFixtures.DEFAULTS,
                    "app.conf", ConfIdeFixtures.APP));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");
            final List<NavigationTarget> expected = List.of(
                    new NavigationTarget(app, TextRange.of(0, 17), TextRange.of(0, 17)));

            for (final int offset : List.of(59, 62, 66)) {
                assertEquals(expected, analysis.definition(new FilePosition(app, offset), Cancellation.NONE));
            }
            for (final int offset : List.of(54, 58, 92)) {
                assertTrue(analysis.definition(new FilePosition(app, offset), Cancellation.NONE).isEmpty());
            }
        }
    }

    @Test
    @DisplayName("definition follows an included macro through included-file revisions")
    void definitionFollowsIncludedFileRevisions() {
        final String defaultsText = "@define PORT 99\n[server]\nhost = h\n";
        final String movedDefaults = "[server]\nhost = h\n@define PORT 99\n";
        final String removedDefaults = "[server]\nhost = h\n";
        final String appText = "@include \"defaults.conf\"\n[server]\nport = ${PORT}\n";
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis initial = ConfIdeFixtures.open(host, files(
                    "defaults.conf", defaultsText,
                    "app.conf", appText));
            final FileId defaults = ConfIdeFixtures.file(initial, "defaults.conf");
            final FileId app = ConfIdeFixtures.file(initial, "app.conf");

            assertEquals(List.of(new NavigationTarget(
                            defaults, TextRange.of(0, 15), TextRange.of(0, 15))),
                    initial.definition(new FilePosition(app, 43), Cancellation.NONE));

            host.apply(WorkspaceChange.builder()
                    .setOverlay(VfsPath.of("mem:///ws/defaults.conf"), movedDefaults, List.of())
                    .build());
            assertEquals(List.of(new NavigationTarget(
                            defaults, TextRange.of(18, 33), TextRange.of(18, 33))),
                    host.snapshot().definition(new FilePosition(app, 43), Cancellation.NONE));

            host.apply(WorkspaceChange.builder()
                    .setOverlay(VfsPath.of("mem:///ws/defaults.conf"), removedDefaults, List.of())
                    .build());
            assertTrue(host.snapshot().definition(new FilePosition(app, 43), Cancellation.NONE).isEmpty());
        }
    }

    @Test
    @DisplayName("definition chooses the substitution beginning at a shared boundary")
    void definitionPrefersTheRightSubstitutionAtSharedBoundary() {
        final String text = "@define A 1\n@define B 2\n[server]\nhost = ${A}${B}\n";
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", text));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            assertEquals(List.of(new NavigationTarget(
                            app, TextRange.of(12, 23), TextRange.of(12, 23))),
                    analysis.definition(new FilePosition(app, 44), Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("definition returns no target for an unknown macro")
    void definitionSkipsUnknownMacros() {
        final String text = "[server]\nhost = ${NOPE}\n";
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", text));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            assertTrue(analysis.definition(new FilePosition(app, 16), Cancellation.NONE).isEmpty());
        }
    }

    @Test
    @DisplayName("formats through minimal replacements")
    void formatsThroughMinimalReplacements() {
        final String expected = """
                # Server block.
                [server] # main

                host = example.org
                port = 8080
                # trailing note
                """;
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", ConfIdeFixtures.U));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            final List<TextReplacement> replacements = analysis.format(
                    app, null, FormattingOptions.of(4, true), Cancellation.NONE);

            assertAll(
                    () -> assertEquals(List.of(
                            new TextReplacement(TextRange.of(16, 36), "[server] # main\n"),
                            new TextReplacement(
                                    TextRange.of(37, 92),
                                    "host = example.org\nport = 8080\n# trailing note\n")), replacements),
                    () -> assertEquals(expected, apply(ConfIdeFixtures.U, replacements)));

            host.apply(WorkspaceChange.builder()
                    .setOverlay(VfsPath.of("mem:///ws/app.conf"), ConfIdeFixtures.APP, List.of())
                    .build());
            assertTrue(host.snapshot().format(
                    app, null, FormattingOptions.of(4, true), Cancellation.NONE).isEmpty());

            host.apply(WorkspaceChange.builder()
                    .setOverlay(VfsPath.of("mem:///ws/app.conf"), LANGUAGE_ERRORS, List.of())
                    .build());
            assertTrue(host.snapshot().format(
                    app, null, FormattingOptions.of(4, true), Cancellation.NONE).isEmpty());
        }
    }

    @Test
    @DisplayName("empty document has bounded empty structure and one schema diagnostic")
    void emptyDocument() {
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", ""));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");

            final List<FileDiagnostic> diagnostics = analysis.diagnostics(app, Cancellation.NONE);

            assertAll(
                    () -> assertEquals(1, diagnostics.size()),
                    () -> assertEquals("AN1041", code(diagnostics.getFirst())),
                    () -> assertEquals(TextRange.of(0, 0), diagnostics.getFirst().range()),
                    () -> assertTrue(analysis.symbols(app, Cancellation.NONE).isEmpty()),
                    () -> assertTrue(analysis.folding(app, Cancellation.NONE).isEmpty()),
                    () -> assertTrue(analysis.links(app, Cancellation.NONE).isEmpty()),
                    () -> assertNull(analysis.hover(new FilePosition(app, 0), Cancellation.NONE)),
                    () -> assertTrue(analysis.definition(
                            new FilePosition(app, 0), Cancellation.NONE).isEmpty()),
                    () -> assertTrue(analysis.format(
                            app, null, FormattingOptions.of(4, true), Cancellation.NONE).isEmpty()));
        }
    }

    @Test
    @DisplayName("cancelled hover stops and leaves the host usable")
    void cancelledRequestStops() {
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build();
             CancellationSource source = CancellationSource.create()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files(
                    "defaults.conf", ConfIdeFixtures.DEFAULTS,
                    "app.conf", ConfIdeFixtures.APP));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");
            source.cancel();

            assertThrows(QueryCancelledException.class,
                    () -> analysis.hover(new FilePosition(app, 54), source.token()));
            assertNotNull(analysis.hover(new FilePosition(app, 54), Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("formatting observes cancellation after the provider begins")
    void formattingObservesCancellationInsideTheProvider() {
        final String text = "[server]\nhost = example.org\n" + "port = 8080\n".repeat(2_000);
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", text));
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");
            analysis.symbols(app, Cancellation.NONE);
            final AtomicInteger checks = new AtomicInteger();
            final Cancellation cancellation = () -> checks.incrementAndGet() > 32;

            assertThrows(QueryCancelledException.class,
                    () -> analysis.format(app, null, FormattingOptions.of(4, true), cancellation));
        }
    }

    @Test
    @DisplayName("an edit invalidates memoized diagnostics")
    void editInvalidatesDiagnostics() {
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis before = ConfIdeFixtures.open(host, files(
                    "defaults.conf", ConfIdeFixtures.DEFAULTS,
                    "app.conf", ConfIdeFixtures.APP));
            final FileId app = ConfIdeFixtures.file(before, "app.conf");
            assertEquals(1, before.diagnostics(app, Cancellation.NONE).size());

            host.apply(WorkspaceChange.builder()
                    .setOverlay(VfsPath.of("mem:///ws/app.conf"), "[server]\nhost = a\n", List.of())
                    .build());

            assertTrue(host.snapshot().diagnostics(app, Cancellation.NONE).isEmpty());
        }
    }

    /**
     * Builds a deterministic insertion-ordered fixture map from name/text pairs.
     *
     * @param pairs alternating file names and source texts
     * @return a new insertion-ordered map
     * @throws NullPointerException if {@code pairs} or an element is {@code null}
     * @throws IllegalArgumentException if an odd number of elements is supplied
     */
    @NotNull
    private static Map<String, String> files(@NotNull final String... pairs) {
        Objects.requireNonNull(pairs, "pairs");
        if ((pairs.length & 1) != 0) {
            throw new IllegalArgumentException("file fixtures need name/text pairs");
        }
        final Map<String, String> result = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) {
            result.put(
                    Objects.requireNonNull(pairs[index], "file name"),
                    Objects.requireNonNull(pairs[index + 1], "file text"));
        }
        return result;
    }

    /**
     * Returns a diagnostic's required code identifier.
     *
     * @param diagnostic the located diagnostic
     * @return its non-null code id
     * @throws NullPointerException if the diagnostic has no code
     */
    @NotNull
    private static String code(@NotNull final FileDiagnostic diagnostic) {
        final DiagnosticCode code = Objects.requireNonNull(diagnostic.diagnostic().code(), "diagnostic code");
        return code.id();
    }

    /**
     * Returns a diagnostic's unsanitized plain message.
     *
     * @param diagnostic the located diagnostic
     * @return the complete plain message
     */
    @NotNull
    private static String message(@NotNull final FileDiagnostic diagnostic) {
        return diagnostic.diagnostic().message().toPlainString();
    }

    /**
     * Renders literal code/range pairs for ordered diagnostic assertions.
     *
     * @param diagnostics located diagnostics in publication order
     * @return a new ordered list of compact pairs
     */
    @NotNull
    private static List<String> diagnosticLocations(@NotNull final List<FileDiagnostic> diagnostics) {
        final List<String> result = new ArrayList<>(diagnostics.size());
        for (final FileDiagnostic diagnostic : diagnostics) {
            result.add(code(diagnostic) + "@[" + diagnostic.range().start() + ','
                    + diagnostic.range().end() + ")");
        }
        return List.copyOf(result);
    }

    /**
     * Finds the first diagnostic carrying an exact code.
     *
     * @param diagnostics located diagnostics to search
     * @param id required code id
     * @return the matching diagnostic
     * @throws AssertionError if no diagnostic matches
     */
    @NotNull
    private static FileDiagnostic requireCode(@NotNull final List<FileDiagnostic> diagnostics,
            @NotNull final String id) {
        for (final FileDiagnostic diagnostic : diagnostics) {
            if (id.equals(code(diagnostic))) {
                return diagnostic;
            }
        }
        throw new AssertionError("missing diagnostic " + id + " in " + diagnosticLocations(diagnostics));
    }

    /**
     * Reports whether a diagnostic list contains an exact code.
     *
     * @param diagnostics located diagnostics to search
     * @param id code id to find
     * @return whether one diagnostic matches
     */
    private static boolean hasCode(@NotNull final List<FileDiagnostic> diagnostics, @NotNull final String id) {
        for (final FileDiagnostic diagnostic : diagnostics) {
            if (id.equals(code(diagnostic))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Asserts every scalar field of a key symbol.
     *
     * @param symbol key symbol to inspect
     * @param name expected name
     * @param range expected complete range
     * @param selection expected name range
     * @param detail expected optional value detail
     */
    private static void assertSymbol(@NotNull final DocumentSymbol symbol,
            @NotNull final String name,
            @NotNull final TextRange range,
            @NotNull final TextRange selection,
            @Nullable final String detail) {
        assertAll(
                () -> assertEquals(name, symbol.name()),
                () -> assertEquals(SymbolKind.KEY, symbol.kind()),
                () -> assertEquals(range, symbol.range()),
                () -> assertEquals(selection, symbol.selectionRange()),
                () -> assertEquals(detail, symbol.detail()));
    }

    /**
     * Applies ascending non-overlapping replacements from the end of the source.
     *
     * @param text original source text
     * @param replacements replacements in ascending range order
     * @return the fully replaced text
     */
    @NotNull
    private static String apply(@NotNull final String text, @NotNull final List<TextReplacement> replacements) {
        String result = text;
        for (int index = replacements.size() - 1; index >= 0; index--) {
            result = replacements.get(index).applyTo(result);
        }
        return result;
    }
}
