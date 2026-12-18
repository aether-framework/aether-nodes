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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies parser expectation labels, hidden probes and scope lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpectationScopeTest {

    @Test
    @DisplayName("a scope labels its opening position and hides kind probes there")
    void hidesProbesAtOpeningPosition() {
        final Parser parser = parser(ParseKind.STAR);
        final ExpectationScope scope = parser.expecting("value");
        assertThat(parser.at(TestParsers.kind(ParseKind.NUMBER))).isFalse();
        assertThat(parser.at(TestParsers.kind(ParseKind.IDENT))).isFalse();
        assertThat(parser.atAny(KindSet.of(TestParsers.kind(ParseKind.NUMBER)))).isFalse();
        scope.close();
        parser.errorExpected();

        assertThat(firstMessage(parser)).isEqualTo("expected value, found `*`");
    }

    @Test
    @DisplayName("a scope keeps expectations recorded before its label")
    void keepsRecordsFromBeforeScope() {
        final Parser parser = parser(ParseKind.STAR);
        assertThat(parser.at(TestParsers.kind(ParseKind.SEMI))).isFalse();
        final ExpectationScope scope = parser.expecting("value");
        assertThat(parser.at(TestParsers.kind(ParseKind.NUMBER))).isFalse();
        scope.close();
        parser.errorExpected();

        assertThat(firstMessage(parser)).isEqualTo("expected `;` or value, found `*`");
    }

    @Test
    @DisplayName("expectation recording resumes after the cursor advances")
    void resumesAfterConsumption() {
        final Parser parser = parser(ParseKind.IDENT, ParseKind.STAR);
        final ExpectationScope scope = parser.expecting("value");
        parser.bump();
        assertThat(parser.at(TestParsers.kind(ParseKind.R_PAREN))).isFalse();
        scope.close();
        parser.errorExpected();

        assertThat(firstMessage(parser)).isEqualTo("expected `)`, found `*`");
    }

    @Test
    @DisplayName("an inner label is hidden when opened at the outer scope position")
    void hidesInnerLabelAtSamePosition() {
        final Parser parser = parser(ParseKind.STAR);
        final ExpectationScope outer = parser.expecting("outer");
        final ExpectationScope inner = parser.expecting("inner");
        inner.close();
        outer.close();
        parser.errorExpected();

        assertThat(firstMessage(parser)).isEqualTo("expected outer, found `*`");
    }

    @Test
    @DisplayName("zero lookahead is hidden while nonzero lookahead still classifies")
    void hidesZeroLookaheadWithoutChangingLookahead() {
        final Parser parser = parser(ParseKind.STAR, ParseKind.IDENT);
        final ExpectationScope scope = parser.expecting("value");

        assertAll(
                () -> assertThat(parser.nthAt(0, TestParsers.kind(ParseKind.NUMBER))).isFalse(),
                () -> assertThat(parser.nthAt(1, TestParsers.kind(ParseKind.IDENT))).isTrue());
        scope.close();
        parser.errorExpected();

        assertThat(firstMessage(parser)).isEqualTo("expected value, found `*`");
    }

    @Test
    @DisplayName("text and explicit expectations are hidden at the opening position")
    void hidesTextAndExplicitExpectations() {
        final Parser parser = parser(ParseKind.STAR);
        final ExpectationScope scope = parser.expecting("value");
        assertThat(parser.atText("word")).isFalse();
        parser.expected("explicit");
        scope.close();
        parser.errorExpected();

        assertThat(firstMessage(parser)).isEqualTo("expected value, found `*`");
    }

    @Test
    @DisplayName("scopes close in LIFO order and a repeated close is harmless")
    void closesInLifoOrderAndIdempotently() {
        final Parser parser = parser(ParseKind.STAR);
        final ExpectationScope outer = parser.expecting("outer");
        final ExpectationScope inner = parser.expecting("inner");

        assertThatIllegalStateException().isThrownBy(outer::close)
                .withMessage("expectation scopes must close in LIFO order: expected depth 2, actual 1");
        assertAll(
                () -> assertThat(outer.isClosed()).isFalse(),
                () -> assertThat(inner.isClosed()).isFalse());
        inner.close();
        outer.close();
        outer.close();

        assertAll(
                () -> assertThat(inner.isClosed()).isTrue(),
                () -> assertThat(outer.isClosed()).isTrue());
    }

    @Test
    @DisplayName("checkpoint rewind removes scopes opened inside the branch")
    void rewindRemovesScope() {
        final Parser parser = parser(ParseKind.STAR);
        final Checkpoint checkpoint = parser.checkpoint();
        final ExpectationScope removed = parser.expecting("speculative");
        parser.rewind(checkpoint);
        removed.close();
        checkpoint.close();
        parser.expected("retained");
        parser.errorExpected();

        assertAll(
                () -> assertThat(removed.isClosed()).isTrue(),
                () -> assertThat(firstMessage(parser)).isEqualTo("expected retained, found `*`"));
    }

    @Test
    @DisplayName("a stale rewound scope cannot close a replacement scope at the same depth")
    void staleRewoundScopeDoesNotCloseReplacementScope() {
        final Parser parser = parser();
        final Checkpoint checkpoint = parser.checkpoint();
        final ExpectationScope stale = parser.expecting("stale");
        parser.rewind(checkpoint);
        checkpoint.close();
        final ExpectationScope live = parser.expecting("live");
        stale.close();

        assertAll(
                () -> assertThat(stale.isClosed()).isTrue(),
                () -> assertThat(live.isClosed()).isFalse(),
                () -> assertThatIllegalStateException().isThrownBy(parser::finish)
                        .withMessage("1 expectation scope(s) still open"));
        live.close();
        assertThat(parser.finish().errors()).isEmpty();
    }

    @Test
    @DisplayName("rewind does not revive a scope closed inside the branch")
    void rewindDoesNotReviveClosedScope() {
        final Parser parser = parser();
        final ExpectationScope scope = parser.expecting("value");
        final Checkpoint checkpoint = parser.checkpoint();
        scope.close();

        parser.rewind(checkpoint);
        checkpoint.close();

        assertAll(
                () -> assertThat(scope.isClosed()).isTrue(),
                () -> assertThat(parser.finish().errors()).isEmpty());
    }

    @Test
    @DisplayName("rewinding to a scope position hides probes there again")
    void rewindToScopePositionHidesAgain() {
        final Parser parser = parser(ParseKind.IDENT, ParseKind.STAR);
        final ExpectationScope scope = parser.expecting("value");
        final Checkpoint checkpoint = parser.checkpoint();
        parser.bump();
        assertThat(parser.at(TestParsers.kind(ParseKind.R_PAREN))).isFalse();
        parser.rewind(checkpoint);
        checkpoint.close();
        assertThat(parser.at(TestParsers.kind(ParseKind.NUMBER))).isFalse();
        scope.close();
        parser.errorExpected();

        assertThat(firstMessage(parser)).isEqualTo("expected value, found `a`");
    }

    @Test
    @DisplayName("finish rejects a live expectation scope")
    void finishRejectsOpenScope() {
        final Parser parser = parser();
        final ExpectationScope scope = parser.expecting("value");

        assertThatIllegalStateException().isThrownBy(parser::finish)
                .withMessage("1 expectation scope(s) still open");
        scope.close();
        assertThat(parser.finish().errors()).isEmpty();
    }

    @Test
    @DisplayName("a reporting-policy abort handles a leaked expectation scope")
    void abortsWithLeakedExpectationScope() {
        final ParseResult<Void> result = TestParsers.treeResult(
                TestParsers.buffer(), ParseOptions.tree(), parser -> {
                    parser.expecting("value");
                    parser.bump();
                });

        assertAll(
                () -> assertThat(result.aborted()).isTrue(),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code())
                        .containsExactly(ParseCodes.NO_PROGRESS));
    }

    @Test
    @DisplayName("expecting rejects null and blank labels")
    void rejectsInvalidLabels() {
        final Parser parser = parser();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> parser.expecting(null))
                        .withMessage("label"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> parser.expecting(" \t"))
                        .withMessage("label must not be blank"));
    }

    @Test
    @DisplayName("the tracer reports whether each probe recorded an expectation")
    void tracerReportsHiddenProbes() {
        final RecordingTracer tracer = new RecordingTracer();
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.STAR, "*")),
                ParseOptions.defaults().withTracer(tracer));
        final ExpectationScope scope = parser.expecting("value");
        parser.at(TestParsers.kind(ParseKind.NUMBER));
        parser.nthAt(0, TestParsers.kind(ParseKind.IDENT));
        scope.close();
        parser.at(TestParsers.kind(ParseKind.SEMI));
        parser.nthAt(1, TestParsers.kind(ParseKind.EOF));

        assertThat(tracer.recorded()).containsExactly(false, false, true, false);
    }

    @Test
    @DisplayName("hidden probes retain their ordinary fuel cost")
    void hiddenProbesStillBurnFuel() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.STAR, "*")),
                ParseOptions.defaults().withFuel(ParseOptions.MIN_FUEL));
        final ExpectationScope scope = parser.expecting("value");
        for (int index = 0; index < ParseOptions.MIN_FUEL - 1; index++) {
            assertThat(parser.at(TestParsers.kind(ParseKind.NUMBER))).isFalse();
        }

        assertThatThrownBy(() -> parser.at(TestParsers.kind(ParseKind.NUMBER)))
                .isInstanceOf(GrammarException.class)
                .extracting(failure -> ((GrammarException) failure).code())
                .isEqualTo(ParseCodes.OUT_OF_FUEL);
        scope.close();
    }

    @Test
    @DisplayName("toString reports a bounded depth and lifecycle state")
    void rendersBoundedString() {
        final Parser parser = parser();
        final ExpectationScope scope = parser.expecting("value");
        assertThat(scope.toString()).isEqualTo("ExpectationScope[depth=1, open]");
        scope.close();

        assertThat(scope.toString()).isEqualTo("ExpectationScope[depth=1, closed]");
    }

    /**
     * Creates a parser over one-character token pieces.
     *
     * @param kinds non-EOF token declarations
     * @return a fresh value-mode parser
     */
    @NotNull
    private static Parser parser(@NotNull final ParseKind... kinds) {
        final TestParsers.Piece[] pieces = new TestParsers.Piece[kinds.length];
        for (int index = 0; index < kinds.length; index++) {
            final String text = switch (kinds[index]) {
                case IDENT -> "a";
                case NUMBER -> "1";
                case STAR -> "*";
                default -> kinds[index].spec().fixedText();
            };
            pieces[index] = TestParsers.piece(kinds[index], text);
        }
        return TestParsers.parser(TestParsers.buffer(pieces), ParseOptions.defaults());
    }

    /**
     * Finishes one parser and returns its first diagnostic message.
     *
     * @param parser the active parser
     * @return the first plain diagnostic message
     */
    @NotNull
    private static String firstMessage(@NotNull final Parser parser) {
        return parser.finish().errors().getFirst().diagnostic().message().toPlainString();
    }

    /**
     * Records the expected-set participation flag of every parser peek.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingTracer implements ParseTracer {

        /**
         * Recorded flags in callback order.
         */
        @NotNull
        private final List<Boolean> recorded = new ArrayList<>();

        /**
         * Retains whether one classification contributed to expected-token reporting.
         *
         * @param position the queried significant-token position
         * @param kind the classified kind
         * @param recordedExpectation whether the expectation was recorded
         */
        @Override
        public void peek(final int position, @NotNull final SyntaxKind kind,
                         final boolean recordedExpectation) {
            this.recorded.add(recordedExpectation);
        }

        /**
         * Returns callback flags in record order.
         *
         * @return the mutable test-owned list
         */
        @NotNull
        List<Boolean> recorded() {
            return this.recorded;
        }
    }
}
