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

package de.splatgames.aether.nodes.lex.literal;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes the value, range failure or first grammar failure produced by floating-point decoding.
 *
 * <p>The permitted set and the constants of {@link Problem} are closed forever. Callers may therefore handle every
 * outcome with an exhaustive pattern switch. All offsets are absolute UTF-16 indices into the input string.
 *
 * <h2>Thread safety</h2>
 * Every implementation is an immutable record and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FloatLiterals#parseDouble(String, int, int, int, boolean)
 */
public sealed interface FloatResult permits FloatResult.Value, FloatResult.OutOfRange, FloatResult.Malformed {

    /**
     * Carries a finite, non-negative decoded binary64 value.
     *
     * <p>Positive zero and non-zero subnormal values are valid. Negative zero is rejected because literal signs belong
     * to the surrounding language grammar rather than the literal range.
     *
     * @param value the finite decoded value with a clear sign bit
     * @author Erik Pförtner
     * @since 0.1.0
     * @see FloatLiterals#parseDouble(String, int, int, int, boolean)
     */
    record Value(double value) implements FloatResult {

        /**
         * Validates and creates a value result.
         *
         * @throws IllegalArgumentException if {@code value} is non-finite or has its sign bit set
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Value {
            if (!Double.isFinite(value) || Double.doubleToRawLongBits(value) < 0L) {
                throw new IllegalArgumentException("value must be finite and not negative: " + value);
            }
        }
    }

    /**
     * Identifies a syntactically valid literal whose nearest binary64 value lies outside the accepted range.
     *
     * <p>A too-large literal rounds to infinity. A too-small literal has a non-zero significand but rounds to positive
     * zero; a non-zero subnormal value is successful. The offset is the start of the decoded literal range.
     *
     * @param tooLarge {@code true} for overflow to infinity, {@code false} for underflow to zero
     * @param offset the absolute UTF-16 start offset of the literal
     * @author Erik Pförtner
     * @since 0.1.0
     * @see FloatLiterals#parseDouble(String, int, int, int, boolean)
     */
    record OutOfRange(boolean tooLarge,
                      @Range(from = 0, to = Integer.MAX_VALUE) int offset) implements FloatResult {

        /**
         * Validates and creates an out-of-range result.
         *
         * @throws IllegalArgumentException if {@code offset} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OutOfRange {
            if (offset < 0) {
                throw new IllegalArgumentException("offset must not be negative: " + offset);
            }
        }
    }

    /**
     * Identifies the first grammar problem in a floating-point literal range.
     *
     * <p>When produced by {@link FloatLiterals#parseDouble(String, int, int, int, boolean)}, {@link Problem#EMPTY}
     * and {@link Problem#HEX_NOT_ALLOWED} use the decode start; {@link Problem#INVALID_DIGIT} and
     * {@link Problem#MISPLACED_SEPARATOR} use the offending code unit. {@link Problem#MISSING_EXPONENT_DIGITS} uses the
     * exponent marker, or the decode end when a hexadecimal literal has no exponent marker.
     *
     * @param offset the absolute UTF-16 offset identified by the problem
     * @param problem the kind of floating-point grammar problem
     * @author Erik Pförtner
     * @since 0.1.0
     * @see FloatLiterals#parseDouble(String, int, int, int, boolean)
     */
    record Malformed(@Range(from = 0, to = Integer.MAX_VALUE) int offset,
                     @NotNull Problem problem) implements FloatResult {

        /**
         * Validates and creates a malformed result.
         *
         * @throws IllegalArgumentException if {@code offset} is negative
         * @throws NullPointerException if {@code problem} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Malformed {
            if (offset < 0) {
                throw new IllegalArgumentException("offset must not be negative: " + offset);
            }
            Objects.requireNonNull(problem, "problem");
        }
    }

    /**
     * Classifies floating-point grammar failures.
     *
     * <p>The constant set is closed forever so callers may use exhaustive switches.
     *
     * <h2>Thread safety</h2>
     * Enum constants are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Malformed
     */
    enum Problem {

        /**
         * Indicates an empty range or a spelling with no significand digit; the decoder reports the range start.
         */
        EMPTY,

        /**
         * Indicates a character not admitted at its position in the selected grammar.
         * The decoder reports that character.
         */
        INVALID_DIGIT,

        /**
         * Indicates a separator not placed singly between digits of the same run; the decoder reports that separator.
         */
        MISPLACED_SEPARATOR,

        /**
         * Indicates an exponent marker without decimal exponent digits or a hexadecimal literal without an exponent.
         * The decoder reports the marker, or the range end when a hexadecimal marker is absent.
         */
        MISSING_EXPONENT_DIGITS,

        /**
         * Indicates a hexadecimal prefix when hexadecimal floating-point literals are disabled.
         * The decoder reports the range start.
         */
        HEX_NOT_ALLOWED
    }
}
