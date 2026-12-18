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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.token.MiniCpp;
import de.splatgames.aether.nodes.preprocess.token.TokenPreprocessor;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that condition parsing and evaluation do not consume the platform stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("deep-nesting")
class IntegerExpressionDeepTest {

    /**
     * Shared live token location for fabricated expression inputs.
     */
    @NotNull
    private static final Span SPAN = SourceUnit.standalone(SourceText.of("<condition>", "x")).span(0, 1);

    /**
     * Number of nested or repeated operations in every stress shape.
     */
    private static final int DEPTH = 100_000;

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("one hundred thousand nested and repeated operations stay iterative")
    void evaluatesDeepShapesOnSmallStack() throws InterruptedException {
        evaluateOnSmallStack(parenthesized(), 1);
        evaluateOnSmallStack(unary(), 1);
        evaluateOnSmallStack(ternary(), 1);
        evaluateOnSmallStack(addition(), DEPTH + 1L);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("deep expression shapes remain iterative through token conditional directives")
    void evaluatesDeepShapesThroughConditionalDirectives() throws InterruptedException {
        final List<String> expressions = List.of(
                "(".repeat(DEPTH) + '1' + ")".repeat(DEPTH),
                "- ".repeat(DEPTH) + '1',
                "1?".repeat(DEPTH) + '1' + ":0".repeat(DEPTH),
                "1" + "+1".repeat(DEPTH));
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                for (int index = 0; index < expressions.size(); index++) {
                    final String expression = expressions.get(index);
                    final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                            .limits(PreprocessLimits.defaults()
                                    .withMaxOutputPerInvocation(1_000_000));
                    final MiniCpp.Run run = MiniCpp.run(
                            builder, "#if " + expression + "\nT\n#endif", Map.of());
                    final String output = MiniCpp.spellings(run.output());
                    final List<String> codes = MiniCpp.codes(run.diagnostics());
                    if (!"T".equals(output) || !codes.isEmpty()) {
                        throw new AssertionError(
                                "deep conditional shape " + index + " produced " + output + " and " + codes);
                    }
                }
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "integer-condition-deep", 256 * 1_024);
        thread.setDaemon(true);
        thread.start();
        thread.join(30_000);
        if (thread.isAlive()) {
            thread.interrupt();
            thread.join(500);
        }

        assertThat(thread.isAlive()).as("worker terminated").isFalse();
        assertThat(failure.get()).isNull();
    }

    /**
     * Creates deeply nested parentheses around one value.
     *
     * @return fabricated classified input
     */
    @NotNull
    private static List<IntegerExpression.Input> parenthesized() {
        final ArrayList<IntegerExpression.Input> result = new ArrayList<>(DEPTH * 2 + 1);
        for (int index = 0; index < DEPTH; index++) {
            result.add(operator("("));
        }
        result.add(value(1));
        for (int index = 0; index < DEPTH; index++) {
            result.add(operator(")"));
        }
        return result;
    }

    /**
     * Creates an even-depth prefix-minus chain.
     *
     * @return fabricated classified input
     */
    @NotNull
    private static List<IntegerExpression.Input> unary() {
        final ArrayList<IntegerExpression.Input> result = new ArrayList<>(DEPTH + 1);
        for (int index = 0; index < DEPTH; index++) {
            result.add(operator("-"));
        }
        result.add(value(1));
        return result;
    }

    /**
     * Creates a right-associative nested conditional chain.
     *
     * @return fabricated classified input
     */
    @NotNull
    private static List<IntegerExpression.Input> ternary() {
        final ArrayList<IntegerExpression.Input> result = new ArrayList<>(DEPTH * 4 + 1);
        for (int index = 0; index < DEPTH; index++) {
            result.add(value(1));
            result.add(operator("?"));
        }
        result.add(value(1));
        for (int index = 0; index < DEPTH; index++) {
            result.add(operator(":"));
            result.add(value(0));
        }
        return result;
    }

    /**
     * Creates a long left-associative addition chain.
     *
     * @return fabricated classified input
     */
    @NotNull
    private static List<IntegerExpression.Input> addition() {
        final ArrayList<IntegerExpression.Input> result = new ArrayList<>(DEPTH * 2 + 1);
        result.add(value(1));
        for (int index = 0; index < DEPTH; index++) {
            result.add(operator("+"));
            result.add(value(1));
        }
        return result;
    }

    /**
     * Parses and evaluates one shape on a 256 KiB platform stack with a bounded join.
     *
     * @param input classified expression
     * @param expected expected result bits
     * @throws InterruptedException if the test thread is interrupted
     */
    private static void evaluateOnSmallStack(@NotNull final List<IntegerExpression.Input> input,
            final long expected) throws InterruptedException {
        final AtomicReference<IntegerExpression.Value> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                final IntegerExpression.ParseResult parsed = IntegerExpression.parse(input, Cancellation.NONE);
                final IntegerExpression expression = Objects.requireNonNull(parsed.expression(), "expression");
                result.set(expression.evaluate(new QuietProblems(), Cancellation.NONE));
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "integer-expression-deep", 256 * 1_024);
        thread.setDaemon(true);
        thread.start();
        thread.join(10_000);
        if (thread.isAlive()) {
            thread.interrupt();
            thread.join(500);
        }

        assertThat(thread.isAlive()).as("worker terminated").isFalse();
        assertThat(failure.get()).isNull();
        assertThat(result.get()).isEqualTo(new IntegerExpression.Value(expected, false));
    }

    /**
     * Creates one fabricated signed value token.
     *
     * @param bits token value bits
     * @return classified input token
     */
    @NotNull
    private static IntegerExpression.Input value(final long bits) {
        return IntegerExpression.Input.value(
                new IntegerExpression.Value(bits, false), Long.toString(bits), SPAN, false);
    }

    /**
     * Creates one fabricated operator token.
     *
     * @param spelling canonical operator spelling
     * @return classified input token
     */
    @NotNull
    private static IntegerExpression.Input operator(@NotNull final String spelling) {
        return IntegerExpression.Input.operator(spelling, SPAN);
    }

    /**
     * Receives no expected problems from valid stress expressions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class QuietProblems implements IntegerExpression.ProblemSink {

        /**
         * Rejects an unexpected division fault.
         *
         * @param operator operator location
         */
        @Override
        public void divisionByZero(@NotNull final Span operator) {
            throw new AssertionError("unexpected division by zero at " + operator);
        }

        /**
         * Rejects an unexpected overflow.
         *
         * @param location literal or operator location
         */
        @Override
        public void overflow(@NotNull final Span location) {
            throw new AssertionError("unexpected overflow at " + location);
        }

        /**
         * Rejects an unexpected identifier.
         *
         * @param location identifier location
         * @param name exact identifier spelling
         */
        @Override
        public void undefined(@NotNull final Span location, @NotNull final String name) {
            throw new AssertionError("unexpected identifier " + name + " at " + location);
        }
    }
}
