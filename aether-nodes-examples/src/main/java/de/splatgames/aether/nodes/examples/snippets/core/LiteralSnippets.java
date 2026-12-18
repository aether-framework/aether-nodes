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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.lex.literal.BigIntegerResult;
import de.splatgames.aether.nodes.lex.literal.EscapeSyntax;
import de.splatgames.aether.nodes.lex.literal.Escapes;
import de.splatgames.aether.nodes.lex.literal.FloatLiterals;
import de.splatgames.aether.nodes.lex.literal.FloatResult;
import de.splatgames.aether.nodes.lex.literal.IntegerLiterals;
import de.splatgames.aether.nodes.lex.literal.IntegerResult;
import org.jetbrains.annotations.NotNull;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/**
 * Supplies complete literal-decoding examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LiteralSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private LiteralSnippets() {
    }

    /**
     * Skips a hexadecimal prefix and handles every bounded result exhaustively.
     *
     * @return {@code 65535}
     * @throws IllegalStateException if the fixed example literal is not valid and in range
     */
    public static long integerLiteral() {
        // @formatter:off
        // @start region="integerLiteral"
        final String literal = "0xFF_FF";
        final IntegerResult result = IntegerLiterals.parseLong(
                literal, 2, literal.length(), 16, '_', false);
        final long value = switch (result) {
            case IntegerResult.Value(final long bits) -> bits;
            case IntegerResult.Overflow(final int offset) ->
                    throw new IllegalStateException("integer overflow at " + offset);
            case IntegerResult.Malformed(final int offset, final IntegerResult.Problem problem) ->
                    throw new IllegalStateException("malformed integer at " + offset + ": " + problem);
        };
        // 65535
        return value;
        // @end
        // @formatter:on
    }

    /**
     * Decodes the magnitude accepted when a unary minus produces the signed minimum value.
     *
     * @return {@link Long#MIN_VALUE}
     * @throws IllegalStateException if the fixed example magnitude is malformed or outside the negatable range
     */
    public static long negatedLiteral() {
        // @formatter:off
        // @start region="negatedLiteral"
        final String digits = "9223372036854775808";
        final IntegerResult result = IntegerLiterals.parseLong(
                digits, 0, digits.length(), 10, -1, true);
        final long bits = switch (result) {
            case IntegerResult.Value(final long value) -> value;
            case IntegerResult.Overflow(final int offset) ->
                    throw new IllegalStateException("integer overflow at " + offset);
            case IntegerResult.Malformed(final int offset, final IntegerResult.Problem problem) ->
                    throw new IllegalStateException("malformed integer at " + offset + ": " + problem);
        };
        if (Long.compareUnsigned(bits, Long.MIN_VALUE) <= 0) {
            return -bits;
        }
        throw new IllegalStateException("magnitude is too large to negate");
        // @end
        // @formatter:on
    }

    /**
     * Decodes a separated arbitrary-precision decimal value.
     *
     * @return {@code 123456789012345678901}
     * @throws IllegalStateException if the fixed example literal is malformed or exceeds its digit bound
     */
    @NotNull
    public static BigInteger bigInteger() {
        // @formatter:off
        // @start region="bigInteger"
        final String literal = "123_456_789_012_345_678_901";
        final BigIntegerResult result = IntegerLiterals.parseBig(
                literal, 0, literal.length(), 10, '_', 64);
        final BigInteger value = switch (result) {
            case BigIntegerResult.Value(final BigInteger decoded) -> decoded;
            case BigIntegerResult.Overflow(final int offset) ->
                    throw new IllegalStateException("digit limit exceeded at " + offset);
            case BigIntegerResult.Malformed(final int offset, final IntegerResult.Problem problem) ->
                    throw new IllegalStateException("malformed integer at " + offset + ": " + problem);
        };
        // 123456789012345678901
        return value;
        // @end
        // @formatter:on
    }

    /**
     * Decodes a separated decimal floating-point literal.
     *
     * @return {@code 123.45}
     * @throws IllegalStateException if the fixed example literal is malformed or out of range
     */
    public static double floatLiteral() {
        // @formatter:off
        // @start region="floatLiteral"
        final String literal = "1_234.5e-1";
        final FloatResult result = FloatLiterals.parseDouble(literal, 0, literal.length(), '_', false);
        final double value = switch (result) {
            case FloatResult.Value(final double decoded) -> decoded;
            case FloatResult.OutOfRange(final boolean tooLarge, final int offset) ->
                    throw new IllegalStateException("floating-point range failure at " + offset + ": " + tooLarge);
            case FloatResult.Malformed(final int offset, final FloatResult.Problem problem) ->
                    throw new IllegalStateException("malformed floating point at " + offset + ": " + problem);
        };
        // 123.45
        return value;
        // @end
        // @formatter:on
    }

    /**
     * Decodes the same floating-point value within documentation-page width.
     *
     * <p>Shows the same decoding as {@link #floatLiteral()} with exception details on continuation lines.
     *
     * @return {@code 123.45}
     * @throws IllegalStateException if the fixed example literal is malformed or out of range
     */
    public static double floatLiteralValue() {
        // @formatter:off
        // @start region="floatLiteralValue"
        final String literal = "1_234.5e-1";
        final FloatResult result = FloatLiterals.parseDouble(literal, 0, literal.length(), '_', false);
        final double value = switch (result) {
            case FloatResult.Value(final double decoded) -> decoded;
            case FloatResult.OutOfRange(final boolean tooLarge, final int offset) ->
                    throw new IllegalStateException("floating-point range failure at " + offset
                            + ": " + tooLarge);
            case FloatResult.Malformed(final int offset, final FloatResult.Problem problem) ->
                    throw new IllegalStateException("malformed floating point at " + offset
                            + ": " + problem);
        };
        return value;
        // @end
        // @formatter:on
    }

    /**
     * Decodes Java-like escapes while preserving and collecting one unknown sequence.
     *
     * @return the decoded content containing one preserved unknown escape
     * @throws IllegalStateException if the fixed example reports a different problem
     */
    @NotNull
    public static String escapes() {
        // @formatter:off
        // @start region="escapes"
        final String source = "greeting = \"Hello,\\tworld\\q\\u0021\";";
        final List<String> problems = new ArrayList<>();
        final String decoded = Escapes.decode(source, 12, 33, EscapeSyntax.javaLike(),
                (start, end, problem) -> problems.add(problem + " at " + start + ".." + end));
        if (!problems.equals(List.of("UNKNOWN_ESCAPE at 25..27"))) {
            throw new IllegalStateException("unexpected escape reports: " + problems);
        }
        // decoded is "Hello,<TAB>world\q!"; the malformed escape is preserved.
        return decoded;
        // @end
        // @formatter:on
    }

    /**
     * Builds a small custom escape set for quoted configuration values.
     *
     * @return the decoded path containing one preserved unknown escape
     * @throws IllegalStateException if the fixed example reports a different problem
     */
    @NotNull
    public static String customEscapes() {
        // @formatter:off
        // @start region="customEscapes"
        final EscapeSyntax gitConfig = EscapeSyntax.none()
                .withSimple('"', '"')
                .withSimple('\\', '\\')
                .withSimple('n', '\n')
                .withSimple('t', '\t')
                .withSimple('b', '\b');
        final String source = "path = \"C:\\\\tools\\x\"";
        final List<String> problems = new ArrayList<>();
        final String decoded = Escapes.decode(source, 8, 19, gitConfig,
                (start, end, problem) -> problems.add(problem + " at " + start + ".." + end));
        if (!problems.equals(List.of("UNKNOWN_ESCAPE at 17..19"))) {
            throw new IllegalStateException("unexpected escape reports: " + problems);
        }
        // decoded is "C:\tools\x"; the unknown escape remains verbatim.
        return decoded;
        // @end
        // @formatter:on
    }
}
