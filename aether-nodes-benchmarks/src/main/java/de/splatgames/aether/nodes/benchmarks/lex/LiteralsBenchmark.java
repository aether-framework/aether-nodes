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

package de.splatgames.aether.nodes.benchmarks.lex;

import de.splatgames.aether.nodes.lex.literal.FloatLiterals;
import de.splatgames.aether.nodes.lex.literal.FloatResult;
import de.splatgames.aether.nodes.lex.literal.IntegerLiterals;
import de.splatgames.aether.nodes.lex.literal.IntegerResult;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures successful integer and floating-point literal decoding against JDK baselines.
 *
 * <p>Every input is already validated so the measurements isolate the success path. The JDK integer baseline uses its
 * region overload. The JDK floating-point baseline allocates one substring per literal because it has no equivalent
 * region overload; that allocation is part of the comparison and can be inspected with the JMH GC profiler.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IntegerLiterals
 * @see FloatLiterals
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class LiteralsBenchmark {

    /**
     * Defines the number of independent literals decoded by each invocation.
     */
    private static final int LITERALS = 256;

    /**
     * Holds space-separated decimal integer literals.
     */
    @NotNull
    private String integers = "";

    /**
     * Holds inclusive starts of plain integer literals.
     */
    @NotNull
    private int[] intStarts = new int[0];

    /**
     * Holds exclusive ends of plain integer literals.
     */
    @NotNull
    private int[] intEnds = new int[0];

    /**
     * Holds space-separated decimal floating-point literals.
     */
    @NotNull
    private String doubles = "";

    /**
     * Holds inclusive starts of floating-point literals.
     */
    @NotNull
    private int[] doubleStarts = new int[0];

    /**
     * Holds exclusive ends of floating-point literals.
     */
    @NotNull
    private int[] doubleEnds = new int[0];

    /**
     * Holds decimal integers with underscore digit grouping.
     */
    @NotNull
    private String grouped = "";

    /**
     * Holds inclusive starts of grouped integer literals.
     */
    @NotNull
    private int[] groupedStarts = new int[0];

    /**
     * Holds exclusive ends of grouped integer literals.
     */
    @NotNull
    private int[] groupedEnds = new int[0];

    /**
     * Creates state for the JMH harness.
     */
    public LiteralsBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds deterministic valid literal regions once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final StringBuilder integerText = new StringBuilder(LITERALS * 20);
        final StringBuilder doubleText = new StringBuilder(LITERALS * 20);
        final StringBuilder groupedText = new StringBuilder(LITERALS * 24);
        this.intStarts = new int[LITERALS];
        this.intEnds = new int[LITERALS];
        this.doubleStarts = new int[LITERALS];
        this.doubleEnds = new int[LITERALS];
        this.groupedStarts = new int[LITERALS];
        this.groupedEnds = new int[LITERALS];

        for (int index = 0; index < LITERALS; index++) {
            final String integer = integerLiteral(index);
            appendRegion(integerText, integer, this.intStarts, this.intEnds, index);
            appendRegion(groupedText, groupDigits(integer), this.groupedStarts, this.groupedEnds, index);
            appendRegion(doubleText, doubleLiteral(index), this.doubleStarts, this.doubleEnds, index);
        }
        this.integers = integerText.toString();
        this.grouped = groupedText.toString();
        this.doubles = doubleText.toString();
    }

    /**
     * Decodes plain decimal regions through the framework decoder.
     *
     * @return the sum of successfully decoded values
     */
    @Benchmark
    @OperationsPerInvocation(LITERALS)
    public long parseLongAether() {
        long result = 0L;
        for (int index = 0; index < LITERALS; index++) {
            final IntegerResult decoded = IntegerLiterals.parseLong(
                    this.integers, this.intStarts[index], this.intEnds[index], 10, -1, false);
            result += switch (decoded) {
                case IntegerResult.Value(final long bits) -> bits;
                case IntegerResult.Overflow ignored -> 0L;
                case IntegerResult.Malformed ignored -> 0L;
            };
        }
        return result;
    }

    /**
     * Decodes the same decimal regions through the JDK region overload.
     *
     * @return the sum of successfully decoded values
     */
    @Benchmark
    @OperationsPerInvocation(LITERALS)
    public long parseLongJdk() {
        long result = 0L;
        for (int index = 0; index < LITERALS; index++) {
            result += Long.parseLong(this.integers, this.intStarts[index], this.intEnds[index], 10);
        }
        return result;
    }

    /**
     * Decodes underscore-grouped decimal regions through the framework decoder.
     *
     * @return the sum of successfully decoded values
     */
    @Benchmark
    @OperationsPerInvocation(LITERALS)
    public long parseLongGrouped() {
        long result = 0L;
        for (int index = 0; index < LITERALS; index++) {
            final IntegerResult decoded = IntegerLiterals.parseLong(
                    this.grouped, this.groupedStarts[index], this.groupedEnds[index], 10, '_', false);
            result += switch (decoded) {
                case IntegerResult.Value(final long bits) -> bits;
                case IntegerResult.Overflow ignored -> 0L;
                case IntegerResult.Malformed ignored -> 0L;
            };
        }
        return result;
    }

    /**
     * Decodes decimal floating-point regions through the framework decoder.
     *
     * @return the sum of successfully decoded binary64 values
     */
    @Benchmark
    @OperationsPerInvocation(LITERALS)
    public double parseDoubleAether() {
        double result = 0.0;
        for (int index = 0; index < LITERALS; index++) {
            final FloatResult decoded = FloatLiterals.parseDouble(
                    this.doubles, this.doubleStarts[index], this.doubleEnds[index], -1, false);
            result += switch (decoded) {
                case FloatResult.Value(final double value) -> value;
                case FloatResult.OutOfRange ignored -> 0.0;
                case FloatResult.Malformed ignored -> 0.0;
            };
        }
        return result;
    }

    /**
     * Decodes the same floating-point regions through allocating JDK substrings.
     *
     * @return the sum of successfully decoded binary64 values
     */
    @Benchmark
    @OperationsPerInvocation(LITERALS)
    public double parseDoubleJdk() {
        double result = 0.0;
        for (int index = 0; index < LITERALS; index++) {
            result += Double.parseDouble(this.doubles.substring(this.doubleStarts[index], this.doubleEnds[index]));
        }
        return result;
    }

    /**
     * Produces a positive decimal spelling with one through eighteen digits.
     *
     * @param index the stable literal sequence index
     * @return a valid signed-long decimal spelling
     */
    @NotNull
    private static String integerLiteral(final int index) {
        final int length = 1 + index % 18;
        final StringBuilder result = new StringBuilder(length);
        result.append((char) ('1' + index % 8));
        for (int position = 1; position < length; position++) {
            result.append((char) ('0' + (index * 7 + position * 3) % 10));
        }
        return result.toString();
    }

    /**
     * Produces a decimal spelling with a fractional part and periodic exponent.
     *
     * @param index the stable literal sequence index
     * @return a finite valid decimal floating-point spelling
     */
    @NotNull
    private static String doubleLiteral(final int index) {
        final StringBuilder result = new StringBuilder(20);
        result.append(1 + index % 9_999).append('.');
        for (int position = 0; position < 6; position++) {
            result.append((char) ('0' + (index * 5 + position * 7) % 10));
        }
        if ((index & 3) == 0) {
            result.append('e').append(index % 20);
        }
        return result.toString();
    }

    /**
     * Inserts underscore separators between groups of three digits from the right.
     *
     * @param digits the non-empty decimal digit sequence
     * @return an equivalent valid grouped integer spelling
     */
    @NotNull
    private static String groupDigits(@NotNull final String digits) {
        final StringBuilder result = new StringBuilder(digits.length() + digits.length() / 3);
        final int firstGroup = digits.length() % 3 == 0 ? 3 : digits.length() % 3;
        for (int index = 0; index < digits.length(); index++) {
            if (index > 0 && (index - firstGroup) % 3 == 0) {
                result.append('_');
            }
            result.append(digits.charAt(index));
        }
        return result.toString();
    }

    /**
     * Appends a space-delimited token and records its half-open region.
     *
     * @param text the aggregate text builder
     * @param token the token spelling to append
     * @param starts the destination start-offset array
     * @param ends the destination end-offset array
     * @param index the destination slot
     */
    private static void appendRegion(@NotNull final StringBuilder text, @NotNull final String token,
                                     @NotNull final int[] starts, @NotNull final int[] ends, final int index) {
        if (index > 0) {
            text.append(' ');
        }
        starts[index] = text.length();
        text.append(token);
        ends[index] = text.length();
    }
}
