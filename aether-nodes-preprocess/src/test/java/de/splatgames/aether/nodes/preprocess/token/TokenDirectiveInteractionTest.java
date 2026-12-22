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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.directive.Condition;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveOutcome;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SegmentMap;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies directive interactions with macro expansion, limits, units, and provenance detail.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenDirectiveInteractionTest {

    /**
     * All provenance detail levels exercised by cross-unit interaction cases.
     */
    private static final List<ProvenanceDetail> DETAILS = List.of(
            ProvenanceDetail.FULL, ProvenanceDetail.FLATTENED, ProvenanceDetail.NONE);

    @Test
    @DisplayName("macro invocations inside included units agree across provenance detail")
    void invokesMacrosInsideIncludedUnitsUnderReducedDetail() {
        for (final ProvenanceDetail detail : DETAILS) {
            final MiniCpp.Run run = MiniCpp.run(
                    MiniCpp.directiveBuilder().detail(detail),
                    "#define O 3\n#define F(x) [x]\n#include \"a.h\"",
                    Map.of("/a.h", "O F(4)"));
            assertAll(
                    () -> assertThat(MiniCpp.spellings(run.output())).as(detail.toString())
                            .isEqualTo("3 [ 4 ]"),
                    () -> assertThat(MiniCpp.codes(run.diagnostics())).as(detail.toString()).isEmpty());
            if (detail == ProvenanceDetail.FLATTENED) {
                final SourceUnit objectExpansion = run.output().sources().findUnit(
                        run.output().location(0).unit());
                final SourceUnit functionExpansion = run.output().sources().findUnit(
                        run.output().location(1).unit());
                assertAll(
                        () -> assertThat(objectExpansion).isNotNull(),
                        () -> assertThat(functionExpansion).isNotNull(),
                        () -> assertThat(objectExpansion.origin())
                                .isInstanceOfSatisfying(SourceOrigin.Expanded.class,
                                        origin -> assertThat(origin.callSite().unit())
                                                .isNotEqualTo(run.root().id())),
                        () -> assertThat(functionExpansion.origin())
                                .isInstanceOfSatisfying(SourceOrigin.Expanded.class,
                                        origin -> assertThat(origin.callSite().unit())
                                                .isNotEqualTo(run.root().id())));
            } else if (detail == ProvenanceDetail.NONE) {
                final Span object = run.output().location(0);
                final Span function = run.output().location(1);
                assertAll(
                        () -> assertThat(object.unit()).isNotEqualTo(run.root().id()),
                        () -> assertThat(run.output().location(2)).isEqualTo(function),
                        () -> assertThat(run.output().location(3)).isEqualTo(function));
            }
        }
    }

    @Test
    @DisplayName("function-like lookahead never extends an included-unit call site into its parent")
    void doesNotExtendGroupCallSiteIntoAnotherUnit() {
        for (final ProvenanceDetail detail : DETAILS) {
            final MiniCpp.Run run = MiniCpp.run(
                    MiniCpp.directiveBuilder().detail(detail),
                    "#define F(x) [x]\n#include \"a.h\"\n(1)",
                    Map.of("/a.h", "F"));
            assertAll(
                    () -> assertThat(MiniCpp.spellings(run.output())).as(detail.toString())
                            .isEqualTo("F ( 1 )"),
                    () -> assertThat(MiniCpp.codes(run.diagnostics())).as(detail.toString()).isEmpty());
        }
    }

    @Test
    @DisplayName("an open root group retains root and included argument roles across an include")
    void keepsCrossUnitArgumentGroupAnchoredInRoot() {
        final String source = "#define F(x) [x]\n#define O F\nO(a\n#pragma pack\n"
                + "#include \"part.h\"\ntail";
        final Map<String, String> files = Map.of("/part.h", "b)");
        final MiniCpp.Run full = MiniCpp.run(
                MiniCpp.directiveBuilder().detail(ProvenanceDetail.FULL), source, files);
        final MiniCpp.Run flattened = MiniCpp.run(
                MiniCpp.directiveBuilder().detail(ProvenanceDetail.FLATTENED), source, files);
        final MiniCpp.Run none = MiniCpp.run(
                MiniCpp.directiveBuilder().detail(ProvenanceDetail.NONE), source, files);

        final SourceUnit flattenedUnit = flattened.output().sources().findUnit(
                flattened.output().location(0).unit());
        assertThat(flattenedUnit).isNotNull();
        final SegmentMap segments = flattenedUnit.segments();
        assertThat(segments).isNotNull();
        final int invocationStart = source.indexOf("O(a");
        final int includeEnd = source.indexOf('\n', source.indexOf("#include"));
        final Span anchor = none.root().span(invocationStart, includeEnd);

        assertAll(
                () -> assertThat(MiniCpp.spellings(full.output()))
                        .isEqualTo("[ a # pragma pack b ] tail"),
                () -> assertThat(outputKinds(flattened.output())).isEqualTo(outputKinds(full.output())),
                () -> assertThat(outputKinds(none.output())).isEqualTo(outputKinds(full.output())),
                () -> assertThat(MiniCpp.spellings(flattened.output()))
                        .isEqualTo(MiniCpp.spellings(full.output())),
                () -> assertThat(MiniCpp.spellings(none.output()))
                        .isEqualTo(MiniCpp.spellings(full.output())),
                () -> assertThat(segments.role(segments.indexAt(flattened.output().start(1))))
                        .isEqualTo(SegmentRole.ARGUMENT),
                () -> assertThat(segments.role(segments.indexAt(flattened.output().start(5))))
                        .isEqualTo(SegmentRole.ARGUMENT),
                () -> assertThat(none.output().location(0)).isEqualTo(anchor),
                () -> assertThat(none.output().location(6)).isEqualTo(anchor),
                () -> assertThat(none.output().location(7)).isNotEqualTo(anchor));
    }

    @Test
    @DisplayName("synthesized directive rows flow through arguments and reassemble with identical token kinds")
    void emitsRowsThroughInvocations() {
        for (final ProvenanceDetail detail : DETAILS) {
            final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                    .detail(detail)
                    .directive("emit", (context, line) ->
                            new DirectiveOutcome.EmitText("q r", line.nameSpan()));
            final MiniCpp.Run run = MiniCpp.run(
                    builder, "#define F(x) [x]\nF(\n#emit\n)", Map.of());
            final TokenBuffer assembled = run.output().toTokenBuffer(
                    MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));

            assertAll(
                    () -> assertThat(MiniCpp.spellings(run.output())).as(detail.toString())
                            .isEqualTo("[ q r ]"),
                    () -> assertThat(significantKinds(assembled)).as(detail.toString())
                            .containsExactlyElementsOf(outputKinds(run.output())),
                    () -> assertThat(significantSpellings(assembled)).as(detail.toString())
                            .containsExactly("[", "q", "r", "]"));
        }
    }

    @Test
    @DisplayName("continue recovers a directive-owned expansion overflow at its boundary")
    void continuesHandlerExpansionOverflow() {
        for (final ProvenanceDetail detail : DETAILS) {
            final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                    .detail(detail)
                    .limits(PreprocessLimits.defaults().withMaxOutputPerInvocation(2))
                    .overflow(OverflowAction.CONTINUE)
                    .directive("expand", (context, line) -> {
                        context.expand(context.argumentTokens(line), false);
                        return DirectiveOutcome.done();
                    });
            final MiniCpp.Run run = MiniCpp.run(
                    builder, "#define B x x x\n#expand B\nafter", Map.of());

            assertAll(
                    () -> assertThat(MiniCpp.codes(run.diagnostics())).as(detail.toString()).containsExactly("AN0482"),
                    () -> assertThat(MiniCpp.spellings(run.output())).as(detail.toString()).isEqualTo("after"));
        }
    }

    @Test
    @DisplayName("continue drops a conditional outcome after its directive-owned expansion overflow")
    void continuesConditionalExpansionOverflow() {
        final String source = "#define A 1 1\n#if A + A\ninside\n#endif\nafter";
        for (final ProvenanceDetail detail : DETAILS) {
            final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                    .detail(detail)
                    .limits(PreprocessLimits.defaults().withMaxOutputPerInvocation(2))
                    .overflow(OverflowAction.CONTINUE);
            final MiniCpp.Run run = MiniCpp.run(builder, source, Map.of());

            assertAll(
                    () -> assertThat(MiniCpp.codes(run.diagnostics())).as(detail.toString()).containsExactly("AN0482"),
                    () -> assertThat(run.diagnostics().snapshot().all().getFirst().message().toPlainString())
                            .as(detail.toString()).isEqualTo("expansion of `if` produces more than 2 tokens"),
                    () -> assertThat(run.diagnostics().snapshot().all().getFirst().anchorSpan())
                            .as(detail.toString()).isEqualTo(run.root().span(14, 23)),
                    () -> assertThat(MiniCpp.spellings(run.output())).as(detail.toString()).isEqualTo("after"));
        }
    }

    @Test
    @DisplayName("abort turns directive-owned overflow into one terminal error token")
    void abortsConditionalExpansionOverflow() {
        final String source = "#define A 1 1\n#if A + A\ninside\n#endif\nafter";
        for (final ProvenanceDetail detail : DETAILS) {
            final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                    .detail(detail)
                    .limits(PreprocessLimits.defaults().withMaxOutputPerInvocation(2))
                    .overflow(OverflowAction.ABORT);
            final MiniCpp.Run run = MiniCpp.run(builder, source, Map.of());

            assertAll(
                    () -> assertThat(MiniCpp.codes(run.diagnostics())).as(detail.toString()).containsExactly("AN0482"),
                    () -> assertThat(run.diagnostics().snapshot().all().getFirst().message().toPlainString())
                            .as(detail.toString()).isEqualTo("expansion of `if` produces more than 2 tokens"),
                    () -> assertThat(run.diagnostics().snapshot().all().getFirst().anchorSpan())
                            .as(detail.toString()).isEqualTo(run.root().span(14, 23)),
                    () -> assertThat(run.output().kind(run.output().size() - 2).isError())
                            .as(detail.toString()).isTrue(),
                    () -> assertThat(run.output().text(run.output().size() - 2))
                            .as(detail.toString()).isEqualTo("#if A + A"));
        }
    }

    @Test
    @DisplayName("continue recovery leaves an included input frame open for later tokens")
    void keepsIncludedFrameOpenAfterInvocationOverflow() {
        for (final ProvenanceDetail detail : DETAILS) {
            final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                    .detail(detail)
                    .limits(PreprocessLimits.defaults().withMaxOutputPerInvocation(2))
                    .overflow(OverflowAction.CONTINUE);
            final MiniCpp.Run run = MiniCpp.run(
                    builder, "#include \"a.h\"\nroot",
                    Map.of("/a.h", "#define B x x x\n#define I(y) y\nI(B) after"));

            assertAll(
                    () -> assertThat(MiniCpp.codes(run.diagnostics())).as(detail.toString()).containsExactly("AN0482"),
                    () -> assertThat(MiniCpp.spellings(run.output()))
                            .as(detail.toString()).isEqualTo("B after root"));
        }
    }

    @Test
    @DisplayName("continue depth reduction remains effective for later directive expansions")
    void halvedDepthPersistsAcrossDirectives() {
        final String source = chains()
                + "#if B17\nfirst\n#endif\n"
                + "#if A8\neight\n#endif\n"
                + "#if A9\nnine\n#endif";
        for (final ProvenanceDetail detail : DETAILS) {
            final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                    .detail(detail)
                    .limits(PreprocessLimits.defaults().withMaxExpansionDepth(16))
                    .overflow(OverflowAction.CONTINUE);
            final MiniCpp.Run run = MiniCpp.run(builder, source, Map.of());

            assertAll(
                    () -> assertThat(MiniCpp.codes(run.diagnostics())).as(detail.toString())
                            .containsExactly("AN0483", "AN0483"),
                    () -> assertThat(MiniCpp.spellings(run.output())).as(detail.toString())
                            .isEqualTo("eight"));
        }
    }

    @Test
    @DisplayName("processed directives inside arguments agree across reduced provenance detail")
    void processesDirectivesInArgumentsUnderReducedDetail() {
        final String source = "#define F(x) [x]\nF(\n#define X 7\nX)\n"
                + "F(\n#if 0\nbad\n#else\ngood\n#endif\n)";
        for (final ProvenanceDetail detail : DETAILS) {
            final MiniCpp.Run run = MiniCpp.run(
                    MiniCpp.directiveBuilder().detail(detail), source, Map.of());

            assertAll(
                    () -> assertThat(MiniCpp.spellings(run.output())).as(detail.toString())
                            .isEqualTo("[ 7 ] [ good ]"),
                    () -> assertThat(MiniCpp.codes(run.diagnostics())).as(detail.toString()).isEmpty());
        }
    }

    @Test
    @DisplayName("position-dependent macros in directive arguments agree across provenance detail")
    void preservesArgumentPositionsAcrossProvenanceDetail() {
        final String source = "#define O F\n#define F(x) [x]\nO(\n#if __LINE__ == 4\nfour\n#else\nother\n#endif\n)\n"
                + "#define Z __LINE__\nO(\nZ\n)";
        for (final ProvenanceDetail detail : DETAILS) {
            final MiniCpp.Run run = MiniCpp.run(
                    MiniCpp.directiveBuilder().detail(detail), source, Map.of());

            assertAll(
                    () -> assertThat(MiniCpp.spellings(run.output())).as(detail.toString())
                            .isEqualTo("[ four ] [ 12 ]"),
                    () -> assertThat(MiniCpp.codes(run.diagnostics())).as(detail.toString()).isEmpty());
        }
    }

    @Test
    @DisplayName("cancellation is polled while a large inactive region is skipped")
    void pollsCancellationInsideSkippedRegion() {
        final ArmedCancellation cancellation = new ArmedCancellation();
        final TokenPreprocessor engine = MiniCpp.directiveBuilder()
                .conditionals(ConditionalKeywords.c(), (context, line) -> {
                    cancellation.arm();
                    return Condition.of(false);
                })
                .build();
        final String source = "#if ignored\n" + "x ".repeat(10_000) + "\n#endif\nafter";
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("skip.c", source));
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withCancellation(cancellation);

        assertAll(
                () -> assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> engine.run(request)))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(cancellation.armedChecks()).isBetween(2, 3));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("four threads share one directive engine for fifty isolated runs each")
    void runsOneEngineInParallel() throws InterruptedException {
        final TokenPreprocessor engine = MiniCpp.directiveBuilder().build();
        final CountDownLatch ready = new CountDownLatch(4);
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final ArrayList<Thread> threads = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            threads.add(parallelWorker("directive-parallel-" + index, engine, ready, start, failure));
        }
        threads.forEach(Thread::start);
        final boolean allReady = ready.await(60, TimeUnit.SECONDS);
        start.countDown();
        for (final Thread thread : threads) {
            thread.join(60_000);
            if (thread.isAlive()) {
                thread.interrupt();
                thread.join(500);
            }
        }

        assertAll(
                () -> assertThat(allReady).isTrue(),
                () -> assertThat(threads).allMatch(thread -> !thread.isAlive()),
                () -> assertThat(failure.get()).isNull());
    }

    @Test
    @DisplayName("one immutable directive engine supports sequentially isolated runs")
    void sharesOneEngineAcrossRuns() {
        final TokenPreprocessor engine = MiniCpp.directiveBuilder().build();
        for (int index = 0; index < 200; index++) {
            final Run run = run(engine, "#define X 1\n#if X\nX\n#endif");
            assertAll(
                    () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("1"),
                    () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
        }
    }

    /**
     * Creates two object-macro chains long enough to exercise the initial and reduced depth limits.
     *
     * @return complete definition lines for chains {@code A1..A9} and {@code B1..B17}
     */
    @NotNull
    private static String chains() {
        final StringBuilder result = new StringBuilder();
        appendChain(result, "A", 9);
        appendChain(result, "B", 17);
        return result.toString();
    }

    /**
     * Appends one ascending object-macro chain.
     *
     * @param result definition destination
     * @param prefix macro-name prefix
     * @param length positive chain length
     */
    private static void appendChain(@NotNull final StringBuilder result,
            @NotNull final String prefix,
            final int length) {
        result.append("#define ").append(prefix).append("1 1\n");
        for (int index = 2; index <= length; index++) {
            result.append("#define ").append(prefix).append(index).append(' ')
                    .append(prefix).append(index - 1).append('\n');
        }
    }

    /**
     * Creates one bounded daemon worker for repeated shared-engine runs.
     *
     * @param name thread and source name
     * @param engine shared immutable engine
     * @param ready readiness latch
     * @param start common start latch
     * @param failure first observed failure
     * @return an unstarted worker
     */
    @NotNull
    private static Thread parallelWorker(@NotNull final String name,
            @NotNull final TokenPreprocessor engine,
            @NotNull final CountDownLatch ready,
            @NotNull final CountDownLatch start,
            @NotNull final AtomicReference<Throwable> failure) {
        return Thread.ofPlatform().name(name).daemon(true).unstarted(() -> {
            ready.countDown();
            try {
                if (!start.await(60, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("parallel directive start timed out");
                }
                for (int repetition = 0; repetition < 50; repetition++) {
                    final Run run = run(engine, "#define X 1\n#define F(x) [x]\n#if X\nF(2)\n#endif");
                    if (!"[ 2 ]".equals(MiniCpp.spellings(run.output()))
                            || !MiniCpp.codes(run.diagnostics()).isEmpty()) {
                        throw new IllegalStateException("inconsistent directive output");
                    }
                }
            } catch (final Throwable thrown) {
                failure.compareAndSet(null, thrown);
            }
        });
    }

    /**
     * Extracts significant token kinds from one assembled buffer.
     *
     * @param tokens assembled output
     * @return kinds in significant order
     */
    @NotNull
    private static List<SyntaxKind> significantKinds(@NotNull final TokenBuffer tokens) {
        final ArrayList<SyntaxKind> result = new ArrayList<>();
        for (int index = 0; index < tokens.size() - 1; index++) {
            if (!tokens.kind(index).isTrivia()) {
                result.add(tokens.kind(index));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Extracts significant token spellings from one assembled buffer.
     *
     * @param tokens assembled output
     * @return spellings in significant order
     */
    @NotNull
    private static List<String> significantSpellings(@NotNull final TokenBuffer tokens) {
        final ArrayList<String> result = new ArrayList<>();
        for (int index = 0; index < tokens.size() - 1; index++) {
            if (!tokens.kind(index).isTrivia()) {
                result.add(tokens.text(index));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Extracts non-EOF output kinds.
     *
     * @param tokens expanded output
     * @return output kinds in order
     */
    @NotNull
    private static List<SyntaxKind> outputKinds(@NotNull final ExpandedTokens tokens) {
        final ArrayList<SyntaxKind> result = new ArrayList<>();
        for (int index = 0; index < tokens.size() - 1; index++) {
            result.add(tokens.kind(index));
        }
        return List.copyOf(result);
    }

    /**
     * Runs one shared engine over a fresh resource-backed root.
     *
     * @param engine immutable engine
     * @param source root text
     * @return diagnostics and expanded output
     */
    @NotNull
    private static Run run(@NotNull final TokenPreprocessor engine, @NotNull final String source) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.c", source), ResourceId.parse("mem:/main.c"));
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.inMemory(Map.of()));
        return new Run(diagnostics, engine.run(request));
    }

    /**
     * Cancels on the second query made after a condition evaluator arms it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ArmedCancellation implements Cancellation {

        /**
         * Records whether the conditional branch has become inactive.
         */
        private boolean armed;

        /**
         * Counts cancellation queries after arming.
         */
        private int checks;

        /**
         * Enables cancellation checks after root tokenization and condition evaluation.
         */
        private void arm() {
            this.armed = true;
        }

        /**
         * Cancels at the second query after arming.
         *
         * @return whether the second armed query has been reached
         */
        @Override
        public boolean isCancelled() {
            return this.armed && ++this.checks >= 2;
        }

        /**
         * Returns cancellation queries made since arming.
         *
         * @return armed query count
         */
        private int armedChecks() {
            return this.checks;
        }
    }

    /**
     * Stores one direct engine run.
     *
     * @param diagnostics request diagnostics
     * @param output expanded output
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Run(@NotNull Diagnostics diagnostics, @NotNull ExpandedTokens output) {
    }
}
