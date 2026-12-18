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

package de.splatgames.aether.nodes.parse.grammar;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.ParseEvents;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.SyntaxError;
import de.splatgames.aether.nodes.parse.SyntaxSink;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import static de.splatgames.aether.nodes.parse.grammar.PrattKind.BINARY;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.EQ;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.MINUS;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.NUMBER;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.PLUS;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.PREFIX;
import static de.splatgames.aether.nodes.parse.grammar.PrattParsers.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Proves that long Pratt chains parse and replay with heap-backed iteration and bounded fuel use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PrattDeepChainTest {

    /**
     * Chain size that distinguishes iterative parsing from call-stack recursion.
     */
    private static final int DEEP_TERMS = 100_000;

    /**
     * Operator count used by the reduced-fuel regression.
     */
    private static final int FUEL_OPERATORS = 20_000;

    /**
     * Dump depth bounded because indentation output grows quadratically with nesting.
     */
    private static final int DUMP_OPERATORS = 2_000;

    @Test
    @Tag("deep-nesting")
    @DisplayName("one hundred thousand left-associative terms parse and replay on a small stack")
    void parsesDeepLeftChain() throws InterruptedException {
        runOnSmallStack(() -> verifyTreeChain(PLUS, false), "pratt-left-chain");
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("one hundred thousand right-associative terms parse and replay on a small stack")
    void parsesDeepRightChain() throws InterruptedException {
        runOnSmallStack(() -> verifyTreeChain(EQ, true), "pratt-right-chain");
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("one hundred thousand prefix operators parse and replay on a small stack")
    void parsesDeepPrefixChain() throws InterruptedException {
        runOnSmallStack(PrattDeepChainTest::verifyPrefixTree, "pratt-prefix-chain");
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("twenty thousand operators of every iterative shape stay below test fuel")
    void avoidsFuelExhaustionDuringReduceCascades() throws InterruptedException {
        runOnSmallStack(PrattDeepChainTest::verifyTestFuelChains, "pratt-fuel-chains");
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("one hundred thousand right-associative terms evaluate on a small stack")
    void evaluatesDeepRightChain() throws InterruptedException {
        runOnSmallStack(PrattDeepChainTest::verifyRightValue, "pratt-right-values");
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("two thousand nested prefix nodes dump completely on a small stack")
    void dumpsDeepPrefixChain() throws InterruptedException {
        runOnSmallStack(() -> {
            final ParseResult<Void> result = prefixTree(DUMP_OPERATORS, ParseOptions.tree());
            final String dump = Objects.requireNonNull(result.events(), "events").dump();
            assertThat(dump)
                    .startsWith("ROOT@0..2001\n  PREFIX@0..2001\n")
                    .endsWith("  EOF@2001..2001 \"\"\n");
        }, "pratt-prefix-dump");
    }

    /**
     * Parses and replays one deep infix chain.
     *
     * @param operator the fixture operator token
     * @param rightAssociative whether to register the right binding shape
     */
    private static void verifyTreeChain(@NotNull final PrattKind operator, final boolean rightAssociative) {
        final OperatorTable.Builder builder = OperatorTable.builder();
        if (rightAssociative) {
            builder.infixRight(1, kind(BINARY), kind(operator));
        } else {
            builder.infixLeft(1, kind(BINARY), kind(operator));
        }
        final OperatorTable table = builder.build();
        final ParseResult<Void> result = PrattParsers.treeResult(infixBuffer(DEEP_TERMS, operator),
                ParseOptions.tree(), parser -> Pratt.expression(parser, table, PrattParsers::recordingAtom));
        final ParseEvents events = Objects.requireNonNull(result.events(), "events");

        assertAll(
                () -> assertThat(events.size()).isEqualTo(6 * DEEP_TERMS),
                () -> assertThat(events.replay(new CountingSink())).isEqualTo(6 * DEEP_TERMS),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    /**
     * Parses and replays the deep prefix fixture.
     */
    private static void verifyPrefixTree() {
        final ParseResult<Void> result = prefixTree(DEEP_TERMS, ParseOptions.tree());
        final ParseEvents events = Objects.requireNonNull(result.events(), "events");

        assertAll(
                () -> assertThat(events.size()).isEqualTo(3 * DEEP_TERMS + 6),
                () -> assertThat(events.replay(new CountingSink())).isEqualTo(3 * DEEP_TERMS + 6),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    /**
     * Parses all iterative chain shapes with the ten-thousand-unit test fuel window.
     */
    private static void verifyTestFuelChains() {
        final ParseOptions options = ParseOptions.forTests();
        final OperatorTable left = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS)).build();
        final OperatorTable right = OperatorTable.builder()
                .infixRight(1, kind(BINARY), kind(EQ)).build();
        final OperatorTable prefix = OperatorTable.builder()
                .prefix(1, kind(PREFIX), kind(MINUS)).build();
        final ParseResult<CompletedMarker> leftResult = PrattParsers.valueResult(
                infixBuffer(FUEL_OPERATORS + 1, PLUS), options,
                parser -> Pratt.expression(parser, left, PrattParsers::recordingAtom));
        final ParseResult<CompletedMarker> rightResult = PrattParsers.valueResult(
                infixBuffer(FUEL_OPERATORS + 1, EQ), options,
                parser -> Pratt.expression(parser, right, PrattParsers::recordingAtom));
        final ParseResult<CompletedMarker> prefixResult = PrattParsers.valueResult(
                prefixBuffer(FUEL_OPERATORS), options,
                parser -> Pratt.expression(parser, prefix, PrattParsers::recordingAtom));

        assertAll(
                () -> assertThat(leftResult.diagnostics()).isEmpty(),
                () -> assertThat(rightResult.diagnostics()).isEmpty(),
                () -> assertThat(prefixResult.diagnostics()).isEmpty(),
                () -> assertThat(leftResult.endPosition()).isEqualTo(2 * FUEL_OPERATORS + 1),
                () -> assertThat(rightResult.endPosition()).isEqualTo(2 * FUEL_OPERATORS + 1),
                () -> assertThat(prefixResult.endPosition()).isEqualTo(FUEL_OPERATORS + 1));
    }

    /**
     * Evaluates the deep right chain without event allocation.
     */
    private static void verifyRightValue() {
        final OperatorTable table = OperatorTable.builder()
                .infixRight(1, kind(BINARY), kind(EQ))
                .build();
        final ParseResult<Long> result = PrattParsers.valueResult(infixBuffer(DEEP_TERMS, EQ),
                ParseOptions.defaults(), parser -> Pratt.evaluate(parser, table, PrattParsers::numberValue,
                        (final SyntaxKind operator, final Long left, final Long right) ->
                                Objects.requireNonNull(left, "left") + Objects.requireNonNull(right, "right")));

        assertAll(
                () -> assertThat(result.value()).isEqualTo(DEEP_TERMS),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    /**
     * Parses one prefix fixture in event mode.
     *
     * @param operators number of prefix tokens
     * @param options event-mode parser options
     * @return the immutable tree parse result
     */
    @NotNull
    private static ParseResult<Void> prefixTree(final int operators, @NotNull final ParseOptions options) {
        final OperatorTable table = OperatorTable.builder()
                .prefix(1, kind(PREFIX), kind(MINUS))
                .build();
        return PrattParsers.treeResult(prefixBuffer(operators), options,
                parser -> Pratt.expression(parser, table, PrattParsers::recordingAtom));
    }

    /**
     * Creates a contiguous infix chain with the requested term count.
     *
     * @param terms number of number atoms
     * @param operator the token between adjacent terms
     * @return a newly built token buffer
     */
    @NotNull
    private static TokenBuffer infixBuffer(final int terms, @NotNull final PrattKind operator) {
        final PrattParsers.Piece[] pieces = new PrattParsers.Piece[2 * terms - 1];
        for (int index = 0; index < pieces.length; index++) {
            pieces[index] = (index & 1) == 0
                    ? PrattParsers.piece(NUMBER, "1")
                    : PrattParsers.piece(operator, operator == PLUS ? "+" : "=");
        }
        return PrattParsers.buffer(pieces);
    }

    /**
     * Creates a contiguous prefix chain followed by one number atom.
     *
     * @param operators number of prefix tokens
     * @return a newly built token buffer
     */
    @NotNull
    private static TokenBuffer prefixBuffer(final int operators) {
        final PrattParsers.Piece[] pieces = new PrattParsers.Piece[operators + 1];
        for (int index = 0; index < operators; index++) {
            pieces[index] = PrattParsers.piece(MINUS, "-");
        }
        pieces[operators] = PrattParsers.piece(NUMBER, "1");
        return PrattParsers.buffer(pieces);
    }

    /**
     * Runs one depth-sensitive assertion on a deliberately small Java call stack.
     *
     * @param action the complete assertion body
     * @param name the worker thread name
     * @throws InterruptedException if waiting for the worker is interrupted
     */
    private static void runOnSmallStack(@NotNull final Runnable action, @NotNull final String name)
            throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, action, name, 256L * 1024L);
        thread.setUncaughtExceptionHandler((final Thread ignored, final Throwable throwable) -> failure.set(throwable));
        thread.start();
        thread.join();
        assertThat(failure.get()).isNull();
    }

    /**
     * Counts every structural, token and error callback during replay.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingSink implements SyntaxSink<Integer> {

        /**
         * Number of replay callbacks observed.
         */
        private int callbacks;

        /**
         * Counts one node start.
         *
         * @param kind the opened node kind
         */
        @Override
        public void startNode(@NotNull final SyntaxKind kind) {
            this.callbacks++;
        }

        /**
         * Counts one significant token event.
         *
         * @param kind the recorded token kind
         * @param firstIndex the first raw token index
         * @param count the represented raw token count
         */
        @Override
        public void token(@NotNull final SyntaxKind kind, final int firstIndex, final int count) {
            this.callbacks++;
        }

        /**
         * Counts one node finish.
         */
        @Override
        public void finishNode() {
            this.callbacks++;
        }

        /**
         * Counts one syntax-error event.
         *
         * @param error the replayed syntax error
         */
        @Override
        public void error(@NotNull final SyntaxError error) {
            this.callbacks++;
        }

        /**
         * Returns the complete replay callback count.
         *
         * @return the number of structural, token and error callbacks
         */
        @NotNull
        @Override
        public Integer finish() {
            return this.callbacks;
        }
    }
}
