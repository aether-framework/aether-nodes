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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SegmentMap;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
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
 * Verifies reduced token-provenance detail, group boundaries, roles, and hygiene degradation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenDetailTest {

    @Test
    @DisplayName("all detail modes preserve kinds, spellings, diagnostics, and file locations")
    void detailModesAreMetamorphic() {
        final MacroTable table = MiniCpp.table("F(x) x + B", "B 2", "P(x) x ## z");
        final DetailRun full = run(ProvenanceDetail.FULL, "F(a) P(q)", table);
        final DetailRun flattened = run(ProvenanceDetail.FLATTENED, "F(a) P(q)", table);
        final DetailRun none = run(ProvenanceDetail.NONE, "F(a) P(q)", table);

        assertAll(
                () -> assertThat(MiniCpp.spellings(full.output)).isEqualTo("a + 2 qz"),
                () -> assertThat(kinds(flattened.output)).isEqualTo(kinds(full.output)),
                () -> assertThat(kinds(none.output)).isEqualTo(kinds(full.output)),
                () -> assertThat(texts(flattened.output)).isEqualTo(texts(full.output)),
                () -> assertThat(texts(none.output)).isEqualTo(texts(full.output)),
                () -> assertThat(MiniCpp.codes(flattened.diagnostics))
                        .isEqualTo(MiniCpp.codes(full.diagnostics)),
                () -> assertThat(MiniCpp.codes(none.diagnostics))
                        .isEqualTo(MiniCpp.codes(full.diagnostics)));

        for (int index = 0; index < full.output.size() - 1; index++) {
            final Span spelling = full.output.sources().spelling(full.output.location(index));
            assertThat(full.output.sources().text(spelling)).isEqualTo(full.output.text(index));
        }
        assertFileLocations(flattened);
        assertFileLocations(none);
        assertThat(flattened.sources.units().stream()
                .filter(TokenDetailTest::isFlattenedExpansion))
                .hasSize(2);
    }

    @Test
    @DisplayName("error spellings never include omitted source separators at full detail")
    void keepsErrorSpellingsMetamorphicAcrossDetailLevels() {
        final MacroTable table = MiniCpp.table("T(a,b) a b", "G(x) x");
        final DetailRun full = run(ProvenanceDetail.FULL, "T(G, (1,2)) z", table);
        final DetailRun flattened = run(ProvenanceDetail.FLATTENED, "T(G, (1,2)) z", table);
        final DetailRun none = run(ProvenanceDetail.NONE, "T(G, (1,2)) z", table);

        assertAll(
                () -> assertThat(MiniCpp.spellings(full.output)).isEqualTo("G (1,2) z"),
                () -> assertThat(texts(flattened.output)).isEqualTo(texts(full.output)),
                () -> assertThat(texts(none.output)).isEqualTo(texts(full.output)));
    }

    @Test
    @DisplayName("flattened root-spelled error tokens retain their argument role")
    void classifiesRootSpelledErrorsAsArguments() {
        final DetailRun run = run(
                ProvenanceDetail.FLATTENED, "ID(G(a,b)) z", MiniCpp.table("ID(x) x", "G(x) x"));
        final SourceUnit unit = run.sources.findUnit(run.output.location(0).unit());
        final SegmentMap segments = unit.segments();

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output)).isEqualTo("G(a,b) z"),
                () -> assertThat(segments.role(segments.indexAt(run.output.start(0))))
                        .isEqualTo(SegmentRole.ARGUMENT));
    }

    @Test
    @DisplayName("reduced detail preserves nested invocation error spellings")
    void preservesNestedErrorSpellingsAcrossDetailModes() {
        final MacroTable table = MiniCpp.table("C(n,r) n ( 1 r", "G(x,y) x y");
        final DetailRun full = run(ProvenanceDetail.FULL, "C(G, ))", table);
        final DetailRun flattened = run(ProvenanceDetail.FLATTENED, "C(G, ))", table);
        final DetailRun none = run(ProvenanceDetail.NONE, "C(G, ))", table);

        assertAll(
                () -> assertThat(MiniCpp.spellings(full.output)).isEqualTo("G ( 1)"),
                () -> assertThat(MiniCpp.spellings(flattened.output))
                        .isEqualTo(MiniCpp.spellings(full.output)),
                () -> assertThat(MiniCpp.spellings(none.output))
                        .isEqualTo(MiniCpp.spellings(full.output)),
                () -> assertThat(MiniCpp.codes(flattened.diagnostics))
                        .isEqualTo(MiniCpp.codes(full.diagnostics)),
                () -> assertThat(MiniCpp.codes(none.diagnostics))
                        .isEqualTo(MiniCpp.codes(full.diagnostics)));
    }

    @Test
    @DisplayName("reduced detail keeps nested diagnostic anchors distinct and public")
    void preservesNestedDiagnosticAnchorsAcrossDetailModes() {
        final MacroTable table = MiniCpp.table("F(x) [x]", "G F(a,b)", "ID(x) x");
        final DetailRun full = run(ProvenanceDetail.FULL, "ID(G) G", table);
        final DetailRun flattened = run(ProvenanceDetail.FLATTENED, "ID(G) G", table);
        final DetailRun none = run(ProvenanceDetail.NONE, "ID(G) G", table);

        assertAll(
                () -> assertThat(MiniCpp.codes(full.diagnostics)).containsExactly("AN0442", "AN0442"),
                () -> assertThat(MiniCpp.codes(flattened.diagnostics))
                        .isEqualTo(MiniCpp.codes(full.diagnostics)),
                () -> assertThat(MiniCpp.codes(none.diagnostics)).isEqualTo(MiniCpp.codes(full.diagnostics)),
                () -> assertThat(flattened.diagnostics.snapshot().all()).allSatisfy(
                        diagnostic -> assertThat(diagnostic.anchorSpan().unit()).isEqualTo(flattened.root.id())),
                () -> assertThat(none.diagnostics.snapshot().all()).allSatisfy(
                        diagnostic -> assertThat(diagnostic.anchorSpan().unit()).isEqualTo(none.root.id())));
    }

    @Test
    @DisplayName("no-detail anchored output and assembly agree on token adjacency")
    void matchesAssemblyJointFlagsForAnchoredOutput() {
        final DetailRun run = run(ProvenanceDetail.NONE, "ID(a)b", MiniCpp.table("ID(x) x"));
        final TokenBuffer buffer = run.output.toTokenBuffer(MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));

        assertAll(
                () -> assertThat(run.output.flags(0) & de.splatgames.aether.nodes.lex.TokenFlags.JOINT_WITH_NEXT)
                        .isZero(),
                () -> assertThat(buffer.flags(0) & de.splatgames.aether.nodes.lex.TokenFlags.JOINT_WITH_NEXT)
                        .isZero());
    }

    @Test
    @DisplayName("flattened groups classify argument, definition, and synthesized rows")
    void flattenedGroupsRecordRoles() {
        final DetailRun run = run(
                ProvenanceDetail.FLATTENED, "F(a)", MiniCpp.table("F(x) x body x ## z"));
        final SourceUnit unit = run.sources.findUnit(run.output.location(0).unit());
        assertThat(unit).isNotNull();
        final SegmentMap segments = unit.segments();
        assertThat(segments).isNotNull();

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output)).isEqualTo("a body az"),
                () -> assertThat(run.output.unitId(0)).isEqualTo(run.output.unitId(1)),
                () -> assertThat(run.output.unitId(1)).isEqualTo(run.output.unitId(2)),
                () -> assertThat(segments.role(segments.indexAt(run.output.start(0))))
                        .isEqualTo(SegmentRole.ARGUMENT),
                () -> assertThat(segments.role(segments.indexAt(run.output.start(1))))
                        .isEqualTo(SegmentRole.DEFINITION),
                () -> assertThat(segments.role(segments.indexAt(run.output.start(2))))
                        .isEqualTo(SegmentRole.SYNTHESIZED));
    }

    @Test
    @DisplayName("flattened arguments retain their role when directives shrink the invocation call site")
    void flattenedArgumentsSurviveDirectivesInArguments() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder().detail(ProvenanceDetail.FLATTENED),
                "#define f(x) x x\nf (1\n#undef f\n#define f 2\nf)\n",
                Map.of());
        final SourceUnit unit = run.output().sources().findUnit(run.output().location(0).unit());
        assertThat(unit).isNotNull();
        final SegmentMap segments = unit.segments();
        assertThat(segments).isNotNull();
        final int argumentSegment = segments.indexAt(run.output().start(0));
        final int definitionSegment = segments.indexAt(run.output().start(1));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("1 2 1 2"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(segments.role(argumentSegment)).isEqualTo(SegmentRole.ARGUMENT),
                () -> assertThat(segments.spellingOf(run.output().start(0), run.output().end(0)))
                        .isEqualTo(run.root().span(20, 21)),
                () -> assertThat(segments.role(definitionSegment)).isEqualTo(SegmentRole.DEFINITION),
                () -> assertThat(segments.spellingOf(run.output().start(1), run.output().end(1)))
                        .isEqualTo(run.root().span(41, 42)),
                () -> assertThat(unit.origin()).isInstanceOfSatisfying(
                        SourceOrigin.Expanded.class,
                        expanded -> assertThat(expanded.callSite()).isEqualTo(run.root().span(17, 18))));
    }

    @Test
    @DisplayName("flattened arguments retain their role when an included file closes the invocation")
    void flattenedArgumentsSurviveIncludedClosingDelimiter() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder().detail(ProvenanceDetail.FLATTENED),
                "#define f(x) x x\nf(v\n#include \"c.h\"\n",
                Map.of("/c.h", ")\n"));
        final SourceUnit unit = run.output().sources().findUnit(run.output().location(0).unit());
        assertThat(unit).isNotNull();
        final SegmentMap segments = unit.segments();
        assertThat(segments).isNotNull();

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("v v"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(segments.role(segments.indexAt(run.output().start(0))))
                        .isEqualTo(SegmentRole.ARGUMENT),
                () -> assertThat(segments.spellingOf(run.output().start(0), run.output().end(0)))
                        .isEqualTo(run.root().span(19, 20)),
                () -> assertThat(unit.origin()).isInstanceOfSatisfying(
                        SourceOrigin.Expanded.class,
                        expanded -> assertThat(expanded.callSite()).isEqualTo(run.root().span(17, 18))));
    }

    @Test
    @DisplayName("flattened rows retain synthesized roles through parameter forwarding")
    void flattenedGroupsRetainForwardedSynthesizedRoles() {
        final DetailRun run = run(ProvenanceDetail.FLATTENED, "ID(cat(a,b)) ID(str(q))",
                MiniCpp.table("cat(a,b) a ## b", "ID(x) x", "str(x) #x"));
        final SourceUnit pastedUnit = run.sources.findUnit(run.output.location(0).unit());
        final SourceUnit stringizedUnit = run.sources.findUnit(run.output.location(1).unit());
        assertThat(pastedUnit).isNotNull();
        assertThat(stringizedUnit).isNotNull();
        final SegmentMap pastedSegments = pastedUnit.segments();
        final SegmentMap stringizedSegments = stringizedUnit.segments();
        assertThat(pastedSegments).isNotNull();
        assertThat(stringizedSegments).isNotNull();

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output)).isEqualTo("ab \"q\""),
                () -> assertThat(pastedSegments.role(pastedSegments.indexAt(run.output.start(0))))
                        .isEqualTo(SegmentRole.SYNTHESIZED),
                () -> assertThat(stringizedSegments.role(stringizedSegments.indexAt(run.output.start(1))))
                        .isEqualTo(SegmentRole.SYNTHESIZED));
    }

    @Test
    @DisplayName("no-detail groups extend through root rows consumed by nested invocation")
    void noDetailGroupsUseCompleteRootCallSite() {
        final DetailRun run = run(
                ProvenanceDetail.NONE, "E(a) tail", MiniCpp.table("E F", "F(x) x"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output)).isEqualTo("a tail"),
                () -> assertThat(run.output.location(0)).isEqualTo(run.root.span(0, 4)),
                () -> assertThat(run.output.location(1)).isEqualTo(run.root.span(5, 9)));
    }

    @Test
    @DisplayName("mixed root body rows do not create a physical invocation range")
    void separatesRootBodyRowsFromLaterRootInvocationRows() {
        final DetailRun full = runWithLiveRootBody(ProvenanceDetail.FULL);
        final DetailRun flattened = runWithLiveRootBody(ProvenanceDetail.FLATTENED);
        final DetailRun none = runWithLiveRootBody(ProvenanceDetail.NONE);

        assertAll(
                () -> assertThat(full.output.text(full.output.size() - 2)).isEqualTo("F ( x )"),
                () -> assertThat(flattened.output.text(flattened.output.size() - 2)).isEqualTo("F ( x )"),
                () -> assertThat(none.output.text(none.output.size() - 2)).isEqualTo("F ( x )"),
                () -> assertThat(MiniCpp.codes(full.diagnostics)).containsExactly("AN0442"),
                () -> assertThat(flattened.diagnostics.snapshot().all().getFirst().anchorSpan())
                        .isEqualTo(flattened.root.span(14, 19)),
                () -> assertThat(none.diagnostics.snapshot().all().getFirst().anchorSpan())
                        .isEqualTo(none.root.span(14, 19)));
    }

    @Test
    @DisplayName("hygiene is retained by full detail and warned once otherwise")
    void reducedDetailWarnsOnceForIgnoredHygiene() {
        final TokenBuffer body = MiniCpp.tokens("x");
        final ObjectMacro macro = new ObjectMacro(
                "H", TokenSlice.of(body, 0, body.size() - 1), null, HygieneMode.CALL_SITE);
        final MacroTable table = MacroTable.of(List.of(macro));
        final DetailRun full = run(ProvenanceDetail.FULL, "H H", table);
        final DetailRun flattened = run(ProvenanceDetail.FLATTENED, "H H", table);
        final DetailRun none = run(ProvenanceDetail.NONE, "H H", table);

        final List<HygieneMode> fullModes = expansionHygiene(full.sources);
        final List<HygieneMode> flattenedModes = expansionHygiene(flattened.sources);
        assertAll(
                () -> assertThat(fullModes).containsExactly(HygieneMode.CALL_SITE, HygieneMode.CALL_SITE),
                () -> assertThat(flattenedModes).containsExactly(HygieneMode.NONE, HygieneMode.NONE),
                () -> assertThat(MiniCpp.codes(full.diagnostics)).isEmpty(),
                () -> assertThat(MiniCpp.codes(flattened.diagnostics)).containsExactly("AN0471"),
                () -> assertThat(MiniCpp.codes(none.diagnostics)).containsExactly("AN0471"));
    }

    /**
     * Creates and runs one engine at the requested provenance detail.
     *
     * @param detail requested detail
     * @param source root source text
     * @param table predefined macros
     * @return root, map, diagnostics, and output
     */
    @NotNull
    private static DetailRun run(@NotNull final ProvenanceDetail detail,
            @NotNull final String source,
            @NotNull final MacroTable table) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", source));
        final Diagnostics diagnostics = Diagnostics.create();
        final ExpandedTokens output = processor(detail).run(PreprocessRequest.of(root, diagnostics), table);
        return new DetailRun(root, sources, diagnostics, output);
    }

    /**
     * Runs a definition whose body is a slice of the root source unit.
     *
     * @param detail requested detail
     * @return root, map, diagnostics, and output
     */
    @NotNull
    private static DetailRun runWithLiveRootBody(@NotNull final ProvenanceDetail detail) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "F ( q , q ) ; G x )"));
        final TokenBuffer rootTokens = MiniCpp.tokens(root);
        final MacroDefinition function = MiniCpp.tableIn(sources, "F(p,r) [p]").macros().getFirst();
        final MacroDefinition object = ObjectMacro.of("G", TokenSlice.of(rootTokens, 0, 3));
        final Diagnostics diagnostics = Diagnostics.create();
        final ExpandedTokens output = processor(detail).run(
                PreprocessRequest.of(root, diagnostics), MacroTable.of(List.of(function, object)));
        return new DetailRun(root, sources, diagnostics, output);
    }

    /**
     * Creates the complete fixture engine for one provenance detail.
     *
     * @param detail requested detail
     * @return configured processor
     */
    @NotNull
    private static TokenPreprocessor processor(@NotNull final ProvenanceDetail detail) {
        return TokenPreprocessor.builder(MiniCpp.VOCABULARY, MiniCpp.LEXER)
                .identifiers(KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT)))
                .parentheses(new BracketPair(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.L_PAREN),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.R_PAREN)))
                .operators(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.HASH),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.HASH_HASH),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA))
                .stringize(StringizeRule.cStyle(KindSet.of(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.STRING),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.CHAR))))
                .variadicOptional("__VA_OPT__")
                .definedOperator("defined")
                .detail(detail)
                .build();
    }

    /**
     * Collects output kind ids including EOF.
     *
     * @param output expanded tokens
     * @return ordered kind ids
     */
    @NotNull
    private static List<Integer> kinds(@NotNull final ExpandedTokens output) {
        final ArrayList<Integer> result = new ArrayList<>(output.size());
        for (int index = 0; index < output.size(); index++) {
            result.add(output.kindId(index));
        }
        return List.copyOf(result);
    }

    /**
     * Collects output spellings including EOF.
     *
     * @param output expanded tokens
     * @return ordered spellings
     */
    @NotNull
    private static List<String> texts(@NotNull final ExpandedTokens output) {
        final ArrayList<String> result = new ArrayList<>(output.size());
        for (int index = 0; index < output.size(); index++) {
            result.add(output.text(index));
        }
        return List.copyOf(result);
    }

    /**
     * Asserts that every non-EOF output row maps into the run root.
     *
     * @param run completed run
     */
    private static void assertFileLocations(@NotNull final DetailRun run) {
        for (int index = 0; index < run.output.size() - 1; index++) {
            assertThat(run.sources.fileLocation(run.output.location(index)).unit()).isEqualTo(run.root.id());
        }
    }

    /**
     * Reports whether one source unit is a flattened expansion.
     *
     * @param unit source unit
     * @return whether its expanded origin records flattened detail
     */
    private static boolean isFlattenedExpansion(@NotNull final SourceUnit unit) {
        return unit.origin() instanceof final SourceOrigin.Expanded expanded
                && expanded.detail() == ProvenanceDetail.FLATTENED;
    }

    /**
     * Collects hygiene modes of macro expansion units, excluding assembly units.
     *
     * @param sources source map
     * @return expansion hygiene in unit order
     */
    @NotNull
    private static List<HygieneMode> expansionHygiene(@NotNull final SourceMap sources) {
        return sources.units().stream()
                .map(SourceUnit::origin)
                .filter(SourceOrigin.Expanded.class::isInstance)
                .map(SourceOrigin.Expanded.class::cast)
                .filter(origin -> origin.kind() != de.splatgames.aether.nodes.source.ExpansionKind.PREPROCESSED_OUTPUT)
                .map(SourceOrigin.Expanded::hygiene)
                .toList();
    }

    /**
     * One detail-mode fixture result.
     *
     * @param root root source unit
     * @param sources source-map lineage
     * @param diagnostics preprocessing diagnostics
     * @param output expanded output
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DetailRun(@NotNull SourceUnit root,
            @NotNull SourceMap sources,
            @NotNull Diagnostics diagnostics,
            @NotNull ExpandedTokens output) {
    }
}
