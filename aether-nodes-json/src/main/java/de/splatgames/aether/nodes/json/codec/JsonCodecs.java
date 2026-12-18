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

package de.splatgames.aether.nodes.json.codec;

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonLimits;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.JsonWriter;
import de.splatgames.aether.nodes.json.internal.JsonEscapes;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/**
 * Provides immutable codecs for JSON primitives, lists, and explicitly mapped enums.
 *
 * <h2>Usage</h2>
 * Built-in codecs compose without reflection:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=listCodec :
 * final JsonCodec<List<Integer>> codec = JsonCodecs.listOf(JsonCodecs.UINT);
 * final List<Integer> values = codec.decode(Json.parse("[1, 2, 3]"));
 * return values + " -> " + codec.encode(values).toJson();
 * }
 * <!-- @formatter:on -->
 *
 * <p>A nested failure carries the first failing array index:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=listFailure :
 * try {
 *     JsonCodecs.listOf(JsonCodecs.UINT).decode(Json.parse("[0, -1]"));
 *     return "decoded";
 * } catch (final JsonDecodeException failure) {
 *     return failure.getMessage();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Every codec rejects a Java {@code null} passed to {@link JsonCodec#encode(Object)},
 * {@link JsonCodec#decode(JsonValue)}, or {@link JsonCodec#write(JsonWriter, Object)}. Decode accepts every non-null
 * JSON kind and reports a shape or value mismatch as a stackless {@link JsonDecodeException} whose path is relative to
 * the input. A protocol or application boundary translates that exception into its own invalid-input result.
 *
 * <p>Each built-in overrides the streaming write operation. Successful writes produce exactly the same JSON as writing
 * the result of {@code encode}. A writer must be discarded if a nested list write fails after opening its array;
 * writers are single-use and cannot roll back output.
 *
 * <h2>Numbers</h2>
 * {@link #INT}, {@link #UINT}, and {@link #LONG} classify numbers by exact value rather than spelling. Scaled and
 * exponent forms such as {@code 1.0}, {@code 1e2}, and {@code -0} are therefore accepted when their values lie in the
 * codec's range. {@link #DECIMAL} converts to the nearest binary64 value, silently including precision loss and signed
 * zero underflow, but rejects overflow to infinity. Callers needing exact decimal text or values use {@link #RAW} and
 * {@link JsonNumber}.
 *
 * <h2>Lists</h2>
 * {@link #listOf(JsonCodec)} preserves order and returns an unmodifiable list. Encoding uses the source list's
 * iterator, so linked lists are not indexed repeatedly. Recursive work follows codec composition, not arbitrary input:
 * a nested array reaches another level only when its element codec is another list codec. A self-referential user codec
 * remains
 * responsible for respecting the parsed model's {@link JsonLimits#maxDepth()} bound.
 *
 * <h2>Enums</h2>
 * Enum factories read their supplied class's enum constants, binary name, and simple name. They invoke the wire
 * function once per constant in ordinal order during construction. Wire values must be unique; string wire values must
 * also be non-null. Later
 * encode, decode, and write operations use the stored tables and never invoke the function again. Unknown-value
 * messages use the enum's simple class name, and string matching is exact and case-sensitive.
 *
 * <h2>Thread safety and performance</h2>
 * Constants and factory results are immutable and thread-safe. Identity defines codec equality. Scalar string and
 * number work is linear in the represented text. List operations are linear in element count plus element-codec costs,
 * and enum lookup has expected constant cost after linear-time construction. No built-in number codec constructs a
 * {@link java.math.BigDecimal} or {@link java.math.BigInteger}. No cancellation overload is needed because codecs walk
 * an immutable model already held by the caller.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonCodec
 * @see JsonFields
 */
public final class JsonCodecs {

    /**
     * Closed signed-int range text shared by {@link #INT} and integer enum decoding.
     */
    @NotNull
    private static final String INT_RANGE = "[-2147483648, 2147483647]";

    /**
     * LSP unsigned-integer range text used by {@link #UINT}.
     */
    @NotNull
    private static final String UINT_RANGE = "[0, 2147483647]";

    /**
     * Closed signed-long range text used by {@link #LONG}.
     */
    @NotNull
    private static final String LONG_RANGE = "[-9223372036854775808, 9223372036854775807]";

