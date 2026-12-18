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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.GrammarBugPolicy;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.TreeMode;
import de.splatgames.aether.nodes.parse.grammar.PrattValues;
import de.splatgames.aether.nodes.syntax.green.GreenTreeSink;
import de.splatgames.aether.nodes.testkit.invariant.Invariants;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.COMMA;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.EQ;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.IDENT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.LP;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.NUMBER;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.ROOT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.RP;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.SEMI;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes recursive combinator expressions and list recovery for totality, losslessness and determinism.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CombinatorExpressionFuzzTest {

    /**
     * Fixed recursive expression-program grammar shared by fuzz invocations.
     */
    @NotNull
    private static final Grammar<List<Long>> GRAMMAR = createGrammar();

    /**
     * Report-mode value options with deterministic bounds.
     */
    @NotNull
    private static final ParseOptions VALUE_OPTIONS = ParseOptions.forTests()
            .withGrammarBugPolicy(GrammarBugPolicy.REPORT);

    /**
     * Report-mode event options with deterministic bounds.
     */
    @NotNull
    private static final ParseOptions TREE_OPTIONS = VALUE_OPTIONS.withTreeMode(TreeMode.EVENTS);

    /**
     * Relative directory containing named regression seeds.
     */
    @NotNull
    private static final Path SEED_DIRECTORY = Path.of(
            "src/test/resources/de/splatgames/aether/nodes/combinator/"
                    + "CombinatorExpressionFuzzTestInputs/parsesArbitraryPrograms");

    @FuzzTest
    @DisplayName("arbitrary expression programs parse totally, losslessly and deterministically")
    void parsesArbitraryPrograms(@NotNull final FuzzedDataProvider data) throws Exception {
        verify(data.consumeRemainingAsAsciiString());
    }

    @Test
    @DisplayName("named fuzz seeds reach valid, missing, junk, deep, ternary and empty shapes")
    void namedSeedsReachIntendedShapes() throws Exception {
        final ParseResult<List<Long>> valid = verify(readSeed("valid"));
        final ParseResult<List<Long>> missing = verify(readSeed("missing"));
        final ParseResult<List<Long>> junk = verify(readSeed("junk"));
        final ParseResult<List<Long>> deep = verify(readSeed("deep"));
        final ParseResult<List<Long>> ternary = verify(readSeed("ternary"));
        final ParseResult<List<Long>> empty = verify(readSeed("empty"));

        assertAll(
                () -> assertThat(valid.value()).hasSize(1),
                () -> assertThat(valid.diagnostics()).isEmpty(),
                () -> assertThat(missing.diagnostics()).isNotEmpty(),
                () -> assertThat(junk.diagnostics()).isNotEmpty(),
                () -> assertThat(diagnosticTexts(deep.diagnostics())).anyMatch(text -> text.startsWith("AN0202:")),
                () -> assertThat(ternary.value()).hasSize(1),
                () -> assertThat(ternary.diagnostics()).isEmpty(),
                () -> assertThat(empty.value()).isEmpty(),
                () -> assertThat(empty.status().name()).isEqualTo("EMPTY"));
    }

    /**
     * Applies every fuzz oracle and returns the first value-mode result for seed assertions.
     *
     * @param text arbitrary ASCII source text
     * @return the deterministic value-mode result
     * @throws Exception if the lossless invariant reports a violation
     */
    @NotNull
    private static ParseResult<List<Long>> verify(@NotNull final String text) throws Exception {
        final ParseResult<List<Long>> first = GRAMMAR.parse(
                ExpressionFixture.tokens(text), VALUE_OPTIONS, Diagnostics.create());
        final ParseResult<List<Long>> second = GRAMMAR.parse(
                ExpressionFixture.tokens(text), VALUE_OPTIONS, Diagnostics.create());
        final ParseResult<List<Long>> tree = GRAMMAR.parseTree(
                ExpressionFixture.tokens(text), kind(ROOT), TREE_OPTIONS, Diagnostics.create());
        final ParseResult<List<Long>> secondTree = GRAMMAR.parseTree(
                ExpressionFixture.tokens(text), kind(ROOT), TREE_OPTIONS, Diagnostics.create());

        assertAll(
                () -> assertThat(first.status().name())
                        .isIn("COMPLETE", "INCOMPLETE", "INVALID", "EMPTY"),
                () -> assertThat(first.aborted()).isFalse(),
                () -> assertThat(tree.aborted()).isFalse(),
                () -> assertNoBug(first),
                () -> assertNoBug(tree),
                () -> assertThat(first.value()).isEqualTo(second.value()),
                () -> assertThat(first.value()).isEqualTo(tree.value()),
                () -> assertThat(first.status()).isEqualTo(tree.status()),
                () -> assertThat(diagnosticTexts(first.diagnostics()))
                        .isEqualTo(diagnosticTexts(second.diagnostics())),
                () -> assertThat(diagnosticTexts(first.diagnostics()))
                        .isEqualTo(diagnosticTexts(tree.diagnostics())),
                () -> assertThat(tree.events()).isNotNull(),
                () -> assertThat(tree.events().dump()).isEqualTo(secondTree.events().dump()));

        Invariants.lossless(input -> {
            final TokenBuffer inputTokens = ExpressionFixture.tokens(input);
            return GRAMMAR.parseTree(inputTokens, kind(ROOT), TREE_OPTIONS, Diagnostics.create())
                    .replay(GreenTreeSink.builder(inputTokens).build());
        }).check(text);
        return first;
    }

    /**
     * Asserts that neither visible nor suppressed diagnostics report a grammar bug.
     *
     * @param result the parse result to inspect
     */
    private static void assertNoBug(@NotNull final ParseResult<?> result) {
        assertAll(
                () -> assertThat(result.diagnostics())
                        .noneMatch(diagnostic -> diagnostic.severity() == Severity.BUG),
                () -> assertThat(result.suppressedDiagnostics())
                        .noneMatch(diagnostic -> diagnostic.severity() == Severity.BUG));
    }

    /**
     * Builds the fixed recursive assignment-program grammar.
     *
     * @return the immutable reusable grammar
     */
    @NotNull
    private static Grammar<List<Long>> createGrammar() {
        final SyntaxRef<Long> expression = Combinators.ref("expr");
        final Syntax<List<Long>> arguments = expression
                .separatedByAllowTrailing(Combinators.token(kind(COMMA)))
                .between(Combinators.token(kind(LP)), Combinators.token(kind(RP)));
        final Syntax<Long> number = Combinators.text(kind(NUMBER))
                .map(CombinatorExpressionFuzzTest::saturatingDecimal);
        final Syntax<Long> nameOrCall = Combinators.text(kind(IDENT))
                .then(arguments.optional(), (name, values) -> 0L);
        final Syntax<Long> group = expression.between(
                Combinators.token(kind(LP)), Combinators.token(kind(RP)));
        final Syntax<Long> atom = Combinators.anyOf(number, nameOrCall, group);
        expression.set(Combinators.expression(
                ExpressionFixture.TABLE, atom, new SaturatingValues()));

        final Syntax<Long> statement = Combinators.text(kind(IDENT))
                .followedBy(Combinators.token(kind(EQ)))
                .then(expression)
                .followedBy(Combinators.token(kind(SEMI)));
        return Grammar.of(ExpressionFixture.vocabulary(), statement.many());
    }

    /**
     * Parses arbitrarily long decimal text without throwing or wrapping.
     *
     * @param text ASCII decimal digits
     * @return the represented value saturated at {@link Long#MAX_VALUE}
     */
    private static long saturatingDecimal(@NotNull final String text) {
        long value = 0;
        for (int index = 0; index < text.length(); index++) {
            final int digit = text.charAt(index) - '0';
            if (value > (Long.MAX_VALUE - digit) / 10) {
                return Long.MAX_VALUE;
            }
            value = value * 10 + digit;
        }
        return value;
    }

    /**
     * Converts diagnostics to stable code, message and anchor-range strings.
     *
     * @param diagnostics ordered diagnostics
     * @return ordered stable diagnostic strings
     */
    @NotNull
    private static List<String> diagnosticTexts(@NotNull final List<Diagnostic> diagnostics) {
        return diagnostics.stream()
                .map(diagnostic -> diagnostic.code().id() + ':' + diagnostic.message().toPlainString()
                        + '@' + diagnostic.anchorSpan().range())
                .toList();
    }

    /**
     * Reads one named UTF-8 seed without constructing Jazzer implementation classes.
     *
     * @param name the seed file name
     * @return its exact contents
     * @throws IOException if the seed cannot be read
     */
    @NotNull
    private static String readSeed(@NotNull final String name) throws IOException {
        return Files.readString(SEED_DIRECTORY.resolve(name), StandardCharsets.UTF_8);
    }

    /**
     * Supplies exception-free saturating values for every operator role in the fixture table.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SaturatingValues implements PrattValues<Long> {

        /**
         * Applies one saturating arithmetic infix operation.
         *
         * @param operator the infix operator
         * @param left the left operand
         * @param right the right operand
         * @return the saturated result
         */
        @NotNull
        @Override
        public Long infix(@NotNull final SyntaxKind operator, @Nullable final Long left,
                          @Nullable final Long right) {
            final long lhs = value(left);
            final long rhs = value(right);
            final String text = operator.fixedText();
            return switch (text == null ? "" : text) {
                case "+" -> add(lhs, rhs);
                case "-" -> subtract(lhs, rhs);
                case "*" -> multiply(lhs, rhs);
                case "/" -> rhs == 0 ? 0 : lhs == Long.MIN_VALUE && rhs == -1 ? Long.MAX_VALUE : lhs / rhs;
                case "^" -> power(lhs, rhs);
                default -> 0L;
            };
        }

        /**
         * Applies saturating negation or logical not.
         *
         * @param operator the prefix operator
         * @param operand the operand
         * @return the saturated result
         */
        @NotNull
        @Override
        public Long prefix(@NotNull final SyntaxKind operator, @Nullable final Long operand) {
            final long value = value(operand);
            return "!".equals(operator.fixedText()) ? value == 0 ? 1L : 0L
                    : value == Long.MIN_VALUE ? Long.MAX_VALUE : -value;
        }

        /**
         * Applies a capped saturating factorial.
         *
         * @param operator the postfix operator
         * @param operand the operand
         * @return the saturated factorial
         */
        @NotNull
        @Override
        public Long postfix(@NotNull final SyntaxKind operator, @Nullable final Long operand) {
            final long limit = Math.max(0, Math.min(value(operand), 100));
            long result = 1;
            for (long factor = 2; factor <= limit; factor++) {
                result = multiply(result, factor);
            }
            return result;
        }

        /**
         * Selects one conditional branch.
         *
         * @param condition the condition
         * @param whenTrue the true branch
         * @param whenFalse the false branch
         * @return the selected value
         */
        @NotNull
        @Override
        public Long ternary(@Nullable final Long condition, @Nullable final Long whenTrue,
                            @Nullable final Long whenFalse) {
            return value(condition) == 0 ? value(whenFalse) : value(whenTrue);
        }

        /**
         * Replaces a nullable present operand with zero for defensive totality.
         *
         * @param operand the operand
         * @return the operand or zero
         */
        private static long value(@Nullable final Long operand) {
            return operand == null ? 0 : operand;
        }

        /**
         * Adds with saturation.
         *
         * @param left the left operand
         * @param right the right operand
         * @return the saturated sum
         */
        private static long add(final long left, final long right) {
            if (right > 0 && left > Long.MAX_VALUE - right) {
                return Long.MAX_VALUE;
            }
            if (right < 0 && left < Long.MIN_VALUE - right) {
                return Long.MIN_VALUE;
            }
            return left + right;
        }

        /**
         * Subtracts with saturation.
         *
         * @param left the left operand
         * @param right the right operand
         * @return the saturated difference
         */
        private static long subtract(final long left, final long right) {
            if (right > 0 && left < Long.MIN_VALUE + right) {
                return Long.MIN_VALUE;
            }
            if (right < 0 && left > Long.MAX_VALUE + right) {
                return Long.MAX_VALUE;
            }
            return left - right;
        }

        /**
         * Multiplies with saturation.
         *
         * @param left the left operand
         * @param right the right operand
         * @return the saturated product
         */
        private static long multiply(final long left, final long right) {
            if (left == 0 || right == 0) {
                return 0;
            }
            if (left == Long.MIN_VALUE && right == -1 || right == Long.MIN_VALUE && left == -1) {
                return Long.MAX_VALUE;
            }
            final long result = left * right;
            if (result / right != left) {
                return (left ^ right) < 0 ? Long.MIN_VALUE : Long.MAX_VALUE;
            }
            return result;
        }

        /**
         * Raises a value to a non-negative capped exponent with saturation.
         *
         * @param base the base
         * @param exponent the exponent
         * @return the saturated power
         */
        private static long power(final long base, final long exponent) {
            if (exponent < 0) {
                return 0;
            }
            long result = 1;
            long factor = base;
            long remaining = Math.min(exponent, 64);
            while (remaining > 0) {
                if ((remaining & 1) != 0) {
                    result = multiply(result, factor);
                }
                remaining >>>= 1;
                if (remaining != 0) {
                    factor = multiply(factor, factor);
                }
            }
            return result;
        }
    }
}
