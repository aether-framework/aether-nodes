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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.testkit.Golden;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.StringWriter;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * Pins complete pretty SARIF files for representative diagnostic streams.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SarifGoldenTest {

    /**
     * Root directory containing SARIF goldens.
     */
    @NotNull
    private static final Path ROOT = Path.of("src/test/resources/diagnostics/sarif");

    @Test
    @DisplayName("basic SARIF log matches its golden and the structure checker")
    void matchesBasicGolden() {
        final SourceMap sources = ReportFixtures.basicSources();
        assertGolden("basic.sarif.json", write(
                sources, List.of(ReportFixtures.basicDiagnostic(sources)), null));
    }

    @Test
    @DisplayName("sorted mixed driver lint and framework rules match their golden")
    void matchesRulesGolden() {
        final List<Diagnostic> diagnostics = List.of(
                Diagnostic.builder(GoldenCode.LATER, Message.text("later")).build(),
                Diagnostic.builder(GoldenCode.EARLIER, Message.text("earlier")).build(),
                Diagnostic.builder(ReportCodes.UNKNOWN_CODE, Message.text("framework")).build());

        assertGolden("rules.sarif.json", write(SourceMap.create(), diagnostics, null));
    }

    @Test
    @DisplayName("include and expansion provenance match their golden")
    void matchesProvenanceGolden() {
        final ProvenanceFixture fixture = provenanceFixture();
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("expanded error"))
                .label(Label.primary(fixture.expanded().span()))
                .label(Label.secondary(fixture.included().span(0, 1), "related"))
                .child(Note.of(NoteKind.HELP, Message.text("inspect the include"),
                        List.of(Label.secondary(fixture.included().span(2, 7), "argument"))))
                .build();

        assertGolden("provenance.sarif.json", write(fixture.sources(), List.of(diagnostic), null));
    }

    @Test
    @DisplayName("mapped and unmappable suggestions match their fixes golden")
    void matchesFixesGolden() {
        final ProvenanceFixture fixture = provenanceFixture();
        final Suggestion mapped = Suggestion.replace(fixture.expanded().span(), "other", "replace argument");
        final SourceUnit synthetic = fixture.sources()
                .beginExpansion(fixture.included().span(0, 1), "B", ExpansionKind.BUILTIN)
                .appendSynthesized("generated")
                .finish();
        final Suggestion unmappable = Suggestion.replace(synthetic.span(), "other", "replace generated");
        final Diagnostic first = Diagnostic.error(fixture.expanded().span(), "mapped suggestion")
                .withSuggestions(List.of(mapped));
        final Diagnostic second = Diagnostic.error(fixture.included().span(0, 1), "unmappable suggestion")
                .withSuggestions(List.of(unmappable));

        assertGolden("fixes.sarif.json", write(fixture.sources(), List.of(first, second), null));
    }

    @Test
    @DisplayName("virtual and BOM-backed locations match their golden")
    void matchesVirtualAndBomGolden() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit virtual = sources.addRoot(SourceText.of("a:b c/ü", "virtual\n"));
        final SourceUnit bom = sources.addRoot(
                SourceText.of("bom.calc", "bom text\n", 3), ResourceId.virtual("bom.calc"));

        assertGolden("virtual-and-bom.sarif.json", write(sources, List.of(
                Diagnostic.error(virtual.span(0, 7), "virtual source"),
                Diagnostic.builder(Severity.WARNING, Message.text("BOM source"))
                        .label(Label.primary(bom.span(0, 3)))
                        .build()), null));
    }

    @Test
    @DisplayName("BUG abort and exit metadata match their golden")
    void matchesAbortedGolden() {
        final Diagnostic bug = Diagnostic.builder(Severity.BUG, Message.text("backend invariant failed")).build();

        assertGolden("aborted.sarif.json", write(SourceMap.create(), List.of(bug), writer -> {
            writer.markAborted("build aborted");
            writer.exitCode(4);
        }));
    }

    /**
     * Writes one complete pretty SARIF log.
     *
     * @param sources source lineage
     * @param diagnostics diagnostics in acceptance order
     * @param mutation optional writer mutation before close
     * @return complete SARIF text
     */
    @NotNull
    private static String write(@NotNull final SourceMap sources,
            @NotNull final List<Diagnostic> diagnostics,
            @Nullable final Consumer<SarifLogWriter> mutation) {
        final StringWriter out = new StringWriter();
        try (SarifLogWriter writer = SarifLogWriter.create(
                out,
                sources,
                new ToolDescriptor(
                        "aether-nodes-test", "0.1.0", URI.create("https://example.test/aether-nodes")),
                SarifOptions.defaults())) {
            for (final Diagnostic diagnostic : diagnostics) {
                writer.accept(diagnostic);
            }
            if (mutation != null) {
                mutation.accept(writer);
            }
        }
        return out.toString();
    }

    /**
     * Checks structure and compares one exact text with its named golden.
     *
     * @param name file name below the SARIF golden root
     * @param actual complete actual text
     */
    private static void assertGolden(@NotNull final String name, @NotNull final String actual) {
        SarifStructure.assertValid(actual);
        Golden.assertMatches(ROOT.resolve(name), actual);
    }

    /**
     * Creates an include containing an argument-derived expansion.
     *
     * @return source lineage fixture
     */
    @NotNull
    private static ProvenanceFixture provenanceFixture() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root.mc", "#include \"net.mc\""));
        final SourceUnit included = sources.addIncluded(
                root.span(0, 17), SourceText.of("net.mc", "F(value)"), ResourceId.virtual("net.mc"));
        final SourceUnit expanded = sources.beginExpansion(
                        included.span(0, 8), "F", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(included.span(2, 7), SegmentRole.ARGUMENT)
                .finish();
        return new ProvenanceFixture(sources, included, expanded);
    }

    /**
     * Groups source-map state used by provenance goldens.
     *
     * @param sources source lineage
     * @param included included editable unit
     * @param expanded derived expansion unit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ProvenanceFixture(@NotNull SourceMap sources,
            @NotNull SourceUnit included,
            @NotNull SourceUnit expanded) {
    }

    /**
     * Supplies reverse-ordered non-framework rules including lint metadata.
     *
     * <p>Additional constants may be added. Callers must use a {@code default} branch when switching.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum GoldenCode implements DiagnosticCode {

        /**
         * Later-sorting lint rule emitted first.
         */
        LATER("MC2002", Severity.WARNING, "later rule", new LintInfo("later-key", LintLevel.WARN, "cleanup")),

        /**
         * Earlier-sorting ordinary rule emitted second.
         */
        EARLIER("MC0001", Severity.ERROR, "earlier rule", null);

        /**
         * Shared numeric code space.
         */
        @NotNull
        private static final CodeSpace SPACE = CodeSpace.numeric("MC").build();

        /**
         * Stable wire id.
         */
        @NotNull
        private final String id;

        /**
         * Default severity.
         */
        @NotNull
        private final Severity severity;

        /**
         * Short English summary.
         */
        @NotNull
        private final String summary;

        /**
         * Optional lint metadata.
         */
        @Nullable
        private final LintInfo lint;

        /**
         * Creates one golden rule.
         *
         * @param id stable wire id
         * @param severity default severity
         * @param summary short summary
         * @param lint optional lint metadata
         */
        GoldenCode(@NotNull final String id,
                @NotNull final Severity severity,
                @NotNull final String summary,
                @Nullable final LintInfo lint) {
            this.id = id;
            this.severity = severity;
            this.summary = summary;
            this.lint = lint;
        }

        /**
         * Returns the stable id.
         *
         * @return wire id
         */
        @NotNull
        @Override
        public String id() {
            return this.id;
        }

        /**
         * Returns the fixture code space.
         *
         * @return numeric {@code MC} space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns default severity.
         *
         * @return configured severity
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return this.severity;
        }

        /**
         * Returns the short summary.
         *
         * @return configured summary
         */
        @NotNull
        @Override
        public String summary() {
            return this.summary;
        }

        /**
         * Returns optional lint metadata.
         *
         * @return lint metadata, or {@code null}
         */
        @Nullable
        @Override
        public LintInfo lint() {
            return this.lint;
        }
    }
}
