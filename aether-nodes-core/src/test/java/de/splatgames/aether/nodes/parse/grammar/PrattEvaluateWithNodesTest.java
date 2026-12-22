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
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import static de.splatgames.aether.nodes.parse.grammar.PrattKind.BANG;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.BINARY;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.COLON;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.COMPARISON;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.CONDITIONAL;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.EQ;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.GT;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.INDEX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.L_BRACKET;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.LT;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.MINUS;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.NUMBER;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.PLUS;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.POSTFIX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.PREFIX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.QUESTION;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.R_BRACKET;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.R_PAREN;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.SHR;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.STAR;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.WHITESPACE;
import static de.splatgames.aether.nodes.parse.grammar.PrattParsers.kind;
import static de.splatgames.aether.nodes.parse.grammar.PrattParsers.piece;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies value evaluation that records the operator-table tree in event mode.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PrattEvaluateWithNodesTest {

    /**
     * Evaluator covering every operator role used by the fixture tables.
     */
    @NotNull
    private static final PrattValues<Long> VALUES = new ArithmeticValues();

    @Test
    @DisplayName("event mode records precedence, associativity and prefix nodes around bare atoms")
    void recordsCoreExpressionShapes() {
        final OperatorTable table = arithmeticTable();

        assertAll(
                () -> assertThat(treeDump("1 + 2 * 3", table, PrattEvaluateWithNodesTest::bareNumber, VALUES))
                        .isEqualTo("""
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
                () -> assertThat(treeDump("1 * 2 + 3", table, PrattEvaluateWithNodesTest::bareNumber, VALUES))
                        .isEqualTo("""
                                ROOT@0..9
                                  BINARY@0..9
                                    BINARY@0..5
                                      NUMBER@0..1 "1"
                                      STAR@2..3 "*"
                                      NUMBER@4..5 "2"
                                    PLUS@6..7 "+"
                                    NUMBER@8..9 "3"
                                  EOF@9..9 ""
                                """),
                () -> assertThat(treeDump("- 1 + 2", table, PrattEvaluateWithNodesTest::bareNumber, VALUES))
                        .isEqualTo("""
                                ROOT@0..7
                                  BINARY@0..7
                                    PREFIX@0..3
                                      MINUS@0..1 "-"
                                      NUMBER@2..3 "1"
                                    PLUS@4..5 "+"
                                    NUMBER@6..7 "2"
                                  EOF@7..7 ""
                                """),
                () -> assertThat(treeDump("- - 1", table, PrattEvaluateWithNodesTest::bareNumber, VALUES))
                        .isEqualTo("""
                                ROOT@0..5
                                  PREFIX@0..5
                                    MINUS@0..1 "-"
                                    PREFIX@2..5
                                      MINUS@2..3 "-"
                                      NUMBER@4..5 "1"
                                  EOF@5..5 ""
                                """),
                () -> assertThat(treeDump("1", table, PrattEvaluateWithNodesTest::bareNumber, VALUES))
                        .isEqualTo("""
                                ROOT@0..1
                                  NUMBER@0..1 "1"
                                  EOF@1..1 ""
                                """));
    }

    @Test
    @DisplayName("missing operands complete pending prefix and infix nodes without marker imbalance")
    void completesPartialNodes() {
        final OperatorTable table = arithmeticTable();

        assertAll(
                () -> assertThat(treeDump("1 +", table, PrattEvaluateWithNodesTest::bareNumber, VALUES))
                        .isEqualTo("""
                                ROOT@0..3
                                  BINARY@0..3
                                    NUMBER@0..1 "1"
                                    PLUS@2..3 "+"
                                    !AN0200@3..3 "expected expression, found end of input"
                                  EOF@3..3 ""
                                """),
                () -> assertThat(treeDump("- )", table, PrattEvaluateWithNodesTest::bareNumber, VALUES))
                        .isEqualTo("""
                                ROOT@0..3
                                  PREFIX@0..1
                                    MINUS@0..1 "-"
                                    !AN0200@1..1 "expected expression, found `)`"
                                  ERROR@2..3
                                    !AN0203@2..3 "unexpected `)` after the end of the input" [suppressed]
                                    R_PAREN@2..3 ")"
                                  EOF@3..3 ""
                                """));
    }

    @Test
    @DisplayName("an absent atom preserves events it recorded after consuming input")
    void retainsEventsFromConsumedAbsentAtom() {
        final ParseResult<Void> result = treeResult("1", arithmeticTable(),
                PrattEvaluateWithNodesTest::literalThenAbsentNumber, VALUES);

        assertAll(
                () -> assertThat(result.status()).isEqualTo(InputStatus.COMPLETE),
                () -> assertThat(messages(result)).isEmpty(),
                () -> assertThat(Objects.requireNonNull(result.events()).dump()).isEqualTo("""
                        ROOT@0..1
                          LITERAL@0..1
                            NUMBER@0..1 "1"
                          EOF@1..1 ""
                        """));
    }

    @Test
    @DisplayName("none mode has the same values diagnostics statuses and parser calls as evaluate")
    void noneModeMatchesEvaluate() {
        final OperatorTable table = arithmeticTable();
        for (final String input : List.of("1 + 2 * 3", "1 +", "- )", "- - 4", "1 * * 2")) {
            final List<String> evaluateCalls = new ArrayList<>();
            final List<String> nodeCalls = new ArrayList<>();
            final ParseResult<Long> expected = evaluate(input, table, recordingValues(evaluateCalls), false);
            final ParseResult<Long> actual = evaluate(input, table, recordingValues(nodeCalls), true);

            assertAll(input,
                    () -> assertThat(actual.value()).isEqualTo(expected.value()),
                    () -> assertThat(actual.status()).isEqualTo(expected.status()),
                    () -> assertThat(messages(actual)).isEqualTo(messages(expected)),
                    () -> assertThat(actual.events()).isNull(),
                    () -> assertThat(nodeCalls).isEqualTo(evaluateCalls));
        }
    }

    @Test
    @DisplayName("event mode matches the tree-only Pratt driver when atoms record literal nodes")
    void matchesTreeOnlyDriver() {
        final OperatorTable arithmetic = arithmeticTable();
        final OperatorTable postfixInfix = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .postfix(2, kind(POSTFIX), kind(BANG))
                .build();
        final OperatorTable ternary = OperatorTable.builder()
                .ternary(1, kind(CONDITIONAL), kind(QUESTION), kind(COLON))
                .build();

        assertTreeDriversMatch(arithmetic, "1 + 2 * 3", "1 * 2 + 3", "- - 1", "1 +", "- )");
        assertTreeDriversMatch(postfixInfix, "1 + 2 !", "1 ! !");
        assertTreeDriversMatch(ternary, "1 ? 2 ? 3 : 4 : 5", "1 ? 2 : 3 ? 4 : 5");
    }

    @Test
    @DisplayName("postfix delimited ternary and glued operators record all raw tokens in their nodes")
    void recordsEveryOperatorRole() {
        final OperatorTable postfix = OperatorTable.builder()
                .postfix(1, kind(POSTFIX), kind(BANG))
                .build();
        final OperatorTable delimited = OperatorTable.builder()
                .postfixDelimited(1, kind(INDEX), kind(L_BRACKET), kind(R_BRACKET),
                        parser -> parser.expect(kind(NUMBER)))
                .build();
        final OperatorTable ternary = OperatorTable.builder()
                .ternary(1, kind(CONDITIONAL), kind(QUESTION), kind(COLON))
                .build();
        final OperatorTable glued = OperatorTable.builder()
                .infixGlued(1, OperatorTable.Associativity.LEFT, kind(BINARY), kind(SHR), kind(GT), kind(GT))
                .build();

        assertAll(
                () -> assertThat(treeDump("1!", postfix, PrattEvaluateWithNodesTest::bareNumber, VALUES))
                        .contains("POSTFIX@0..2\n    NUMBER@0..1 \"1\"\n    BANG@1..2 \"!\""),
                () -> assertThat(treeDump("1[2]", delimited, PrattEvaluateWithNodesTest::bareNumber, VALUES))
                        .contains("INDEX@0..4\n    NUMBER@0..1 \"1\"\n    L_BRACKET@1..2 \"[\""
                                + "\n    NUMBER@2..3 \"2\"\n    R_BRACKET@3..4 \"]\""),
                () -> assertThat(treeDump("1?2:3", ternary, PrattEvaluateWithNodesTest::bareNumber, VALUES))
                        .contains("CONDITIONAL@0..5\n    NUMBER@0..1 \"1\"\n    QUESTION@1..2 \"?\""
                                + "\n    NUMBER@2..3 \"2\"\n    COLON@3..4 \":\"\n    NUMBER@4..5 \"3\""),
                () -> assertThat(treeDump("1>>2", glued, PrattEvaluateWithNodesTest::bareNumber, VALUES))
                        .contains("BINARY@0..4\n    NUMBER@0..1 \"1\"\n    SHR@1..3 \">>\""
                                + "\n    NUMBER@3..4 \"2\""));
    }

    @Test
    @DisplayName("non-associative chains retain the value driver's diagnostic and left reduction order")
    void reportsNonAssociativeChains() {
        final OperatorTable table = OperatorTable.builder()
                .infixNonAssociative(1, kind(COMPARISON), kind(LT))
                .build();
        final ParseResult<Void> result = treeResult("1<2<3", table,
                PrattEvaluateWithNodesTest::bareNumber, VALUES);

        assertAll(
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID),
                () -> assertThat(messages(result)).containsExactly("operator `<` cannot be chained"),
                () -> assertThat(Objects.requireNonNull(result.events()).dump()).contains("COMPARISON@0..5"));
    }

    @Test
    @DisplayName("null arguments and a foreign table fail before parsing")
    @SuppressWarnings({"NullAway", "DataFlowIssue"})
    void validatesArgumentsAndRegistry() {
        final OperatorTable table = arithmeticTable();
        final Parser parser = PrattParsers.parser(tokens("1"), ParseOptions.defaults());
        final OperatorTable foreign = OperatorTable.builder(PrattParsers.ForeignKind.KINDS)
                .infixLeft(1, PrattParsers.ForeignKind.ROOT, PrattParsers.ForeignKind.OP)
                .build();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> Pratt.evaluateWithNodes(null, table, PrattEvaluateWithNodesTest::bareNumber, VALUES))
                        .withMessage("parser"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> Pratt.evaluateWithNodes(parser, null, PrattEvaluateWithNodesTest::bareNumber, VALUES))
                        .withMessage("table"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> Pratt.evaluateWithNodes(parser, table, null, VALUES)).withMessage("atom"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> Pratt.evaluateWithNodes(parser, table,
                                PrattEvaluateWithNodesTest::bareNumber, null)).withMessage("values"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> Pratt.evaluateWithNodes(parser, foreign,
                                PrattEvaluateWithNodesTest::bareNumber, VALUES))
                        .withMessage("operator table belongs to a different registry"));
    }

    @Test
    @DisplayName("nesting overflow reports once and leaves event markers balanced")
    void handlesNestingOverflow() {
        final OperatorTable table = arithmeticTable();
        final AtomicReference<Pratt.ValueAtom<Long>> recursive = new AtomicReference<>();
        recursive.set(parser -> {
            if (parser.eat(kind(PrattKind.L_PAREN))) {
                final Long inner = Pratt.evaluateWithNodes(parser, table, recursive.get(), VALUES);
                parser.expect(kind(R_PAREN));
                return inner;
            }
            return bareNumber(parser);
        });
        final ParseResult<Void> result = PrattParsers.treeResult(tokens("(1)"),
                ParseOptions.tree().withMaxNesting(1),
                parser -> Pratt.evaluateWithNodes(parser, table, recursive.get(), VALUES));

        assertAll(
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID),
                () -> assertThat(messages(result)).containsExactly("nesting too deep (limit 1)"),
                () -> assertThat(Objects.requireNonNull(result.events()).dump()).contains("!AN0202"));
    }

    @Test
    @Timeout(60)
    @DisplayName("one hundred thousand left-associative operators stay iterative on a 256 KiB stack")
    void parsesDeepLeftChainIteratively() throws InterruptedException {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();

        assertDeepParse(deepBinaryTokens(PLUS, 100_000), table);
    }

    @Test
    @Timeout(60)
    @DisplayName("one hundred thousand right-associative operators stay iterative on a 256 KiB stack")
    void parsesDeepRightChainIteratively() throws InterruptedException {
        final OperatorTable table = OperatorTable.builder()
                .infixRight(1, kind(BINARY), kind(EQ))
                .build();

        assertDeepParse(deepBinaryTokens(EQ, 100_000), table);
    }

    @Test
    @Timeout(60)
    @DisplayName("one hundred thousand prefix operators stay iterative on a 256 KiB stack")
    void parsesDeepPrefixChainIteratively() throws InterruptedException {
        final OperatorTable table = OperatorTable.builder()
                .prefix(1, kind(PREFIX), kind(MINUS))
                .build();

        assertDeepParse(deepPrefixTokens(100_000), table);
    }

    /**
     * Builds the arithmetic table shared by precedence and malformed-input cases.
     *
     * @return a new immutable operator table
     */
    @NotNull
    private static OperatorTable arithmeticTable() {
        return OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .infixLeft(2, kind(BINARY), kind(STAR))
                .prefix(3, kind(PREFIX), kind(MINUS))
                .build();
    }

    /**
     * Parses one number without opening an atom node.
     *
     * @param parser the active parser
     * @return the numeric value, or {@code null} when absent
     */
    @Nullable
    private static Long bareNumber(@NotNull final Parser parser) {
        if (parser.current().id() != kind(NUMBER).id()) {
            return null;
        }
        final long value = Long.parseLong(parser.currentText());
        parser.bump();
        return value;
    }

    /**
     * Parses one number while wrapping it in a literal node.
     *
     * @param parser the active parser
     * @return the numeric value, or {@code null} when absent
     */
    @Nullable
    private static Long literalNumber(@NotNull final Parser parser) {
        if (!parser.at(kind(NUMBER))) {
            return null;
        }
        final Marker marker = parser.open();
        final long value = Long.parseLong(parser.currentText());
        parser.bump();
        marker.complete(kind(PrattKind.LITERAL));
        return value;
    }

    /**
     * Records one literal after consuming it, then reports the atom as absent.
     *
     * @param parser the active parser
     * @return {@code null} after consuming and recording the number, or without consuming another token
     */
    @Nullable
    private static Long literalThenAbsentNumber(@NotNull final Parser parser) {
        if (!parser.at(kind(NUMBER))) {
            return null;
        }
        final Marker marker = parser.open();
        parser.bump();
        marker.complete(kind(PrattKind.LITERAL));
        return null;
    }

    /**
     * Evaluates one input with the selected value driver in tree-free mode.
     *
     * @param input the source text
     * @param table the operator table
     * @param values the callbacks to use
     * @param nodes whether to call the node-capable driver
     * @return the immutable parse result
     */
    @NotNull
    private static ParseResult<Long> evaluate(@NotNull final String input, @NotNull final OperatorTable table,
                                              @NotNull final PrattValues<Long> values, final boolean nodes) {
        return PrattParsers.valueResult(tokens(input), ParseOptions.defaults(), parser -> nodes
                ? Pratt.evaluateWithNodes(parser, table, PrattEvaluateWithNodesTest::bareNumber, values)
                : Pratt.evaluate(parser, table, PrattEvaluateWithNodesTest::bareNumber, values));
    }

    /**
     * Runs the node-capable value driver under a tree root.
     *
     * @param input the source text
     * @param table the operator table
     * @param atom the value atom
     * @param values the reduction callbacks
     * @return the tree parse result
     */
    @NotNull
    private static ParseResult<Void> treeResult(@NotNull final String input, @NotNull final OperatorTable table,
                                                @NotNull final Pratt.ValueAtom<Long> atom,
                                                @NotNull final PrattValues<Long> values) {
        return PrattParsers.treeResult(tokens(input), ParseOptions.tree(),
                parser -> Pratt.evaluateWithNodes(parser, table, atom, values));
    }

    /**
     * Returns the event dump produced by the node-capable value driver.
     *
     * @param input the source text
     * @param table the operator table
     * @param atom the value atom
     * @param values the reduction callbacks
     * @return the literal event dump
     */
    @NotNull
    private static String treeDump(@NotNull final String input, @NotNull final OperatorTable table,
                                   @NotNull final Pratt.ValueAtom<Long> atom,
                                   @NotNull final PrattValues<Long> values) {
        return Objects.requireNonNull(treeResult(input, table, atom, values).events()).dump();
    }

    /**
     * Returns the event dump produced by the tree-only driver with equivalent literal atoms.
     *
     * @param input the source text
     * @param table the operator table
     * @return the literal event dump
     */
    @NotNull
    private static String expressionDump(@NotNull final String input, @NotNull final OperatorTable table) {
        final ParseResult<Void> result = PrattParsers.treeResult(tokens(input), ParseOptions.tree(),
                parser -> Pratt.expression(parser, table, PrattParsers::recordingAtom));
        return Objects.requireNonNull(result.events()).dump();
    }

    /**
     * Compares node-aware and tree-only driver output for each supplied input.
     *
     * @param table the operator table for every input
     * @param inputs source inputs to compare
     */
    private static void assertTreeDriversMatch(@NotNull final OperatorTable table,
                                               @NotNull final String @NotNull ... inputs) {
        for (final String input : inputs) {
            final String expected = expressionDump(input, table);
            final String actual = treeDump(input, table, PrattEvaluateWithNodesTest::literalNumber, VALUES);

            assertThat(actual).as(input).isEqualTo(expected);
        }
    }

    /**
     * Extracts diagnostic message text without deriving expected values from parser internals.
     *
     * @param result the parse result to inspect
     * @return messages in deterministic report order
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
     * Creates callbacks that record their reduction order while preserving arithmetic recovery behavior.
     *
     * @param calls the mutable call log
     * @return callbacks for every fixture role
     */
    @NotNull
    private static PrattValues<Long> recordingValues(@NotNull final List<String> calls) {
        return new PrattValues<>() {
            /**
             * Records and delegates one infix reduction.
             *
             * @param operator the reduced operator
             * @param left the left operand
             * @param right the right operand
             * @return the delegated arithmetic value
             */
            @NotNull
            @Override
            public Long infix(@NotNull final SyntaxKind operator, @Nullable final Long left,
                              @Nullable final Long right) {
                calls.add("infix " + operator.name());
                return VALUES.infix(operator, left, right);
            }

            /**
             * Records and delegates one prefix reduction.
             *
             * @param operator the reduced operator
             * @param operand the right operand
             * @return the delegated arithmetic value
             */
            @NotNull
            @Override
            public Long prefix(@NotNull final SyntaxKind operator, @Nullable final Long operand) {
                calls.add("prefix " + operator.name());
                return VALUES.prefix(operator, operand);
            }
        };
    }

    /**
     * Tokenizes the compact Pratt fixture language without depending on a lexer under test.
     *
     * @param input the complete source text
     * @return a contiguous token buffer ending in EOF
     */
    @NotNull
    private static TokenBuffer tokens(@NotNull final String input) {
        final List<PrattParsers.Piece> pieces = new ArrayList<>();
        int index = 0;
        while (index < input.length()) {
            final int start = index;
            final char current = input.charAt(index);
            if (Character.isDigit(current)) {
                index++;
                while (index < input.length() && Character.isDigit(input.charAt(index))) {
                    index++;
                }
                pieces.add(piece(NUMBER, input.substring(start, index)));
            } else if (Character.isWhitespace(current)) {
                index++;
                while (index < input.length() && Character.isWhitespace(input.charAt(index))) {
                    index++;
                }
                pieces.add(piece(WHITESPACE, input.substring(start, index)));
            } else {
                index++;
                final PrattKind kind = switch (current) {
                    case '+' -> PLUS;
                    case '-' -> MINUS;
                    case '*' -> STAR;
                    case '!' -> BANG;
                    case '=' -> EQ;
                    case '<' -> LT;
                    case '>' -> GT;
                    case '?' -> QUESTION;
                    case ':' -> COLON;
                    case '(' -> PrattKind.L_PAREN;
                    case ')' -> R_PAREN;
                    case '[' -> L_BRACKET;
                    case ']' -> R_BRACKET;
                    default -> PrattKind.UNKNOWN;
                };
                pieces.add(piece(kind, input.substring(start, index)));
            }
        }
        return PrattParsers.buffer(pieces.toArray(PrattParsers.Piece[]::new));
    }

    /**
     * Builds a trivia-free binary chain with literal one operands.
     *
     * @param operator the repeated operator declaration
     * @param count the number of operators
     * @return the contiguous deep token buffer
     */
    @NotNull
    private static TokenBuffer deepBinaryTokens(@NotNull final PrattKind operator, final int count) {
        final PrattParsers.Piece[] pieces = new PrattParsers.Piece[count * 2 + 1];
        for (int index = 0; index < count; index++) {
            pieces[index * 2] = piece(NUMBER, "1");
            pieces[index * 2 + 1] = piece(operator, operator == PLUS ? "+" : "=");
        }
        pieces[count * 2] = piece(NUMBER, "1");
        return PrattParsers.buffer(pieces);
    }

    /**
     * Builds a trivia-free prefix chain followed by one literal.
     *
     * @param count the number of prefix operators
     * @return the contiguous deep token buffer
     */
    @NotNull
    private static TokenBuffer deepPrefixTokens(final int count) {
        final PrattParsers.Piece[] pieces = new PrattParsers.Piece[count + 1];
        for (int index = 0; index < count; index++) {
            pieces[index] = piece(MINUS, "-");
        }
        pieces[count] = piece(NUMBER, "1");
        return PrattParsers.buffer(pieces);
    }

    /**
     * Runs one deep event parse on a deliberately small platform-thread stack.
     *
     * @param tokens the complete deep token input
     * @param table the operator table
     * @throws InterruptedException if the test thread is interrupted while awaiting the bounded worker
     */
    private static void assertDeepParse(@NotNull final TokenBuffer tokens, @NotNull final OperatorTable table)
            throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final AtomicReference<ParseResult<Void>> result = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                result.set(PrattParsers.treeResult(tokens, ParseOptions.tree(),
                        parser -> Pratt.evaluateWithNodes(parser, table,
                                PrattEvaluateWithNodesTest::bareNumber, VALUES)));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "deep-pratt-value-nodes", 256 * 1024);
        thread.start();
        thread.join(60_000);

        assertAll(
                () -> assertThat(thread.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(result.get()).isNotNull(),
                () -> assertThat(Objects.requireNonNull(result.get()).status()).isEqualTo(InputStatus.COMPLETE));
    }

    /**
     * Supplies deterministic arithmetic and recovery values for every operator role.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ArithmeticValues implements PrattValues<Long> {

        /**
         * Reduces one binary operator with zero as the missing-operand recovery value.
         *
         * @param operator the reduced operator
         * @param left the left operand
         * @param right the right operand
         * @return the arithmetic result
         */
        @NotNull
        @Override
        public Long infix(@NotNull final SyntaxKind operator, @Nullable final Long left,
                          @Nullable final Long right) {
            final long lhs = recover(left);
            final long rhs = recover(right);
            if (operator.id() == kind(STAR).id()) {
                return lhs * rhs;
            }
            return lhs + rhs;
        }

        /**
         * Negates one prefix operand.
         *
         * @param operator the reduced prefix operator
         * @param operand the right operand
         * @return the negated recovery value
         */
        @NotNull
        @Override
        public Long prefix(@NotNull final SyntaxKind operator, @Nullable final Long operand) {
            return -recover(operand);
        }

        /**
         * Adds one for a postfix reduction.
         *
         * @param operator the reduced postfix operator
         * @param operand the left operand
         * @return the incremented recovery value
         */
        @NotNull
        @Override
        public Long postfix(@NotNull final SyntaxKind operator, @Nullable final Long operand) {
            return recover(operand) + 1;
        }

        /**
         * Adds ten for a delimited postfix reduction.
         *
         * @param open the opening delimiter
         * @param operand the left operand
         * @return the adjusted recovery value
         */
        @NotNull
        @Override
        public Long delimited(@NotNull final SyntaxKind open, @Nullable final Long operand) {
            return recover(operand) + 10;
        }

        /**
         * Selects the true or false recovery operand according to the condition.
         *
         * @param condition the condition operand
         * @param whenTrue the middle operand
         * @param whenFalse the right operand
         * @return the selected recovery value
         */
        @NotNull
        @Override
        public Long ternary(@Nullable final Long condition, @Nullable final Long whenTrue,
                            @Nullable final Long whenFalse) {
            return recover(condition) == 0 ? recover(whenFalse) : recover(whenTrue);
        }

        /**
         * Converts the documented missing-operand marker into a deterministic recovery value.
         *
         * @param value the callback operand
         * @return the operand, or zero when missing
         */
        private static long recover(@Nullable final Long value) {
            return value == null ? 0L : value;
        }
    }
}
