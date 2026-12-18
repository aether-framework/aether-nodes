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

package de.splatgames.aether.nodes.emit.literal;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Spells Java string, character and numeric literals without locale-dependent formatting.
 *
 * <h2>Strings</h2>
 * The ordinary string methods produce one Java string-literal token. Invisible and bidirectional formatting characters
 * use escapes, and {@code asciiOnly} additionally escapes every non-ASCII UTF-16 unit. The spelling safely handles
 * Java's pre-lexical Unicode-escape translation: line terminators and quotation marks always use dedicated short
 * escapes rather than a {@code \\uXXXX} escape. A backslash normally uses its short escape; immediately after a lone
 * high surrogate it uses the fixed-width octal escape {@code \134} to avoid javac's surrogate lookahead ambiguity.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=javaStringLiteral :
 * final String literal = JavaLiterals.string("Tab\there \"quoted\" \\ é ");
 * final String ascii = JavaLiterals.string("é", true);
 * return literal + " " + ascii;
 * }
 * <!-- @formatter:on -->
 *
 * <p>{@link #stringExpression(String, boolean)} splits values that javac cannot accept as one constant. A split result
 * is deliberately not a constant expression, so it cannot be used for annotation elements, {@code case} labels or
 * constant variables. The generated method must independently fit the JVM's 64-KiB code limit; each joined part needs
 * several bytecode bytes, which practically bounds one expression to a few thousand parts.
 *
 * <h2>Numeric values</h2>
 * Negative values are parenthesized so concatenating a subtraction operator with a literal never creates {@code --}.
 * NaN payloads are preserved through raw-bit conversion expressions. Canonical NaN, infinities and finite literals are
 * constant expressions; non-canonical NaN expressions are not. A JVM may quiet a signaling NaN during later arithmetic.
 *
 * <p>String operations are linear in the input's UTF-16 length. Numeric operations take constant time. Every generated
 * result is deterministic. The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LiteralDiagnostics
 */
public final class JavaLiterals {

    /**
     * Maximum modified UTF-8 payload of a class-file {@code CONSTANT_Utf8_info}.
     */
    public static final int MAX_CONSTANT_BYTES = 65_535;

    /**
     * Largest UTF-16 length javac accepts for one source-level string constant.
     */
    public static final int MAX_CONSTANT_LENGTH = 65_534;

    /**
     * Prefix that prevents a split expression from being folded back into one oversized constant.
     */
    @NotNull
    private static final String JOIN_PREFIX = "java.lang.String.join(\"\", ";

    /**
     * Prevents construction of the literal utility.
     */
    private JavaLiterals() {
        throw new AssertionError("no instances");
    }

    /**
     * Spells a Java string literal while retaining visible Unicode text.
     *
     * @param value the UTF-16 value to spell; lone surrogates are accepted and escaped
     * @return one double-quoted Java string literal
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the result would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String string(@NotNull final String value) {
        return string(value, false);
    }

    /**
     * Spells a Java string literal with optional ASCII-only output.
     *
     * <p>When {@code asciiOnly} is {@code true}, each non-ASCII UTF-16 unit uses an upper-case four-digit Unicode
     * escape; a supplementary code point therefore uses two escapes. Otherwise valid surrogate pairs remain verbatim
     * while a
     * lone surrogate is escaped.
     *
     * @param value the UTF-16 value to spell; lone surrogates are accepted and escaped
     * @param asciiOnly whether every non-ASCII UTF-16 unit must be escaped
     * @return one double-quoted Java string literal
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the result would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String string(@NotNull final String value, final boolean asciiOnly) {
        Objects.requireNonNull(value, "value");
        final int capacity = TextEscapes.checkedLength(measureQuoted(value, asciiOnly, '"'), "Java string");
        final StringBuilder result = new StringBuilder(capacity);
        appendQuoted(value, 0, value.length(), asciiOnly, '"', result);
        return result.toString();
    }

    /**
     * Spells a Java string expression, splitting values that javac cannot accept as one constant.
     *
     * @param value the UTF-16 value to spell; lone surrogates are accepted and escaped
     * @return a literal when it fits, otherwise a fully qualified {@code String.join} expression
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the result would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String stringExpression(@NotNull final String value) {
        return stringExpression(value, false);
    }

    /**
     * Spells a Java string expression with optional ASCII-only output and class-file-safe parts.
     *
     * <p>Parts are selected greedily, satisfy both source-level constant limits, and never split a surrogate pair. The
     * fully qualified join call cannot be captured by a generated or same-package type named {@code String}.
     *
     * @param value the UTF-16 value to spell; lone surrogates are accepted and escaped
     * @param asciiOnly whether every non-ASCII UTF-16 unit must be escaped
     * @return a literal when it fits, otherwise a fully qualified {@code String.join} expression
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the result would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String stringExpression(@NotNull final String value, final boolean asciiOnly) {
        Objects.requireNonNull(value, "value");
        if (fitsConstant(value)) {
            return string(value, asciiOnly);
        }

        final List<Integer> partEnds = new ArrayList<>();
        long measured = JOIN_PREFIX.length() + 1L;
        int partUnits = 0;
        int partBytes = 0;
        long partCharacters = 0;
        for (int index = 0; index < value.length();) {
            final char first = value.charAt(index);
            final boolean pair = Character.isHighSurrogate(first)
                    && index + 1 < value.length()
                    && Character.isLowSurrogate(value.charAt(index + 1));
            final int units = pair ? 2 : 1;
            final int bytes = modifiedUtf8Bytes(first) + (pair ? modifiedUtf8Bytes(value.charAt(index + 1)) : 0);
            if (partUnits > 0
                    && (partUnits + units > MAX_CONSTANT_LENGTH || partBytes + bytes > MAX_CONSTANT_BYTES)) {
                partEnds.add(index);
                measured += partCharacters + 2;
                partUnits = 0;
                partBytes = 0;
                partCharacters = 0;
            }
            partUnits += units;
            partBytes += bytes;
            partCharacters += escapedLengthAt(value, index, asciiOnly, '"');
            index += units;
        }
        partEnds.add(value.length());
        measured += partCharacters + 2L + (long) (partEnds.size() - 1) * 2L;

        final int capacity = TextEscapes.checkedLength(measured, "Java string expression");
        final StringBuilder result = new StringBuilder(capacity);
        result.append(JOIN_PREFIX);
        int start = 0;
        for (int part = 0; part < partEnds.size(); part++) {
            if (part > 0) {
                result.append(", ");
            }
            final int end = partEnds.get(part);
            appendQuoted(value, start, end, asciiOnly, '"', result);
            start = end;
        }
        return result.append(')').toString();
    }

    /**
     * Tests whether javac accepts the value as one source-level string constant.
     *
     * <p>Both the 65,534-UTF-16-unit source limit and the 65,535-byte modified-UTF-8 class-file limit apply. Code that
     * writes class files directly needs only {@link #MAX_CONSTANT_BYTES}.
     *
     * @param value the UTF-16 value to measure
     * @return {@code true} when one javac constant can contain the value
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(pure = true)
    public static boolean fitsConstant(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        return value.length() <= MAX_CONSTANT_LENGTH && modifiedUtf8Length(value) <= MAX_CONSTANT_BYTES;
    }

    /**
     * Measures the class-file modified-UTF-8 encoding of a Java string.
     *
     * <p>U+0000 uses two bytes, U+0001 through U+007F use one, U+0080 through U+07FF use two, and every other UTF-16
     * unit uses three. Surrogate pairs therefore use six bytes. The result saturates at {@link Integer#MAX_VALUE}.
     *
     * @param value the UTF-16 value to measure
     * @return the modified-UTF-8 byte count, or {@link Integer#MAX_VALUE} when the exact count is larger
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(pure = true)
    public static @Range(from = 0, to = Integer.MAX_VALUE) int modifiedUtf8Length(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        long length = 0;
        for (int index = 0; index < value.length(); index++) {
            length += modifiedUtf8Bytes(value.charAt(index));
            if (length >= Integer.MAX_VALUE) {
                return Integer.MAX_VALUE;
            }
        }
        return (int) length;
    }

    /**
     * Spells one Java character literal while retaining visible Unicode text.
     *
     * @param value the UTF-16 code unit to spell
     * @return one single-quoted Java character literal
     * @throws IllegalArgumentException if the result would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String character(final char value) {
        return character(value, false);
    }

    /**
     * Spells one Java character literal with optional ASCII-only output.
     *
     * <p>A surrogate code unit is legal in a Java character literal and is always escaped.
     *
     * @param value the UTF-16 code unit to spell
     * @param asciiOnly whether a non-ASCII unit must be escaped
     * @return one single-quoted Java character literal
     * @throws IllegalArgumentException if the result would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String character(final char value, final boolean asciiOnly) {
        final String text = String.valueOf(value);
        final int capacity = TextEscapes.checkedLength(measureQuoted(text, asciiOnly, '\''), "Java character");
        final StringBuilder result = new StringBuilder(capacity);
        appendQuoted(text, 0, text.length(), asciiOnly, '\'', result);
        return result.toString();
    }

    /**
     * Spells a decimal Java {@code int} literal safe beside a subtraction operator.
     *
     * @param value the integer value
     * @return the decimal spelling, parenthesized when negative
     */
    @NotNull
    @Contract(pure = true)
    public static String intLiteral(final int value) {
        final String digits = Integer.toString(value);
        return value < 0 ? '(' + digits + ')' : digits;
    }

    /**
     * Spells a decimal Java {@code long} literal safe beside a subtraction operator.
     *
     * @param value the long value
     * @return the decimal spelling with an {@code L} suffix, parenthesized when negative
     */
    @NotNull
    @Contract(pure = true)
    public static String longLiteral(final long value) {
        final String digits = Long.toString(value) + 'L';
        return value < 0 ? '(' + digits + ')' : digits;
    }

    /**
     * Spells a Java {@code double} expression that preserves the value's raw bits.
     *
     * @param value the floating-point value
     * @return an exact Java expression, including a raw-bit conversion for non-canonical NaN
     */
    @NotNull
    @Contract(pure = true)
    public static String doubleLiteral(final double value) {
        final long bits = Double.doubleToRawLongBits(value);
        if (bits == 0x7FF8000000000000L) {
            return "java.lang.Double.NaN";
        }
        if (Double.isNaN(value)) {
            final StringBuilder result = new StringBuilder(60);
            result.append("java.lang.Double.longBitsToDouble(0x");
            TextEscapes.appendHex(result, bits, 16, true);
            return result.append("L)").toString();
        }
        if (value == Double.POSITIVE_INFINITY) {
            return "java.lang.Double.POSITIVE_INFINITY";
        }
        if (value == Double.NEGATIVE_INFINITY) {
            return "java.lang.Double.NEGATIVE_INFINITY";
        }
        final String magnitude = Double.toString(Math.abs(value));
        return bits < 0 ? "(-" + magnitude + ')' : magnitude;
    }

    /**
     * Spells a Java {@code float} expression that preserves the value's raw bits.
     *
     * @param value the floating-point value
     * @return an exact Java expression, including a raw-bit conversion for non-canonical NaN
     */
    @NotNull
    @Contract(pure = true)
    public static String floatLiteral(final float value) {
        final int bits = Float.floatToRawIntBits(value);
        if (bits == 0x7FC00000) {
            return "java.lang.Float.NaN";
        }
        if (Float.isNaN(value)) {
            final StringBuilder result = new StringBuilder(50);
            result.append("java.lang.Float.intBitsToFloat(0x");
            TextEscapes.appendHex(result, bits & 0xFFFFFFFFL, 8, true);
            return result.append(')').toString();
        }
        if (value == Float.POSITIVE_INFINITY) {
            return "java.lang.Float.POSITIVE_INFINITY";
        }
        if (value == Float.NEGATIVE_INFINITY) {
            return "java.lang.Float.NEGATIVE_INFINITY";
        }
        final String magnitude = Float.toString(Math.abs(value)) + 'F';
        return bits < 0 ? "(-" + magnitude + ')' : magnitude;
    }

    /**
     * Measures one quoted Java literal exactly.
     *
     * @param value the content to measure
     * @param asciiOnly whether non-ASCII units are escaped
     * @param quote the delimiting quotation mark
     * @return the exact character count including delimiters
     */
    private static long measureQuoted(@NotNull final String value, final boolean asciiOnly, final char quote) {
        long length = 2;
        for (int index = 0; index < value.length();) {
            length += escapedLengthAt(value, index, asciiOnly, quote);
            index += isPairAt(value, index) ? 2 : 1;
        }
        return length;
    }

    /**
     * Measures the spelling beginning at one UTF-16 index.
     *
     * @param value the complete value
     * @param index the UTF-16 index to measure
     * @param asciiOnly whether non-ASCII units are escaped
     * @param quote the delimiting quotation mark
     * @return the exact number of output characters for the unit or pair
     */
    private static int escapedLengthAt(@NotNull final String value, final int index, final boolean asciiOnly,
                                       final char quote) {
        final char character = value.charAt(index);
        if (isPairAt(value, index)) {
            return asciiOnly ? 12 : 2;
        }
        if (character == '\\') {
            return needsOctalBackslash(value, index) ? 4 : 2;
        }
        if (character == '\b' || character == '\t' || character == '\n' || character == '\f'
                || character == '\r' || character == quote) {
            return 2;
        }
        if (TextEscapes.isInvisible(character) || (asciiOnly && character >= 0x80)) {
            return 6;
        }
        return 1;
    }

    /**
     * Appends one complete quoted Java literal over a bounded input range.
     *
     * @param value the complete value
     * @param start the inclusive UTF-16 start
     * @param end the exclusive UTF-16 end
     * @param asciiOnly whether non-ASCII units are escaped
     * @param quote the delimiting quotation mark
     * @param out the exactly sized destination
     */
    private static void appendQuoted(@NotNull final String value, final int start, final int end,
                                     final boolean asciiOnly, final char quote, @NotNull final StringBuilder out) {
        out.append(quote);
        for (int index = start; index < end;) {
            final char character = value.charAt(index);
            if (isPairAt(value, index)) {
                final char low = value.charAt(index + 1);
                if (asciiOnly) {
                    appendUnicode(character, out);
                    appendUnicode(low, out);
                } else {
                    out.append(character).append(low);
                }
                index += 2;
                continue;
            }
            switch (character) {
                case '\b' -> out.append("\\b");
                case '\t' -> out.append("\\t");
                case '\n' -> out.append("\\n");
                case '\f' -> out.append("\\f");
                case '\r' -> out.append("\\r");
                case '\\' -> out.append(needsOctalBackslash(value, index) ? "\\134" : "\\\\");
                default -> {
                    if (character == quote) {
                        out.append('\\').append(character);
                    } else if (TextEscapes.isInvisible(character) || (asciiOnly && character >= 0x80)) {
                        appendUnicode(character, out);
                    } else {
                        out.append(character);
                    }
                }
            }
            index++;
        }
        out.append(quote);
    }

    /**
     * Tests whether a backslash follows a lone high surrogate escaped by the same literal.
     *
     * <p>javac looks ahead after a high-surrogate Unicode escape for a low surrogate. A following short backslash
     * escape can then change the eligibility of a later {@code \\u} sequence and make otherwise valid source fail.
     * The fixed-width octal spelling breaks that interaction while retaining the same UTF-16 value.
     *
     * @param value the complete input
     * @param index the index of a backslash
     * @return whether the backslash needs the octal spelling {@code \134}
     */
    private static boolean needsOctalBackslash(@NotNull final String value, final int index) {
        return index > 0 && Character.isHighSurrogate(value.charAt(index - 1));
    }

    /**
     * Tests whether the index starts a well-formed surrogate pair.
     *
     * @param value the complete input
     * @param index the UTF-16 index to inspect
     * @return {@code true} when two units at the index form a pair
     */
    private static boolean isPairAt(@NotNull final String value, final int index) {
        return Character.isHighSurrogate(value.charAt(index))
                && index + 1 < value.length()
                && Character.isLowSurrogate(value.charAt(index + 1));
    }

    /**
     * Appends one upper-case four-digit Unicode escape.
     *
     * @param character the UTF-16 unit to escape
     * @param out the destination builder
     */
    private static void appendUnicode(final char character, @NotNull final StringBuilder out) {
        out.append("\\u");
        TextEscapes.appendHex(out, character, 4, true);
    }

    /**
     * Returns the modified-UTF-8 width of one UTF-16 code unit.
     *
     * @param character the code unit to measure
     * @return one, two or three bytes
     */
    private static int modifiedUtf8Bytes(final char character) {
        if (character == 0 || (character >= 0x80 && character <= 0x7FF)) {
            return 2;
        }
        return character <= 0x7F ? 1 : 3;
    }
}
