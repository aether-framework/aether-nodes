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

package de.splatgames.aether.nodes.runtime.determinism;

import de.splatgames.aether.nodes.runtime.AllocationLimitExceeded;
import de.splatgames.aether.nodes.runtime.EvaluationAbort;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Locale;
import java.util.Objects;

/**
 * Provides locale-independent guest text conversion and allocation-charged repetition.
 *
 * <p>Numeric formatting uses the JDK's locale-independent canonical decimal spellings. Case conversion always uses
 * {@link Locale#ROOT}; it is case mapping rather than Unicode case folding and can change both length and offsets.
 * Repetition charges the result's UTF-16 length before constructing it and refuses lengths that could make
 * {@link String#repeat(int)} raise a virtual-machine resource error.
 *
 * <h2>Charged repetition</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=chargedRepeat :
 * final ExecutionContext context = ExecutionContext.builder()
 *         .limits(ExecutionLimits.UNLIMITED)
 *         .build();
 * final String repeated = GuestText.repeat("ab", 3L, context);
 * return repeated + " " + context.allocationUnitsUsed();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The operations are stateless and thread-safe. A supplied execution context retains its own thread-confinement
 * contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GuestMath
 * @see ExecutionContext
 */
public final class GuestText {

    /**
     * Maximum repeated UTF-16 length accepted before calling {@link String#repeat(int)}.
     *
     * <p>The value is {@code (Integer.MAX_VALUE - 8) / 2}. It applies independently of a string's internal coder so
     * Latin-1 and UTF-16 inputs receive the same deterministic bound.
     */
    public static final int MAX_REPEAT_LENGTH = 1_073_741_819;

    /**
     * Prevents construction of the stateless operation container.
     */
    private GuestText() {
        throw new AssertionError("no instances");
    }

    /**
     * Formats a floating-point value with the JDK's shortest round-trip decimal representation.
     *
     * <p>Notable spellings include {@code NaN}, {@code Infinity}, {@code -Infinity}, {@code -0.0}, {@code 1.0E7},
     * {@code 0.001} and {@code 2.0E23}. A language may post-process the returned spelling when its surface syntax uses
     * different names or exponent notation.
     *
     * @param value the floating-point value
     * @return the locale-independent shortest round-trip representation
     */
    @NotNull
    @Contract(pure = true)
    public static String formatDouble(final double value) {
        return Double.toString(value);
    }

    /**
     * Formats a signed 64-bit value as an ungrouped decimal integer.
     *
     * @param value the integer value
     * @return the locale-independent decimal representation
     */
    @NotNull
    @Contract(pure = true)
    public static String formatLong(final long value) {
        return Long.toString(value);
    }

    /**
     * Converts text to lower case using {@link Locale#ROOT}.
     *
     * <p>The operation is not Unicode case folding. The result can grow, such as the mapping of U+0130 to two UTF-16
     * units, and input offsets need not identify corresponding output units. The operation does not charge allocation;
     * a language that accounts for case-mapped strings charges its chosen units separately.
     *
     * @param text the text to map
     * @return the root-locale lower-case mapping
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String lowerCase(@NotNull final String text) {
        return Objects.requireNonNull(text, "text").toLowerCase(Locale.ROOT);
    }

    /**
     * Converts text to upper case using {@link Locale#ROOT}.
     *
     * <p>The operation is not Unicode case folding. The result can require up to three times the input UTF-16 length,
     * and input offsets need not identify corresponding output units. The operation does not charge allocation; a
     * language that accounts for case-mapped strings charges its chosen units separately.
     *
     * @param text the text to map
     * @return the root-locale upper-case mapping
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String upperCase(@NotNull final String text) {
        return Objects.requireNonNull(text, "text").toUpperCase(Locale.ROOT);
    }

    /**
     * Repeats text after charging the full result length to an execution context.
     *
     * <p>The charge is the result's UTF-16 length and occurs before any result allocation. A charge rejected by the
     * context reports {@code AN0653} through {@link AllocationLimitExceeded} and leaves the allocation counter
     * unchanged. An accepted charge is not refunded when the deterministic implementation limit is exceeded. The
     * operation consumes
     * no execution steps. Empty text and a zero count both return the empty string after a zero-unit charge.
     *
     * @param text the text to repeat
     * @param count the non-negative repetition count
     * @param context the context charged for the result length
     * @return the repeated text
     * @throws NullPointerException if {@code text} or {@code context} is {@code null}
     * @throws IllegalArgumentException if {@code count} is negative
     * @throws AllocationLimitExceeded if the result length exceeds the context's allocation limit
     * @throws EvaluationAbort if the context was already poisoned
     * @throws ArithmeticException if the charged result length exceeds {@link #MAX_REPEAT_LENGTH}
     */
    @NotNull
    public static String repeat(@NotNull final String text,
                                @Range(from = 0, to = Long.MAX_VALUE) final long count,
                                @NotNull final ExecutionContext context) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(context, "context");
        if (count < 0L) {
            throw new IllegalArgumentException("count must not be negative: " + count);
        }
        final int length = text.length();
        final long units;
        if (length == 0 || count == 0L) {
            units = 0L;
        } else if (count > Long.MAX_VALUE / length) {
            units = Long.MAX_VALUE;
        } else {
            units = count * length;
        }
        context.allocate(units);
        if (units > MAX_REPEAT_LENGTH) {
            throw new ArithmeticException("repeated text length exceeds 1073741819 characters");
        }
        if (units == 0L) {
            return "";
        }
        return text.repeat((int) count);
    }
}
