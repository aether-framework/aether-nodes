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

package de.splatgames.aether.nodes.lex;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Describes the lexical extent accepted by a {@link RuleLexer.Builder#number(NumberShape,
 * de.splatgames.aether.nodes.kind.SyntaxKind) number rule}.
 *
 * <p>The default accepts decimal integers. Copies may additionally accept one digit separator, the conventional
 * {@code 0x}, {@code 0o} and {@code 0b} radix prefixes, a decimal fraction, a decimal exponent and a bounded set of
 * suffixes. Signs and a leading decimal point never belong to a number token. A number rule absorbs an adjacent run of
 * ASCII letters, digits or the configured separator when that run is not part of the selected shape and reports
 * {@code AN0104}; consequently, {@code 1else} is one malformed number rather than two tokens.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=numberShapes :
 * final NumberShape shape = NumberShape.decimalInteger()
 *         .withSeparator('_')
 *         .withRadixPrefixes()
 *         .withSuffixes("L", "u8");
 * return shape.toString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Normalization</h2>
 * Suffixes are copied and sorted by descending UTF-16 length, then lexicographically. Structural equality therefore
 * does not depend on the order supplied by the caller, and a number rule always tests the longest suffix first.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Every {@code with*} method returns a new value, including when the selected
 * setting already has the requested value. {@link #decimalInteger()} returns a shared immutable instance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RuleLexer
 */
public final class NumberShape {

    /**
     * Maximum number of suffix spellings retained by one shape.
     */
    private static final int MAX_SUFFIXES = 32;

    /**
     * Maximum UTF-16 length of one suffix spelling.
     */
    private static final int MAX_SUFFIX_LENGTH = 16;

    /**
     * Shared decimal-integer shape with every optional feature disabled.
     */
    @NotNull
    private static final NumberShape DECIMAL_INTEGER = new NumberShape(-1, false, false, false, List.of());

    /**
     * Separator UTF-16 unit, or {@code -1} when separators are disabled.
     */
    private final int separator;

    /**
     * Whether conventional binary, octal and hexadecimal prefixes are accepted.
     */
    private final boolean radixPrefixes;

    /**
     * Whether a decimal point followed by at least one digit is accepted.
     */
    private final boolean fraction;

    /**
     * Whether a decimal exponent is accepted.
     */
    private final boolean exponent;

    /**
     * Normalized suffix spellings in longest-match order.
     */
    @NotNull
    private final List<String> suffixes;

    /**
     * Creates one immutable, already normalized shape.
     *
     * @param separator the separator unit, or {@code -1}
     * @param radixPrefixes whether radix prefixes are accepted
     * @param fraction whether decimal fractions are accepted
     * @param exponent whether decimal exponents are accepted
     * @param suffixes the immutable normalized suffix list
     */
    private NumberShape(final int separator, final boolean radixPrefixes, final boolean fraction,
                        final boolean exponent, @NotNull final List<String> suffixes) {
        this.separator = separator;
        this.radixPrefixes = radixPrefixes;
        this.fraction = fraction;
        this.exponent = exponent;
        this.suffixes = suffixes;
    }

    /**
     * Returns the shared shape for unsigned decimal integer extents.
     *
     * <p>The shape has no separator, radix prefix, fraction, exponent or suffix. The returned instance is shared and
     * immutable.
     *
     * @return the shared decimal-integer shape
     */
    @NotNull
    @Contract(pure = true)
    public static NumberShape decimalInteger() {
        return DECIMAL_INTEGER;
    }

    /**
     * Returns a copy accepting one separator between digits.
     *
     * <p>Separator placement is validated while a number is scanned. A leading, trailing or repeated separator makes
     * that token malformed and reports {@code AN0104}. ASCII hexadecimal digits, decimal syntax characters, line
     * terminators and surrogate units cannot be separators. Underscore and apostrophe are conventional choices.
     *
     * @param separator the separator UTF-16 unit
     * @return a new shape with the selected separator
     * @throws IllegalArgumentException if {@code separator} is an ASCII hexadecimal digit, {@code '.'}, {@code '+'},
     *         {@code '-'}, LF, CR or a surrogate
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public NumberShape withSeparator(final char separator) {
        if (CharClass.ASCII_HEX_DIGIT.contains(separator)
                || separator == '.' || separator == '+' || separator == '-'
                || separator == '\n' || separator == '\r' || Character.isSurrogate(separator)) {
            throw new IllegalArgumentException("invalid number separator U+" + hex(separator));
        }
        return new NumberShape(separator, this.radixPrefixes, this.fraction, this.exponent, this.suffixes);
    }

    /**
     * Returns a copy accepting {@code 0x}, {@code 0o} and {@code 0b} prefixes in either letter case.
     *
     * <p>A prefix without a digit and a digit outside its radix are retained in one token and reported as malformed
     * with {@code AN0104}.
     *
     * @return a new shape with conventional radix prefixes enabled
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public NumberShape withRadixPrefixes() {
        return new NumberShape(this.separator, true, this.fraction, this.exponent, this.suffixes);
    }

    /**
     * Returns a copy accepting a decimal fraction after at least one decimal digit.
     *
     * <p>The decimal point is consumed only when an ASCII digit follows it. This preserves punctuation in inputs such
     * as {@code 1..2}, {@code 1.} and {@code 1.method}. Fractions do not apply to radix-prefixed numbers.
     *
     * @return a new shape with decimal fractions enabled
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public NumberShape withFraction() {
        return new NumberShape(this.separator, this.radixPrefixes, true, this.exponent, this.suffixes);
    }

    /**
     * Returns a copy accepting a decimal exponent introduced by {@code e} or {@code E}.
     *
     * <p>An optional sign may follow the marker. A missing exponent digit retains the marker and sign in the token and
     * reports {@code AN0104}. Exponents do not apply to radix-prefixed numbers.
     *
     * @return a new shape with decimal exponents enabled
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public NumberShape withExponent() {
        return new NumberShape(this.separator, this.radixPrefixes, this.fraction, true, this.suffixes);
    }

    /**
     * Returns a copy replacing the accepted number suffixes.
     *
     * <p>The array and its elements are copied. Suffixes are matched exactly and case-sensitively in longest-first
     * order. An empty argument list clears the suffix set. Directly adjacent ASCII letters, digits or separators left
     * after suffix matching remain part of the number and make it malformed with {@code AN0104}.
     *
     * @param suffixes zero to 32 distinct, non-empty suffixes of at most 16 UTF-16 units each
     * @return a new shape with a normalized suffix snapshot
     * @throws NullPointerException if {@code suffixes} or an element is {@code null}
     * @throws IllegalArgumentException if there are more than 32 suffixes, a suffix is empty, longer than 16 UTF-16
     *         units, contains LF or CR, or duplicates another suffix
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public NumberShape withSuffixes(@NotNull final String... suffixes) {
        Objects.requireNonNull(suffixes, "suffixes");
        if (suffixes.length > MAX_SUFFIXES) {
            throw new IllegalArgumentException("number suffix count exceeds 32: " + suffixes.length);
        }
        final String[] normalized = suffixes.clone();
        for (int index = 0; index < normalized.length; index++) {
            final String suffix = Objects.requireNonNull(normalized[index], "suffixes[" + index + "]");
            if (suffix.isEmpty()) {
                throw new IllegalArgumentException("number suffix must not be empty at index " + index);
            }
            if (suffix.length() > MAX_SUFFIX_LENGTH) {
                throw new IllegalArgumentException("number suffix exceeds 16 UTF-16 units at index " + index);
            }
            if (suffix.indexOf('\n') >= 0 || suffix.indexOf('\r') >= 0) {
                throw new IllegalArgumentException("number suffix contains a line terminator at index " + index);
            }
        }
        Arrays.sort(normalized, Comparator.comparingInt(String::length).reversed().thenComparing(String::compareTo));
        for (int index = 1; index < normalized.length; index++) {
            if (normalized[index - 1].equals(normalized[index])) {
                throw new IllegalArgumentException("duplicate number suffix: " + normalized[index]);
            }
        }
        return new NumberShape(this.separator, this.radixPrefixes, this.fraction, this.exponent,
                List.of(normalized));
    }

    /**
     * Returns the configured separator unit for package scanners.
     *
     * @return the separator value, or {@code -1} when disabled
     */
    @Contract(pure = true)
    int separator() {
        return this.separator;
    }

    /**
     * Reports whether conventional radix prefixes are enabled.
     *
     * @return {@code true} when radix prefixes are accepted
     */
    @Contract(pure = true)
    boolean radixPrefixes() {
        return this.radixPrefixes;
    }

    /**
     * Reports whether decimal fractions are enabled.
     *
     * @return {@code true} when fractions are accepted
     */
    @Contract(pure = true)
    boolean fraction() {
        return this.fraction;
    }

    /**
     * Reports whether decimal exponents are enabled.
     *
     * @return {@code true} when exponents are accepted
     */
    @Contract(pure = true)
    boolean exponent() {
        return this.exponent;
    }

    /**
     * Returns normalized suffixes in longest-match order for package scanners.
     *
     * @return the immutable normalized suffix list
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<String> suffixes() {
        return this.suffixes;
    }

    /**
     * Compares all lexical settings after suffix normalization.
     *
     * @param other the candidate value
     * @return {@code true} when every setting and suffix is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final NumberShape shape)) {
            return false;
        }
        return this.separator == shape.separator
                && this.radixPrefixes == shape.radixPrefixes
                && this.fraction == shape.fraction
                && this.exponent == shape.exponent
                && this.suffixes.equals(shape.suffixes);
    }

    /**
     * Hashes the separator, all option bits and the normalized suffix list.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        final int flagBits = (this.radixPrefixes ? 1 : 0)
                | (this.fraction ? 1 << 1 : 0)
                | (this.exponent ? 1 << 2 : 0);
        return 31 * (31 * (31 * Integer.hashCode(this.separator) + flagBits) + this.suffixes.hashCode());
    }

    /**
     * Returns every setting in a bounded deterministic form.
     *
     * @return the separator, option bits and normalized suffixes
     */
    @NotNull
    @Override
    public String toString() {
        final String separatorText;
        if (this.separator < 0) {
            separatorText = "none";
        } else {
            final StringBuilder escaped = new StringBuilder(8);
            DumpEscapes.append(escaped, Character.toString((char) this.separator), 0, 1);
            separatorText = "'" + escaped + "'";
        }
        return "NumberShape[separator=" + separatorText
                + ", radixPrefixes=" + this.radixPrefixes
                + ", fraction=" + this.fraction
                + ", exponent=" + this.exponent
                + ", suffixes=" + this.suffixes + "]";
    }

    /**
     * Formats a UTF-16 unit as at least four upper-case hexadecimal digits.
     *
     * @param value the unsigned character value
     * @return the padded hexadecimal digits
     */
    @NotNull
    private static String hex(final char value) {
        final String digits = Integer.toHexString(value).toUpperCase(java.util.Locale.ROOT);
        return "0".repeat(Math.max(0, 4 - digits.length())) + digits;
    }
}
