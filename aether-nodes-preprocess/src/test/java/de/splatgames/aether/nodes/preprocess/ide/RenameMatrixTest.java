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

package de.splatgames.aether.nodes.preprocess.ide;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.text.SubstitutionSyntax;
import de.splatgames.aether.nodes.preprocess.text.TextDirectiveSyntax;
import de.splatgames.aether.nodes.preprocess.text.TextDirectives;
import de.splatgames.aether.nodes.preprocess.text.TextPreprocessResult;
import de.splatgames.aether.nodes.preprocess.text.TextPreprocessor;
import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.preprocess.token.MiniCpp;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the rename matrix across provenance detail levels and both preprocessing engines.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RenameMatrixTest {

    @Test
    @DisplayName("token-engine rename decisions match the complete detail matrix")
    void tokenEngineMatrix() {
        for (final MatrixCase testCase : tokenCases()) {
            for (final ProvenanceDetail detail : ProvenanceDetail.values()) {
                final MiniCpp.Run run = MiniCpp.run(
                        MiniCpp.directiveBuilder().detail(detail), testCase.source(), testCase.files());
                final ExpandedTokens output = run.output();
                final TokenBuffer assembly = output.toTokenBuffer(MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));
                final List<Span> assemblyOccurrences = tokenSpans(assembly, testCase.symbol());
                final ExpansionNavigator navigator = ExpansionNavigator.of(output.sources());
                final RenameFeasibility actual = navigator.renameFeasibility(assemblyOccurrences);

                assertAll(
                        () -> assertThat(MiniCpp.codes(run.diagnostics()))
                                .as(testCase.name() + " " + detail + " diagnostics").isEmpty(),
                        () -> assertThat(actual)
                                .as(testCase.name() + " " + detail).hasToString(testCase.expected(detail)));

                if (detail != ProvenanceDetail.NONE) {
                    final RenameFeasibility direct = navigator.renameFeasibility(
                            outputSpans(output, testCase.symbol()));
                    assertEquivalent(actual, direct, testCase.name() + " " + detail + " direct locations");
                }
            }
        }
    }

    @Test
    @DisplayName("directives inside arguments preserve argument edits but not nested definition bodies")
    void directivesInsideArgumentsKeepOnlyArgumentEdits() {
        final String source = "#define f(x) x x\nf (v\n#undef f\n#define f 2\nf)\n";
        for (final ProvenanceDetail detail : List.of(ProvenanceDetail.FULL, ProvenanceDetail.FLATTENED)) {
            final MiniCpp.Run run = MiniCpp.run(MiniCpp.directiveBuilder().detail(detail), source, Map.of());
            final TokenBuffer assembly = run.output().toTokenBuffer(MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));
            final ExpansionNavigator navigator = ExpansionNavigator.of(run.output().sources());
            final RenameFeasibility body = navigator.renameFeasibility(tokenSpans(assembly, "2"));

            assertAll(
                    () -> assertThat(navigator.renameFeasibility(tokenSpans(assembly, "v")))
                            .isEqualTo(new RenameFeasibility.Allowed(List.of(run.root().span(20, 21)))),
                    () -> assertThat(body).isInstanceOfSatisfying(
                            RenameFeasibility.Rejected.class,
                            rejected -> assertThat(rejected.reason()).isEqualTo(RejectReason.IN_DEFINITION_BODY)));
        }
    }

    @Test
    @DisplayName("an included closing delimiter preserves flattened argument edits")
    void includedCloserPreservesArgumentEdits() {
        final String source = "#define f(x) x x\nf(v\n#include \"c.h\"\n";
        for (final ProvenanceDetail detail : List.of(ProvenanceDetail.FULL, ProvenanceDetail.FLATTENED)) {
            final MiniCpp.Run run = MiniCpp.run(
                    MiniCpp.directiveBuilder().detail(detail), source, Map.of("/c.h", ")\n"));
            final TokenBuffer assembly = run.output().toTokenBuffer(MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));
            final RenameFeasibility feasibility = ExpansionNavigator.of(run.output().sources())
                    .renameFeasibility(tokenSpans(assembly, "v"));

            assertAll(
                    () -> assertThat(MiniCpp.codes(run.diagnostics())).as(detail.name()).isEmpty(),
                    () -> assertThat(feasibility).as(detail.name())
                            .isEqualTo(new RenameFeasibility.Allowed(List.of(run.root().span(19, 20)))));
        }
    }

    @Test
    @DisplayName("text substitutions map arguments only at full detail")
    void textEngineMatrix() {
        final String source = "@define f(p) <${p}>\nv ${f(v)}\n";
        for (final ProvenanceDetail detail : ProvenanceDetail.values()) {
            final SourceMap sources = SourceMap.create();
            final SourceUnit root = sources.addRoot(SourceText.of("main.cfg", source));
            final TextPreprocessResult result = TextPreprocessor.builder()
                    .directives(TextDirectiveSyntax.lineStart("@"))
                    .directive("define", TextDirectives.define())
                    .substitution(SubstitutionSyntax.delimited("${", "}"))
                    .detail(detail)
                    .build()
                    .run(PreprocessRequest.of(root, Diagnostics.create()));
            final SourceUnit output = result.output();
            final ExpansionNavigator navigator = ExpansionNavigator.of(sources);
            final List<Span> occurrences = textSpans(output, "v");
            final String expected = switch (detail) {
                case FULL -> "Allowed[edits=[#0:20..21, #0:26..27]]";
                case FLATTENED ->
                        "Rejected[blocker=#2:4..5, macroName=null, reason=SYNTHESIZED]";
                case NONE -> "Rejected[blocker=#1:4..5, macroName=null, reason=SYNTHESIZED]";
            };

            assertThat(navigator.renameFeasibility(occurrences)).as(detail.name()).hasToString(expected);
        }
    }

    @Test
    @DisplayName("text substitution edits preserve a supplementary-character argument span")
    void preservesSurrogatePairArgumentEdit() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.cfg", "@define f(p) [${p}]\n${f(𝑥)}\n"));
        final TextPreprocessResult result = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("define", TextDirectives.define())
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build()
                .run(PreprocessRequest.of(root, Diagnostics.create()));
        final SourceUnit output = result.output();
        final List<Span> occurrences = textSpans(output, "𝑥");
        final RenameFeasibility feasibility = ExpansionNavigator.of(sources).renameFeasibility(occurrences);

        assertAll(
                () -> assertThat(occurrences).containsExactly(output.span(2, 4)),
                () -> assertThat(feasibility)
                        .isEqualTo(new RenameFeasibility.Allowed(List.of(root.span(24, 26)))),
                () -> assertThat(sources.text(root.span(24, 26))).isEqualTo("𝑥"));
    }

    @Test
    @DisplayName("programmatic definition bodies retain the full-detail macro name")
    void programmaticBodyNamesMacro() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "F(a)"));
        final MacroTable table = MiniCpp.tableIn(sources, "F(x) x + y");
        final ExpandedTokens output = MiniCpp.engine().run(
                PreprocessRequest.of(root, Diagnostics.create()), table);
        final TokenBuffer assembly = output.toTokenBuffer(MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));
        final RenameFeasibility feasibility = ExpansionNavigator.of(sources)
                .renameFeasibility(tokenSpans(assembly, "+"));

        assertThat(feasibility).isInstanceOfSatisfying(
                RenameFeasibility.Rejected.class,
                rejected -> assertAll(
                        () -> assertThat(rejected.macroName()).isEqualTo("F"),
                        () -> assertThat(rejected.reason()).isEqualTo(RejectReason.IN_DEFINITION_BODY)));
    }

    /**
     * Returns the literal token-engine rename matrix.
     *
     * @return immutable matrix cases
     */
    @NotNull
    private static List<MatrixCase> tokenCases() {
        return List.of(
                new MatrixCase(
                        "argument once and file",
                        "#define ID(x) x\nint v; ID(v) = v;\n",
                        Map.of(),
                        "v",
                        "Allowed[edits=[#0:20..21, #0:26..27, #0:31..32]]",
                        "Allowed[edits=[#0:20..21, #0:26..27, #0:31..32]]",
                        "Rejected[blocker=#1:7..8, macroName=null, reason=SYNTHESIZED]"),
                new MatrixCase(
                        "argument twice",
                        "#define T(x) x x\nT(v)\n",
                        Map.of(),
                        "v",
                        "Allowed[edits=[#0:19..20]]",
                        "Allowed[edits=[#0:19..20]]",
                        "Rejected[blocker=#1:0..1, macroName=null, reason=SYNTHESIZED]"),
                new MatrixCase(
                        "definition body",
                        "#define G v\nG v\n",
                        Map.of(),
                        "v",
                        "Rejected[blocker=#2:0..1, macroName=G, reason=IN_DEFINITION_BODY]",
                        "Rejected[blocker=#2:0..1, macroName=G, reason=IN_DEFINITION_BODY]",
                        "Rejected[blocker=#1:0..1, macroName=null, reason=SYNTHESIZED]"),
                new MatrixCase(
                        "pasted token",
                        "#define P(x) x ## 1\nP(v) v1\n",
                        Map.of(),
                        "v1",
                        "Rejected[blocker=#3:0..2, macroName=P, reason=SYNTHESIZED]",
                        "Rejected[blocker=#3:0..2, macroName=null, reason=SYNTHESIZED]",
                        "Rejected[blocker=#2:0..2, macroName=null, reason=SYNTHESIZED]"),
                new MatrixCase(
                        "nested argument",
                        "#define G(x) x\n#define F(x) G(x)\nF(v) v\n",
                        Map.of(),
                        "v",
                        "Allowed[edits=[#0:35..36, #0:38..39]]",
                        "Allowed[edits=[#0:35..36, #0:38..39]]",
                        "Rejected[blocker=#1:0..1, macroName=null, reason=SYNTHESIZED]"),
                new MatrixCase(
                        "included argument",
                        "#include \"inc.h\"\nv\n",
                        Map.of("/inc.h", "#define ID(x) x\nID(v)\n"),
                        "v",
                        "Allowed[edits=[#0:17..18, #1:19..20]]",
                        "Allowed[edits=[#0:17..18, #1:19..20]]",
                        "Rejected[blocker=#2:0..1, macroName=null, reason=SYNTHESIZED]"),
                new MatrixCase(
                        "directives in arguments",
                        "#define f(x) x x\nf (v\n#undef f\n#define f 2\nf)\n",
                        Map.of(),
                        "v",
                        "Allowed[edits=[#0:20..21]]",
                        "Allowed[edits=[#0:20..21]]",
                        "Rejected[blocker=#1:0..1, macroName=null, reason=SYNTHESIZED]"),
                new MatrixCase(
                        "same file twice",
                        "#include \"inc.h\"\n#include \"inc.h\"\n",
                        Map.of("/inc.h", "v\n"),
                        "v",
                        "Allowed[edits=[#1:0..1]]",
                        "Allowed[edits=[#1:0..1]]",
                        "Allowed[edits=[#1:0..1]]"),
                new MatrixCase(
                        "stringized and copied",
                        "#define S(x) #x x\nS(v)\n",
                        Map.of(),
                        "v",
                        "Allowed[edits=[#0:20..21]]",
                        "Allowed[edits=[#0:20..21]]",
                        "Rejected[blocker=#2:4..5, macroName=null, reason=SYNTHESIZED]"),
                new MatrixCase(
                        "argument and inner body",
                        "#define G(x) x z\n#define F(x) G(x)\nF(z)\n",
                        Map.of(),
                        "z",
                        "Rejected[blocker=#3:2..3, macroName=G, reason=IN_DEFINITION_BODY]",
                        "Rejected[blocker=#2:2..3, macroName=null, reason=IN_DEFINITION_BODY]",
                        "Rejected[blocker=#1:0..1, macroName=null, reason=SYNTHESIZED]"));
    }

    /**
     * Collects exact matching token spans from one materialized token buffer.
     *
     * @param buffer parser input buffer
     * @param symbol exact token spelling
     * @return spans in ascending token order
     */
    @NotNull
    private static List<Span> tokenSpans(@NotNull final TokenBuffer buffer, @NotNull final String symbol) {
        final ArrayList<Span> result = new ArrayList<>();
        for (int index = 0; index < buffer.size() - 1; index++) {
            if (buffer.text(index).equals(symbol)) {
                result.add(buffer.span(index));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Collects exact matching public locations from one expanded token output.
     *
     * @param output expanded token output
     * @param symbol exact token spelling
     * @return public locations in ascending token order
     */
    @NotNull
    private static List<Span> outputSpans(@NotNull final ExpandedTokens output, @NotNull final String symbol) {
        final ArrayList<Span> result = new ArrayList<>();
        for (int index = 0; index < output.size() - 1; index++) {
            if (output.text(index).equals(symbol)) {
                result.add(output.location(index));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Collects non-overlapping exact text matches in one output unit.
     *
     * @param output text-engine output unit
     * @param symbol exact text to match
     * @return matching output spans
     */
    @NotNull
    private static List<Span> textSpans(@NotNull final SourceUnit output, @NotNull final String symbol) {
        final ArrayList<Span> result = new ArrayList<>();
        final String text = output.text().asString();
        int from = 0;
        while (from <= text.length() - symbol.length()) {
            final int found = text.indexOf(symbol, from);
            if (found < 0) {
                break;
            }
            result.add(output.span(found, found + symbol.length()));
            from = found + symbol.length();
        }
        return List.copyOf(result);
    }

    /**
     * Asserts equality for allowed results and reason equality for rejected results.
     *
     * @param assembly result over parser-input spans
     * @param direct result over direct output locations
     * @param description assertion description
     */
    private static void assertEquivalent(@NotNull final RenameFeasibility assembly,
            @NotNull final RenameFeasibility direct,
            @NotNull final String description) {
        if (assembly instanceof final RenameFeasibility.Allowed allowed) {
            assertThat(direct).as(description).isEqualTo(allowed);
        } else {
            final RenameFeasibility.Rejected rejected = (RenameFeasibility.Rejected) assembly;
            assertThat(direct).as(description).isInstanceOfSatisfying(
                    RenameFeasibility.Rejected.class,
                    candidate -> assertThat(candidate.reason()).isEqualTo(rejected.reason()));
        }
    }

    /**
     * One literal token-engine matrix row.
     *
     * @param name case description
     * @param source root source
     * @param files include resources
     * @param symbol occurrence spelling
     * @param full expected full-detail result
     * @param flattened expected flattened-detail result
     * @param none expected no-detail result
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MatrixCase(@NotNull String name,
            @NotNull String source,
            @NotNull Map<String, String> files,
            @NotNull String symbol,
            @NotNull String full,
            @NotNull String flattened,
            @NotNull String none) {

        /**
         * Selects the literal result for one provenance detail.
         *
         * @param detail provenance detail
         * @return expected result string
         */
        @NotNull
        private String expected(@NotNull final ProvenanceDetail detail) {
            return switch (detail) {
                case FULL -> this.full;
                case FLATTENED -> this.flattened;
                case NONE -> this.none;
            };
        }
    }
}
