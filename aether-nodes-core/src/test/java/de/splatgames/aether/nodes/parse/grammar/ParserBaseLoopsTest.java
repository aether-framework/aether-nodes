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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.parse.GrammarException;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.RecoveryScope;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies progress, recovery and boundary contracts of the {@link ParserBase} loop helpers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserBaseLoopsTest {

    @Test
    @DisplayName("separated parses empty, ordinary and trailing-separator lists into unmodifiable values")
    void parsesOrdinarySeparatedLists() {
        final ParseResult<List<String>> ordinary = separated("a,b,c)");
        final ParseResult<List<String>> empty = separated(")");
        final ParseResult<List<String>> trailing = separated("a,)");

        assertAll(
                () -> assertThat(ordinary.value()).containsExactly("a", "b", "c"),
                () -> assertThat(ordinary.diagnostics()).isEmpty(),
                () -> assertThat(empty.value()).isEmpty(),
                () -> assertThat(empty.diagnostics()).isEmpty(),
                () -> assertThat(trailing.value()).containsExactly("a"),
                () -> assertThat(trailing.diagnostics()).isEmpty(),
                () -> assertThatThrownBy(() -> ordinary.value().add("d"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("separated omits a null element result and moves every later element up one index")
    void omitsNullElementResults() {
        final ParseResult<List<String>> result = GrammarParsers.result(
                GrammarParsers.tokens("a,b,c)"), ParseOptions.forTests(), grammar -> {
                    final List<String> values = grammar.exposedSeparated(
                            GrammarKind.COMMA, GrammarKind.R_PAREN,
                            grammar.exposedSet(GrammarKind.IDENT),
                            () -> {
                                final String text = grammar.exposedTakeText(GrammarKind.IDENT);
                                return "b".equals(text) ? null : text;
                            });
                    grammar.exposedExpect(GrammarKind.R_PAREN);
                    return values;
                });

        assertAll(
                () -> assertThat(result.value()).containsExactly("a", "c"),
                () -> assertThat(result.value().get(1)).isEqualTo("c"),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("separated recovers repeated and leading separators and retains later elements")
    void recoversStraySeparators() {
        final ParseResult<List<String>> repeated = separated("x,,z)");
        final ParseResult<List<String>> leading = separated(",z)");

        assertAll(
                () -> assertThat(repeated.value()).containsExactly("x", "z"),
                () -> assertThat(repeated.diagnostics()).extracting(Diagnostic::code)
                        .containsExactly(ParseCodes.UNEXPECTED_TOKEN),
                () -> assertThat(repeated.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("unexpected token in list"),
                () -> assertThat(leading.value()).containsExactly("z"),
                () -> assertThat(leading.diagnostics()).extracting(Diagnostic::code)
                        .containsExactly(ParseCodes.UNEXPECTED_TOKEN));
    }

    @Test
    @DisplayName("separated reports one missing separator and continues with the next element")
    void continuesAfterMissingSeparator() {
        final ParseResult<List<String>> result = separated("x y)");

        assertAll(
                () -> assertThat(result.value()).containsExactly("x", "y"),
                () -> assertThat(result.diagnostics()).singleElement()
                        .satisfies(diagnostic -> assertAll(
                                () -> assertThat(diagnostic.code()).isEqualTo(ParseCodes.EXPECTED_TOKEN),
                                () -> assertThat(diagnostic.message().toPlainString())
                                        .isEqualTo("expected `)` or `,`, found `y`"))));
    }

    @Test
    @DisplayName("separated records close before separator in the exact truncated-input message")
    void reportsTruncatedListInStableOrder() {
        final ParseResult<List<String>> result = separated("a,b");

        assertAll(
                () -> assertThat(result.value()).containsExactly("a", "b"),
                () -> assertThat(result.diagnostics()).singleElement()
                        .satisfies(diagnostic -> assertThat(diagnostic.message().toPlainString())
                                .isEqualTo("expected `)` or `,`, found end of input")),
                () -> assertThat(result.suppressedDiagnostics()).hasSize(1));
    }

    @Test
    @DisplayName("separated drops null values after the element still consumes input")
    void dropsNullElementValues() {
        final ParseResult<List<String>> result = GrammarParsers.result(
                GrammarParsers.tokens("x,y)"), ParseOptions.forTests(), grammar -> {
                    final List<String> values = grammar.exposedSeparated(
                            GrammarKind.COMMA, GrammarKind.R_PAREN,
                            grammar.exposedSet(GrammarKind.IDENT), () -> {
                                grammar.exposedTakeText(GrammarKind.IDENT);
                                return null;
                            });
                    grammar.exposedExpect(GrammarKind.R_PAREN);
                    return values;
                });

        assertAll(
                () -> assertThat(result.value()).isEmpty(),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("separated rejects a matching element callback that makes no progress")
    void rejectsNoProgressElement() {
        final var tokens = GrammarParsers.tokens("x)");

        assertThatThrownBy(() -> GrammarParsers.result(tokens, ParseOptions.forTests(), grammar ->
                grammar.exposedSeparated(GrammarKind.COMMA, GrammarKind.R_PAREN,
                        grammar.exposedSet(GrammarKind.IDENT), () -> "x")))
                .isInstanceOf(GrammarException.class)
                .extracting(failure -> ((GrammarException) failure).code())
                .isEqualTo(ParseCodes.NO_PROGRESS);
    }

    @Test
    @DisplayName("separated closes its element recovery scope when the supplier throws")
    void closesRecoveryScopeAfterElementFailure() {
        final Parser parser = GrammarParsers.parser(GrammarParsers.tokens("x)"), ParseOptions.forTests());
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);
        final RuntimeException failure = new RuntimeException("element failed");

        assertThatThrownBy(() -> grammar.exposedSeparated(
                GrammarKind.COMMA, GrammarKind.R_PAREN, grammar.exposedSet(GrammarKind.IDENT), () -> {
                    throw failure;
                })).isSameAs(failure);
        assertThat(parser.finish()).isNotNull();
    }

    @Test
    @DisplayName("separated leaves an ancestor recovery boundary unconsumed")
    void stopsAtAncestorRecoveryBoundary() {
        final Parser parser = GrammarParsers.parser(GrammarParsers.tokens(";"),
                ParseOptions.forTests().withPartialInput(true));
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);
        final List<String> values;
        try (final RecoveryScope _ = grammar.exposedRecoverAt(grammar.exposedSet(GrammarKind.SEMI))) {
            values = grammar.exposedSeparated(GrammarKind.COMMA, GrammarKind.R_PAREN,
                    grammar.exposedSet(GrammarKind.IDENT), () -> grammar.exposedTakeText(GrammarKind.IDENT));
        }

        assertAll(
                () -> assertThat(values).isEmpty(),
                () -> assertThat(parser.position()).isZero());
    }

    @Test
    @DisplayName("separated reports and stops at an unexpected closer without consuming it")
    void separatedStopsAtUnexpectedCloser() {
        final ParseResult<List<String>> result = GrammarParsers.result(
                GrammarParsers.tokens("a,]b)"), ParseOptions.forTests().withPartialInput(true), grammar ->
                        grammar.exposedSeparated(
                                GrammarKind.COMMA, GrammarKind.R_PAREN,
                                grammar.exposedSet(GrammarKind.IDENT),
                                () -> grammar.exposedTakeText(GrammarKind.IDENT)));

        assertAll(
                () -> assertThat(result.value()).containsExactly("a"),
                () -> assertThat(result.endPosition()).isEqualTo(2),
                () -> assertThat(result.diagnostics()).singleElement().satisfies(diagnostic -> assertAll(
                        () -> assertThat(diagnostic.code()).isEqualTo(ParseCodes.EXPECTED_TOKEN),
                        () -> assertThat(diagnostic.message().toPlainString())
                                .isEqualTo("expected `)` or identifier, found `]`"))));
    }

    @Test
    @DisplayName("separated rejects a FIRST set from another registry before consuming")
    void rejectsForeignElementFirstSet() {
        final Parser parser = GrammarParsers.parser(GrammarParsers.tokens("x)"), ParseOptions.forTests());
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);
        final KindSet foreign = KindSet.of(
                GrammarParsers.ForeignKind.KINDS.kind(GrammarParsers.ForeignKind.TOKEN));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> grammar.exposedSeparated(
                        GrammarKind.COMMA, GrammarKind.R_PAREN, foreign,
                        () -> grammar.exposedTakeText(GrammarKind.IDENT)))
                .withMessage("kind set belongs to a foreign registry");
        assertThat(parser.position()).isZero();
    }

    @Test
    @DisplayName("separated lets the closer win when separator and closer are identical")
    void closerWinsOverEqualSeparator() {
        final Parser parser = GrammarParsers.parser(GrammarParsers.tokens(","), ParseOptions.forTests());
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);

        final List<String> values = grammar.exposedSeparated(
                GrammarKind.COMMA, GrammarKind.COMMA, grammar.exposedSet(GrammarKind.IDENT),
                () -> grammar.exposedTakeText(GrammarKind.IDENT));

        assertAll(
                () -> assertThat(values).isEmpty(),
                () -> assertThat(parser.position()).isZero());
    }

    @Test
    @DisplayName("separated remains bounded when an element callback consumes the closer")
    void remainsBoundedWhenElementConsumesCloser() {
        final ParseResult<List<String>> result = GrammarParsers.result(
                GrammarParsers.tokens("x)"), ParseOptions.forTests(), grammar ->
                        grammar.exposedSeparated(
                                GrammarKind.COMMA, GrammarKind.R_PAREN,
                                grammar.exposedSet(GrammarKind.IDENT), () -> {
                                    final String value = grammar.exposedTakeText(GrammarKind.IDENT);
                                    grammar.exposedExpect(GrammarKind.R_PAREN);
                                    return value;
                                }));

        assertAll(
                () -> assertThat(result.value()).containsExactly("x"),
                () -> assertThat(result.endPosition()).isEqualTo(2));
    }

    @Test
    @DisplayName("repeatUntil with an empty terminator set consumes elements through EOF")
    void repeatsUntilEofForEmptyTerminatorSet() {
        final ParseResult<List<String>> result = GrammarParsers.result(
                GrammarParsers.tokens("a b c"), ParseOptions.forTests(), grammar -> {
                    final List<String> values = new ArrayList<>();
                    grammar.exposedRepeatUntil(
                            KindSet.empty(GrammarKind.KINDS.registry()),
                            grammar.exposedSet(GrammarKind.IDENT),
                            () -> values.add(grammar.exposedTakeText(GrammarKind.IDENT)),
                            "unexpected token");
                    return List.copyOf(values);
                });

        assertAll(
                () -> assertThat(result.value()).containsExactly("a", "b", "c"),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("repeatUntil wraps unexpected tokens and continues to a terminator")
    void recoversUnexpectedTokensWhileRepeating() {
        final ParseResult<List<String>> result = GrammarParsers.result(
                GrammarParsers.tokens(",x;"), ParseOptions.forTests(), grammar -> {
                    final List<String> values = new ArrayList<>();
                    grammar.exposedRepeatUntil(
                            grammar.exposedSet(GrammarKind.SEMI),
                            grammar.exposedSet(GrammarKind.IDENT),
                            () -> values.add(grammar.exposedTakeText(GrammarKind.IDENT)),
                            "unexpected declaration token");
                    grammar.exposedExpect(GrammarKind.SEMI);
                    return List.copyOf(values);
                });

        assertAll(
                () -> assertThat(result.value()).containsExactly("x"),
                () -> assertThat(result.diagnostics()).singleElement()
                        .satisfies(diagnostic -> assertThat(diagnostic.message().toPlainString())
                                .isEqualTo("unexpected declaration token")));
    }

    @Test
    @DisplayName("repeatUntil reports and stops at an unexpected closer without consuming it")
    void repeatUntilStopsAtUnexpectedCloser() {
        final ParseResult<List<String>> result = GrammarParsers.result(
                GrammarParsers.tokens("a ) b"), ParseOptions.forTests().withPartialInput(true), grammar -> {
                    final List<String> values = new ArrayList<>();
                    grammar.exposedRepeatUntil(
                            grammar.exposedSet(GrammarKind.SEMI),
                            grammar.exposedSet(GrammarKind.IDENT),
                            () -> values.add(grammar.exposedTakeText(GrammarKind.IDENT)),
                            "unexpected declaration token");
                    return List.copyOf(values);
                });

        assertAll(
                () -> assertThat(result.value()).containsExactly("a"),
                () -> assertThat(result.endPosition()).isEqualTo(1),
                () -> assertThat(result.diagnostics()).extracting(Diagnostic::code)
                        .containsExactly(ParseCodes.EXPECTED_TOKEN));
    }

    @Test
    @DisplayName("repeatUntil stops without consuming an ancestor recovery boundary")
    void repeatStopsAtAncestorBoundary() {
        final Parser parser = GrammarParsers.parser(GrammarParsers.tokens(";"),
                ParseOptions.forTests().withPartialInput(true));
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);
        try (final RecoveryScope _ = grammar.exposedRecoverAt(grammar.exposedSet(GrammarKind.SEMI))) {
            grammar.exposedRepeatUntil(
                    grammar.exposedSet(GrammarKind.R_PAREN), grammar.exposedSet(GrammarKind.IDENT),
                    grammar::exposedBump, "unexpected token");
        }

        assertThat(parser.position()).isZero();
    }

    @Test
    @DisplayName("repeatUntil rejects foreign terminator and FIRST sets before consuming")
    void rejectsForeignRepeatSetsBeforeConsuming() {
        final KindSet foreign = KindSet.of(
                GrammarParsers.ForeignKind.KINDS.kind(GrammarParsers.ForeignKind.TOKEN));
        final Parser terminatorParser = GrammarParsers.parser(GrammarParsers.tokens("x"), ParseOptions.forTests());
        final GrammarParsers.TestGrammar terminatorGrammar = new GrammarParsers.TestGrammar(
                terminatorParser, GrammarKind.KINDS);
        final Parser firstParser = GrammarParsers.parser(GrammarParsers.tokens("x"), ParseOptions.forTests());
        final GrammarParsers.TestGrammar firstGrammar = new GrammarParsers.TestGrammar(firstParser, GrammarKind.KINDS);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> terminatorGrammar.exposedRepeatUntil(
                                foreign, terminatorGrammar.exposedSet(GrammarKind.IDENT), () -> { }, "unexpected"))
                        .withMessage("kind set belongs to a foreign registry"),
                () -> assertThat(terminatorParser.position()).isZero(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> firstGrammar.exposedRepeatUntil(
                                firstGrammar.exposedSet(GrammarKind.R_PAREN), foreign, () -> { }, "unexpected"))
                        .withMessage("kind set belongs to a foreign registry"),
                () -> assertThat(firstParser.position()).isZero());
    }

    @Test
    @DisplayName("only the first repeated nesting overflow is visible")
    void suppressesLaterNestingOverflowDiagnostics() {
        final ParseResult<List<Boolean>> result = GrammarParsers.result(
                GrammarParsers.tokens("(x)(y)"), ParseOptions.forTests().withMaxNesting(1), grammar -> {
                    try (final NestingScope _ = grammar.exposedNest()) {
                        return List.of(
                                grammar.exposedDelimited(
                                        GrammarKind.L_PAREN, GrammarKind.R_PAREN,
                                        grammar.exposedSet(GrammarKind.IDENT), grammar::exposedBump,
                                        "unexpected group token"),
                                grammar.exposedDelimited(
                                        GrammarKind.L_PAREN, GrammarKind.R_PAREN,
                                        grammar.exposedSet(GrammarKind.IDENT), grammar::exposedBump,
                                        "unexpected group token"));
                    }
                });

        assertAll(
                () -> assertThat(result.value()).containsExactly(false, false),
                () -> assertThat(result.diagnostics()).extracting(Diagnostic::code)
                        .containsExactly(ParseCodes.NESTING_TOO_DEEP),
                () -> assertThat(result.suppressedDiagnostics()).extracting(Diagnostic::code)
                        .containsExactly(ParseCodes.NESTING_TOO_DEEP));
    }

    @Test
    @DisplayName("repeatUntil rejects a matching callback that makes no progress")
    void repeatRejectsNoProgressElement() {
        final var tokens = GrammarParsers.tokens("x");

        assertThatThrownBy(() -> GrammarParsers.result(tokens, ParseOptions.forTests(), grammar -> {
            grammar.exposedRepeatUntil(
                    KindSet.empty(GrammarKind.KINDS.registry()), grammar.exposedSet(GrammarKind.IDENT),
                    () -> { }, "unexpected token");
            return "unreachable";
        })).isInstanceOf(GrammarException.class)
                .extracting(failure -> ((GrammarException) failure).code())
                .isEqualTo(ParseCodes.NO_PROGRESS);
    }

    @Test
    @DisplayName("delimited consumes a complete group and returns true")
    void parsesDelimitedGroup() {
        final ParseResult<Boolean> result = GrammarParsers.result(
                GrammarParsers.tokens("(x)"), ParseOptions.forTests(), grammar ->
                        grammar.exposedDelimited(
                                GrammarKind.L_PAREN, GrammarKind.R_PAREN,
                                grammar.exposedSet(GrammarKind.IDENT),
                                () -> grammar.exposedTakeText(GrammarKind.IDENT),
                                "unexpected group token"));

        assertAll(
                () -> assertThat(result.value()).isTrue(),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.endPosition()).isEqualTo(3));
    }

    @Test
    @DisplayName("delimited returns true and reports AN0200 when the closer is missing")
    void reportsMissingDelimitedCloser() {
        final ParseResult<Boolean> result = GrammarParsers.result(
                GrammarParsers.tokens("(x"), ParseOptions.forTests(), grammar ->
                        grammar.exposedDelimited(
                                GrammarKind.L_PAREN, GrammarKind.R_PAREN,
                                grammar.exposedSet(GrammarKind.IDENT),
                                () -> grammar.exposedTakeText(GrammarKind.IDENT),
                                "unexpected group token"));

        assertAll(
                () -> assertThat(result.value()).isTrue(),
                () -> assertThat(result.diagnostics()).extracting(Diagnostic::code)
                        .containsExactly(ParseCodes.EXPECTED_TOKEN));
    }

    @Test
    @DisplayName("delimited enters nesting before the opener and returns false after overflow skips the group")
    void handlesNestingOverflowBeforeConsumingOpener() {
        final Parser parser = GrammarParsers.parser(GrammarParsers.tokens("(x)"),
                ParseOptions.forTests().withMaxNesting(1));
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);
        final boolean entered;
        try (final NestingScope _ = grammar.exposedNest()) {
            entered = grammar.exposedDelimited(
                    GrammarKind.L_PAREN, GrammarKind.R_PAREN,
                    grammar.exposedSet(GrammarKind.IDENT), grammar::exposedBump,
                    "unexpected group token");
        }
        final var events = parser.finish();

        assertAll(
                () -> assertThat(entered).isFalse(),
                () -> assertThat(parser.toString()).contains("position=3/3"),
                () -> assertThat(events.errors()).extracting(error -> error.diagnostic().code())
                        .containsExactly(ParseCodes.NESTING_TOO_DEEP));
    }

    @Test
    @DisplayName("delimited closes its nesting scope when an element throws")
    void closesNestingScopeAfterElementFailure() {
        final Parser parser = GrammarParsers.parser(GrammarParsers.tokens("(x)"), ParseOptions.forTests());
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);
        final RuntimeException failure = new RuntimeException("element failed");

        assertThatThrownBy(() -> grammar.exposedDelimited(
                GrammarKind.L_PAREN, GrammarKind.R_PAREN,
                grammar.exposedSet(GrammarKind.IDENT), () -> {
                    throw failure;
                }, "unexpected group token")).isSameAs(failure);
        try (final NestingScope scope = grammar.exposedNest()) {
            assertThat(scope.overflowed()).isFalse();
        }
    }

    @Test
    @DisplayName("loop helpers reject null callbacks, sets, declarations and messages")
    void rejectsNullLoopArguments() {
        final GrammarParsers.TestGrammar grammar = GrammarParsers.grammar(GrammarParsers.tokens("x)"));
        final KindSet first = grammar.exposedSet(GrammarKind.IDENT);
        final AtomicBoolean ran = new AtomicBoolean();

        assertAll(
                () -> assertThatThrownBy(() -> grammar.exposedSeparated(
                        null, GrammarKind.R_PAREN, first, () -> "x"))
                        .isInstanceOf(NullPointerException.class).hasMessage("separator"),
                () -> assertThatThrownBy(() -> grammar.exposedSeparated(
                        GrammarKind.COMMA, null, first, () -> "x"))
                        .isInstanceOf(NullPointerException.class).hasMessage("close"),
                () -> assertThatThrownBy(() -> grammar.exposedSeparated(
                        GrammarKind.COMMA, GrammarKind.R_PAREN, null, () -> "x"))
                        .isInstanceOf(NullPointerException.class).hasMessage("elementFirst"),
                () -> assertThatThrownBy(() -> grammar.exposedSeparated(
                        GrammarKind.COMMA, GrammarKind.R_PAREN, first, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("element"),
                () -> assertThatThrownBy(() -> grammar.exposedRepeatUntil(null, first,
                        () -> ran.set(true), "bad"))
                        .isInstanceOf(NullPointerException.class).hasMessage("terminators"),
                () -> assertThatThrownBy(() -> grammar.exposedRepeatUntil(first, null,
                        () -> ran.set(true), "bad"))
                        .isInstanceOf(NullPointerException.class).hasMessage("elementFirst"),
                () -> assertThatThrownBy(() -> grammar.exposedRepeatUntil(first, first, null, "bad"))
                        .isInstanceOf(NullPointerException.class).hasMessage("element"),
                () -> assertThatThrownBy(() -> grammar.exposedRepeatUntil(first, first,
                        () -> ran.set(true), null))
                        .isInstanceOf(NullPointerException.class).hasMessage("unexpectedMessage"),
                () -> assertThatThrownBy(() -> grammar.exposedDelimited(
                        null, GrammarKind.R_PAREN, first, () -> ran.set(true), "bad"))
                        .isInstanceOf(NullPointerException.class).hasMessage("open"),
                () -> assertThatThrownBy(() -> grammar.exposedDelimited(
                        GrammarKind.L_PAREN, null, first, () -> ran.set(true), "bad"))
                        .isInstanceOf(NullPointerException.class).hasMessage("close"),
                () -> assertThatThrownBy(() -> grammar.exposedDelimited(
                        GrammarKind.L_PAREN, GrammarKind.R_PAREN, null, () -> ran.set(true), "bad"))
                        .isInstanceOf(NullPointerException.class).hasMessage("elementFirst"),
                () -> assertThatThrownBy(() -> grammar.exposedDelimited(
                        GrammarKind.L_PAREN, GrammarKind.R_PAREN, first, null, "bad"))
                        .isInstanceOf(NullPointerException.class).hasMessage("element"),
                () -> assertThatThrownBy(() -> grammar.exposedDelimited(
                        GrammarKind.L_PAREN, GrammarKind.R_PAREN, first, () -> ran.set(true), null))
                        .isInstanceOf(NullPointerException.class).hasMessage("unexpectedMessage"),
                () -> assertThat(ran).isFalse());
    }

    /**
     * Parses one list body and consumes its expected closer afterward.
     *
     * @param text source beginning at the first element and ending with an optional closer
     * @return the immutable parse result
     */
    @NotNull
    private static ParseResult<List<String>> separated(@NotNull final String text) {
        return GrammarParsers.result(GrammarParsers.tokens(text), ParseOptions.forTests(), grammar -> {
            final List<String> values = grammar.exposedSeparated(
                    GrammarKind.COMMA, GrammarKind.R_PAREN,
                    grammar.exposedSet(GrammarKind.IDENT),
                    () -> grammar.exposedTakeText(GrammarKind.IDENT));
            grammar.exposedExpect(GrammarKind.R_PAREN);
            return values;
        });
    }
}
