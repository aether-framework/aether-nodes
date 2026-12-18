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

package de.splatgames.aether.nodes.combinator;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.RecoveryScope;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.COMMA;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.IDENT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.LIST;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.LP;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.ROOT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.RP;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Differentially pins the list and delimiter lowering against public core-parser operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LoopLoweringDifferentialTest {

    /**
     * Recovery set containing the ordinary closer.
     */
    @NotNull
    private static final KindSet CLOSER = KindSet.of(kind(RP));

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"(a,b)", "()", "(a b)", "(a ! b)", "(a ] b)", "(a", "a)", "(a, b c)"})
    void matchesHandWrittenRecovery(@NotNull final String input) {
        final Syntax<String> identifier = Combinators.text(kind(IDENT));
        final Grammar<List<String>> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                identifier.separatedBy(Combinators.token(kind(COMMA))).node(kind(LIST)).between(
                        Combinators.token(kind(LP)), Combinators.token(kind(RP))));
        final TokenBuffer tokens = ExpressionFixture.tokens(input);

        final ParseResult<List<String>> actualValue = grammar.parse(tokens);
        final ParseResult<List<String>> expectedValue = Parsing.parse(tokens, parser -> parser,
                LoopLoweringDifferentialTest::parseList);
        final ParseResult<List<String>> actualTree = grammar.parseTree(tokens, kind(ROOT));
        final ParseResult<List<String>> expectedTree = Parsing.parse(tokens, ParseOptions.tree(),
                de.splatgames.aether.nodes.diagnostic.report.Diagnostics.create(), parser -> parser, parser -> {
                    final Marker root = parser.open();
                    final List<String> value = parseList(parser);
                    root.complete(kind(ROOT));
                    return value;
                });

        assertAll(input,
                () -> assertSameResult(actualValue, expectedValue, false),
                () -> assertSameResult(actualTree, expectedTree, true));
    }

    /**
     * Implements the analyzed separated-list and between state machines directly with core parser calls.
     *
     * @param parser the active parser
     * @return an immutable list, or {@code null} when a committed part was absent
     */
    @Nullable
    private static List<String> parseList(@NotNull final Parser parser) {
        boolean absent = false;
        try (NestingScope nesting = parser.nest()) {
            if (nesting.overflowed()) {
                return null;
            }
            if (parser.take(kind(LP)).isMissing()) {
                absent = true;
            }
            final Marker list = parser.open();
            final List<String> values = new ArrayList<>();
            boolean first = true;
            boolean afterSeparator = false;
            try (RecoveryScope ignored = parser.recoverAt(CLOSER)) {
                while (true) {
                    if (first || afterSeparator) {
                        if (at(parser, IDENT)) {
                            final int mark = parser.position();
                            final Token token = parser.take(kind(IDENT));
                            if (token.isMissing()) {
                                absent = true;
                            } else {
                                values.add(parser.tokens().text(token.index()));
                            }
                            if (!first) {
                                parser.requireAdvanced(mark);
                            }
                            first = false;
                            afterSeparator = false;
                        } else if (boundary(parser)) {
                            parser.at(kind(IDENT));
                            break;
                        } else {
                            parser.at(kind(IDENT));
                            parser.errorExpected();
                            if (!parser.recover("unexpected token in list")) {
                                break;
                            }
                        }
                    } else if (at(parser, COMMA)) {
                        final int mark = parser.position();
                        if (parser.take(kind(COMMA)).isMissing()) {
                            absent = true;
                        }
                        afterSeparator = true;
                        if (!at(parser, IDENT)) {
                            final Token token = parser.take(kind(IDENT));
                            if (token.isMissing()) {
                                absent = true;
                            }
                            parser.requireAdvanced(mark);
                            afterSeparator = false;
                        }
                    } else if (boundary(parser)) {
                        parser.at(kind(COMMA));
                        break;
                    } else if (at(parser, IDENT)) {
                        parser.at(kind(COMMA));
                        parser.errorExpected();
                        absent = true;
                        final int mark = parser.position();
                        final Token token = parser.take(kind(IDENT));
                        if (!token.isMissing()) {
                            values.add(parser.tokens().text(token.index()));
                        }
                        parser.requireAdvanced(mark);
                    } else {
                        parser.at(kind(COMMA));
                        parser.errorExpected();
                        if (!parser.recover("unexpected token in list")) {
                            break;
                        }
                    }
                }
                list.complete(kind(LIST));
                if (!at(parser, RP) && !parser.atEof() && !parser.atRecovery()) {
                    parser.at(kind(RP));
                    parser.errorExpected();
                    parser.skipToRecovery("unexpected tokens before closing delimiter");
                }
            }
            if (parser.take(kind(RP)).isMissing()) {
                absent = true;
            }
            return absent ? null : List.copyOf(values);
        }
    }

    /**
     * Tests the current kind without recording an expectation.
     *
     * @param parser the active parser
     * @param declaration the expected fixture declaration
     * @return {@code true} when the current kind matches
     */
    private static boolean at(@NotNull final Parser parser,
                              @NotNull final ExpressionFixture.EK declaration) {
        return parser.current().id() == kind(declaration).id();
    }

    /**
     * Tests the loop recovery boundaries without recording an expectation.
     *
     * @param parser the active parser
     * @return {@code true} at EOF, an active recovery token or a closing bracket
     */
    private static boolean boundary(@NotNull final Parser parser) {
        return parser.atEof() || parser.atRecovery()
                || parser.vocabulary().isCloseBracket(parser.current().id());
    }

    /**
     * Compares public value, status, diagnostics and optional event observations.
     *
     * @param actual the combinator result
     * @param expected the hand-written result
     * @param events whether event dumps must be compared
     */
    private static void assertSameResult(@NotNull final ParseResult<List<String>> actual,
                                         @NotNull final ParseResult<List<String>> expected,
                                         final boolean events) {
        assertAll(
                () -> assertThat(actual.value()).isEqualTo(expected.value()),
                () -> assertThat(actual.status()).isEqualTo(expected.status()),
                () -> assertThat(actual.diagnostics()).isEqualTo(expected.diagnostics()),
                () -> {
                    if (events) {
                        assertThat(Objects.requireNonNull(actual.events()).dump())
                                .isEqualTo(Objects.requireNonNull(expected.events()).dump());
                    }
                });
    }
}
