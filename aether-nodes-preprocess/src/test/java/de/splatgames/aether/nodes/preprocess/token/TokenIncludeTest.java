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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.IncludeEdge;
import de.splatgames.aether.nodes.preprocess.IncludeEdgeKind;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.include.IncludeMode;
import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.preprocess.include.TextualCyclePolicy;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies textual and structural includes entered by token directives.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenIncludeTest {

    @Test
    @DisplayName("quoted includes share definitions with their including unit")
    void entersTextualIncludes() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#include \"defs.h\"\nX",
                Map.of("/defs.h", "#define X 7\n"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("7"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.output().report().includes())
                        .extracting(IncludeEdge::request, IncludeEdge::kind)
                        .containsExactly(org.assertj.core.api.Assertions.tuple(
                                "defs.h", IncludeEdgeKind.ENTERED)));
    }

    @Test
    @DisplayName("angle includes use base-free absolute or search-path resolution")
    void entersBaseFreeIncludes() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#include <mem:/a.h>", Map.of("/a.h", "A"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("A"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.output().report().includes()).extracting(IncludeEdge::request)
                        .containsExactly("mem:/a.h"));
    }

    @Test
    @DisplayName("a promoted trailing-token include warning still enters the resolved resource")
    void entersIncludeAfterPromotedTrailingTokenWarning() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.c", "#include \"a.h\" junk\nB"), ResourceId.parse("mem:/main.c"));
        final Diagnostics diagnostics = Diagnostics.create(
                DiagnosticPolicy.builder().warningsAsErrors(true).build());
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.inMemory(Map.of("/a.h", "A")));
        final ExpandedTokens output = MiniCpp.directiveBuilder().build().run(request);

        assertAll(
                () -> assertThat(MiniCpp.spellings(output)).isEqualTo("A B"),
                () -> assertThat(MiniCpp.codes(diagnostics)).containsExactly("AN0431"),
                () -> assertThat(diagnostics.snapshot().all().getFirst().severity()).isEqualTo(Severity.ERROR),
                () -> assertThat(output.report().includes()).extracting(IncludeEdge::kind)
                        .containsExactly(IncludeEdgeKind.ENTERED));
    }

    @Test
    @DisplayName("detected guards and pragma once suppress repeated textual entries")
    void suppressesRepeatedTextualIncludes() {
        final String source = "#include \"guard.h\"\n#include \"guard.h\"\n"
                + "#include \"once.h\"\n#include \"once.h\"";
        final Map<String, String> files = Map.of(
                "/guard.h", "#ifndef G\n#define G\ng\n#endif\n",
                "/once.h", "#pragma once\no\n");
        final MiniCpp.Run run = MiniCpp.run(MiniCpp.directiveBuilder(), source, files);

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("g o"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.output().report().includes()).extracting(IncludeEdge::kind)
                        .containsExactly(
                                IncludeEdgeKind.ENTERED, IncludeEdgeKind.SKIPPED_GUARDED,
                                IncludeEdgeKind.ENTERED, IncludeEdgeKind.SKIPPED_ONCE));
    }

    @Test
    @DisplayName("defined-form guards suppress guarded self-includes while else branches prevent guard detection")
    void distinguishesValidAndInvalidIncludeGuards() {
        final String root = "#include \"guard.h\"\n#include \"else.h\"\n#include \"else.h\"";
        final Map<String, String> files = Map.of(
                "/guard.h", "#if !defined(G)\n#define G\n#include \"guard.h\"\ng\n#endif",
                "/else.h", "#ifndef E\n#define E\ne1\n#else\ne2\n#endif");
        final MiniCpp.Run run = MiniCpp.run(MiniCpp.directiveBuilder(), root, files);

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("g e1 e2"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.output().report().includes()).extracting(IncludeEdge::kind)
                        .containsExactly(
                                IncludeEdgeKind.ENTERED, IncludeEdgeKind.SKIPPED_GUARDED,
                                IncludeEdgeKind.ENTERED, IncludeEdgeKind.ENTERED));
    }

    @Test
    @DisplayName("only canonical first directives make include guards eligible for suppression")
    void rejectsNoncanonicalIncludeGuardShapes() {
        final String root = "#define D defined\n"
                + "#include \"before.h\"\n#include \"before.h\"\n"
                + "#include \"after.h\"\n#include \"after.h\"\n"
                + "#include \"macro-defined.h\"\n#include \"macro-defined.h\"\n"
                + "#include \"unparenthesized.h\"\n#include \"unparenthesized.h\"";
        final Map<String, String> files = Map.of(
                "/before.h", "before\n#ifndef B\n#define B\nbody\n#endif",
                "/after.h", "#ifndef A\n#define A\nbody\n#endif\nafter",
                "/macro-defined.h", "#if !D(G)\n#define G\nbody\n#endif",
                "/unparenthesized.h", "#if !defined U\n#define U\nbody\n#endif");
        final MiniCpp.Run run = MiniCpp.run(MiniCpp.directiveBuilder(), root, files);

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output()))
                        .isEqualTo("before body before body after after body body"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.output().report().includes()).extracting(IncludeEdge::kind)
                        .containsExactly(
                                IncludeEdgeKind.ENTERED, IncludeEdgeKind.ENTERED,
                                IncludeEdgeKind.ENTERED, IncludeEdgeKind.ENTERED,
                                IncludeEdgeKind.ENTERED, IncludeEdgeKind.ENTERED,
                                IncludeEdgeKind.ENTERED, IncludeEdgeKind.SKIPPED_GUARDED));
    }

    @Test
    @DisplayName("unguarded active textual resources report one cycle edge")
    void reportsTextualCycles() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#include \"a.h\"",
                Map.of("/a.h", "#include \"a.h\"\nA"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("A"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0402"),
                () -> assertThat(run.output().report().includes()).extracting(IncludeEdge::kind)
                        .containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.FAILED));
    }

    @Test
    @DisplayName("depth-limited textual cycles stop at the configured include depth")
    void boundsDepthLimitedTextualCycles() {
        final IncludeOptions options = new IncludeOptions(
                IncludeMode.TEXTUAL, TextualCyclePolicy.DEPTH_LIMITED, true, false);
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                .includes(options)
                .limits(PreprocessLimits.defaults().withMaxIncludeDepth(8));
        final MiniCpp.Run run = MiniCpp.run(
                builder, "#include \"a.h\"", Map.of("/a.h", "#include \"a.h\"\nA"));

        assertAll(
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0403"),
                () -> assertThat(MiniCpp.spellings(run.output()))
                        .isEqualTo("A A A A A A A A"),
                () -> assertThat(run.output().report().includes()).extracting(IncludeEdge::kind)
                        .endsWith(IncludeEdgeKind.FAILED));
    }

    @Test
    @DisplayName("structural environments apply while an invocation continues through an included unit")
    void appliesStructuralEnvironmentToAnInvocationCrossingAnInclude() {
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder().includes(IncludeOptions.structural());
        final MiniCpp.Run run = MiniCpp.run(
                builder,
                "#define X 1\n#define f(y) [y X]\nf(\n#include \"a.h\"\nX",
                Map.of("/a.h", "X)"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("[ X X ] 1"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("depth-limited includes reach the default limit without recursive stack growth")
    void boundsDefaultDepthOnSmallStack() throws InterruptedException {
        final IncludeOptions options = new IncludeOptions(
                IncludeMode.TEXTUAL, TextualCyclePolicy.DEPTH_LIMITED, true, false);
        final AtomicReference<MiniCpp.Run> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread worker = Thread.ofPlatform().name("token-include-default-depth")
                .stackSize(256 * 1024L).unstarted(() -> {
                    try {
                        result.set(MiniCpp.run(
                                MiniCpp.directiveBuilder().includes(options), "#include \"a.h\"",
                                Map.of("/a.h", "#include \"a.h\"\nA")));
                    } catch (final Throwable thrown) {
                        failure.set(thrown);
                    }
                });
        worker.start();
        worker.join(TimeUnit.SECONDS.toMillis(10));
        if (worker.isAlive()) {
            worker.interrupt();
            worker.join(TimeUnit.MILLISECONDS.toMillis(500));
        }
        final MiniCpp.Run completed = result.get();

        assertAll(
                () -> assertThat(worker.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(completed).isNotNull(),
                () -> assertThat(completed).isNotNull().satisfies(run -> {
                    assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0403");
                    assertThat(run.output().size() - 1).isEqualTo(200);
                }));
    }

    @Test
    @DisplayName("textual re-entry observes the current shared macro environment")
    void reentersTextualResourceUnderDifferentDefinitions() {
        final String root = "#define MODE first\n#include \"mode.h\"\n"
                + "#undef MODE\n#define MODE second\n#include \"mode.h\"";
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(), root, Map.of("/mode.h", "MODE"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("first second"),
                () -> assertThat(run.output().report().includes()).extracting(IncludeEdge::kind)
                        .containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.ENTERED));
    }

    @Test
    @DisplayName("structural includes isolate environments and splice cached output")
    void isolatesAndCachesStructuralIncludes() {
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder().includes(IncludeOptions.structural());
        final MiniCpp.Run run = MiniCpp.run(
                builder,
                "#define X 1\n#include \"a.h\"\n#include \"a.h\"\nX",
                Map.of("/a.h", "#define X 2\nX"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("2 2 1"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.output().report().includes()).extracting(IncludeEdge::kind)
                        .containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.CACHED));
    }

    @Test
    @DisplayName("structural units neither inherit nor export the includer macro environment")
    void isolatesStructuralEnvironmentInBothDirections() {
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder().includes(IncludeOptions.structural());
        final MiniCpp.Run run = MiniCpp.run(
                builder,
                "#define P parent\n#include \"a.h\"\n#include \"a.h\"\nC",
                Map.of("/a.h", "P\n#define C child\nC"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("P child P child C"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.output().report().includes()).extracting(IncludeEdge::kind)
                        .containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.CACHED));
    }

    @Test
    @DisplayName("structural include cycles are rejected even when the resource has a guard")
    void rejectsGuardedStructuralCycles() {
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder().includes(IncludeOptions.structural());
        final MiniCpp.Run run = MiniCpp.run(
                builder,
                "#include \"a.h\"",
                Map.of("/a.h", "#ifndef A\n#define A\n#include \"a.h\"\nvalue\n#endif"));

        assertAll(
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0402"),
                () -> assertThat(run.output().report().includes()).extracting(IncludeEdge::kind)
                        .containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.FAILED));
    }

    @Test
    @DisplayName("structural diamond includes reuse the first completed child")
    void handlesStructuralDiamonds() {
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder().includes(IncludeOptions.structural());
        final Map<String, String> files = Map.of(
                "/a.h", "#include \"c.h\"\na",
                "/b.h", "#include \"c.h\"\nb",
                "/c.h", "c");
        final MiniCpp.Run run = MiniCpp.run(
                builder, "#include \"a.h\"\n#include \"b.h\"", files);

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("c a c b"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.output().report().includes()).extracting(IncludeEdge::kind)
                        .containsExactly(
                                IncludeEdgeKind.ENTERED, IncludeEdgeKind.ENTERED,
                                IncludeEdgeKind.ENTERED, IncludeEdgeKind.CACHED));
    }

    @Test
    @DisplayName("relative requests inside included units resolve against that unit")
    void resolvesNestedRelativeIncludes() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#include \"dir/a.h\"",
                Map.of(
                        "/dir/a.h", "#include \"b.h\"\na",
                        "/dir/b.h", "b"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("b a"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("lexer diagnostics are suppressed in inactive included regions and emitted once when active")
    void attributesIncludedLexerDiagnosticsOnce() {
        final MiniCpp.Run active = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#include \"active.h\"",
                Map.of("/active.h", "\"unterminated\n"));
        final MiniCpp.Run skipped = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#include \"skipped.h\"",
                Map.of("/skipped.h", "#if 0\n\"unterminated\n#endif"));

        assertAll(
                () -> assertThat(active.output().diagnostics()).hasSize(1),
                () -> assertThat(skipped.output().diagnostics()).isEmpty(),
                () -> assertThat(skipped.diagnostics().snapshot().all()).isEmpty(),
                () -> assertThat(active.output().toTokenBuffer(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE)).diagnostics()).hasSize(1));
    }

    @Test
    @DisplayName("includes in inactive regions perform no resolution or report edge")
    void doesNotResolveSkippedIncludes() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#if 0\n#include \"missing.h\"\n#endif\nok", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("ok"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.output().report().includes()).isEmpty());
    }

    @Test
    @DisplayName("include directives and include calls each charge their documented preprocessing steps")
    void accountsIncludeStepsAndStopsBeforeARefusedCall() {
        final String source = "#define A 1\n#include \"x.h\"\nA A";
        final Map<String, String> files = Map.of("/x.h", "B");
        final MiniCpp.Run complete = MiniCpp.run(MiniCpp.directiveBuilder(), source, files);
        final MiniCpp.Run limited = MiniCpp.run(
                MiniCpp.directiveBuilder().limits(
                        PreprocessLimits.defaults().withMaxSteps(2)),
                source, files);

        assertAll(
                () -> assertThat(MiniCpp.spellings(complete.output())).isEqualTo("B 1 1"),
                () -> assertThat(complete.output().report().steps()).isEqualTo(5),
                () -> assertThat(MiniCpp.codes(complete.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.spellings(limited.output())).isEqualTo("#include \"x.h\""),
                () -> assertThat(limited.output().kind(0).isError()).isTrue(),
                () -> assertThat(limited.output().report().steps()).isEqualTo(2),
                () -> assertThat(limited.output().report().budgetExhausted()).isTrue(),
                () -> assertThat(MiniCpp.codes(limited.diagnostics())).containsExactly("AN0480"));
    }

    @Test
    @DisplayName("lookup failures anchor one failed edge and preserve later input")
    void reportsLookupFailure() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#include \"missing.h\"\nafter", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("after"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0400"),
                () -> assertThat(run.output().report().includes()).extracting(IncludeEdge::kind)
                        .containsExactly(IncludeEdgeKind.FAILED));
    }
}
