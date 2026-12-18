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

package de.splatgames.aether.nodes.preprocess.token;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes arbitrary condition-token streams and valid generated expression trees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IntegerConditionEvaluatorFuzzTest {

    /**
     * Tokens used to construct arbitrary, usually malformed expressions.
     */
    private static final String @NotNull [] TOKENS = {
        "0", "1", "7u", "010", "0xff", "0b101", "18446744073709551616",
        "08", "0x", "1.0", "'a'", "'\\n'", "''", "'ab'", "X", "defined", "(", ")",
        "+", "-", "!", "~", "*", "/", "%", "<<", ">>", "<", ">", "<=", ">=",
        "==", "!=", "&", "^", "|", "&&", "||", "?", ":"
    };

    /**
     * Directory containing named evaluator seeds.
     */
    @NotNull
    private static final Path SEED_DIRECTORY = Path.of(
            "src/test/resources/de/splatgames/aether/nodes/preprocess/token/"
                    + "IntegerConditionEvaluatorFuzzTestInputs/evaluatesExpressionsBounded");

    @FuzzTest
    @DisplayName("arbitrary and generated integer conditions terminate deterministically")
    void evaluatesExpressionsBounded(@NotNull final FuzzedDataProvider data) {
        verify(data.consumeRemainingAsBytes());
    }

    @Test
    @DisplayName("named seeds replay nested ternary shift-edge and unsigned conversion expressions")
    void namedSeedsReachIntendedShapes() throws IOException {
        final byte[] nestedBytes = Files.readAllBytes(SEED_DIRECTORY.resolve("nested-ternary"));
        final byte[] shiftBytes = Files.readAllBytes(SEED_DIRECTORY.resolve("shift-edges"));
        final byte[] unsignedBytes = Files.readAllBytes(SEED_DIRECTORY.resolve("unsigned-mix"));
        verify(nestedBytes);
        verify(shiftBytes);
        verify(unsignedBytes);

        final MiniCpp.Run nested = run(new String(nestedBytes, StandardCharsets.UTF_8).strip(),
                IntegerConditionEvaluator.IdentifierPolicy.ZERO);
        final MiniCpp.Run shifts = run(new String(shiftBytes, StandardCharsets.UTF_8).strip(),
                IntegerConditionEvaluator.IdentifierPolicy.ZERO);
        final MiniCpp.Run unsigned = run(new String(unsignedBytes, StandardCharsets.UTF_8).strip(),
                IntegerConditionEvaluator.IdentifierPolicy.ZERO);
        assertAll(
                () -> assertThat(MiniCpp.spellings(nested.output())).isEqualTo("T"),
                () -> assertThat(MiniCpp.spellings(shifts.output())).isEqualTo("T"),
                () -> assertThat(MiniCpp.spellings(unsigned.output())).isEqualTo("T"));
    }

    /**
     * Checks arbitrary-token safety, determinism, diagnostics, and an independent valid-expression oracle.
     *
     * @param bytes complete fuzz input
     */
    private static void verify(@NotNull final byte @NotNull [] bytes) {
        final FuzzInput input = new FuzzInput(bytes);
        final String arbitrary = arbitraryExpression(input);
        final IntegerConditionEvaluator.IdentifierPolicy policy = input.nextBoolean()
                ? IntegerConditionEvaluator.IdentifierPolicy.ZERO
                : IntegerConditionEvaluator.IdentifierPolicy.ERROR;
        final MiniCpp.Run first = run(arbitrary, policy);
        final MiniCpp.Run second = run(arbitrary, policy);
        final boolean effectiveError = first.diagnostics().snapshot().all().stream()
                .anyMatch(diagnostic -> diagnostic.severity() == Severity.ERROR);

        assertAll(
                () -> assertThat(MiniCpp.spellings(second.output()))
                        .isEqualTo(MiniCpp.spellings(first.output())),
                () -> assertThat(diagnosticSummaries(second.diagnostics().snapshot().all()))
                        .isEqualTo(diagnosticSummaries(first.diagnostics().snapshot().all())),
                () -> assertThat(first.output().report().errorProof() != null).isEqualTo(effectiveError),
                () -> {
                    if (effectiveError) {
                        assertThat(MiniCpp.spellings(first.output())).isEmpty();
                    }
                });

        final int depth = input.nextInt(1, 4);
        final ReferenceConditionEvaluator.Expression generated = expression(input, depth);
        final String source = ReferenceConditionEvaluator.render(generated);
        final boolean expected = ReferenceConditionEvaluator.evaluate(generated);
        final MiniCpp.Run actual = run(source, IntegerConditionEvaluator.IdentifierPolicy.ZERO);
        assertAll(
                () -> assertThat(actual.diagnostics().snapshot().all())
                        .noneMatch(diagnostic -> diagnostic.severity() == Severity.ERROR),
                () -> assertThat(MiniCpp.spellings(actual.output()))
                        .as(source).isEqualTo(expected ? "T" : ""));
    }

    /**
     * Builds a bounded arbitrary token sequence.
     *
     * @param input deterministic byte adapter
     * @return whitespace-separated expression text
     */
    @NotNull
    private static String arbitraryExpression(@NotNull final FuzzInput input) {
        final int count = input.nextInt(0, 64);
        final StringBuilder result = new StringBuilder(count * 4);
        for (int index = 0; index < count; index++) {
            if (index > 0) {
                result.append(' ');
            }
            result.append(TOKENS[input.nextInt(0, TOKENS.length - 1)]);
        }
        return result.toString();
    }

    /**
     * Generates one valid bounded-depth expression tree.
     *
     * @param input deterministic byte adapter
     * @param depth remaining operation depth
     * @return generated expression
     */
    @NotNull
    private static ReferenceConditionEvaluator.Expression expression(@NotNull final FuzzInput input,
            final int depth) {
        if (depth == 0 || input.nextInt(0, 5) == 0) {
            return literal(input);
        }
        final int shape = input.nextInt(0, 5);
        if (shape == 0) {
            final ReferenceConditionEvaluator.UnaryOperator[] operators =
                    ReferenceConditionEvaluator.UnaryOperator.values();
            return new ReferenceConditionEvaluator.Unary(
                    operators[input.nextInt(0, operators.length - 1)],
                    expression(input, depth - 1));
        }
        if (shape == 1) {
            return new ReferenceConditionEvaluator.Conditional(
                    expression(input, depth - 1),
                    expression(input, depth - 1),
                    expression(input, depth - 1));
        }
        final ReferenceConditionEvaluator.BinaryOperator[] operators =
                ReferenceConditionEvaluator.BinaryOperator.values();
        final ReferenceConditionEvaluator.BinaryOperator operator =
                operators[input.nextInt(0, operators.length - 1)];
        final ReferenceConditionEvaluator.Expression right =
                operator == ReferenceConditionEvaluator.BinaryOperator.DIVIDE
                        || operator == ReferenceConditionEvaluator.BinaryOperator.REMAINDER
                        ? one() : expression(input, depth - 1);
        return new ReferenceConditionEvaluator.Binary(
                operator, expression(input, depth - 1), right);
    }

    /**
     * Generates one valid literal with a matching reference value.
     *
     * @param input deterministic byte adapter
     * @return generated literal
     */
    @NotNull
    private static ReferenceConditionEvaluator.Literal literal(@NotNull final FuzzInput input) {
        final int value = input.nextInt(0, 255);
        return switch (input.nextInt(0, 5)) {
            case 0 -> new ReferenceConditionEvaluator.Literal(
                    Integer.toString(value), BigInteger.valueOf(value), false);
            case 1 -> new ReferenceConditionEvaluator.Literal(
                    value + "u", BigInteger.valueOf(value), true);
            case 2 -> new ReferenceConditionEvaluator.Literal(
                    "0x" + Integer.toHexString(value), BigInteger.valueOf(value), false);
            case 3 -> new ReferenceConditionEvaluator.Literal(
                    "0" + Integer.toOctalString(value), BigInteger.valueOf(value), false);
            case 4 -> new ReferenceConditionEvaluator.Literal(
                    value % 2 == 0 ? "'a'" : "'\\n'",
                    BigInteger.valueOf(value % 2 == 0 ? 97 : 10), false);
            default -> new ReferenceConditionEvaluator.Literal(
                    "18446744073709551615u",
                    BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE), true);
        };
    }

    /**
     * Returns the signed constant one for nonzero divisors.
     *
     * @return literal one
     */
    @NotNull
    private static ReferenceConditionEvaluator.Literal one() {
        return new ReferenceConditionEvaluator.Literal("1", BigInteger.ONE, false);
    }

    /**
     * Runs one expression between condition directives.
     *
     * @param expression condition expression
     * @param policy ordinary-identifier policy
     * @return completed fixture run
     */
    @NotNull
    private static MiniCpp.Run run(@NotNull final String expression,
            @NotNull final IntegerConditionEvaluator.IdentifierPolicy policy) {
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                .conditionals(ConditionalKeywords.c(), IntegerConditionEvaluator.of(policy, MiniCpp.OPERATORS));
        return MiniCpp.run(builder, "#if " + expression + "\nT\n#endif", Map.of());
    }

    /**
     * Creates deterministic diagnostic code, severity, and message summaries.
     *
     * @param diagnostics emitted diagnostics
     * @return immutable summaries
     */
    @NotNull
    private static List<String> diagnosticSummaries(@NotNull final List<Diagnostic> diagnostics) {
        final ArrayList<String> result = new ArrayList<>(diagnostics.size());
        for (final Diagnostic diagnostic : diagnostics) {
            final String code = diagnostic.code() == null ? "" : diagnostic.code().id();
            result.add(code + ':' + diagnostic.severity() + ':' + diagnostic.message().toPlainString());
        }
        return List.copyOf(result);
    }

    /**
     * Consumes unsigned bytes from the front and supplies deterministic bounded choices after exhaustion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FuzzInput {

        /**
         * Immutable fuzz bytes.
         */
        private @NotNull final byte @NotNull [] bytes;

        /**
         * Next unread byte index.
         */
        private int index;

        /**
         * Copies one fuzz input.
         *
         * @param bytes source bytes
         */
        private FuzzInput(@NotNull final byte @NotNull [] bytes) {
            this.bytes = bytes.clone();
        }

        /**
         * Consumes one boolean choice.
         *
         * @return low-bit choice
         */
        private boolean nextBoolean() {
            return (this.nextByte() & 1) != 0;
        }

        /**
         * Consumes one integer in an inclusive range.
         *
         * @param minimum inclusive minimum
         * @param maximum inclusive maximum
         * @return bounded choice
         */
        private int nextInt(final int minimum, final int maximum) {
            if (minimum > maximum) {
                throw new IllegalArgumentException("minimum exceeds maximum");
            }
            return minimum + this.nextByte() % (maximum - minimum + 1);
        }

        /**
         * Consumes one unsigned byte or returns zero after exhaustion.
         *
         * @return value from zero through 255
         */
        private int nextByte() {
            if (this.index >= this.bytes.length) {
                return 0;
            }
            return this.bytes[this.index++] & 0xff;
        }
    }
}