    /**
     * Converts exact Java string content.
     *
     * <p>Encode creates a {@link JsonString}; decode accepts only a JSON string and otherwise reports
     * {@code expected a string, found <kind>}. Streaming writes the string directly.
     */
    @NotNull
    public static final JsonCodec<String> STRING = new StringCodec();

    /**
     * Converts signed 32-bit integers.
     *
     * <p>Decode accepts every exact integral JSON number in {@code [-2147483648, 2147483647]}. Fractions report
     * {@code expected an integer}; values outside the range name that range. Streaming writes a signed long value.
     */
    @NotNull
    public static final JsonCodec<Integer> INT =
            new IntegerCodec(Integer.MIN_VALUE, Integer.MAX_VALUE, INT_RANGE, "INT");

    /**
     * Converts LSP unsigned integers in the inclusive range {@code 0..2147483647}.
     *
     * <p>Decode follows {@link #INT} with the non-negative range. Encode and write reject a negative Java value with an
     * {@link IllegalArgumentException} before producing a representation.
     */
    @NotNull
    public static final JsonCodec<Integer> UINT = new IntegerCodec(0, Integer.MAX_VALUE, UINT_RANGE, "UINT");

    /**
     * Converts signed 64-bit integers.
     *
     * <p>Decode accepts every exact integral JSON number in
     * {@code [-9223372036854775808, 9223372036854775807]}; fractions and out-of-range values are decode failures.
     * Streaming writes a signed long directly.
     */
    @NotNull
    public static final JsonCodec<Long> LONG = new LongCodec();

    /**
     * Converts finite binary64 values.
     *
     * <p>Decode accepts only a JSON number whose nearest binary64 value is finite; overflow reports
     * {@code expected a finite number}. Encode and write reject NaN and infinities. Rounding and signed-zero behavior
     * are specified in the Numbers section.
     */
    @NotNull
    public static final JsonCodec<Double> DECIMAL = new DecimalCodec();

    /**
     * Converts the two Java boolean values.
     *
     * <p>Encode selects the canonical {@link JsonBoolean}; decode accepts only a JSON boolean and otherwise reports
     * {@code expected a boolean, found <kind>}. Streaming writes the primitive value directly.
     */
    @NotNull
    public static final JsonCodec<Boolean> BOOLEAN = new BooleanCodec();

    /**
     * Preserves every immutable JSON value by identity, including {@link de.splatgames.aether.nodes.json.JsonNull}.
     *
     * <p>Encode, decode, and write accept every non-null {@link JsonValue}. Decode never reports a shape mismatch.
     */
    @NotNull
    public static final JsonCodec<JsonValue> RAW = new RawCodec();

    /**
     * Prevents construction of the codec namespace.
     */
    private JsonCodecs() {
    }

