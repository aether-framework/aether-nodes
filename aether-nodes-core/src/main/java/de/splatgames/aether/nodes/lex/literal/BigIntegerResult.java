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

import java.math.BigInteger;
import java.util.Objects;

/**
 * Describes the value or first failure produced by digit-bounded arbitrary-precision integer decoding.
 *
 * <p>The permitted set is closed forever. Grammar failures use {@link IntegerResult.Problem}, so bounded and
 * arbitrary-precision decoding classify the same input consistently. All offsets are absolute UTF-16 indices into the
 * input string.
 *
 * <h2>Thread safety</h2>
 * Every implementation is an immutable record and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IntegerLiterals#parseBig(String, int, int, int, int, int)
 */
public sealed interface BigIntegerResult
        permits BigIntegerResult.Value, BigIntegerResult.Overflow, BigIntegerResult.Malformed {

    /**
     * Carries a successfully decoded non-negative arbitrary-precision value.
     *
     * @param value the decoded non-negative integer
     * @author Erik Pförtner
     * @since 0.1.0
     * @see IntegerLiterals#parseBig(String, int, int, int, int, int)
     */
    record Value(@NotNull BigInteger value) implements BigIntegerResult {

        /**
         * Validates and creates a value result.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code value} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Value {
            Objects.requireNonNull(value, "value");
            if (value.signum() < 0) {
                throw new IllegalArgumentException("value must not be negative: " + value);
            }
        }
    }

    /**
     * Identifies the first digit beyond the configured digit limit.
     *
     * <p>Leading zeros count as digits and separators do not. The offset therefore points to digit number
     * {@code maxDigits + 1} in the decoded range.
     *
     * @param offset the absolute UTF-16 offset of the first excess digit
     * @author Erik Pförtner
     * @since 0.1.0
     * @see IntegerLiterals#parseBig(String, int, int, int, int, int)
     */
    record Overflow(@Range(from = 0, to = Integer.MAX_VALUE) int offset) implements BigIntegerResult {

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
     * Identifies the first grammar problem in an arbitrary-precision integer range.
     *
     * <p>A malformed result takes precedence over the digit limit, even when an earlier prefix already exceeded it.
     *
     * @param offset the absolute UTF-16 offset of the problem; an empty range uses its start
     * @param problem the kind of integer grammar problem
     * @author Erik Pförtner
     * @since 0.1.0
     * @see IntegerResult.Problem
     */
    record Malformed(@Range(from = 0, to = Integer.MAX_VALUE) int offset,
                     @NotNull IntegerResult.Problem problem) implements BigIntegerResult {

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
}
