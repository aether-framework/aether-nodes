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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.ParseEvents;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.SyntaxSink;
import de.splatgames.aether.nodes.parse.TreeMode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;

import static de.splatgames.aether.nodes.parse.grammar.PrattKind.BANG;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.BINARY;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.COLON;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.COMPARISON;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.CONDITIONAL;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.EQ;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.EQ_EQ;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.GT;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.IDENT;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.INDEX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.L_BRACKET;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.MINUS;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.NUMBER;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.PLUS;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.POSTFIX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.PREFIX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.QUESTION;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.R_BRACKET;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.SHR;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.STAR;
import static de.splatgames.aether.nodes.parse.grammar.PrattParsers.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes the Pratt driver against termination, replay, determinism and tree/value equivalence invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PrattFuzzTest {

    /**
     * Maximum token-program bytes interpreted from one fuzz input.
     */
    private static final int MAX_PROGRAM_LENGTH = 256;

    /**
     * Complete mixed-role table shared by all independent fuzz runs.
     */
    @NotNull
    private static final OperatorTable TABLE = table(null);

    /**
     * Identical mixed-role table with one configured operand label.
     */
    @NotNull
    private static final OperatorTable LABELED_TABLE = table("expression");

    @FuzzTest
    @DisplayName("bounded token programs terminate with deterministic replay and equivalent value-mode diagnostics")
    void expressionsTerminate(@NotNull final FuzzedDataProvider data) {
        final byte[] program = data.consumeBytes(MAX_PROGRAM_LENGTH);
        final TokenBuffer tokens = tokenProgram(program);
        final ParseOptions eventOptions = ParseOptions.forTests()
                .withTreeMode(TreeMode.EVENTS)
                .withMaxNesting(8);
        final ParseOptions valueOptions = ParseOptions.forTests()
                .withTreeMode(TreeMode.NONE)
                .withMaxNesting(8);

        final ParseResult<Void> first = treeRun(tokens, eventOptions);
        final ParseResult<Void> second = treeRun(tokens, eventOptions);
        final ParseResult<Long> value = valueRun(tokens, valueOptions);
        final ParseEvents firstEvents = java.util.Objects.requireNonNull(first.events(), "events");
        final ParseEvents secondEvents = java.util.Objects.requireNonNull(second.events(), "events");
        final List<Integer> expectedCoverage = expectedCoverage(tokens);

        assertAll(
                () -> assertThat(firstEvents.dump()).isEqualTo(secondEvents.dump()),
                () -> assertThat(firstEvents.replay(new CoverageSink())).isEqualTo(expectedCoverage),
                () -> assertThat(secondEvents.replay(new CoverageSink())).isEqualTo(expectedCoverage),
                () -> assertThat(value.diagnostics()).isEqualTo(first.diagnostics()),
                () -> assertThat(value.suppressedDiagnostics()).isEqualTo(first.suppressedDiagnostics()),
                () -> assertThat(value.status()).isEqualTo(first.status()),
                () -> assertThat(value.endPosition()).isEqualTo(first.endPosition()),
                () -> assertThat(value.aborted()).isEqualTo(first.aborted()),
                () -> assertThat(first.endPosition()).isBetween(0, tokens.size() - 1));
    }

    @FuzzTest
    @DisplayName("operand labels preserve Pratt consumption for every bounded token program")
    void labeledTablePreservesConsumption(@NotNull final FuzzedDataProvider data) {
        final TokenBuffer tokens = tokenProgram(data.consumeBytes(MAX_PROGRAM_LENGTH));
        final ParseOptions options = ParseOptions.forTests()
                .withTreeMode(TreeMode.EVENTS)
                .withMaxNesting(8);

        final ParseResult<Void> unlabeled = treeRun(tokens, options, TABLE);
        final ParseResult<Void> labeled = treeRun(tokens, options, LABELED_TABLE);

        assertAll(
                () -> assertThat(labeled.endPosition()).isEqualTo(unlabeled.endPosition()),
                () -> assertThat(labeled.status()).isEqualTo(unlabeled.status()),
                () -> assertThat(labeled.aborted()).isEqualTo(unlabeled.aborted()),
                () -> assertThat(labeled.diagnostics()).extracting(diagnostic -> diagnostic.code())
                        .containsExactlyElementsOf(unlabeled.diagnostics().stream()
                                .map(diagnostic -> diagnostic.code()).toList()));
    }

    /**
     * Runs one event-mode expression parse under a driver-owned root.
     *
     * @param tokens the generated immutable token input
     * @param options bounded event-mode settings
     * @return the immutable parse result
     */
    @NotNull
    private static ParseResult<Void> treeRun(@NotNull final TokenBuffer tokens,
                                             @NotNull final ParseOptions options) {
        return treeRun(tokens, options, TABLE);
    }

    /**
     * Runs one event-mode expression parse with the selected operator table.
     *
     * @param tokens the generated immutable token input
     * @param options bounded event-mode settings
     * @param table the immutable operator table
     * @return the immutable parse result
     */
    @NotNull
    private static ParseResult<Void> treeRun(@NotNull final TokenBuffer tokens,
                                             @NotNull final ParseOptions options,
                                             @NotNull final OperatorTable table) {
        return PrattParsers.treeResult(tokens, options,
                parser -> Pratt.expression(parser, table, PrattParsers::recordingAtom));
    }

    /**
     * Runs the same grammar through direct value evaluation.
     *
     * @param tokens the generated immutable token input
     * @param options bounded value-mode settings
     * @return the immutable parse result
     */
    @NotNull
    private static ParseResult<Long> valueRun(@NotNull final TokenBuffer tokens,
                                              @NotNull final ParseOptions options) {
        return PrattParsers.valueResult(tokens, options,
                parser -> Pratt.evaluate(parser, TABLE, PrattFuzzTest::valueAtom, new FuzzValues()));
    }

    /**
     * Builds the shared mixed-role table with an optional operand label.
     *
     * @param operandLabel the label, or {@code null} for existing unlabeled behavior
     * @return a fresh immutable operator table
     */
    @NotNull
    private static OperatorTable table(@Nullable final String operandLabel) {
        final OperatorTable.Builder builder = OperatorTable.builder();
        if (operandLabel != null) {
            builder.operandLabel(operandLabel);
        }
        return builder
                .infixLeft(2, kind(BINARY), kind(PLUS), kind(MINUS))
                .infixLeft(3, kind(BINARY), kind(STAR))
                .infixRight(1, kind(BINARY), kind(EQ))
                .infixNonAssociative(2, kind(COMPARISON), kind(EQ_EQ))
                .infixGlued(3, OperatorTable.Associativity.LEFT,
                        kind(BINARY), kind(SHR), kind(GT), kind(GT))
                .prefix(4, kind(PREFIX), kind(MINUS), kind(BANG))
                .postfix(5, kind(POSTFIX), kind(BANG))
                .postfixDelimited(5, kind(INDEX), kind(L_BRACKET), kind(R_BRACKET), parser -> { })
                .ternary(1, kind(CONDITIONAL), kind(QUESTION), kind(COLON))
                .build();
    }

    /**
     * Recognizes the same number-or-identifier FIRST set as the tree atom without allocating markers.
     *
     * @param parser the active parser
     * @return one sentinel value, or {@code null} when no atom starts
     */
    @Nullable
    private static Long valueAtom(@NotNull final Parser parser) {
        final boolean number = parser.at(kind(NUMBER));
        final SyntaxKind current = number ? kind(NUMBER) : parser.current();
        if (!number && current.id() != kind(IDENT).id()) {
            return null;
        }
        parser.bump();
        return 1L;
    }

    /**
     * Maps arbitrary bytes to a bounded significant-token program with optional joint greater-than pairs.
     *
     * @param program arbitrary fuzz bytes
     * @return a new immutable token buffer
     */
    @NotNull
    private static TokenBuffer tokenProgram(@NotNull final byte[] program) {
        final PrattParsers.Piece[] pieces = new PrattParsers.Piece[program.length];
        for (int index = 0; index < program.length; index++) {
            final int value = Byte.toUnsignedInt(program[index]);
            final PrattKind declaration = switch (value & 0x0F) {
                case 0 -> NUMBER;
                case 1 -> IDENT;
                case 2 -> PLUS;
                case 3 -> MINUS;
                case 4 -> STAR;
                case 5 -> BANG;
                case 6 -> EQ;
                case 7 -> EQ_EQ;
                case 8 -> GT;
                case 9 -> QUESTION;
                case 10 -> COLON;
                case 11 -> L_BRACKET;
                case 12 -> R_BRACKET;
                default -> IDENT;
            };
            pieces[index] = PrattParsers.piece(declaration, spelling(declaration));
        }
        return PrattParsers.buffer(pieces);
    }

    /**
     * Returns a literal spelling for every fuzz-program token declaration.
     *
     * @param declaration the mapped token declaration
     * @return the exact one-token source text
     */
    @NotNull
    private static String spelling(@NotNull final PrattKind declaration) {
        return switch (declaration) {
            case NUMBER -> "1";
            case IDENT -> "a";
            case PLUS -> "+";
            case MINUS -> "-";
            case STAR -> "*";
            case BANG -> "!";
            case EQ -> "=";
            case EQ_EQ -> "==";
            case GT -> ">";
            case QUESTION -> "?";
            case COLON -> ":";
            case L_BRACKET -> "[";
            case R_BRACKET -> "]";
            default -> throw new AssertionError("non-program token " + declaration);
        };
    }

    /**
     * Lists every raw token index, including EOF, because fuzz fixtures contain no trivia.
     *
     * @param tokens the generated token input
     * @return all raw indices in source order
     */
    @NotNull
    private static List<Integer> expectedCoverage(@NotNull final TokenBuffer tokens) {
        final List<Integer> result = new ArrayList<>(tokens.size());
        for (int index = 0; index < tokens.size(); index++) {
            result.add(index);
        }
        return List.copyOf(result);
    }

    /**
     * Supplies total non-null reductions so malformed programs remain diagnostic values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FuzzValues implements PrattValues<Long> {

        /**
         * Creates one stateless reduction callback set.
         */
        private FuzzValues() {
        }

        /**
         * Produces one stable sentinel for an infix reduction.
         *
         * @param operator the matched operator kind
         * @param left the optional left operand
         * @param right the optional right operand
         * @return the reduction sentinel
         */
        @NotNull
        @Override
        public Long infix(@NotNull final SyntaxKind operator, @Nullable final Long left,
                          @Nullable final Long right) {
            return 1L;
        }

        /**
         * Produces one stable sentinel for a prefix reduction.
         *
         * @param operator the matched prefix kind
         * @param operand the optional operand
         * @return the reduction sentinel
         */
        @NotNull
        @Override
        public Long prefix(@NotNull final SyntaxKind operator, @Nullable final Long operand) {
            return 1L;
        }

        /**
         * Produces one stable sentinel for a postfix reduction.
         *
         * @param operator the matched postfix kind
         * @param operand the optional operand
         * @return the reduction sentinel
         */
        @NotNull
        @Override
        public Long postfix(@NotNull final SyntaxKind operator, @Nullable final Long operand) {
            return 1L;
        }

        /**
         * Produces one stable sentinel for a delimited reduction.
         *
         * @param open the matched opening delimiter kind
         * @param operand the optional left operand
         * @return the reduction sentinel
         */
        @NotNull
        @Override
        public Long delimited(@NotNull final SyntaxKind open, @Nullable final Long operand) {
            return 1L;
        }

        /**
         * Produces one stable sentinel for a ternary reduction.
         *
         * @param condition the optional condition
         * @param whenTrue the optional middle operand
         * @param whenFalse the optional right operand
         * @return the reduction sentinel
         */
        @NotNull
        @Override
        public Long ternary(@Nullable final Long condition, @Nullable final Long whenTrue,
                            @Nullable final Long whenFalse) {
            return 1L;
        }
    }

    /**
     * Collects raw indices represented by replayed token callbacks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CoverageSink implements SyntaxSink<List<Integer>> {

        /**
         * Replayed raw token indices in callback order.
         */
        @NotNull
        private final List<Integer> indices = new ArrayList<>();

        /**
         * Creates an empty replay coverage collector.
         */
        private CoverageSink() {
        }

        /**
         * Accepts one structural start without changing token coverage.
         *
         * @param kind the started node kind
         */
        @Override
        public void startNode(@NotNull final SyntaxKind kind) {
        }

        /**
         * Records every raw token represented by one replay callback.
         *
         * @param kind the recorded token kind
         * @param firstIndex the first represented raw token index
         * @param count the represented raw token count
         */
        @Override
        public void token(@NotNull final SyntaxKind kind, final int firstIndex, final int count) {
            for (int index = 0; index < count; index++) {
                this.indices.add(firstIndex + index);
            }
        }

        /**
         * Accepts one structural finish without changing token coverage.
         */
        @Override
        public void finishNode() {
        }

        /**
         * Returns an immutable replay coverage snapshot.
         *
         * @return raw indices in replay order
         */
        @NotNull
        @Override
        public List<Integer> finish() {
            return List.copyOf(this.indices);
        }
    }
}