    /**
     * Creates a codec for an ordered unmodifiable list.
     *
     * <p>Decode reports the first failing element and prepends its decimal index. Encode and write reject null list
     * elements before invoking the element codec. Other exceptions from {@code element} propagate unchanged.
     *
     * <p>The factory never invokes a user codec's {@code toString()}: built-in codecs retain their stable display
     * names, while other codecs use their implementation class name so a codec may safely pass itself before all of
     * its state is
     * initialized.
     *
     * @param <T> the non-null Java element type
     * @param element the codec used for every element
     * @return a new immutable list codec
     * @throws NullPointerException if {@code element} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static <T> JsonCodec<List<T>> listOf(@NotNull final JsonCodec<T> element) {
        return new ListCodec<>(Objects.requireNonNull(element, "element"));
    }

    /**
     * Creates an enum codec with unique signed-int wire values.
     *
     * <p>The wire function is invoked exactly once for each constant in ordinal order. An empty enum is valid and
     * simply has no decodable wire values. Exceptions from {@code wire} propagate unchanged.
     *
     * @param <E> the enum type
     * @param type the actual enum class, not a constant-specific subclass
     * @param wire the construction-time mapping from constants to wire integers
     * @return a new immutable enum codec
     * @throws NullPointerException if {@code type} or {@code wire} is {@code null}
     * @throws IllegalArgumentException if {@code type} is not an enum class or two constants have the same wire value
     */
    @NotNull
    @Contract(value = "_, _ -> new")
    public static <E extends Enum<E>> JsonCodec<E> intEnum(@NotNull final Class<E> type,
            @NotNull final ToIntFunction<? super E> wire) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(wire, "wire");
        final E[] constants = type.getEnumConstants();
        if (constants == null) {
            throw new IllegalArgumentException(type.getName() + " is not an enum class");
        }
        return new IntEnumCodec<>(type, wire, constants);
    }

    /**
     * Creates an enum codec with unique non-null string wire values.
     *
     * <p>The wire function is invoked exactly once for each constant in ordinal order. Matching is exact and
     * case-sensitive. An empty enum is valid and simply has no decodable wire values. Exceptions from {@code wire}
     * propagate unchanged.
     *
     * @param <E> the enum type
     * @param type the actual enum class, not a constant-specific subclass
     * @param wire the construction-time mapping from constants to wire strings
     * @return a new immutable enum codec
     * @throws NullPointerException if {@code type}, {@code wire}, or a produced wire string is {@code null}
     * @throws IllegalArgumentException if {@code type} is not an enum class or two constants have the same wire value
     */
    @NotNull
    @Contract(value = "_, _ -> new")
    public static <E extends Enum<E>> JsonCodec<E> stringEnum(@NotNull final Class<E> type,
            @NotNull final Function<? super E, String> wire) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(wire, "wire");
        final E[] constants = type.getEnumConstants();
        if (constants == null) {
            throw new IllegalArgumentException(type.getName() + " is not an enum class");
        }
        return new StringEnumCodec<>(type, wire, constants);
    }

    /**
     * Decodes an exact signed integer inside a caller-supplied closed range.
     *
     * <p>Kind, fractional-value, representability, and caller-range checks occur in that order so each failure names
     * the first violated property. Arithmetic exception text is deliberately not exposed.
     *
     * @param json the non-null JSON value to decode
     * @param min the inclusive lower bound
     * @param max the inclusive upper bound
     * @param range stable text for the closed range
     * @return the exact signed value
     * @throws NullPointerException if {@code json} or {@code range} is {@code null}
     * @throws JsonDecodeException if the value is not an integer or lies outside the range
     */
    private static long integral(@NotNull final JsonValue json,
            final long min,
            final long max,
            @NotNull final String range) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(range, "range");
        if (!(json instanceof JsonNumber number)) {
            throw DecodeFailures.mismatch("an integer", json);
        }
        if (!number.isIntegral()) {
            throw DecodeFailures.unexpected("an integer", DecodeFailures.shown(number));
        }
        final long value;
        try {
            value = number.longValueExact();
        } catch (final ArithmeticException exception) {
            throw DecodeFailures.unexpected("an integer in " + range, DecodeFailures.shown(number));
        }
        if (value < min || value > max) {
            throw DecodeFailures.unexpected("an integer in " + range, DecodeFailures.shown(number));
        }
        return value;
    }

    /**
     * Returns a bounded-safe element display without executing arbitrary user code during construction.
     *
     * <p>Built-in codecs carry stable displays of their own. Other implementations use their binary class name because
     * calling {@link Object#toString()} can observe a user object before its constructor has initialized all fields.
     *
     * @param element non-null codec whose display is needed
     * @return a non-null display source for later truncation
     */
    @NotNull
    private static String listElementDisplay(@NotNull final JsonCodec<?> element) {
        if (element instanceof ListCodec<?> list) {
            return list.display;
        }
        if (element instanceof StringCodec
                || element instanceof IntegerCodec
                || element instanceof LongCodec
                || element instanceof DecimalCodec
                || element instanceof BooleanCodec
                || element instanceof RawCodec
                || element instanceof IntEnumCodec<?>
                || element instanceof StringEnumCodec<?>) {
            return element.toString();
        }
        return element.getClass().getName();
    }

    /**
     * Converts exact Java strings without accepting any other JSON kind.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class StringCodec implements JsonCodec<String> {

        /**
         * Creates the stateless singleton implementation.
         */
        private StringCodec() {
        }

        /**
         * Wraps exact UTF-16 content in a JSON string.
         *
         * @param value the non-null content
         * @return a new JSON string
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final String value) {
            return new JsonString(Objects.requireNonNull(value, "value"));
        }

        /**
         * Extracts exact UTF-16 content from a JSON string.
         *
         * @param json the candidate JSON value
         * @return the stored string content
         * @throws NullPointerException if {@code json} is {@code null}
         * @throws JsonDecodeException if {@code json} is not a string
         */
        @NotNull
        @Override
        public String decode(@NotNull final JsonValue json) {
            Objects.requireNonNull(json, "json");
            if (json instanceof JsonString string) {
                return string.value();
            }
            throw DecodeFailures.mismatch("a string", json);
        }

        /**
         * Streams one exact JSON string without allocating a model value.
         *
         * @param writer the destination writer
         * @param value the non-null content
         * @throws NullPointerException if {@code writer} or {@code value} is {@code null}
         * @throws IllegalStateException if the writer does not accept a value
         */
        @Override
        public void write(@NotNull final JsonWriter writer, @NotNull final String value) {
            Objects.requireNonNull(writer, "writer");
            Objects.requireNonNull(value, "value");
            writer.value(value);
        }

        /**
         * Returns the stable built-in codec name.
         *
         * @return {@code JsonCodecs.STRING}
         */
        @NotNull
        @Override
        public String toString() {
            return "JsonCodecs.STRING";
        }
    }

    /**
     * Shares signed 32-bit and non-negative 31-bit conversion while retaining distinct range messages.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class IntegerCodec implements JsonCodec<Integer> {

        /**
         * Inclusive lower decode and encode bound.
         */
        private final int min;

        /**
         * Inclusive upper decode and encode bound.
         */
        private final int max;

        /**
         * Stable range text inserted into failures.
         */
        @NotNull
        private final String range;

        /**
         * Constant name used by the bounded string form and encode failures.
         */
        @NotNull
        private final String name;

        /**
         * Creates one immutable integer-range codec.
         *
         * @param min the inclusive lower bound
         * @param max the inclusive upper bound
         * @param range the stable range text
         * @param name the public constant name
         */
        private IntegerCodec(final int min,
                final int max,
                @NotNull final String range,
                @NotNull final String name) {
            this.min = min;
            this.max = max;
            this.range = range;
            this.name = name;
        }

        /**
         * Encodes an integer after enforcing this codec's range.
         *
         * @param value the Java integer
         * @return a new exact JSON number
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code value} lies outside this codec's range
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final Integer value) {
            return JsonNumber.of(this.encodable(value));
        }

        /**
         * Decodes an exact integral value in this codec's closed range.
         *
         * @param json the candidate JSON value
         * @return the signed Java integer
         * @throws NullPointerException if {@code json} is {@code null}
         * @throws JsonDecodeException if the value is not integral or lies outside the range
         */
        @NotNull
        @Override
        public Integer decode(@NotNull final JsonValue json) {
            return Integer.valueOf((int) integral(json, this.min, this.max, this.range));
        }

        /**
         * Streams an integer after enforcing this codec's range.
         *
         * @param writer the destination writer
         * @param value the Java integer
         * @throws NullPointerException if {@code writer} or {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code value} lies outside this codec's range
         * @throws IllegalStateException if the writer does not accept a value
         */
        @Override
        public void write(@NotNull final JsonWriter writer, @NotNull final Integer value) {
            Objects.requireNonNull(writer, "writer");
            writer.value(this.encodable(value));
        }

        /**
         * Validates a Java integer before any representation is emitted.
         *
         * @param value the candidate Java value
         * @return the widened validated value
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code value} lies outside this codec's range
         */
        private long encodable(@NotNull final Integer value) {
            final int checked = Objects.requireNonNull(value, "value");
            if (checked < this.min || checked > this.max) {
                throw new IllegalArgumentException(
                        this.name + " cannot encode " + checked + ": expected an integer in " + this.range);
            }
            return checked;
        }

        /**
         * Returns the stable public constant name.
         *
         * @return the qualified constant name
         */
        @NotNull
        @Override
        public String toString() {
            return "JsonCodecs." + this.name;
        }
    }

    /**
     * Converts exact signed 64-bit integer values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LongCodec implements JsonCodec<Long> {

        /**
         * Creates the stateless singleton implementation.
         */
        private LongCodec() {
        }

        /**
         * Encodes one exact signed long.
         *
         * @param value the Java long
         * @return a new exact JSON number
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final Long value) {
            return JsonNumber.of(Objects.requireNonNull(value, "value"));
        }

        /**
         * Decodes an exact integral value in the signed long range.
         *
         * @param json the candidate JSON value
         * @return the signed Java long
         * @throws NullPointerException if {@code json} is {@code null}
         * @throws JsonDecodeException if the value is not integral or lies outside the signed long range
         */
        @NotNull
        @Override
        public Long decode(@NotNull final JsonValue json) {
            return Long.valueOf(integral(json, Long.MIN_VALUE, Long.MAX_VALUE, LONG_RANGE));
        }

        /**
         * Streams one exact signed long.
         *
         * @param writer the destination writer
         * @param value the Java long
         * @throws NullPointerException if {@code writer} or {@code value} is {@code null}
         * @throws IllegalStateException if the writer does not accept a value
         */
        @Override
        public void write(@NotNull final JsonWriter writer, @NotNull final Long value) {
            Objects.requireNonNull(writer, "writer");
            writer.value(Objects.requireNonNull(value, "value"));
        }

        /**
         * Returns the stable built-in codec name.
         *
         * @return {@code JsonCodecs.LONG}
         */
        @NotNull
        @Override
        public String toString() {
            return "JsonCodecs.LONG";
        }
    }

    /**
     * Converts finite binary64 values and rejects JSON magnitudes that overflow conversion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DecimalCodec implements JsonCodec<Double> {

        /**
         * Creates the stateless singleton implementation.
         */
        private DecimalCodec() {
        }

        /**
         * Encodes a finite binary64 value using the JDK's canonical spelling.
         *
         * @param value the finite Java double
         * @return a new JSON number
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code value} is NaN or infinite
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final Double value) {
            return JsonNumber.of(Objects.requireNonNull(value, "value"));
        }

        /**
         * Converts a JSON number to the nearest finite binary64 value.
         *
         * @param json the candidate JSON value
         * @return the rounded Java double, possibly signed zero
         * @throws NullPointerException if {@code json} is {@code null}
         * @throws JsonDecodeException if {@code json} is not a number or conversion overflows to infinity
         */
        @NotNull
        @Override
        public Double decode(@NotNull final JsonValue json) {
            Objects.requireNonNull(json, "json");
            if (!(json instanceof JsonNumber number)) {
                throw DecodeFailures.mismatch("a number", json);
            }
            final double value = number.doubleValue();
            if (!Double.isFinite(value)) {
                throw DecodeFailures.unexpected("a finite number", DecodeFailures.shown(number));
            }
            return Double.valueOf(value);
        }

        /**
         * Streams a finite binary64 value using the same spelling as model encoding.
         *
         * @param writer the destination writer
         * @param value the finite Java double
         * @throws NullPointerException if {@code writer} or {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code value} is NaN or infinite
         * @throws IllegalStateException if the writer does not accept a value
         */
        @Override
        public void write(@NotNull final JsonWriter writer, @NotNull final Double value) {
            Objects.requireNonNull(writer, "writer");
            writer.value(Objects.requireNonNull(value, "value"));
        }

        /**
         * Returns the stable built-in codec name.
         *
         * @return {@code JsonCodecs.DECIMAL}
         */
        @NotNull
        @Override
        public String toString() {
            return "JsonCodecs.DECIMAL";
        }
    }

    /**
     * Converts the two Java boolean values to canonical JSON boolean constants.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BooleanCodec implements JsonCodec<Boolean> {

        /**
         * Creates the stateless singleton implementation.
         */
        private BooleanCodec() {
        }

        /**
         * Selects the canonical JSON boolean constant.
         *
         * @param value the Java boolean
         * @return the corresponding JSON boolean
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final Boolean value) {
            return JsonBoolean.of(Objects.requireNonNull(value, "value"));
        }

        /**
         * Extracts a Java boolean from a JSON boolean.
         *
         * @param json the candidate JSON value
         * @return the represented Java boolean
         * @throws NullPointerException if {@code json} is {@code null}
         * @throws JsonDecodeException if {@code json} is not a boolean
         */
        @NotNull
        @Override
        public Boolean decode(@NotNull final JsonValue json) {
            Objects.requireNonNull(json, "json");
            if (json instanceof JsonBoolean bool) {
                return Boolean.valueOf(bool.value());
            }
            throw DecodeFailures.mismatch("a boolean", json);
        }

        /**
         * Streams one canonical JSON boolean.
         *
         * @param writer the destination writer
         * @param value the Java boolean
         * @throws NullPointerException if {@code writer} or {@code value} is {@code null}
         * @throws IllegalStateException if the writer does not accept a value
         */
        @Override
        public void write(@NotNull final JsonWriter writer, @NotNull final Boolean value) {
            Objects.requireNonNull(writer, "writer");
            writer.value(Objects.requireNonNull(value, "value"));
        }

        /**
         * Returns the stable built-in codec name.
         *
         * @return {@code JsonCodecs.BOOLEAN}
         */
        @NotNull
        @Override
        public String toString() {
            return "JsonCodecs.BOOLEAN";
        }
    }

    /**
     * Preserves immutable JSON values by identity as the explicit escape hatch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RawCodec implements JsonCodec<JsonValue> {

        /**
         * Creates the stateless singleton implementation.
         */
        private RawCodec() {
        }

        /**
         * Returns the supplied immutable JSON value unchanged.
         *
         * @param value the JSON value
         * @return {@code value} itself
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final JsonValue value) {
            return Objects.requireNonNull(value, "value");
        }

        /**
         * Returns every supplied immutable JSON value unchanged.
         *
         * @param json the JSON value
         * @return {@code json} itself
         * @throws NullPointerException if {@code json} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue decode(@NotNull final JsonValue json) {
            return Objects.requireNonNull(json, "json");
        }

        /**
         * Streams the supplied immutable model directly.
         *
         * @param writer the destination writer
         * @param value the JSON value
         * @throws NullPointerException if {@code writer} or {@code value} is {@code null}
         * @throws IllegalStateException if the writer does not accept a value
         */
        @Override
        public void write(@NotNull final JsonWriter writer, @NotNull final JsonValue value) {
            Objects.requireNonNull(writer, "writer");
            writer.value(Objects.requireNonNull(value, "value"));
        }

        /**
         * Returns the stable built-in codec name.
         *
         * @return {@code JsonCodecs.RAW}
         */
        @NotNull
        @Override
        public String toString() {
            return "JsonCodecs.RAW";
        }
    }

    /**
     * Composes one element codec over ordered JSON arrays without indexing caller lists.
     *
     * @param <T> the non-null Java element type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ListCodec<T> implements JsonCodec<List<T>> {

        /**
         * Codec invoked once per element in order.
         */
        @NotNull
        private final JsonCodec<T> element;

        /**
         * Bounded name computed once without invoking user-defined string conversion.
         */
        @NotNull
        private final String display;

        /**
         * Captures the element codec and its bounded construction-safe display text.
         *
         * @param element the validated non-null element codec
         */
        private ListCodec(@NotNull final JsonCodec<T> element) {
            this.element = element;
            this.display = "JsonCodecs.listOf(" + JsonEscapes.truncate(listElementDisplay(element), 200) + ")";
        }

        /**
         * Encodes elements in iterator order and rejects contract-breaking nulls.
         *
         * @param value the source list
         * @return a new immutable JSON array
         * @throws NullPointerException if {@code value}, an element, or an encoded result is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final List<T> value) {
            Objects.requireNonNull(value, "value");
            final List<JsonValue> encoded = new ArrayList<>(value.size());
            int index = 0;
            for (final T item : value) {
                if (item == null) {
                    throw new NullPointerException("list element " + index + " is null");
                }
                final JsonValue json = this.element.encode(item);
                if (json == null) {
                    throw new NullPointerException("codec returned null for list element " + index);
                }
                encoded.add(json);
                index++;
            }
            return JsonArray.of(encoded);
        }

        /**
         * Decodes array elements in order and prepends the first failing decimal index.
         *
         * @param json the candidate JSON value
         * @return an unmodifiable list in array order
         * @throws NullPointerException if {@code json} is {@code null} or the element codec returns {@code null}
         * @throws JsonDecodeException if {@code json} is not an array or an element cannot be decoded
         */
        @NotNull
        @Override
        public List<T> decode(@NotNull final JsonValue json) {
            Objects.requireNonNull(json, "json");
            if (!(json instanceof JsonArray array)) {
                throw DecodeFailures.mismatch("an array", json);
            }
            final int size = array.size();
            final List<T> decoded = new ArrayList<>(size);
            for (int index = 0; index < size; index++) {
                final T item;
                try {
                    item = this.element.decode(array.get(index));
                } catch (final JsonDecodeException failure) {
                    throw failure.within(Integer.toString(index));
                }
                if (item == null) {
                    throw new NullPointerException("codec returned null for element " + index);
                }
                decoded.add(item);
            }
            return Collections.unmodifiableList(decoded);
        }

        /**
         * Streams list elements in iterator order through their element codec.
         *
         * <p>A failure after the array starts leaves {@code writer} incomplete and it must be discarded.
         *
         * @param writer the destination writer
         * @param value the source list
         * @throws NullPointerException if {@code writer}, {@code value}, or an element is {@code null}
         * @throws IllegalStateException if the writer does not accept the array or a nested value
         */
        @Override
        public void write(@NotNull final JsonWriter writer, @NotNull final List<T> value) {
            Objects.requireNonNull(writer, "writer");
            Objects.requireNonNull(value, "value");
            writer.beginArray();
            int index = 0;
            for (final T item : value) {
                if (item == null) {
                    throw new NullPointerException("list element " + index + " is null");
                }
                this.element.write(writer, item);
                index++;
            }
            writer.endArray();
        }

        /**
         * Returns the construction-time bounded composition name.
         *
         * @return text no longer than 219 UTF-16 units
         */
        @NotNull
        @Override
        public String toString() {
            return this.display;
        }
    }

    /**
     * Maps enum constants to unique signed-int wire values captured at construction.
     *
     * @param <E> the enum type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("EnumOrdinal")
    private static final class IntEnumCodec<E extends Enum<E>> implements JsonCodec<E> {

        /**
         * Declared enum class used to reject heap-polluted foreign constants.
         */
        @NotNull
        private final Class<E> type;

        /**
         * Wire integer indexed by enum ordinal.
         */
        private final int[] wireByOrdinal;

        /**
         * Constant lookup by wire integer; never iterated into output.
         */
        @NotNull
        private final HashMap<Integer, E> byWire;

        /**
         * Stable simple name used in decode failures.
         */
        @NotNull
        private final String simpleName;

        /**
         * Bounded codec name computed once during construction.
         */
        @NotNull
        private final String display;

        /**
         * Invokes and validates the mapping exactly once per constant in ordinal order.
         *
         * @param type the validated enum class
         * @param wire the validated mapping function
         * @param constants constants in ordinal order
         * @throws IllegalArgumentException if two constants have the same wire integer
         */
        private IntEnumCodec(@NotNull final Class<E> type,
                @NotNull final ToIntFunction<? super E> wire,
                @NotNull final E[] constants) {
            this.type = type;
            this.wireByOrdinal = new int[constants.length];
            this.byWire = new HashMap<>(constants.length);
            this.simpleName = type.getSimpleName();
            this.display = "JsonCodecs.intEnum(" + this.simpleName + ")";
            for (final E constant : constants) {
                final int wireValue = wire.applyAsInt(constant);
                this.wireByOrdinal[constant.ordinal()] = wireValue;
                final E previous = this.byWire.putIfAbsent(Integer.valueOf(wireValue), constant);
                if (previous != null) {
                    throw new IllegalArgumentException("duplicate wire value " + wireValue + " for "
                            + previous.name() + " and " + constant.name());
                }
            }
        }

        /**
         * Encodes a constant through its captured ordinal-indexed integer.
         *
         * @param value the enum constant
         * @return a new exact JSON integer
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws ClassCastException if heap pollution supplies a constant from another enum
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final E value) {
            final E constant = this.type.cast(Objects.requireNonNull(value, "value"));
            return JsonNumber.of(this.wireByOrdinal[constant.ordinal()]);
        }

        /**
         * Decodes a captured integer wire value.
         *
         * @param json the candidate JSON value
         * @return the corresponding enum constant
         * @throws NullPointerException if {@code json} is {@code null}
         * @throws JsonDecodeException if the value is not a signed 32-bit integer or is unknown
         */
        @NotNull
        @Override
        public E decode(@NotNull final JsonValue json) {
            final long value = integral(json, Integer.MIN_VALUE, Integer.MAX_VALUE, INT_RANGE);
            final E constant = this.byWire.get(Integer.valueOf((int) value));
            if (constant == null) {
                throw DecodeFailures.unexpected(
                        "a known " + this.simpleName + " value",
                        Long.toString(value));
            }
            return constant;
        }

        /**
         * Streams a constant through its captured ordinal-indexed integer.
         *
         * @param writer the destination writer
         * @param value the enum constant
         * @throws NullPointerException if {@code writer} or {@code value} is {@code null}
         * @throws ClassCastException if heap pollution supplies a constant from another enum
         * @throws IllegalStateException if the writer does not accept a value
         */
        @Override
        public void write(@NotNull final JsonWriter writer, @NotNull final E value) {
            Objects.requireNonNull(writer, "writer");
            final E constant = this.type.cast(Objects.requireNonNull(value, "value"));
            writer.value(this.wireByOrdinal[constant.ordinal()]);
        }

        /**
         * Returns the bounded enum-codec name captured at construction.
         *
         * @return {@code JsonCodecs.intEnum(<simple name>)}
         */
        @NotNull
        @Override
        public String toString() {
            return this.display;
        }
    }

    /**
     * Maps enum constants to unique exact string wire values captured at construction.
     *
     * @param <E> the enum type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("EnumOrdinal")
    private static final class StringEnumCodec<E extends Enum<E>> implements JsonCodec<E> {

        /**
         * Declared enum class used to reject heap-polluted foreign constants.
         */
        @NotNull
        private final Class<E> type;

        /**
         * Wire string indexed by enum ordinal.
         */
        @NotNull
        private final String @NotNull [] wireByOrdinal;

        /**
         * Constant lookup by exact wire string; never iterated into output.
         */
        @NotNull
        private final HashMap<String, E> byWire;

        /**
         * Stable simple name used in decode failures.
         */
        @NotNull
        private final String simpleName;

        /**
         * Bounded codec name computed once during construction.
         */
        @NotNull
        private final String display;

        /**
         * Invokes and validates the mapping exactly once per constant in ordinal order.
         *
         * @param type the validated enum class
         * @param wire the validated mapping function
         * @param constants constants in ordinal order
         * @throws NullPointerException if a wire string is {@code null}
         * @throws IllegalArgumentException if two constants have the same wire string
         */
        private StringEnumCodec(@NotNull final Class<E> type,
                @NotNull final Function<? super E, String> wire,
                @NotNull final E[] constants) {
            this.type = type;
            this.wireByOrdinal = new String[constants.length];
            this.byWire = new HashMap<>(constants.length);
            this.simpleName = type.getSimpleName();
            this.display = "JsonCodecs.stringEnum(" + this.simpleName + ")";
            for (final E constant : constants) {
                final String wireValue = wire.apply(constant);
                if (wireValue == null) {
                    throw new NullPointerException("wire value of " + constant.name() + " is null");
                }
                this.wireByOrdinal[constant.ordinal()] = wireValue;
                final E previous = this.byWire.putIfAbsent(wireValue, constant);
                if (previous != null) {
                    throw new IllegalArgumentException("duplicate wire value " + JsonEscapes.display(wireValue)
                            + " for " + previous.name() + " and " + constant.name());
                }
            }
        }

        /**
         * Encodes a constant through its captured ordinal-indexed string.
         *
         * @param value the enum constant
         * @return a new JSON string
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws ClassCastException if heap pollution supplies a constant from another enum
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final E value) {
            final E constant = this.type.cast(Objects.requireNonNull(value, "value"));
            return new JsonString(this.wireByOrdinal[constant.ordinal()]);
        }

        /**
         * Decodes a captured exact string wire value.
         *
         * @param json the candidate JSON value
         * @return the corresponding enum constant
         * @throws NullPointerException if {@code json} is {@code null}
         * @throws JsonDecodeException if the value is not a string or is unknown
         */
        @NotNull
        @Override
        public E decode(@NotNull final JsonValue json) {
            Objects.requireNonNull(json, "json");
            if (!(json instanceof JsonString string)) {
                throw DecodeFailures.mismatch("a string", json);
            }
            final String value = string.value();
            final E constant = this.byWire.get(value);
            if (constant == null) {
                throw DecodeFailures.unexpected(
                        "a known " + this.simpleName + " value",
                        JsonEscapes.display(value));
            }
            return constant;
        }

        /**
         * Streams a constant through its captured ordinal-indexed string.
         *
         * @param writer the destination writer
         * @param value the enum constant
         * @throws NullPointerException if {@code writer} or {@code value} is {@code null}
         * @throws ClassCastException if heap pollution supplies a constant from another enum
         * @throws IllegalStateException if the writer does not accept a value
         */
        @Override
        public void write(@NotNull final JsonWriter writer, @NotNull final E value) {
            Objects.requireNonNull(writer, "writer");
            final E constant = this.type.cast(Objects.requireNonNull(value, "value"));
            writer.value(this.wireByOrdinal[constant.ordinal()]);
        }

        /**
         * Returns the bounded enum-codec name captured at construction.
         *
         * @return {@code JsonCodecs.stringEnum(<simple name>)}
         */
        @NotNull
        @Override
        public String toString() {
            return this.display;
        }
    }
}
