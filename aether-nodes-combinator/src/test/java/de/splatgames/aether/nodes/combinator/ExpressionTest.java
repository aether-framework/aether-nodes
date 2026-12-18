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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import de.splatgames.aether.nodes.parse.grammar.PrattValues;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.BINARY;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.COLON;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.COMMA;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.DOT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.IDENT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.LITERAL;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.LP;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.LT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.MINUS;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.NUMBER;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.PLUS;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.PREFIX;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.QUESTION;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.ROOT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.RP;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.SEMI;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies expression values, event trees, malformed-input handling and callback boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpressionTest {

    @Test
    @DisplayName("calculator expressions honor every configured precedence and associativity role")
    void evaluatesCalculatorExpressions() {
        final Grammar<Long> grammar = ExpressionFixture.calculator();

        assertAll(
                () -> assertValue(grammar, "1 + 2 * 3", 7L),
                () -> assertValue(grammar, "(1 + 2) * 3", 9L),
                () -> assertValue(grammar, "2 ^ 3 ^ 2", 512L),
                () -> assertValue(grammar, "-2 + 5", 3L),
                () -> assertValue(grammar, "3!", 6L),
                () -> assertValue(grammar, "1 ? 2 : 3", 2L),
                () -> assertValue(grammar, "0 ? 2 : 3", 3L),
                () -> assertValue(grammar, "- - 4", 4L),
                () -> assertValue(grammar, "!0", 1L));
    }

    @Test
    @DisplayName("missing expression starts and operands report the table operand description and stay absent")
    void reportsMissingExpressions() {
        final Grammar<Long> grammar = ExpressionFixture.calculator();
        final ParseResult<Long> missingStart = grammar.parse(ExpressionFixture.tokens(")"));
        final ParseResult<Long> missingRight = grammar.parse(ExpressionFixture.tokens("1 +"));
        final OperatorTable labelled = OperatorTable.builder(ExpressionFixture.EK.KINDS)
                .infixLeft(1, BINARY, PLUS)
                .operandLabel("operand")
                .build();
        final Grammar<Long> labelledGrammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.expression(labelled, number(), new ExpressionFixture.LongValues()));

        assertAll(
                () -> assertThat(missingStart.value()).isNull(),
                () -> assertThat(messages(missingStart)).containsExactly("expected expression, found `)`"),
                () -> assertThat(missingRight.value()).isNull(),
                () -> assertThat(missingRight.status()).isEqualTo(InputStatus.INCOMPLETE),
                () -> assertThat(messages(missingRight))
                        .containsExactly("expected expression, found end of input"),
                () -> assertThat(messages(labelledGrammar.parse(ExpressionFixture.tokens(")"))))
                        .containsExactly("expected operand, found `)`"));
    }

    @Test
    @DisplayName("callbacks never observe a missing operand")
    void shieldsCallbacksFromMissingOperands() {
        final AtomicInteger infixCalls = new AtomicInteger();
        final AtomicInteger prefixCalls = new AtomicInteger();
        final PrattValues<Long> values = countingValues(infixCalls, prefixCalls);
        final OperatorTable table = OperatorTable.builder(ExpressionFixture.EK.KINDS)
                .infixLeft(1, BINARY, PLUS)
                .prefix(2, PREFIX, MINUS)
                .build();
        final Grammar<Long> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.expression(table, number(), values));

        final ParseResult<Long> infix = grammar.parse(ExpressionFixture.tokens("1 +"));
        final ParseResult<Long> prefix = grammar.parse(ExpressionFixture.tokens("- )"));

        assertAll(
                () -> assertThat(infix.value()).isNull(),
                () -> assertThat(prefix.value()).isNull(),
                () -> assertThat(infixCalls).hasValue(0),
                () -> assertThat(prefixCalls).hasValue(0));
    }

    @Test
    @DisplayName("present null operands reach callbacks and a null callback result remains present")
    void preservesPresentNull() {
        final List<Long> operands = new ArrayList<>();
        final Syntax<Long> nullNumber = Combinators.text(kind(NUMBER)).map(text -> (Long) null);
        final PrattValues<Long> values = (operator, left, right) -> {
            operands.add(left);
            operands.add(right);
            return null;
        };
        final OperatorTable table = OperatorTable.builder(ExpressionFixture.EK.KINDS)
                .infixLeft(1, BINARY, PLUS)
                .build();
        final Grammar<Long> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.expression(table, nullNumber, values));

        final ParseResult<Long> result = grammar.parse(ExpressionFixture.tokens("1 + 2"));

        assertAll(
                () -> assertThat(result.status()).isEqualTo(InputStatus.COMPLETE),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(operands).containsExactly(null, null));
    }

    @Test
    @DisplayName("event parsing records operator nodes around bare and marked atoms")
    void recordsExpressionTrees() {
        final Grammar<Long> bare = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.expression(ExpressionFixture.TABLE, number(), new ExpressionFixture.LongValues()));
        final Grammar<Long> marked = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.expression(ExpressionFixture.TABLE,
                        number().node(kind(LITERAL)), new ExpressionFixture.LongValues()));

        final String bareDump = Objects.requireNonNull(
                bare.parseTree(ExpressionFixture.tokens("1 + 2 * 3"), kind(ROOT)).events()).dump();
        final String markedDump = Objects.requireNonNull(
                marked.parseTree(ExpressionFixture.tokens("1 + 2 * 3"), kind(ROOT)).events()).dump();

        assertAll(
                () -> assertThat(bareDump).isEqualTo("""
                        ROOT@0..9
                          BINARY@0..9
                            NUMBER@0..1 "1"
                            PLUS@2..3 "+"
                            BINARY@4..9
                              NUMBER@4..5 "2"
                              STAR@6..7 "*"
                              NUMBER@8..9 "3"
                          EOF@9..9 ""
                        """),
                () -> assertThat(markedDump).isEqualTo("""
                        ROOT@0..9
                          BINARY@0..9
                            LITERAL@0..1
                              NUMBER@0..1 "1"
                            PLUS@2..3 "+"
                            BINARY@4..9
                              LITERAL@4..5
                                NUMBER@4..5 "2"
                              STAR@6..7 "*"
                              LITERAL@8..9
                                NUMBER@8..9 "3"
                          EOF@9..9 ""
                        """));
    }

    @Test
    @DisplayName("non-associative chains report once and still reduce left to right")
    void reportsNonAssociativeChainOnce() {
        final AtomicInteger calls = new AtomicInteger();
        final OperatorTable table = OperatorTable.builder(ExpressionFixture.EK.KINDS)
                .infixNonAssociative(1, BINARY, LT)
                .build();
        final PrattValues<Long> values = (operator, left, right) -> {
            calls.incrementAndGet();
            return (left == null ? 0L : left) + (right == null ? 0L : right);
        };
        final Grammar<Long> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.expression(table, number(), values));

        final ParseResult<Long> result = grammar.parse(ExpressionFixture.tokens("1 < 2 < 3"));

        assertAll(
                () -> assertThat(result.value()).isEqualTo(6L),
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID),
                () -> assertThat(messages(result)).containsExactly("operator `<` cannot be chained"),
                () -> assertThat(calls).hasValue(2));
    }

    @Test
    @DisplayName("an undeclared prefix value role propagates its IllegalStateException unchanged")
    void propagatesMissingRoleCallback() {
        final OperatorTable table = OperatorTable.builder(ExpressionFixture.EK.KINDS)
                .infixLeft(1, BINARY, PLUS)
                .prefix(2, PREFIX, MINUS)
                .build();
        final Grammar<Long> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.expression(table, number(), (operator, left, right) -> 0L));

        assertAll(
                () -> assertValue(grammar, "1 + 2", 0L),
                () -> assertThatThrownBy(() -> grammar.parse(ExpressionFixture.tokens("-1")))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("no prefix operator"),
                () -> assertThatThrownBy(() -> grammar.parse(ExpressionFixture.tokens("-1"),
                                ParseOptions.forTests(), Diagnostics.create()))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("no prefix operator"));
    }

    @Test
    @DisplayName("loops at the end of qualified-name atoms stop before following operators")
    void stopsQualifiedNameAtomsAtOperators() {
        final Syntax<String> qualified = Combinators.text(kind(IDENT)).then(
                Combinators.token(kind(DOT)).then(Combinators.text(kind(IDENT))).many(),
                (head, tail) -> head + tail.stream().map(name -> "." + name).reduce("", String::concat));
        final OperatorTable table = OperatorTable.builder(ExpressionFixture.EK.KINDS)
                .ternary(1, ExpressionFixture.EK.TERNARY, QUESTION, COLON)
                .infixLeft(2, BINARY, PLUS)
                .build();
        final PrattValues<String> values = new StringValues();
        final Grammar<String> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.expression(table, qualified, values));

        assertAll(
                () -> assertStringValue(grammar, "a.b + c", "(a.b + c)"),
                () -> assertStringValue(grammar, "c ? a.b : d", "c?a.b:d"));
    }

    @Test
    @DisplayName("parseWith consumes exactly one expression and leaves following input to its caller")
    void parsesWithExistingParser() {
        final Grammar<Long> grammar = ExpressionFixture.calculator();

        final ParseResult<Long> result = Parsing.parse(ExpressionFixture.tokens("1 + 2"), parser -> parser,
                grammar::parseWith);

        assertAll(
                () -> assertThat(result.value()).isEqualTo(3L),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("failed speculative expression candidates rewind operator nodes and recovery scopes")
    void rewindsExpressionCandidateUnderSpeculation() {
        final Syntax<Long> expression = Combinators.expression(
                ExpressionFixture.TABLE, number(), new ExpressionFixture.LongValues());
        final Grammar<Long> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.attemptAnyOf(
                        expression.followedBy(Combinators.token(kind(SEMI))),
                        expression.followedBy(Combinators.token(kind(COMMA)))));

        final ParseResult<Long> result = grammar.parseTree(
                ExpressionFixture.tokens("1+2,"), kind(ROOT));

        assertAll(
                () -> assertThat(result.value()).isEqualTo(3L),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(Objects.requireNonNull(result.events()).dump()).isEqualTo("""
                        ROOT@0..4
                          BINARY@0..3
                            NUMBER@0..1 "1"
                            PLUS@1..2 "+"
                            NUMBER@2..3 "2"
                          COMMA@3..4 ","
                          EOF@4..4 ""
                        """));
    }

    @Test
    @DisplayName("user exceptions from atoms and reductions propagate as the same instance in both modes")
    void propagatesUserExceptions() {
        final RuntimeException atomFailure = new RuntimeException("atom");
        final RuntimeException valueFailure = new RuntimeException("value");
        final Grammar<Long> atomGrammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.expression(ExpressionFixture.TABLE,
                        number().map(value -> {
                            throw atomFailure;
                        }), new ExpressionFixture.LongValues()));
        final Grammar<Long> valueGrammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.expression(ExpressionFixture.TABLE, number(),
                        (operator, left, right) -> {
                            throw valueFailure;
                        }));

        assertAll(
                () -> assertThatThrownBy(() -> atomGrammar.parse(ExpressionFixture.tokens("1")))
                        .isSameAs(atomFailure),
                () -> assertThatThrownBy(() -> atomGrammar.parseTree(
                                ExpressionFixture.tokens("1"), kind(ROOT)))
                        .isSameAs(atomFailure),
                () -> assertThatThrownBy(() -> valueGrammar.parse(ExpressionFixture.tokens("1+2")))
                        .isSameAs(valueFailure),
                () -> assertThatThrownBy(() -> valueGrammar.parseTree(
                                ExpressionFixture.tokens("1+2"), kind(ROOT)))
                        .isSameAs(valueFailure));
    }

    @Test
    @DisplayName("user exceptions propagate unchanged while an atom owns a recovery scope")
    void propagatesUserExceptionsFromRecoveryConsultingAtoms() {
        final RuntimeException failure = new RuntimeException("recovery atom");
        final Syntax<Long> atom = Combinators.text(kind(IDENT)).many()
                .<Long>map(values -> {
                    throw failure;
                })
                .followedBy(Combinators.token(kind(SEMI)));
        final Grammar<Long> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.expression(ExpressionFixture.TABLE, atom, new ExpressionFixture.LongValues()));

        assertAll(
                () -> assertThatThrownBy(() -> grammar.parse(ExpressionFixture.tokens("a ;")))
                        .isSameAs(failure),
                () -> assertThatThrownBy(() -> grammar.parseTree(
                                ExpressionFixture.tokens("a ;"), kind(ROOT)))
                        .isSameAs(failure));
    }

    @Test
    @DisplayName("enclosing expression operators remain recovery boundaries within a delimited operand")
    void preservesEnclosingOperatorBoundaryInDelimitedOperandRecovery() {
        final SyntaxRef<String> expression = Combinators.ref("expression");
        final Syntax<String> identifier = Combinators.text(kind(IDENT));
        final Syntax<String> group = identifier.separatedBy(Combinators.token(kind(COMMA)))
                .between(Combinators.token(kind(LP)), Combinators.token(kind(RP)))
                .map(List::toString);
        expression.set(Combinators.expression(ExpressionFixture.TABLE,
                Combinators.anyOf(identifier, group), new StringValues()));
        final Grammar<String> grammar = Grammar.of(ExpressionFixture.vocabulary(), expression);

        final ParseResult<String> result = grammar.parse(ExpressionFixture.tokens("(a ! b + c) + d"));

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(messages(result)).containsExactly("expected `,` or `)`, found `!`"));
    }

    @Test
    @DisplayName("pre-cancelled expression parsing propagates cancellation")
    void propagatesCancellation() {
        try (CancellationSource cancellation = CancellationSource.create()) {
            cancellation.cancel();
            final Grammar<Long> grammar = ExpressionFixture.calculator();

            assertThatThrownBy(() -> grammar.parse(ExpressionFixture.tokens("1+2"),
                    ParseOptions.defaults().withCancellation(cancellation.token()), Diagnostics.create()))
                    .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class);
        }
    }

    /**
     * Builds the ordinary number atom used by expression tests.
     *
     * @return a new consuming number syntax
     */
    @NotNull
    private static Syntax<Long> number() {
        return Combinators.text(kind(NUMBER)).map(Long::parseLong);
    }

    /**
     * Asserts one complete calculator result.
     *
     * @param grammar the calculator grammar
     * @param input the source text
     * @param expected the literal expected value
     */
    private static void assertValue(@NotNull final Grammar<Long> grammar, @NotNull final String input,
                                    final long expected) {
        final ParseResult<Long> result = grammar.parse(ExpressionFixture.tokens(input));
        assertAll(input,
                () -> assertThat(result.value()).isEqualTo(expected),
                () -> assertThat(result.status()).isEqualTo(InputStatus.COMPLETE),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    /**
     * Asserts one complete string-expression result.
     *
     * @param grammar the string grammar
     * @param input the source text
     * @param expected the literal expected value
     */
    private static void assertStringValue(@NotNull final Grammar<String> grammar, @NotNull final String input,
                                          @NotNull final String expected) {
        final ParseResult<String> result = grammar.parse(ExpressionFixture.tokens(input));
        assertAll(input,
                () -> assertThat(result.value()).isEqualTo(expected),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    /**
     * Extracts deterministic diagnostic messages from one result.
     *
     * @param result the parse result
     * @return messages in report order
     */
    @NotNull
    private static List<String> messages(@NotNull final ParseResult<?> result) {
        final List<String> messages = new ArrayList<>();
        for (final Diagnostic diagnostic : result.diagnostics()) {
            messages.add(diagnostic.message().toPlainString());
        }
        return List.copyOf(messages);
    }

    /**
     * Creates callbacks that count prefix and infix calls while accepting nullable core operands.
     *
     * @param infixCalls the infix counter
     * @param prefixCalls the prefix counter
     * @return counting callbacks
     */
    @NotNull
    private static PrattValues<Long> countingValues(@NotNull final AtomicInteger infixCalls,
                                                     @NotNull final AtomicInteger prefixCalls) {
        return new PrattValues<>() {
            /**
             * Counts one infix callback.
             *
             * @param operator the infix operator
             * @param left the left operand
             * @param right the right operand
             * @return zero
             */
            @NotNull
            @Override
            public Long infix(@NotNull final SyntaxKind operator, @Nullable final Long left,
                              @Nullable final Long right) {
                infixCalls.incrementAndGet();
                return 0L;
            }

            /**
             * Counts one prefix callback.
             *
             * @param operator the prefix operator
             * @param operand the right operand
             * @return zero
             */
            @NotNull
            @Override
            public Long prefix(@NotNull final SyntaxKind operator, @Nullable final Long operand) {
                prefixCalls.incrementAndGet();
                return 0L;
            }
        };
    }

    /**
     * Formats string operands for qualified-name expression tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class StringValues implements PrattValues<String> {

        /**
         * Formats one infix reduction.
         *
         * @param operator the infix operator
         * @param left the left operand
         * @param right the right operand
         * @return a parenthesized expression
         */
        @NotNull
        @Override
        public String infix(@NotNull final SyntaxKind operator, @Nullable final String left,
                            @Nullable final String right) {
            return "(" + left + " " + operator.fixedText() + " " + right + ")";
        }

        /**
         * Formats one ternary reduction.
         *
         * @param condition the condition
         * @param whenTrue the middle operand
         * @param whenFalse the right operand
         * @return a compact conditional
         */
        @NotNull
        @Override
        public String ternary(@Nullable final String condition, @Nullable final String whenTrue,
                              @Nullable final String whenFalse) {
            return condition + "?" + whenTrue + ":" + whenFalse;
        }
    }
}
