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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.IncludeEdgeKind;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.directive.Condition;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveOutcome;
import de.splatgames.aether.nodes.preprocess.directive.TextualInclude;
import de.splatgames.aether.nodes.preprocess.include.IncludeMode;
import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.preprocess.include.TextualCyclePolicy;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies textual and structural include resolution, suppression, cycles, and line joining.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextIncludeTest {

    @Test
    @DisplayName("include terminators preserve line separation without adding a blank line")
    void preservesLineSeparation() {
        final Map<String, String> withLine = Map.of("/a.cfg", "A\n");
        final Map<String, String> withoutLine = Map.of("/a.cfg", "A");
        final String main = "@include \"a.cfg\"\nm\n";
        final TextFixtures.Run preserve = run(
                main, withLine, IncludeOptions.textual(), LineStructure.PRESERVE_LINE_BREAKS);
        final TextFixtures.Run remove = run(main, withLine, IncludeOptions.textual(), LineStructure.REMOVE_LINES);
        final TextFixtures.Run preserveNoLine = run(
                main, withoutLine, IncludeOptions.textual(), LineStructure.PRESERVE_LINE_BREAKS);
        final TextFixtures.Run removeNoLine = run(
                main, withoutLine, IncludeOptions.textual(), LineStructure.REMOVE_LINES);

        assertAll(
                () -> assertThat(preserve.result().text().asString()).isEqualTo("A\n\nm\n"),
                () -> assertThat(remove.result().text().asString()).isEqualTo("A\nm\n"),
                () -> assertThat(preserveNoLine.result().text().asString()).isEqualTo("A\nm\n"),
                () -> assertThat(removeNoLine.result().text().asString()).isEqualTo("A\nm\n"),
                () -> assertThat(kinds(preserve)).containsExactly(IncludeEdgeKind.ENTERED));
    }

    @Test
    @DisplayName("a detected whole-file guard suppresses the second textual include")
    void detectsIncludeGuards() {
        final String guard = "@ifndef G\n@define G\ng\n@endif\n";
        final TextFixtures.Run preserve = run(
                "@include \"g.cfg\"\n@include \"g.cfg\"\n",
                Map.of("/g.cfg", guard),
                IncludeOptions.textual(),
                LineStructure.PRESERVE_LINE_BREAKS);
        final TextFixtures.Run remove = run(
                "@include \"g.cfg\"\n@include \"g.cfg\"\n",
                Map.of("/g.cfg", guard),
                IncludeOptions.textual(),
                LineStructure.REMOVE_LINES);

        assertAll(
                () -> assertThat(preserve.result().text().asString()).isEqualTo("\n\ng\n\n\n\n"),
                () -> assertThat(remove.result().text().asString()).isEqualTo("g\n"),
                () -> assertThat(kinds(preserve))
                        .containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.SKIPPED_GUARDED),
                () -> assertThat(TextFixtures.codeIds(preserve.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("an alternative branch prevents include-guard suppression")
    void rejectsInvalidGuards() {
        final String guard = "@ifndef G\n@define G\n@else\n@endif\n";
        final TextFixtures.Run run = run(
                "@include \"g.cfg\"\n@include \"g.cfg\"\n",
                Map.of("/g.cfg", guard),
                IncludeOptions.textual(),
                LineStructure.REMOVE_LINES);

        assertThat(kinds(run)).containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.ENTERED);
    }

    @Test
    @DisplayName("surrounding text and extra opener text invalidate include guards")
    void rejectsEveryGuardBoundaryViolation() {
        final List<String> guards = List.of(
                "x\n@ifndef G\n@define G\n@endif\n",
                "@ifndef G\n@define G\n@endif\nx\n",
                "@ifndef G X\n@define G\n@endif\n");

        for (final String guard : guards) {
            final TextFixtures.Run run = run(
                    "@include \"g.cfg\"\n@include \"g.cfg\"\n",
                    Map.of("/g.cfg", guard),
                    IncludeOptions.textual(),
                    LineStructure.REMOVE_LINES);
            assertThat(kinds(run)).containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.ENTERED);
        }
    }

    @Test
    @DisplayName("an opaque comment before a whole-file guard is not significant text")
    void permitsOpaqueCommentsBeforeGuards() {
        final String guard = "/* comment */\n@ifndef G\n@define G\ng\n@endif\n";
        final TextFixtures.Run run = run(
                "@include \"g.cfg\"\n@include \"g.cfg\"\n",
                Map.of("/g.cfg", guard),
                IncludeOptions.textual(),
                LineStructure.REMOVE_LINES);

        assertThat(kinds(run))
                .containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.SKIPPED_GUARDED);
    }

    @Test
    @DisplayName("a guarded active self include is skipped before cycle diagnosis")
    void skipsGuardedSelfInclude() {
        final String guard = "@ifndef G\n@define G\n@include \"g.cfg\"\nbody\n@endif\n";
        final TextFixtures.Run run = run(
                "@include \"g.cfg\"\n",
                Map.of("/g.cfg", guard),
                IncludeOptions.textual(),
                LineStructure.REMOVE_LINES);

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("body\n"),
                () -> assertThat(kinds(run))
                        .containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.SKIPPED_GUARDED),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("an unguarded active self include reports a cycle")
    void reportsTextualCycle() {
        final TextFixtures.Run run = run(
                "@include \"g.cfg\"\n",
                Map.of("/g.cfg", "@include \"g.cfg\"\n"),
                IncludeOptions.textual(),
                LineStructure.PRESERVE_LINE_BREAKS);

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("\n\n"),
                () -> assertThat(kinds(run)).containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.FAILED),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0402"));
    }

    @Test
    @DisplayName("depth-limited textual cycles stop at the configured include depth")
    void boundsDepthLimitedCycles() {
        final IncludeOptions options = new IncludeOptions(
                IncludeMode.TEXTUAL, TextualCyclePolicy.DEPTH_LIMITED, true, false);
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .includes(options)
                .build();

        final TextFixtures.Run run = TextFixtures.run(
                processor,
                "@include \"g.cfg\"\n",
                Map.of("/g.cfg", "@include \"g.cfg\"\n"));
        final List<IncludeEdgeKind> observed = kinds(run);

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("\n".repeat(201)),
                () -> assertThat(observed).hasSize(201),
                () -> assertThat(observed.subList(0, 200))
                        .containsOnly(IncludeEdgeKind.ENTERED),
                () -> assertThat(observed.getLast()).isEqualTo(IncludeEdgeKind.FAILED),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0403"));
    }

    @Test
    @DisplayName("once and once-by-default suppress repeated canonical resources")
    void appliesOncePolicies() {
        final TextFixtures.Run explicit = run(
                "@include \"a.cfg\"\n@include \"a.cfg\"\n",
                Map.of("/a.cfg", "@once\nA\n"),
                IncludeOptions.textual(),
                LineStructure.REMOVE_LINES);
        final IncludeOptions byDefault = new IncludeOptions(
                IncludeMode.TEXTUAL, TextualCyclePolicy.ERROR_ON_ACTIVE_STACK, true, true);
        final TextFixtures.Run implicit = run(
                "@include \"a.cfg\"\n@include \"a.cfg\"\n",
                Map.of("/a.cfg", "A\n"),
                byDefault,
                LineStructure.REMOVE_LINES);
        final String selfText = "@include \"main.cfg\"\n";
        final TextFixtures.Run root = run(
                selfText,
                Map.of("/main.cfg", selfText),
                byDefault,
                LineStructure.REMOVE_LINES);
        final String markedText = "@once\n@include \"main.cfg\"\n";
        final TextFixtures.Run marked = run(
                markedText,
                Map.of("/main.cfg", markedText),
                IncludeOptions.textual(),
                LineStructure.REMOVE_LINES);

        assertAll(
                () -> assertThat(explicit.result().text().asString()).isEqualTo("A\n"),
                () -> assertThat(kinds(explicit))
                        .containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.SKIPPED_ONCE),
                () -> assertThat(implicit.result().text().asString()).isEqualTo("A\n"),
                () -> assertThat(kinds(implicit))
                        .containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.SKIPPED_ONCE),
                () -> assertThat(kinds(root)).containsExactly(IncludeEdgeKind.SKIPPED_ONCE),
                () -> assertThat(kinds(marked)).containsExactly(IncludeEdgeKind.SKIPPED_ONCE));
    }

    @Test
    @DisplayName("once has no effect for a root without a resource identity")
    void ignoresOnceWithoutAResource() {
        final TextPreprocessor processor = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("once", TextDirectives.once())
                .build();
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.cfg", "@once\n"));
        final Diagnostics diagnostics = Diagnostics.create();

        final TextPreprocessResult result = processor.run(PreprocessRequest.of(root, diagnostics));

        assertAll(
                () -> assertThat(result.text().asString()).isEqualTo("\n"),
                () -> assertThat(TextFixtures.codeIds(diagnostics)).isEmpty());
    }

    @Test
    @DisplayName("relative requests resolve against each including resource")
    void resolvesRelativeIncludes() {
        final TextFixtures.Run run = run(
                "@include \"sub/a.cfg\"\n",
                Map.of(
                        "/sub/a.cfg", "@include \"b.cfg\"\n",
                        "/sub/b.cfg", "B\n"),
                IncludeOptions.textual(),
                LineStructure.REMOVE_LINES);

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("B\n"),
                () -> assertThat(run.result().report().includes())
                        .extracting(edge -> edge.target() == null ? "" : edge.target().toString())
                        .containsExactly("mem:/sub/a.cfg", "mem:/sub/b.cfg"));
    }

    @Test
    @DisplayName("missing resources report a failed edge at the directive argument")
    void reportsMissingResource() {
        final TextFixtures.Run run = run(
                "@include \"missing.cfg\"\n", Map.of(), IncludeOptions.textual(),
                LineStructure.PRESERVE_LINE_BREAKS);

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("\n"),
                () -> assertThat(kinds(run)).containsExactly(IncludeEdgeKind.FAILED),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0400"));
    }

    @Test
    @DisplayName("a relative include without a resource base reports an invalid request")
    void rejectsRelativeIncludeWithoutABase() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.cfg", "@include \"a.cfg\"\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.inMemory(Map.of("/a.cfg", "A\n")));

        final TextPreprocessResult result = TextFixtures.cfgBuilder().build().run(request);

        assertAll(
                () -> assertThat(result.text().asString()).isEqualTo("\n"),
                () -> assertThat(TextFixtures.codeIds(diagnostics)).containsExactly("AN0404"),
                () -> assertThat(result.report().includes())
                        .extracting(edge -> edge.kind())
                        .containsExactly(IncludeEdgeKind.FAILED));
    }

    @Test
    @DisplayName("base-free include service passes a null base even for resource-backed roots")
    void resolvesIncludeWithoutBase() {
        final TextPreprocessor processor = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("search", (context, line) -> {
                    final TextualInclude result = context.includes().includeWithoutBase(
                            line, line.argumentText());
                    return switch (result) {
                        case TextualInclude.Enter enter -> new DirectiveOutcome.Enter(enter.unit());
                        case TextualInclude.Failed failed -> new DirectiveOutcome.Failed(failed.proof());
                        case TextualInclude.Skipped ignored -> DirectiveOutcome.done();
                    };
                })
                .lineStructure(LineStructure.REMOVE_LINES)
                .build();
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.cfg", "@search a.cfg\n"), ResourceId.parse("mem:/main.cfg"));
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.inMemory(Map.of("/a.cfg", "A\n")));

        final TextPreprocessResult result = processor.run(request);

        assertAll(
                () -> assertThat(result.text().asString()).isEmpty(),
                () -> assertThat(TextFixtures.codeIds(diagnostics)).containsExactly("AN0404"),
                () -> assertThat(result.report().includes())
                        .extracting(edge -> edge.kind())
                        .containsExactly(IncludeEdgeKind.FAILED));
    }

    @Test
    @DisplayName("include requests are expanded before resolver lookup")
    void expandsIncludeRequest() {
        final TextFixtures.Run run = run(
                "@define DIR sub\n@include \"${DIR}/x.cfg\"\n",
                Map.of("/sub/x.cfg", "X\n"),
                IncludeOptions.textual(),
                LineStructure.REMOVE_LINES);

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("X\n"),
                () -> assertThat(run.result().report().includes().getFirst().request()).isEqualTo("sub/x.cfg"));
    }

    @Test
    @DisplayName("structural includes isolate macros and reuse cached output")
    void cachesStructuralIncludes() {
        final String main = "@define D 0\n@include \"d.cfg\"\n@include \"d.cfg\"\n${D}\n";
        final TextFixtures.Run run = run(
                main,
                Map.of("/d.cfg", "@define D 1\nd${D}\n"),
                IncludeOptions.structural(),
                LineStructure.PRESERVE_LINE_BREAKS);

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("\n\nd1\n\n\nd1\n\n0\n"),
                () -> assertThat(kinds(run)).containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.CACHED),
                () -> assertThat(((TemplateTextMacro) run.result().macros().find("D")).body()).isEqualTo("0"));
    }

    @Test
    @DisplayName("structural include cycles are always rejected")
    void rejectsStructuralCycles() {
        final TextFixtures.Run run = run(
                "@include \"g.cfg\"\n",
                Map.of("/g.cfg", "@include \"g.cfg\"\n"),
                IncludeOptions.structural(),
                LineStructure.REMOVE_LINES);

        assertAll(
                () -> assertThat(run.result().text().asString()).isEmpty(),
                () -> assertThat(kinds(run)).containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.FAILED),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0402"));
    }

    @Test
    @DisplayName("structural conditional cleanup restores the includer macro environment")
    void restoresEnvironmentAfterUnterminatedStructuralConditional() {
        final TextFixtures.Run run = run(
                "@define D 0\n@include \"bad.cfg\"\n${D}\n",
                Map.of("/bad.cfg", "@define D 1\n@if true\n"),
                IncludeOptions.structural(),
                LineStructure.REMOVE_LINES);

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("0\n"),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0423"),
                () -> assertThat(((TemplateTextMacro) run.result().macros().find("D")).body()).isEqualTo("0"));
    }

    @Test
    @DisplayName("include mutation is rejected from condition and procedural callbacks")
    void rejectsIncludeMutationOutsideDirectiveHandlers() {
        final TextPreprocessor conditional = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .conditionals(
                        ConditionalKeywords.of("if", "elif", "else", "endif"),
                        (context, line) -> {
                            context.includes().markOnce();
                            return Condition.of(true);
                        })
                .build();
        final ProceduralTextMacro macro = ProceduralTextMacro.of("P", (invocation, out) -> {
            invocation.context().includes().markOnce();
            return MacroResult.expanded();
        });
        final TextPreprocessor procedural = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.cfg", "${P}\n"));
        final PreprocessRequest request = PreprocessRequest.of(root, Diagnostics.create());

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> TextFixtures.run(conditional, "@if true\n", Map.of())),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> procedural.run(
                                request, TextMacroTable.of(List.of(macro)))));
    }

    /**
     * Runs the configuration fixture with explicit include and line policies.
     *
     * @param text the root text
     * @param files the in-memory resources
     * @param options the include options
     * @param structure the output line policy
     * @return the completed run
     */
    @NotNull
    private static TextFixtures.Run run(@NotNull final String text,
            @NotNull final Map<String, String> files,
            @NotNull final IncludeOptions options,
            @NotNull final LineStructure structure) {
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .includes(options)
                .lineStructure(structure)
                .build();
        return TextFixtures.run(processor, text, files);
    }

    /**
     * Extracts include-edge kinds in processing order.
     *
     * @param run the completed run
     * @return the ordered kinds
     */
    @NotNull
    private static List<IncludeEdgeKind> kinds(@NotNull final TextFixtures.Run run) {
        return run.result().report().includes().stream().map(edge -> edge.kind()).toList();
    }
}
