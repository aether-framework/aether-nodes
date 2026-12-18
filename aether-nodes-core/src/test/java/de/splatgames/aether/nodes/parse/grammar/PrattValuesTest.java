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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static de.splatgames.aether.nodes.parse.grammar.PrattKind.BANG;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.BINARY;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.COLON;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.COMPARISON;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.CONDITIONAL;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.EQ_EQ;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.INDEX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.L_BRACKET;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.L_PAREN;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.MINUS;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.NUMBER;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.PLUS;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.POSTFIX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.PREFIX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.QUESTION;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.R_BRACKET;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.R_PAREN;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.ROOT;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.STAR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies Pratt value evaluation, callback defaults and malformed-input recovery values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PrattValuesTest {

    @Test
    @DisplayName("an infix-only lambda evaluates precedence in either operator order")
    void evaluatesWithInfixLambda() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .infixLeft(2, kind(BINARY), kind(STAR))
                .build();
        final PrattValues<Long> arithmetic = (final SyntaxKind operator, final Long left, final Long right) -> {
            final long leftValue = value(left);
            final long rightValue = value(right);
            return operator.id() == kind(PLUS).id()
                    ? leftValue + rightValue
                    : leftValue * rightValue;
        };

        final ParseResult<Long> first = evaluate(table, arithmetic,
                piece(NUMBER, "1"), piece(PLUS, "+"), piece(NUMBER, "2"),
                piece(STAR, "*"), piece(NUMBER, "3"));
        final ParseResult<Long> second = evaluate(table, arithmetic,
                piece(NUMBER, "2"), piece(STAR, "*"), piece(NUMBER, "3"),
                piece(PLUS, "+"), piece(NUMBER, "4"));

        assertAll(
                () -> assertThat(first.value()).isEqualTo(7L),
                () -> assertThat(second.value()).isEqualTo(10L),
                () -> assertThat(first.diagnostics()).isEmpty(),
                () -> assertThat(second.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("value evaluation in event mode leaves consumed tokens flat in the caller root")
    void evaluatesWithoutCreatingExpressionNodesInEventMode() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final AtomicReference<Long> value = new AtomicReference<>();
        final ParseResult<Void> result = Parsing.parseTree(
                PrattParsers.buffer(piece(NUMBER, "1"), piece(PLUS, "+"), piece(NUMBER, "2")),
                kind(ROOT), ParseOptions.tree(), Diagnostics.create(), parser -> parser,
                parser -> value.set(Pratt.evaluate(parser, table, PrattParsers::numberValue,
                        (final SyntaxKind operator, final Long left, final Long right) -> value(left) + value(right))));

        assertAll(
                () -> assertThat(value.get()).isEqualTo(3L),
                () -> assertThat(Objects.requireNonNull(result.events(), "events").dump()).isEqualTo("""
                        ROOT@0..3
                          NUMBER@0..1 "1"
                          PLUS@1..2 "+"
                          NUMBER@2..3 "2"
                          EOF@3..3 ""
                        """),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("prefix, postfix and ternary defaults reject undeclared evaluator callbacks")
    void throwingDefaultsNameTheRole() {
        final PrattValues<Long> values = (final SyntaxKind operator, final Long left, final Long right) -> 0L;

        assertAll(
                () -> assertThatThrownBy(() -> values.prefix(kind(MINUS), 1L))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("no prefix operator `-` declared"),
                () -> assertThatThrownBy(() -> values.postfix(kind(BANG), 1L))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("no postfix operator `!` declared"),
                () -> assertThatThrownBy(() -> values.ternary(1L, 2L, 3L))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("no ternary operator declared"),
                () -> assertThatThrownBy(() -> values.delimited(kind(L_BRACKET), 1L))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("no postfix operator `[` declared"));
    }

    @Test
    @DisplayName("default operator callbacks reject null operator kinds")
    @SuppressWarnings({"NullAway", "DataFlowIssue"})
    void defaultsRejectNullOperators() {
        final PrattValues<Long> values = (final SyntaxKind operator, final Long left, final Long right) -> 0L;

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> values.prefix(null, 1L))
                        .withMessage("operator"),
                () -> assertThatNullPointerException().isThrownBy(() -> values.postfix(null, 1L))
                        .withMessage("operator"),
                () -> assertThatNullPointerException().isThrownBy(() -> values.delimited(null, 1L))
                        .withMessage("open"));
    }

    @Test
    @DisplayName("overriding delimited alone evaluates a delimited table without a postfix override")
    void evaluatesDelimitedOverride() {
        final OperatorTable table = OperatorTable.builder()
                .postfixDelimited(1, kind(INDEX), kind(L_BRACKET), kind(R_BRACKET), parser -> { })
                .build();

        final ParseResult<Long> result = evaluate(table, new DelimitedValues(),
                piece(NUMBER, "1"), piece(L_BRACKET, "["), piece(R_BRACKET, "]"));

        assertThat(result.value()).isEqualTo(2L);
    }

    @Test
    @DisplayName("callbacks receive null for a missing right operand and return a recovery value")
    void passesMissingOperandsToCallbacks() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final AtomicReference<Long> receivedLeft = new AtomicReference<>();
        final AtomicReference<Long> receivedRight = new AtomicReference<>(42L);
        final AtomicInteger calls = new AtomicInteger();
        final PrattValues<Long> values = (final SyntaxKind operator, final Long left, final Long right) -> {
            calls.incrementAndGet();
            receivedLeft.set(left);
            receivedRight.set(right);
            return value(left) + value(right);
        };

        final ParseResult<Long> result = evaluate(table, values,
                piece(NUMBER, "1"), piece(PLUS, "+"));

        assertAll(
                () -> assertThat(result.value()).isEqualTo(1L),
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(receivedLeft).hasValue(1L),
                () -> assertThat(receivedRight).hasValue(null),
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(result.diagnostics().getFirst().code()).isEqualTo(ParseCodes.EXPECTED_TOKEN));
    }

    @Test
    @DisplayName("value evaluation uses the configured operand label for a missing right operand")
    void labelsMissingOperandInValueMode() {
        final OperatorTable table = OperatorTable.builder()
                .operandLabel("expression")
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final PrattValues<Long> values = (final SyntaxKind operator, final Long left, final Long right) ->
                value(left) + value(right);

        final ParseResult<Long> result = evaluate(table, values,
                piece(NUMBER, "1"), piece(PLUS, "+"), piece(STAR, "*"), piece(NUMBER, "2"));

        assertThat(result.diagnostics().getFirst().message().toPlainString())
                .isEqualTo("expected expression, found `*`");
    }

    @Test
    @DisplayName("overridden prefix, postfix and ternary callbacks receive reductions in parse order")
    void evaluatesAllReductionRoles() {
        final OperatorTable table = OperatorTable.builder()
                .prefix(3, kind(PREFIX), kind(MINUS))
                .postfix(2, kind(POSTFIX), kind(BANG))
                .ternary(1, kind(CONDITIONAL), kind(QUESTION), kind(COLON))
                .build();
        final RoleValues values = new RoleValues();

        final ParseResult<Long> result = evaluate(table, values,
                piece(MINUS, "-"), piece(NUMBER, "1"), piece(BANG, "!"), piece(QUESTION, "?"),
                piece(NUMBER, "2"), piece(COLON, ":"), piece(NUMBER, "3"));

        assertAll(
                () -> assertThat(result.value()).isEqualTo(3L),
                () -> assertThat(values.prefixCalls).isEqualTo(1),
                () -> assertThat(values.postfixCalls).isEqualTo(1),
                () -> assertThat(values.ternaryCalls).isEqualTo(1));
    }

    @Test
    @DisplayName("value evaluation diagnoses a non-associative chain with both operator labels")
    void diagnosesNonAssociativeChainInValueMode() {
        final OperatorTable table = OperatorTable.builder()
                .infixNonAssociative(1, kind(COMPARISON), kind(EQ_EQ))
                .build();
        final ParseResult<Long> result = evaluate(table,
                (final SyntaxKind operator, final Long left, final Long right) -> value(left) + value(right),
                piece(NUMBER, "1"), piece(EQ_EQ, "=="), piece(NUMBER, "2"),
                piece(EQ_EQ, "=="), piece(NUMBER, "3"));
        final Diagnostic diagnostic = result.diagnostics().getFirst();
        final Label primary = diagnostic.labels().get(0);
        final Label secondary = diagnostic.labels().get(1);

        assertAll(
                () -> assertThat(result.value()).isEqualTo(6L),
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(diagnostic.code()).isEqualTo(ParseCodes.OPERATOR_NOT_CHAINABLE),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("operator `==` cannot be chained"),
                () -> assertThat(primary.span().start()).isEqualTo(4),
                () -> assertThat(primary.span().end()).isEqualTo(6),
                () -> assertThat(primary.message()).isNull(),
                () -> assertThat(secondary.span().start()).isEqualTo(1),
                () -> assertThat(secondary.span().end()).isEqualTo(3),
                () -> assertThat(Objects.requireNonNull(secondary.message(), "secondary message").toPlainString())
                        .isEqualTo("first operator of the chain"));
    }

    @Test
    @DisplayName("missing-operand value reduction cascades poll cancellation within one thousand twenty-four frames")
    void cancelsMissingOperandValueReductionCascade() {
        final int operators = 2_048;
        final PrattParsers.Piece[] pieces = new PrattParsers.Piece[operators + 1];
        for (int index = 0; index < operators; index++) {
            pieces[index] = piece(MINUS, "-");
        }
        pieces[operators] = piece(R_PAREN, ")");
        final AtomicInteger checks = new AtomicInteger();
        final ParseOptions options = ParseOptions.forTests().withCancellation(
                () -> checks.incrementAndGet() >= 2);
        final Parser parser = PrattParsers.parser(PrattParsers.buffer(pieces), options);
        final OperatorTable table = OperatorTable.builder()
                .prefix(1, kind(PREFIX), kind(MINUS))
                .build();

        assertThatThrownBy(() -> Pratt.evaluate(parser, table, ignored -> null, new RoleValues()))
                .isSameAs(CancelledException.shared());
        assertThat(checks).hasValue(2);
    }

    @Test
    @DisplayName("evaluate returns null when no value atom begins without consuming")
    void returnsNullForAbsentExpression() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final Parser parser = PrattParsers.parser(
                PrattParsers.buffer(piece(R_PAREN, ")")), ParseOptions.defaults());

        final Long result = Pratt.evaluate(parser, table, PrattParsers::numberValue,
                (final SyntaxKind operator, final Long left, final Long right) -> 0L);

        assertAll(
                () -> assertThat(result).isNull(),
                () -> assertThat(parser.position()).isZero());
    }

    @Test
    @DisplayName("evaluate returns null after nesting overflow consumes a balanced group")
    void returnsNullForNestingOverflow() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final Parser parser = PrattParsers.parser(PrattParsers.buffer(
                piece(L_PAREN, "("), piece(NUMBER, "1"), piece(R_PAREN, ")")),
                ParseOptions.defaults().withMaxNesting(1));
        final Long result;
        try (NestingScope outer = parser.nest()) {
            result = Pratt.evaluate(parser, table, PrattParsers::numberValue,
                    (final SyntaxKind operator, final Long left, final Long right) -> 0L);
        }

        assertAll(
                () -> assertThat(result).isNull(),
                () -> assertThat(parser.position()).isEqualTo(3));
    }

    @Test
    @DisplayName("callback exceptions propagate unchanged without being converted to diagnostics")
    void propagatesCallbackException() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final TokenBuffer tokens = PrattParsers.buffer(
                piece(NUMBER, "1"), piece(PLUS, "+"), piece(NUMBER, "2"));
        final IllegalArgumentException failure = new IllegalArgumentException("callback failed");

        assertThatThrownBy(() -> PrattParsers.valueResult(tokens, ParseOptions.defaults(), parser ->
                Pratt.evaluate(parser, table, PrattParsers::numberValue,
                        (final SyntaxKind operator, final Long left, final Long right) -> {
                            throw failure;
                        }))).isSameAs(failure);
    }

    @Test
    @DisplayName("a null callback result is rejected as evaluator contract misuse")
    void rejectsNullCallbackResults() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final Parser parser = PrattParsers.parser(PrattParsers.buffer(
                piece(NUMBER, "1"), piece(PLUS, "+"), piece(NUMBER, "2")), ParseOptions.defaults());

        assertThatNullPointerException().isThrownBy(() -> Pratt.evaluate(
                        parser, table, PrattParsers::numberValue,
                        (final SyntaxKind operator, final Long left, final Long right) -> null))
                .withMessage("PrattValues callback returned null");
    }

    @Test
    @DisplayName("public evaluate entry rejects null arguments and foreign tables")
    @SuppressWarnings({"NullAway", "DataFlowIssue"})
    void validatesEvaluateArguments() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final Parser parser = PrattParsers.parser(PrattParsers.buffer(), ParseOptions.defaults());
        final PrattValues<Long> values = (final SyntaxKind operator, final Long left, final Long right) -> 0L;
        final OperatorTable foreign = OperatorTable.builder(PrattParsers.ForeignKind.KINDS)
                .infixLeft(1, PrattParsers.ForeignKind.ROOT, PrattParsers.ForeignKind.OP)
                .build();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> Pratt.evaluate(null, table, PrattParsers::numberValue, values)).withMessage("parser"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> Pratt.evaluate(parser, null, PrattParsers::numberValue, values)).withMessage("table"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> Pratt.evaluate(parser, table, null, values)).withMessage("atom"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> Pratt.evaluate(parser, table, PrattParsers::numberValue, null)).withMessage("values"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> Pratt.evaluate(parser, foreign, PrattParsers::numberValue, values))
                        .withMessage("operator table belongs to a different registry"));
    }

    /**
     * Runs one value parse with a numeric atom.
     *
     * @param table the operator table
     * @param values the reduction callbacks
     * @param pieces literal input pieces
     * @return the immutable value parse result
     */
    @NotNull
    private static ParseResult<Long> evaluate(@NotNull final OperatorTable table,
                                              @NotNull final PrattValues<Long> values,
                                              @NotNull final PrattParsers.Piece... pieces) {
        return PrattParsers.valueResult(PrattParsers.buffer(pieces), ParseOptions.defaults(),
                parser -> Pratt.evaluate(parser, table, PrattParsers::numberValue, values));
    }

    /**
     * Converts a missing operand into the evaluator's zero recovery value.
     *
     * @param operand the optional operand
     * @return the operand or zero when missing
     */
    private static long value(@Nullable final Long operand) {
        return operand == null ? 0L : operand;
    }

    /**
     * Resolves one fixture declaration.
     *
     * @param declaration the declaration to resolve
     * @return the shared syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final PrattKind declaration) {
        return PrattParsers.kind(declaration);
    }

    /**
     * Creates one literal fixture token.
     *
     * @param declaration the token declaration
     * @param text the exact token spelling
     * @return a new literal piece
     */
    @NotNull
    private static PrattParsers.Piece piece(@NotNull final PrattKind declaration, @NotNull final String text) {
        return PrattParsers.piece(declaration, text);
    }

    /**
     * Evaluates only a delimited postfix and leaves the inherited throwing postfix default untouched.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DelimitedValues implements PrattValues<Long> {

        /**
         * Rejects infix use because the fixture table declares none.
         *
         * @param operator the unexpected operator kind
         * @param left the optional left operand
         * @param right the optional right operand
         * @return no value because the method always throws
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public Long infix(@NotNull final SyntaxKind operator, @Nullable final Long left,
                          @Nullable final Long right) {
            throw new AssertionError("unexpected infix " + operator);
        }

        /**
         * Adds one to prove the delimited-specific override was invoked.
         *
         * @param open the opening bracket kind
         * @param operand the left operand
         * @return the operand plus one
         */
        @NotNull
        @Override
        public Long delimited(@NotNull final SyntaxKind open, @Nullable final Long operand) {
            return value(operand) + 1L;
        }
    }

    /**
     * Records and evaluates prefix, postfix and ternary reductions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RoleValues implements PrattValues<Long> {

        /**
         * Number of prefix reductions observed.
         */
        private int prefixCalls;

        /**
         * Number of postfix reductions observed.
         */
        private int postfixCalls;

        /**
         * Number of ternary reductions observed.
         */
        private int ternaryCalls;

        /**
         * Rejects infix use because the fixture table declares none.
         *
         * @param operator the unexpected operator kind
         * @param left the optional left operand
         * @param right the optional right operand
         * @return no value because the method always throws
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public Long infix(@NotNull final SyntaxKind operator, @Nullable final Long left,
                          @Nullable final Long right) {
            throw new AssertionError("unexpected infix " + operator);
        }

        /**
         * Negates one operand and records the call.
         *
         * @param operator the prefix kind
         * @param operand the optional operand
         * @return the negated recovery value
         */
        @NotNull
        @Override
        public Long prefix(@NotNull final SyntaxKind operator, @Nullable final Long operand) {
            this.prefixCalls++;
            return -value(operand);
        }

        /**
         * Adds one to one operand and records the call.
         *
         * @param operator the postfix kind
         * @param operand the optional operand
         * @return the recovery value plus one
         */
        @NotNull
        @Override
        public Long postfix(@NotNull final SyntaxKind operator, @Nullable final Long operand) {
            this.postfixCalls++;
            return value(operand) + 1L;
        }

        /**
         * Selects the true value for a nonzero condition and records the call.
         *
         * @param condition the optional condition
         * @param whenTrue the optional true value
         * @param whenFalse the optional false value
         * @return the selected recovery value
         */
        @NotNull
        @Override
        public Long ternary(@Nullable final Long condition, @Nullable final Long whenTrue,
                            @Nullable final Long whenFalse) {
            this.ternaryCalls++;
            return value(condition) != 0L ? value(whenTrue) : value(whenFalse);
        }
    }
}
