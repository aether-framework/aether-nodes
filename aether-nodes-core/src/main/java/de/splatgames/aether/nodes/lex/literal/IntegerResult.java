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
 * Describes the value or first failure produced by bounded integer decoding.
 *
 * <p>The permitted set and the constants of {@link Problem} are closed forever. Callers may therefore handle every
 * outcome with an exhaustive pattern switch. All offsets are absolute UTF-16 indices into the string supplied to the
 * decoder, including when only a sub-range was decoded.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=integerLiteral :
 * final String literal = "0xFF_FF";
 * final IntegerResult result = IntegerLiterals.parseLong(
 *         literal, 2, literal.length(), 16, '_', false);
 * final long value = switch (result) {
 *     case IntegerResult.Value(final long bits) -> bits;
 *     case IntegerResult.Overflow(final int offset) ->
 *             throw new IllegalStateException("integer overflow at " + offset);
 *     case IntegerResult.Malformed(final int offset, final IntegerResult.Problem problem) ->
 *             throw new IllegalStateException("malformed integer at " + offset + ": " + problem);
 * };
 * // 65535
 * return value;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Every implementation is an immutable record and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IntegerLiterals#parseLong(String, int, int, int, int, boolean)
 */
public sealed interface IntegerResult
        permits IntegerResult.Value, IntegerResult.Overflow, IntegerResult.Malformed {

    /**
     * Carries the successfully decoded 64-bit pattern.
     *
     * <p>Signed decoding produces a value from zero through {@link Long#MAX_VALUE}. Unsigned decoding uses all 64 bits
     * for a value from zero through 2<sup>64</sup> - 1; callers inspect it with methods such as
     * {@link Long#toUnsignedString(long)} and {@link Long#compareUnsigned(long, long)}.
     *
     * @param bits the decoded signed value or unsigned 64-bit pattern
     * @author Erik Pförtner
     * @since 0.1.0
     * @see IntegerLiterals#parseLong(String, int, int, int, int, boolean)
     */
    record Value(long bits) implements IntegerResult {
    }

    /**
     * Identifies the first digit that cannot be accumulated in the selected 64-bit range.
     *
     * @param offset the absolute UTF-16 offset of the overflowing digit
     * @author Erik Pförtner
     * @since 0.1.0
     * @see IntegerLiterals#parseLong(String, int, int, int, int, boolean)
     */
    record Overflow(@Range(from = 0, to = Integer.MAX_VALUE) int offset) implements IntegerResult {

        /**
         * Validates and creates an overflow result.
         *
         * @throws IllegalArgumentException if {@code offset} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Overflow {
            if (offset < 0) {
                throw new IllegalArgumentException("offset must not be negative: " + offset);
            }
        }
    }

    /**
     * Identifies the first grammar problem in an integer literal range.
     *
     * <p>A malformed result takes precedence over overflow, even when an earlier prefix already exceeded the target
     * range.
     *
     * @param offset the absolute UTF-16 offset of the problem; an empty range uses its start
     * @param problem the kind of grammar problem
     * @author Erik Pförtner
     * @since 0.1.0
     * @see IntegerLiterals#parseLong(String, int, int, int, int, boolean)
     */
    record Malformed(@Range(from = 0, to = Integer.MAX_VALUE) int offset,
                     @NotNull Problem problem) implements IntegerResult {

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
     * Classifies integer grammar failures.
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
         * Indicates that the decoded range contains no character.
         */
        EMPTY,

        /**
         * Indicates a character that is neither an ASCII digit of the radix nor a valid separator.
         */
        INVALID_DIGIT,

        /**
         * Indicates a separator not placed singly between digits of the same run.
         */
        MISPLACED_SEPARATOR
    }
}
