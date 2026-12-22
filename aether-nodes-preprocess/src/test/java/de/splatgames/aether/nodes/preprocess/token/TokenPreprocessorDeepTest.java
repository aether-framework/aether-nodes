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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative behavior, finite expansion, cancellation, and linear reduced-detail grouping on large token
 * inputs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenPreprocessorDeepTest {

    /**
     * Depth that exceeds the nested-chain test bounds when forwarding-overflow projection is absent.
     */
    private static final int PROJECTED_DEPTH = 100_000;

    /**
     * Small output boundary that exercises exact overflow without duplicating the separate default-value test.
     */
    private static final int BOMB_OUTPUT_LIMIT = 50_000;

    /**
     * Maximum wait for the bounded deep run on its explicitly small stack.
     */
    private static final long DEEP_THREAD_WAIT_SECONDS = 60L;

    /**
     * Maximum cleanup wait after interrupting a deep run that did not finish.
     */
    private static final long DEEP_THREAD_CLEANUP_SECONDS = 60L;

    @Test
    @Timeout(60)
    @DisplayName("fifty thousand unterminated openers recover with linear cancellation work")
    void recoversDeepUnterminatedInvocationLinearly() {
        final String input = "F ( ".repeat(50_000) + "tail";
        final CountingCancellation polls = new CountingCancellation(Integer.MAX_VALUE);
        final Run run = run(MiniCpp.engine(), input, MiniCpp.table("F(x) x"), polls);

        assertAll(
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0441"),
                () -> assertThat(run.output().size()).isEqualTo(100_002),
                () -> assertThat(run.output().text(0)).isEqualTo("F"),
                () -> assertThat(run.output().text(run.output().size() - 2)).isEqualTo("tail"),
                () -> assertThat(polls.checks()).as("cancellation polls for 50,000 unterminated openers")
                        .isLessThan(200_000));
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("one hundred thousand nested pre-expansions stop on a small platform stack")
    void boundsDeepPreexpansionOnSmallStack() throws InterruptedException {
        final String input = "ID ( ".repeat(100_000) + "x" + " )".repeat(100_000);
        final PreprocessLimits limits = PreprocessLimits.defaults();
        final TokenPreprocessor engine = engine(limits, ProvenanceDetail.NONE, OverflowAction.ABORT);
        final AtomicReference<Run> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = deepThread(() -> {
            try {
                result.set(run(engine, input, MiniCpp.table("ID(x) x")));
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        });

        thread.start();
        thread.join(TimeUnit.SECONDS.toMillis(DEEP_THREAD_WAIT_SECONDS));
        if (thread.isAlive()) {
            thread.interrupt();
            thread.join(TimeUnit.SECONDS.toMillis(DEEP_THREAD_CLEANUP_SECONDS));
        }

        assertThat(thread.isAlive()).isFalse();
        assertThat(failure.get()).isNull();
        assertThat(result.get()).isNotNull();
        assertThat(MiniCpp.codes(result.get().diagnostics())).containsExactly("AN0483");
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("non-forwarding nested pre-expansions reach depth before live-row exhaustion")
    void boundsNestedPreexpansionThatWrapsItsArgument() {
        final String input = "ID2 ( ".repeat(PROJECTED_DEPTH) + "x" + " )".repeat(PROJECTED_DEPTH);
        final TokenPreprocessor engine = engine(
                PreprocessLimits.defaults(), ProvenanceDetail.NONE, OverflowAction.ABORT);
        final Run run = run(engine, input, MiniCpp.table("ID2(x) ( x )"));

        assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0483");
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("continuation depth recovery does not exhaust live rows in a wrapped chain")
    void continuesNestedWrappedPreexpansionWithoutLiveRowExhaustion() {
        final String input = "ID2 ( ".repeat(PROJECTED_DEPTH) + "x" + " )".repeat(PROJECTED_DEPTH);
        final TokenPreprocessor engine = engine(
                PreprocessLimits.defaults(), ProvenanceDetail.NONE, OverflowAction.CONTINUE);
        final Run run = run(engine, input, MiniCpp.table("ID2(x) ( x )"));

        assertThat(MiniCpp.codes(run.diagnostics())).contains("AN0483").doesNotContain("AN0481");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("multi-parameter nested pre-expansions reach depth before output exhaustion")
    void boundsNestedMultiParameterPreexpansion() {
        final String input = "P(".repeat(PROJECTED_DEPTH) + "x" + ",)".repeat(PROJECTED_DEPTH);
        final TokenPreprocessor engine = engine(
                PreprocessLimits.defaults(), ProvenanceDetail.NONE, OverflowAction.ABORT);
        final Run run = run(engine, input, MiniCpp.table("P(x,y) x"));

        assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0483");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("nested pre-expansions with leading argument tokens reach the depth limit")
    void boundsNestedPreexpansionAfterLeadingArgumentToken() {
        final String input = "ID(a ".repeat(PROJECTED_DEPTH) + "z" + ")".repeat(PROJECTED_DEPTH);
        final TokenPreprocessor engine = engine(
                PreprocessLimits.defaults(), ProvenanceDetail.NONE, OverflowAction.ABORT);
        final Run run = run(engine, input, MiniCpp.table("ID(x) x"));

        assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0483");
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("discarded and stringized nested arguments do not consume expansion depth")
    void doesNotProjectUnexpandedArgumentCallsIntoDepth() {
        final TokenPreprocessor engine = engine(
                PreprocessLimits.defaults().withMaxExpansionDepth(4), ProvenanceDetail.NONE, OverflowAction.ABORT);
        final MacroTable table = MiniCpp.table("ID(x) x", "IGN(x)", "STR(x) #x");
        final Run discarded = run(engine, "ID(IGN(ID(ID(ID(ID(ID(a))))))) ok", table);
        final Run stringized = run(engine, "ID(STR(ID(ID(ID(ID(ID(a))))))) ok", table);

        assertAll(
                () -> assertThat(MiniCpp.spellings(discarded.output())).isEqualTo("ok"),
                () -> assertThat(MiniCpp.codes(discarded.diagnostics())).isEmpty(),
                () -> assertThat(discarded.output().report().budgetExhausted()).isFalse(),
                () -> assertThat(MiniCpp.spellings(stringized.output()))
                        .isEqualTo("\"ID(ID(ID(ID(ID(a)))))\" ok"),
                () -> assertThat(MiniCpp.codes(stringized.diagnostics())).isEmpty(),
                () -> assertThat(stringized.output().report().budgetExhausted()).isFalse());
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("doubling bombs stop at finite output limits at the root and inside an argument")
    void boundsDoublingBombs() {
        final MacroTable table = doublingTable();
        final PreprocessLimits rootLimits = PreprocessLimits.defaults()
                .withMaxSteps(100_000_000L)
                .withMaxOutputTokens(BOMB_OUTPUT_LIMIT);
        final TokenPreprocessor rootEngine = engine(rootLimits, ProvenanceDetail.NONE, OverflowAction.ABORT);
        final TokenPreprocessor argumentEngine = engine(
                PreprocessLimits.defaults().withMaxOutputPerInvocation(BOMB_OUTPUT_LIMIT),
                ProvenanceDetail.NONE,
                OverflowAction.ABORT);
        final Run root = run(rootEngine, "B25", table);
        final Run argument = run(argumentEngine, "ID(B25)", withIdentity(table));

        assertAll(
                () -> assertThat(MiniCpp.codes(root.diagnostics()))
                        .containsExactly("AN0481"),
                () -> assertThat(root.output().report().budgetExhausted()).isTrue(),
                () -> assertThat(root.output().kind(root.output().size() - 2).isError()).isTrue(),
                () -> assertThat(MiniCpp.codes(argument.diagnostics()))
                        .containsExactly("AN0482"),
                () -> assertThat(argument.output().report().budgetExhausted()).isTrue());
    }

    @Test
    @Timeout(60)
    @DisplayName("two hundred thousand plain root tokens use linear cancellation work")
    void scansPlainRootLinearly() {
        final CountingCancellation polls = new CountingCancellation(Integer.MAX_VALUE);
        final Run run = run(MiniCpp.engine(), "a ".repeat(200_000), MacroTable.empty(), polls);

        assertAll(
                () -> assertThat(run.output().size()).isEqualTo(200_001),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(polls.checks()).as("cancellation polls for 200,000 plain tokens")
                        .isLessThan(400_000));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("one procedural invocation collects one hundred thousand arguments")
    void collectsManyArguments() {
        final StringBuilder input = new StringBuilder("W(");
        for (int index = 0; index < 100_000; index++) {
            if (index > 0) {
                input.append(',');
            }
            input.append('a');
        }
        input.append(')');
        final AtomicInteger observed = new AtomicInteger();
        final ProceduralMacro macro = new ProceduralMacro() {
            @NotNull
            @Override
            public String name() {
                return "W";
            }

            @NotNull
            @Override
            public InvocationShape shape() {
                return InvocationShape.PARENTHESIZED;
            }

            @NotNull
            @Override
            public MacroResult expand(@NotNull final MacroInvocation invocation,
                    @NotNull final TokenEmitter out) {
                observed.set(invocation.argumentCount());
                return MacroResult.expanded();
            }
        };
        final MiniCpp.Run run = MiniCpp.run(input.toString(), MacroTable.of(List.of(macro)));

        assertAll(
                () -> assertThat(observed).hasValue(100_000),
                () -> assertThat(run.output().size()).isEqualTo(1),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.output().report().steps()).isEqualTo(1));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("one million tokens in one argument expand without recursion")
    void expandsMillionTokenArgument() {
        final String input = "ID(" + "a ".repeat(1_000_000) + ')';
        final MiniCpp.Run run = MiniCpp.run(input, MiniCpp.table("ID(x) x"));

        assertAll(
                () -> assertThat(run.output().size()).isEqualTo(1_000_001),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("counting cancellation interrupts one hundred thousand empty invocations")
    void pollsCancellationAcrossEmptyExpansions() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("cancel.c", "E ".repeat(100_000)));
        final Diagnostics diagnostics = Diagnostics.create();
        final CountingCancellation cancellation = new CountingCancellation(80);
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withCancellation(cancellation);

        assertAll(
                () -> assertThatExceptionOfType(CancelledException.class)
                        .isThrownBy(() -> MiniCpp.engine().run(request, MiniCpp.table("E"))),
                () -> assertThat(cancellation.checks()).isGreaterThanOrEqualTo(80)
                        .isLessThan(1_200));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("procedural emission stops exactly after its configured per-invocation limit")
    void boundsProceduralEmission() {
        final int limit = BOMB_OUTPUT_LIMIT;
        final AtomicInteger calls = new AtomicInteger();
        final ProceduralMacro emitter = ProceduralMacro.objectLike("EMIT", (invocation, out) -> {
            for (int index = 0; index < 3_000_000; index++) {
                calls.incrementAndGet();
                out.synthesized(MiniCpp.KINDS.kind(MiniCpp.Kind.NUMBER), "1");
            }
            return MacroResult.expanded();
        });
        final Run run = run(engine(
                PreprocessLimits.defaults().withMaxOutputPerInvocation(limit),
                ProvenanceDetail.NONE,
                OverflowAction.ABORT), "EMIT", MacroTable.of(List.of(emitter)));

        assertAll(
                () -> assertThat(calls).hasValue(limit + 1),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0482"),
                () -> assertThat(run.output().report().budgetExhausted()).isTrue());
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("four hundred thousand no-detail groups close in linear time")
    void closesManyNoDetailGroupsLinearly() {
        final TokenPreprocessor engine = engine(
                PreprocessLimits.defaults(), ProvenanceDetail.NONE, OverflowAction.ABORT);
        final Run run = run(engine, "F(a)\n".repeat(400_000), MiniCpp.table("F(x) x"));

        assertAll(
                () -> assertThat(run.output().size()).isEqualTo(400_001),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.output().sources().units()).hasSizeLessThan(10));
    }

    /**
     * Creates a 26-level doubling table.
     *
     * @return immutable bomb definitions
     */
    @NotNull
    private static MacroTable doublingTable() {
        final String[] definitions = new String[26];
        definitions[0] = "B0 x";
        for (int index = 1; index < definitions.length; index++) {
            definitions[index] = "B" + index + " B" + (index - 1) + " B" + (index - 1);
        }
        return MiniCpp.table(definitions);
    }

    /**
     * Adds one identity definition to a table.
     *
     * @param table existing bomb table
     * @return copied table including {@code ID}
     */
    @NotNull
    private static MacroTable withIdentity(@NotNull final MacroTable table) {
        final ArrayList<MacroDefinition> definitions = new ArrayList<>(table.macros());
        definitions.add(MiniCpp.table("ID(x) x").macros().getFirst());
        return MacroTable.of(definitions);
    }

    /**
     * Creates one required small-stack platform thread.
     *
     * @param body bounded test body
     * @return unstarted daemon thread with a 256 KiB requested stack
     */
    @NotNull
    private static Thread deepThread(@NotNull final Runnable body) {
        final Thread thread = new Thread(null, body, "token-deep", 256 * 1_024);
        thread.setDaemon(true);
        return thread;
    }

    /**
     * Creates one configurable test engine.
     *
     * @param limits finite preprocessing limits
     * @param detail provenance detail
     * @param overflow overflow action
     * @return configured engine
     */
    @NotNull
    private static TokenPreprocessor engine(@NotNull final PreprocessLimits limits,
            @NotNull final ProvenanceDetail detail,
            @NotNull final OverflowAction overflow) {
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
                .limits(limits)
                .detail(detail)
                .overflow(overflow)
                .build();
    }

    /**
     * Runs one explicit engine.
     *
     * @param engine configured engine
     * @param input root source text
     * @param table predefined definitions
     * @return diagnostics and output
     */
    @NotNull
    private static Run run(@NotNull final TokenPreprocessor engine,
            @NotNull final String input,
            @NotNull final MacroTable table) {
        return run(engine, input, table, Cancellation.NONE);
    }

    /**
     * Runs one explicit engine with an observable cancellation source.
     *
     * @param engine configured engine
     * @param input root source text
     * @param table predefined definitions
     * @param cancellation cancellation source used to count or stop work
     * @return diagnostics and output
     */
    @NotNull
    private static Run run(@NotNull final TokenPreprocessor engine,
            @NotNull final String input,
            @NotNull final MacroTable table,
            @NotNull final Cancellation cancellation) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("deep.c", input));
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withCancellation(cancellation);
        return new Run(diagnostics, engine.run(request, table));
    }

    /**
     * One explicit deep-run result.
     *
     * @param diagnostics run diagnostics
     * @param output expanded output
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Run(@NotNull Diagnostics diagnostics, @NotNull ExpandedTokens output) {
    }

    /**
     * Cancels after a deterministic number of polling calls.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingCancellation implements Cancellation {

        /**
         * Poll count that first reports cancellation.
         */
        private final int cancelAt;
        /**
         * Completed cancellation queries.
         */
        private int checks;

        /**
         * Creates one counting cancellation source.
         *
         * @param cancelAt first positive cancelling query number
         */
        private CountingCancellation(final int cancelAt) {
            this.cancelAt = cancelAt;
        }

        /**
         * Reports whether the configured query threshold has been reached.
         *
         * @return whether cancellation is requested
         */
        @Override
        public boolean isCancelled() {
            return ++this.checks >= this.cancelAt;
        }

        /**
         * Returns the completed cancellation query count.
         *
         * @return completed query count
         */
        private int checks() {
            return this.checks;
        }
    }
}
