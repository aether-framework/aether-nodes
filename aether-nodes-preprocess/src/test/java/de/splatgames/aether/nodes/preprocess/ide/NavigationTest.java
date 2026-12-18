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
import de.splatgames.aether.nodes.source.ExpansionFrame;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies navigation fallbacks, downward occurrence filtering, and invocation-site expansion lookup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NavigationTest {

    @Test
    @DisplayName("full token provenance navigates arguments and body copies to their spellings")
    void navigatesFullTokenCopies() {
        final MiniCpp.Run run = tokenRun(
                ProvenanceDetail.FULL, "#define F(x) x + y\nF(a) a\n", Map.of());
        final ExpansionNavigator navigator = ExpansionNavigator.of(run.output().sources());

        assertAll(
                () -> assertThat(navigator.navigationTarget(run.output().location(0)))
                        .isEqualTo(run.root().span(21, 22)),
                () -> assertThat(navigator.navigationTarget(run.output().location(1)))
                        .isEqualTo(run.root().span(15, 16)));
    }

    @Test
    @DisplayName("pasted tokens navigate to their complete invocation")
    void navigatesPastedTokensToInvocation() {
        final MiniCpp.Run run = tokenRun(
                ProvenanceDetail.FULL, "#define P(x) x ## 1\nP(a)\n", Map.of());
        final ExpansionNavigator navigator = ExpansionNavigator.of(run.output().sources());

        assertThat(navigator.navigationTarget(run.output().location(0)))
                .isEqualTo(run.root().span(20, 24));
    }

    @Test
    @DisplayName("programmatic macro bodies navigate to the invocation")
    void navigatesProgrammaticBodiesToInvocation() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "F(a)"));
        final Diagnostics diagnostics = Diagnostics.create();
        final MacroTable table = MiniCpp.tableIn(sources, "F(x) x + y");
        final ExpandedTokens output = MiniCpp.engine().run(PreprocessRequest.of(root, diagnostics), table);
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertThat(navigator.navigationTarget(output.location(2))).isEqualTo(root.span(0, 4));
    }

    @Test
    @DisplayName("no-detail assembly output navigates to the invocation start")
    void navigatesNoDetailAssemblyToAnchorStart() {
        final MiniCpp.Run run = tokenRun(
                ProvenanceDetail.NONE, "#define F(x) x + y\nF(a) a\n", Map.of());
        final TokenBuffer assembly = run.output().toTokenBuffer(MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));
        final ExpansionNavigator navigator = ExpansionNavigator.of(run.output().sources());

        assertThat(navigator.navigationTarget(tokenSpan(assembly, "a", 0)))
                .isEqualTo(run.root().span(19, 19));
    }

    @Test
    @DisplayName("flattened text substitutions navigate synthesized output to the call-site start")
    void navigatesFlattenedTextToAnchorStart() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of(
                "main.cfg", "@define N abc\n@define f(p) <${p}> q\nx ${N} ${f(zz)} y\n"));
        final TextPreprocessResult result = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("define", TextDirectives.define())
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .detail(ProvenanceDetail.FLATTENED)
                .build()
                .run(PreprocessRequest.of(root, Diagnostics.create()));
        final SourceUnit output = result.output();
        final int abc = output.text().asString().indexOf("abc");
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertThat(navigator.navigationTarget(output.span(abc, abc + 3)))
                .isEqualTo(root.span(38, 38));
    }

    @Test
    @DisplayName("downward occurrence queries include assemblies only after assembly exists")
    void findsExpandedOccurrencesAcrossOutputForms() {
        final MiniCpp.Run run = tokenRun(
                ProvenanceDetail.FULL, "#define ID(x) x\nint v; ID(v) = v;\n", Map.of());
        final ExpansionNavigator navigator = ExpansionNavigator.of(run.output().sources());
        final Span argument = run.root().span(26, 27);

        assertThat(navigator.expandedOccurrences(argument)).containsExactly(Span.of(1, 0, 1));

        final TokenBuffer assembly = run.output().toTokenBuffer(MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));

        assertAll(
                () -> assertThat(navigator.expandedOccurrences(argument))
                        .containsExactly(Span.of(1, 0, 1), Span.of(2, 7, 8)),
                () -> assertThat(navigator.expandedOccurrences(argument, assembly.unit().id()))
                        .containsExactly(Span.of(2, 7, 8)),
                () -> assertThat(navigator.expandedOccurrences(argument, run.output()))
                        .containsExactly(Span.of(1, 0, 1)),
                () -> assertThat(navigator.expandedOccurrences(run.root().span(20, 21), run.output()))
                        .containsExactly(run.root().span(20, 21)));
    }

    @Test
    @DisplayName("no-detail and foreign token outputs are filtered safely")
    void filtersNoDetailAndForeignOutputs() {
        final String source = "#define ID(x) x\nint v; ID(v) = v;\n";
        final MiniCpp.Run none = tokenRun(ProvenanceDetail.NONE, source, Map.of());
        final MiniCpp.Run foreign = tokenRun(ProvenanceDetail.FULL, source, Map.of());
        final ExpansionNavigator navigator = ExpansionNavigator.of(none.output().sources());

        assertAll(
                () -> assertThat(navigator.expandedOccurrences(none.root().span(26, 27), none.output())).isEmpty(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> navigator.expandedOccurrences(none.root().span(26, 27), foreign.output()))
                        .withMessage("output belongs to another source map"));
    }

    @Test
    @DisplayName("invocation lookup reflects full, flattened, and no-detail unit shapes")
    void findsNestedInvocationsByDetail() {
        final String source = "#define G(x) x\n#define F(x) x\nF(G(a))";
        final MiniCpp.Run full = tokenRun(ProvenanceDetail.FULL, source, Map.of());
        final MiniCpp.Run flattened = tokenRun(ProvenanceDetail.FLATTENED, source, Map.of());
        final MiniCpp.Run none = tokenRun(ProvenanceDetail.NONE, source, Map.of());
        final ExpansionNavigator fullNavigator = ExpansionNavigator.of(full.output().sources());
        final List<ExpansionFrame> fullFrames = fullNavigator.expansionsAt(full.root().span(32, 33));

        assertAll(
                () -> assertThat(fullFrames).extracting(ExpansionFrame::name).containsExactly("G", "F"),
                () -> assertThat(fullFrames).extracting(ExpansionFrame::callSite)
                        .containsExactly(full.root().span(32, 36), full.root().span(30, 37)),
                () -> assertThat(ExpansionNavigator.of(flattened.output().sources())
                        .expansionsAt(flattened.root().span(32, 33)))
                        .extracting(ExpansionFrame::name).containsExactly("F"),
                () -> assertThat(ExpansionNavigator.of(none.output().sources())
                        .expansionsAt(none.root().span(32, 33))).isEmpty(),
                () -> assertThat(fullNavigator.materialize(fullFrames.get(1).unit()).asString()).isEqualTo("a"));
    }

    @Test
    @DisplayName("included macro body navigation stays in the included unit")
    void navigatesIncludedDefinitionBodies() {
        final MiniCpp.Run run = tokenRun(
                ProvenanceDetail.FULL,
                "#include \"inc.h\"\nv\n",
                Map.of("/inc.h", "#define ID(x) x\nID(v)\n"));
        final ExpansionNavigator navigator = ExpansionNavigator.of(run.output().sources());

        assertThat(navigator.navigationTarget(run.output().location(0))).isEqualTo(Span.of(1, 19, 20));
    }

    @Test
    @DisplayName("included definition copies navigate through the editable spelling fallback")
    void navigatesIncludedDefinitionBodyFallback() {
        final MiniCpp.Run run = tokenRun(
                ProvenanceDetail.FULL,
                "#include \"inc.h\"\n",
                Map.of("/inc.h", "#define G x\nG\n"));
        final ExpansionNavigator navigator = ExpansionNavigator.of(run.output().sources());

        assertThat(navigator.navigationTarget(run.output().location(0))).isEqualTo(Span.of(1, 10, 11));
    }

    @Test
    @DisplayName("token occurrence filtering excludes the EOF location")
    void excludesEofFromTokenOccurrences() {
        final MiniCpp.Run run = tokenRun(ProvenanceDetail.FULL, "x", Map.of());
        final ExpansionNavigator navigator = ExpansionNavigator.of(run.output().sources());

        assertThat(navigator.expandedOccurrences(run.root().span(1, 1), run.output())).isEmpty();
    }

    /**
     * Runs the complete directive-capable token fixture at one provenance detail.
     *
     * @param detail requested provenance detail
     * @param source root text
     * @param files include resources
     * @return fixture run
     */
    @NotNull
    private static MiniCpp.Run tokenRun(@NotNull final ProvenanceDetail detail,
            @NotNull final String source,
            @NotNull final Map<String, String> files) {
        return MiniCpp.run(MiniCpp.directiveBuilder().detail(detail), source, files);
    }

    /**
     * Finds one token occurrence in a materialized buffer by exact spelling.
     *
     * @param buffer token buffer to search
     * @param text exact token text
     * @param occurrence zero-based matching occurrence
     * @return the token's span
     * @throws AssertionError if the requested occurrence does not exist
     */
    @NotNull
    private static Span tokenSpan(@NotNull final TokenBuffer buffer,
            @NotNull final String text,
            final int occurrence) {
        int seen = 0;
        for (int index = 0; index < buffer.size() - 1; index++) {
            if (buffer.text(index).equals(text)) {
                if (seen == occurrence) {
                    return buffer.span(index);
                }
                seen++;
            }
        }
        throw new AssertionError("missing token occurrence " + occurrence + " of " + text);
    }
}
