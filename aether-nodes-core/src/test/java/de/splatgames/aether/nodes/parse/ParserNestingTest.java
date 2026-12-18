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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies nesting limits, balanced overflow skipping and continued parsing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserNestingTest {

    @Test
    @DisplayName("one level beyond max nesting becomes one balanced error node and parsing continues")
    void skipsBalancedOverflowAndContinues() {
        final ParseResult<Void> result = TestParsers.treeResult(TestParsers.buffer(
                TestParsers.piece(ParseKind.L_PAREN, "("),
                TestParsers.piece(ParseKind.L_PAREN, "("),
                TestParsers.piece(ParseKind.IDENT, "x"),
                TestParsers.piece(ParseKind.R_PAREN, ")"),
                TestParsers.piece(ParseKind.R_PAREN, ")"),
                TestParsers.piece(ParseKind.IDENT, "y")),
                ParseOptions.tree().withMaxNesting(1), parser -> {
                    try (NestingScope outer = parser.nest()) {
                        assertThat(outer.overflowed()).isFalse();
                        assertThat(parser.depth()).isEqualTo(1);
                        parser.bump();
                        try (NestingScope overflow = parser.nest()) {
                            assertThat(overflow.overflowed()).isTrue();
                        }
                        parser.bump();
                    }
                    assertThat(parser.depth()).isZero();
                    parser.bump();
                });

        final SyntaxError error = result.events().errors().getFirst();
        assertAll(
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(error.diagnostic().code()).isSameAs(ParseCodes.NESTING_TOO_DEEP),
                () -> assertThat(error.atEndOfInput()).isFalse(),
                () -> assertThat(result.status()).isSameAs(InputStatus.INVALID),
                () -> assertThat(result.events().dump()).contains(
                        "ERROR_NODE@1..4", "!AN0202@1..4 \"nesting too deep (limit 1)\"",
                        "IDENT@5..6 \"y\""));
    }

    @Test
    @DisplayName("later nesting overflows are retained as suppressed entries")
    void suppressesLaterOverflowEntries() {
        final ParseResult<Void> result = TestParsers.treeResult(TestParsers.buffer(
                TestParsers.piece(ParseKind.L_PAREN, "("),
                TestParsers.piece(ParseKind.L_PAREN, "("),
                TestParsers.piece(ParseKind.IDENT, "x"),
                TestParsers.piece(ParseKind.R_PAREN, ")"),
                TestParsers.piece(ParseKind.L_PAREN, "("),
                TestParsers.piece(ParseKind.IDENT, "y"),
                TestParsers.piece(ParseKind.R_PAREN, ")"),
                TestParsers.piece(ParseKind.R_PAREN, ")")),
                ParseOptions.tree().withMaxNesting(1), parser -> {
                    try (NestingScope ignored = parser.nest()) {
                        parser.bump();
                        try (NestingScope first = parser.nest()) {
                            assertThat(first.overflowed()).isTrue();
                        }
                        try (NestingScope second = parser.nest()) {
                            assertThat(second.overflowed()).isTrue();
                        }
                        parser.bump();
                    }
                });

        assertAll(
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(result.suppressedDiagnostics()).hasSize(1),
                () -> assertThat(result.events().errors()).extracting(SyntaxError::suppressed)
                        .containsExactly(false, true));
    }

    @Test
    @DisplayName("overflow at a non-opener consumes one token and overflow at EOF consumes none")
    void handlesNonOpenerAndEofOverflow() {
        final Parser tokenParser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "x")),
                ParseOptions.defaults().withMaxNesting(1));
        final NestingScope live = tokenParser.nest();
        final NestingScope tokenOverflow = tokenParser.nest();
        live.close();
        final ParseEvents tokenEvents = tokenParser.finish();

        final Parser eofParser = TestParsers.parser(
                TestParsers.buffer(), ParseOptions.defaults().withMaxNesting(1));
        final NestingScope eofLive = eofParser.nest();
        final NestingScope eofOverflow = eofParser.nest();
        eofLive.close();
        final ParseEvents eofEvents = eofParser.finish();

        assertAll(
                () -> assertThat(tokenOverflow.overflowed()).isTrue(),
                () -> assertThat(tokenParser.lastPosition()).isEqualTo(1),
                () -> assertThat(tokenEvents.errors()).hasSize(1),
                () -> assertThat(eofOverflow.overflowed()).isTrue(),
                () -> assertThat(eofParser.lastPosition()).isZero(),
                () -> assertThat(eofEvents.errors().getFirst().atEndOfInput()).isFalse());
    }
}
