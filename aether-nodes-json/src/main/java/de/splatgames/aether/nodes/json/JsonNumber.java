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

package de.splatgames.aether.nodes.json;

import de.splatgames.aether.nodes.json.internal.JsonEscapes;
import de.splatgames.aether.nodes.json.internal.NumberGrammar;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Holds a validated JSON number lexeme without losing decimal precision.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=numberPrecision :
 * final JsonNumber identifier = (JsonNumber) Json.parse("9007199254740993");
 * return identifier.lexeme() + " / " + identifier.doubleValue();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Representation and equality</h2>
 * The exact source lexeme is retained and serialized verbatim. Equality compares mathematical decimal value, so
 * {@code 1}, {@code 1.0}, and {@code 10e-1} are equal and share a deterministic hash. Canonicalization is lazy, linear
 * in the lexeme length, and does not construct a {@link BigDecimal}.
 *
 * <h2>Conversions</h2>
 * {@link #intValueExact()} and {@link #longValueExact()} reject fractions and out-of-range values without rounding.
 * {@link #doubleValue()} follows {@link Double#parseDouble(String)}, including infinity for an excessive magnitude,
 * signed zero for underflow, and nearest representable rounding. {@link #bigDecimalValue()} is exact but the JDK's
 * decimal-integer parsing cost grows faster than linearly for very long digit sequences; it is deliberately not cached.
 *
 * <h2>Limits and thread safety</h2>
 * Exponent magnitude is bounded by {@link #MAX_EXPONENT_MAGNITUDE}; digit count is bounded by the reader's
 * {@link JsonLimits#maxNumberLength()} but direct {@link #parse(String)} validates any caller-held string in linear
 * time.
 * Instances are immutable and thread-safe. Lazy cache races are benign because every computation is deterministic and
 * publishes an immutable value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonValue
 */
public final class JsonNumber implements JsonValue {

    /**
     * Fixed exponent bound that keeps exact {@code BigDecimal} conversion representable.
     */
    public static final int MAX_EXPONENT_MAGNITUDE = NumberGrammar.MAX_EXPONENT_MAGNITUDE;

    /**
     * Validated source or factory lexeme.
     */
    @NotNull
    private final String lexeme;

    /**
     * Lazily computed exact decimal key.
     */
    @Nullable
    private NumberGrammar.Canonical canonical;

    /**
     * Lazily computed deterministic hash.
     */
    private int hash;

    /**
     * Distinguishes an uncomputed zero hash from the computed value zero.
     */
    private boolean hashIsZero;

    /**
     * Stores one already validated number lexeme.
     *
     * @param lexeme the valid non-null JSON number text
     */
    private JsonNumber(@NotNull final String lexeme) {
        this.lexeme = lexeme;
    }

    /**
     * Creates an exact JSON integer.
     *
     * @param value the signed long value
     * @return a new number using {@link Long#toString(long)}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static JsonNumber of(final long value) {
        return new JsonNumber(Long.toString(value));
    }

    /**
     * Creates a JSON number from a finite binary floating-point value.
     *
     * @param value the finite double value
     * @return a new number using {@link Double#toString(double)}
     * @throws IllegalArgumentException if {@code value} is NaN or infinite
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static JsonNumber of(final double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("JSON numbers cannot be NaN or infinite: " + value);
        }
        return new JsonNumber(Double.toString(value));
    }

    /**
     * Creates a JSON number from an exact decimal value.
     *
     * @param value the exact decimal value
     * @return a new number using {@link BigDecimal#toString()}
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the rendered exponent magnitude exceeds {@link #MAX_EXPONENT_MAGNITUDE}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static JsonNumber of(@NotNull final BigDecimal value) {
        Objects.requireNonNull(value, "value");
        final String lexeme = value.toString();
        final String problem = NumberGrammar.problem(lexeme, 0, lexeme.length());
        if (problem != null) {
            throw invalid(lexeme, problem);
        }
        return new JsonNumber(lexeme);
    }

    /**
     * Parses exact JSON number text without imposing a digit-count limit.
     *
     * @param lexeme the complete candidate number text
     * @return a new number retaining {@code lexeme} verbatim
     * @throws NullPointerException if {@code lexeme} is {@code null}
     * @throws IllegalArgumentException if {@code lexeme} violates the JSON number grammar or exponent bound
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static JsonNumber parse(@NotNull final String lexeme) {
        Objects.requireNonNull(lexeme, "lexeme");
        final String problem = NumberGrammar.problem(lexeme, 0, lexeme.length());
        if (problem != null) {
            throw invalid(lexeme, problem);
        }
        return new JsonNumber(lexeme);
    }

    /**
     * Creates a number from text already checked by the pull reader.
     *
     * @param lexeme the validated exact source lexeme
     * @return a new number without a second grammar scan
     * @throws NullPointerException if {@code lexeme} is {@code null}
     */
    @NotNull
    static JsonNumber ofValidated(@NotNull final String lexeme) {
        return new JsonNumber(Objects.requireNonNull(lexeme, "lexeme"));
    }

    /**
     * Returns the exact validated text retained by the value.
     *
     * @return the source or factory lexeme, including scale and exponent spelling
     */
    @NotNull
    @Contract(pure = true)
    public String lexeme() {
        return this.lexeme;
    }

    /**
     * Reports whether the exact decimal has no fractional part.
     *
     * @return {@code true} for integers, scaled integers such as {@code 1.0}, and zero
     */
    @Contract(pure = true)
    public boolean isIntegral() {
        return this.canonical().isIntegral();
    }

    /**
     * Converts the decimal to an {@code int} without rounding.
     *
     * @return the exact signed integer value
     * @throws ArithmeticException if the value has a fractional part or lies outside the {@code int} range
     */
    @Contract(pure = true)
    public int intValueExact() {
        final long value = this.longValueExact();
        try {
            return Math.toIntExact(value);
        } catch (final ArithmeticException exception) {
            throw new ArithmeticException("JSON number " + JsonEscapes.truncate(this.lexeme, 64)
                    + " is outside the int range");
        }
    }

    /**
     * Converts the decimal to a {@code long} without rounding.
     *
     * <p>An exponent that implies more than 19 integer digits is rejected before digit arithmetic, independent of the
     * exponent's magnitude.
     *
     * @return the exact signed integer value
     * @throws ArithmeticException if the value has a fractional part or lies outside the signed long range
     */
    @Contract(pure = true)
    public long longValueExact() {
        final NumberGrammar.Canonical value = this.canonical();
        if (!value.isIntegral()) {
            throw new ArithmeticException("JSON number " + JsonEscapes.truncate(this.lexeme, 64)
                    + " has a fractional part");
        }
        try {
            return value.longValueExact();
        } catch (final ArithmeticException exception) {
            throw new ArithmeticException("JSON number " + JsonEscapes.truncate(this.lexeme, 64)
                    + " is outside the long range");
        }
    }

    /**
     * Converts the lexeme to the nearest binary64 value.
     *
     * @return the parsed double, possibly signed zero or positive/negative infinity
     */
    @Contract(pure = true)
    public double doubleValue() {
        return Double.parseDouble(this.lexeme);
    }

    /**
     * Converts the complete lexeme to an exact arbitrary-precision decimal.
     *
     * @return a newly allocated exact decimal value
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public BigDecimal bigDecimalValue() {
        return new BigDecimal(this.lexeme);
    }

    /**
     * Compares exact mathematical decimal values without converting to {@code BigDecimal}.
     *
     * @param other the candidate value
     * @return {@code true} when both values represent the same decimal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof JsonNumber number && this.canonical().equals(number.canonical());
    }

    /**
     * Computes a deterministic hash of the exact mathematical decimal value.
     *
     * @return the same hash for every numerically equal lexeme
     */
    @Override
    public int hashCode() {
        final int cached = this.hash;
        if (cached != 0 || this.hashIsZero) {
            return cached;
        }
        final int computed = NumberGrammar.hash(this.canonical());
        this.hash = computed;
        if (computed == 0) {
            this.hashIsZero = true;
        }
        return computed;
    }

    /**
     * Returns the retained lexeme bounded to a surrogate-safe prefix.
     *
     * @return the complete lexeme when short enough, otherwise at most 259 units ending in three dots
     */
    @NotNull
    @Override
    public String toString() {
        return this.lexeme.length() <= 256 ? this.lexeme : JsonPrinter.bounded(this);
    }

    /**
     * Returns or computes the immutable normalized decimal key.
     *
     * @return the exact canonical representation
     */
    @NotNull
    private NumberGrammar.Canonical canonical() {
        final NumberGrammar.Canonical cached = this.canonical;
        if (cached != null) {
            return cached;
        }
        final NumberGrammar.Canonical computed = NumberGrammar.canonical(this.lexeme);
        this.canonical = computed;
        return computed;
    }

    /**
     * Builds the stable direct-construction failure.
     *
     * @param lexeme the rejected complete text
     * @param problem the grammar reason
     * @return a new actionable exception
     */
    @NotNull
    private static IllegalArgumentException invalid(@NotNull final String lexeme, @NotNull final String problem) {
        return new IllegalArgumentException(
                "invalid JSON number " + JsonEscapes.truncate(lexeme, 64) + ": " + problem);
    }
}
