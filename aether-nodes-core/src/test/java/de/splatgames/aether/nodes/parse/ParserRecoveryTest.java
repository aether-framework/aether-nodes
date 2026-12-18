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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.kind.KindSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies recovery boundaries, balanced skipping and error-node event order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserRecoveryTest {

    @Test
    @DisplayName("skipToRecovery ignores recovery tokens inside balanced brackets")
    void skipsBalancedRegionToOuterRecovery() {
        final ParseResult<Void> result = TestParsers.treeResult(TestParsers.buffer(
                TestParsers.piece(ParseKind.IDENT, "a"),
                TestParsers.piece(ParseKind.L_PAREN, "("),
                TestParsers.piece(ParseKind.SEMI, ";"),
                TestParsers.piece(ParseKind.R_PAREN, ")"),
                TestParsers.piece(ParseKind.SEMI, ";"),
                TestParsers.piece(ParseKind.IDENT, "b")), ParseOptions.tree(), parser -> {
                    try (RecoveryScope ignored = parser.recoverAt(
                            KindSet.of(TestParsers.kind(ParseKind.SEMI)))) {
                        final int skipped = parser.skipToRecovery("expected statement");
                        assertThat(skipped).isEqualTo(4);
                        parser.expect(TestParsers.kind(ParseKind.SEMI));
                    }
                    parser.bump();
                });

        assertAll(
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(result.events().dump()).isEqualTo("""
                        ROOT@0..6
                          ERROR_NODE@0..4
                            !AN0201@0..4 "expected statement"
                            IDENT@0..1 "a"
                            L_PAREN@1..2 "("
                            SEMI@2..3 ";"
                            R_PAREN@3..4 ")"
                          SEMI@4..5 ";"
                          IDENT@5..6 "b"
                          EOF@6..6 ""
                        """));
    }

    @Test
    @DisplayName("an unmatched closer is consumed unless it belongs to the recovery set")
    void handlesUnmatchedCloser() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.IDENT, "a"),
                TestParsers.piece(ParseKind.R_PAREN, ")"),
                TestParsers.piece(ParseKind.IDENT, "b"),
                TestParsers.piece(ParseKind.SEMI, ";")), ParseOptions.tree());
        final Marker root = parser.open();
        try (RecoveryScope ignored = parser.recoverAt(KindSet.of(TestParsers.kind(ParseKind.SEMI)))) {
            final int skipped = parser.skipToRecovery("skip");
            assertThat(skipped).isEqualTo(3);
            assertThat(parser.at(TestParsers.kind(ParseKind.SEMI))).isTrue();
        }
        parser.bump();
        root.complete(TestParsers.kind(ParseKind.ROOT));
        parser.finish();
    }

    @Test
    @DisplayName("recover stops at scope, extra, close-bracket and EOF boundaries")
    void stopsAtBoundaries() {
        final Parser closer = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.R_PAREN, ")")), ParseOptions.defaults());
        closer.at(TestParsers.kind(ParseKind.SEMI));
        final boolean closerConsumed = closer.recover("expected item");
        closer.bump();
        final ParseEvents closerEvents = closer.finish();

        final Parser eof = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());
        final boolean eofConsumed = eof.recover("expected item");
        final ParseEvents eofEvents = eof.finish();

        assertAll(
                () -> assertThat(closerConsumed).isFalse(),
                () -> assertThat(closerEvents.errors().getFirst().diagnostic().code())
                        .isSameAs(ParseCodes.EXPECTED_TOKEN),
                () -> assertThat(eofConsumed).isFalse(),
                () -> assertThat(eofEvents.errors().getFirst().atEndOfInput()).isTrue());
    }

    @Test
    @DisplayName("recover wraps one non-boundary token and bumpError at EOF records without consuming")
    void wrapsOneTokenAndReportsAtEof() {
        final ParseResult<Void> result = TestParsers.treeResult(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "x")), ParseOptions.tree(), parser -> {
                    assertThat(parser.recover("unexpected item")).isTrue();
                    parser.bumpError("missing item");
                });

        assertAll(
                () -> assertThat(result.events().errors()).hasSize(2),
                () -> assertThat(result.events().dump()).contains(
                        "ERROR_NODE@0..1", "!AN0201@0..1 \"unexpected item\"",
                        "!AN0201@1..1 \"missing item\""),
                () -> assertThat(result.suppressedDiagnostics()).hasSize(1));
    }

    @Test
    @DisplayName("syntax error hashes distinguish diagnostic positions and values")
    void distributesSyntaxErrorHashes() {
        final Diagnostic repeated = Diagnostic.builder(Severity.ERROR, Message.text("same diagnostic")).build();
        final Set<Integer> distinctPositions = new HashSet<>();
        final Set<Integer> distinctDiagnostics = new HashSet<>();

        for (int index = 0; index < 1_000; index++) {
            distinctPositions.add(new SyntaxError(repeated, index, false, false, false).hashCode());
            final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR,
                    Message.text("diagnostic " + index)).build();
            distinctDiagnostics.add(new SyntaxError(diagnostic, 0, false, false, false).hashCode());
        }

        assertAll(
                () -> assertThat(distinctPositions).hasSizeGreaterThanOrEqualTo(900),
                () -> assertThat(distinctDiagnostics).hasSizeGreaterThanOrEqualTo(900));
    }

    @Test
    @DisplayName("recovery operations reject every null reference parameter")
    void rejectsNullArguments() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> parser.bumpError(null))
                        .withMessage("message"),
                () -> assertThatNullPointerException().isThrownBy(() -> parser.recoverAt(null))
                        .withMessage("kinds"),
                () -> assertThatNullPointerException().isThrownBy(() -> parser.recover(null))
                        .withMessage("message"),
                () -> assertThatNullPointerException().isThrownBy(() -> parser.recover("message", null))
                        .withMessage("extra"),
                () -> assertThatNullPointerException().isThrownBy(() -> parser.skipToRecovery(null))
                        .withMessage("message"));
    }

    @Test
    @DisplayName("atRecovery burns fuel and recovery APIs reject foreign sets")
    void chargesFuelAndRejectsForeignSets() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(),
                ParseOptions.defaults().withFuel(ParseOptions.MIN_FUEL));
        final KindSet foreign = KindSet.of(
                TestParsers.ForeignKind.KINDS.kind(TestParsers.ForeignKind.TOKEN));

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> parser.recoverAt(foreign))
                        .withMessageContaining("foreign"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> parser.recover("x", foreign))
                        .withMessageContaining("foreign"));

        for (int index = 0; index < ParseOptions.MIN_FUEL - 1; index++) {
            assertThat(parser.atRecovery()).isFalse();
        }
        assertThatThrownBy(parser::atRecovery)
                .isInstanceOf(GrammarException.class)
                .satisfies(failure -> assertThat(((GrammarException) failure).code())
                        .isSameAs(ParseCodes.OUT_OF_FUEL));
    }
}
