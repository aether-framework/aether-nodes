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

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.JsonWriter;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies built-in scalar, list, and enum codec contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonCodecsTest {

    /**
     * Covers exact string conversion and kind failures.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("STRING")
    class StringCodecTests {

        @Test
        @DisplayName("round-trips empty, paired-surrogate, and lone-surrogate content")
        void roundTripsAllUtf16Content() {
            final List<String> values = List.of("", "A😀B", "x\ud800y");

            for (final String value : values) {
                assertThat(JsonCodecs.STRING.decode(JsonCodecs.STRING.encode(value))).isEqualTo(value);
            }
        }

        @Test
        @DisplayName("rejects every non-string kind with the shared kind name")
        void rejectsNonStringKinds() {
            assertRootFailure(JsonCodecs.STRING, JsonObject.empty(), "expected a string, found an object");
            assertRootFailure(JsonCodecs.STRING, JsonArray.empty(), "expected a string, found an array");
            assertRootFailure(JsonCodecs.STRING, JsonNumber.of(1), "expected a string, found a number");
            assertRootFailure(JsonCodecs.STRING, JsonBoolean.TRUE, "expected a string, found a boolean");
            assertRootFailure(JsonCodecs.STRING, JsonNull.INSTANCE, "expected a string, found null");
        }

        @Test
        @DisplayName("streaming output equals encoded model output in both layouts")
        void writesEquivalentJson() {
            assertWritesEquivalent(JsonCodecs.STRING, "a\n\ud800b");
        }
    }

    /**
     * Covers exact integer-by-value conversion and all closed ranges.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("integer codecs")
    class IntegerCodecTests {

        @Test
        @DisplayName("INT accepts every exact integer spelling by value")
        void acceptsIntegralValuesIndependentOfSpelling() {
            assertAll(
                    () -> assertThat(JsonCodecs.INT.decode(Json.parse("1.0"))).isEqualTo(1),
                    () -> assertThat(JsonCodecs.INT.decode(Json.parse("1e2"))).isEqualTo(100),
                    () -> assertThat(JsonCodecs.INT.decode(Json.parse("10e-1"))).isEqualTo(1),
                    () -> assertThat(JsonCodecs.INT.decode(Json.parse("-0"))).isZero(),
                    () -> assertThat(JsonCodecs.INT.decode(Json.parse("0e999999999"))).isZero(),
                    () -> assertThat(JsonCodecs.INT.decode(Json.parse("-2147483648")))
                            .isEqualTo(Integer.MIN_VALUE));
        }

        @Test
        @DisplayName("INT distinguishes wrong kind, fraction, and range failures in order")
        void reportsFirstViolatedIntegerProperty() {
            assertRootFailure(JsonCodecs.INT, new JsonString("1"), "expected an integer, found a string");
            assertRootFailure(JsonCodecs.INT, JsonNumber.parse("1.5"), "expected an integer, found 1.5");
            assertRootFailure(
                    JsonCodecs.INT,
                    JsonNumber.parse("1e-999999999"),
                    "expected an integer, found 1e-999999999");
            assertRootFailure(
                    JsonCodecs.INT,
                    JsonNumber.parse("2147483648"),
                    "expected an integer in [-2147483648, 2147483647], found 2147483648");
            assertRootFailure(
                    JsonCodecs.INT,
                    JsonNumber.parse("-2147483649"),
                    "expected an integer in [-2147483648, 2147483647], found -2147483649");
            assertRootFailure(
                    JsonCodecs.INT,
                    JsonNumber.parse("1e999999999"),
                    "expected an integer in [-2147483648, 2147483647], found 1e999999999");
        }

        @Test
        @DisplayName("UINT accepts both endpoints and rejects each side of its range")
        void enforcesUnsignedIntegerRange() {
            assertAll(
                    () -> assertThat(JsonCodecs.UINT.decode(JsonNumber.of(0))).isZero(),
                    () -> assertThat(JsonCodecs.UINT.decode(JsonNumber.of(2147483647)))
                            .isEqualTo(Integer.MAX_VALUE));
            assertRootFailure(
                    JsonCodecs.UINT,
                    JsonNumber.of(-1),
                    "expected an integer in [0, 2147483647], found -1");
            assertRootFailure(
                    JsonCodecs.UINT,
                    JsonNumber.parse("2147483648"),
                    "expected an integer in [0, 2147483647], found 2147483648");
        }

        @Test
        @DisplayName("UINT rejects negative encoding before changing the writer")
        void rejectsNegativeEncodeAndWrite() {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> JsonCodecs.UINT.encode(-1))
                    .withMessage("UINT cannot encode -1: expected an integer in [0, 2147483647]");

            final JsonWriter writer = JsonWriter.compact();
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> JsonCodecs.UINT.write(writer, -1))
                    .withMessage("UINT cannot encode -1: expected an integer in [0, 2147483647]");
            writer.value(7);
            assertThat(writer.toJson()).isEqualTo("7");
        }

        @Test
        @DisplayName("LONG accepts both endpoints and rejects one beyond each endpoint")
        void enforcesSignedLongRange() {
            assertAll(
                    () -> assertThat(JsonCodecs.LONG.decode(JsonNumber.parse("-9223372036854775808")))
                            .isEqualTo(Long.MIN_VALUE),
                    () -> assertThat(JsonCodecs.LONG.decode(JsonNumber.parse("9223372036854775807")))
                            .isEqualTo(Long.MAX_VALUE));
            assertRootFailure(
                    JsonCodecs.LONG,
                    JsonNumber.parse("9223372036854775808"),
                    "expected an integer in [-9223372036854775808, 9223372036854775807], "
                            + "found 9223372036854775808");
            assertRootFailure(
                    JsonCodecs.LONG,
                    JsonNumber.parse("-9223372036854775809"),
                    "expected an integer in [-9223372036854775808, 9223372036854775807], "
                            + "found -9223372036854775809");
        }

        @Test
        @DisplayName("integer failure messages truncate caller-created long lexemes")
        void truncatesLongFailureLexemes() {
            final JsonNumber number = JsonNumber.parse("1".repeat(1_000));
            assertRootFailure(
                    JsonCodecs.INT,
                    number,
                    "expected an integer in [-2147483648, 2147483647], found "
                            + "1111111111111111111111111111111111111111111111111111111111111...");
        }

        @Test
        @DisplayName("each integer codec reports every non-number kind through the shared vocabulary")
        void reportsAllNonNumberKinds() {
            assertIntegralKindFailures(JsonCodecs.INT);
            assertIntegralKindFailures(JsonCodecs.UINT);
            assertIntegralKindFailures(JsonCodecs.LONG);
        }

        @Test
        @DisplayName("integer codecs round-trip endpoints and stream their model spelling")
        void roundTripsAndWrites() {
            assertAll(
                    () -> assertThat(JsonCodecs.INT.decode(JsonCodecs.INT.encode(Integer.MIN_VALUE)))
                            .isEqualTo(Integer.MIN_VALUE),
                    () -> assertThat(JsonCodecs.INT.decode(JsonCodecs.INT.encode(Integer.MAX_VALUE)))
                            .isEqualTo(Integer.MAX_VALUE),
                    () -> assertThat(JsonCodecs.LONG.decode(JsonCodecs.LONG.encode(Long.MIN_VALUE)))
                            .isEqualTo(Long.MIN_VALUE),
                    () -> assertThat(JsonCodecs.LONG.decode(JsonCodecs.LONG.encode(Long.MAX_VALUE)))
                            .isEqualTo(Long.MAX_VALUE));
            assertWritesEquivalent(JsonCodecs.INT, -17);
            assertWritesEquivalent(JsonCodecs.UINT, 17);
            assertWritesEquivalent(JsonCodecs.LONG, Long.MIN_VALUE);
        }
    }

    /**
     * Covers binary64 rounding, signed zero, and finite-value closure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("DECIMAL")
    class DecimalCodecTests {

        @Test
        @DisplayName("round-trips finite binary64 values including both magnitude endpoints and signed zero")
        void roundTripsFiniteDoubles() {
            final List<Double> values = List.of(0.1, -0.0, Double.MIN_VALUE, Double.MAX_VALUE);

            for (final Double value : values) {
                assertThat(JsonCodecs.DECIMAL.decode(JsonCodecs.DECIMAL.encode(value))).isEqualTo(value);
            }
        }

        @Test
        @DisplayName("decode rejects overflow but accepts rounded values and signed underflow")
        void handlesBinary64Boundaries() {
            assertRootFailure(
                    JsonCodecs.DECIMAL,
                    JsonNumber.parse("1e400"),
                    "expected a finite number, found 1e400");
            assertRootFailure(
                    JsonCodecs.DECIMAL,
                    JsonNumber.parse("-1e400"),
                    "expected a finite number, found -1e400");
            assertAll(
                    () -> assertThat(JsonCodecs.DECIMAL.decode(JsonNumber.parse("1e-400")))
                            .isEqualTo(0.0),
                    () -> assertThat(JsonCodecs.DECIMAL.decode(JsonNumber.parse("-1e-400")))
                            .isEqualTo(-0.0),
                    () -> assertThat(JsonCodecs.DECIMAL.decode(JsonNumber.parse("9007199254740993")))
                            .isEqualTo(9.007199254740992E15));
        }

        @Test
        @DisplayName("encode rejects non-finite values and preserves canonical finite spellings")
        void encodesOnlyFiniteValues() {
            assertAll(
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> JsonCodecs.DECIMAL.encode(Double.NaN)),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> JsonCodecs.DECIMAL.encode(Double.POSITIVE_INFINITY)),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> JsonCodecs.DECIMAL.encode(Double.NEGATIVE_INFINITY)),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> JsonCodecs.DECIMAL.write(
                                    JsonWriter.compact(),
                                    Double.POSITIVE_INFINITY)),
                    () -> assertThat(JsonCodecs.DECIMAL.encode(-0.0).toJson()).isEqualTo("-0.0"),
                    () -> assertThat(JsonCodecs.DECIMAL.encode(1e21).toJson()).isEqualTo("1.0E21"));
        }

        @Test
        @DisplayName("decode reports every non-number kind through the shared vocabulary")
        void rejectsAllNonNumberKinds() {
            assertRootFailure(JsonCodecs.DECIMAL, JsonObject.empty(), "expected a number, found an object");
            assertRootFailure(JsonCodecs.DECIMAL, JsonArray.empty(), "expected a number, found an array");
            assertRootFailure(JsonCodecs.DECIMAL, new JsonString("1"), "expected a number, found a string");
            assertRootFailure(JsonCodecs.DECIMAL, JsonBoolean.TRUE, "expected a number, found a boolean");
            assertRootFailure(JsonCodecs.DECIMAL, JsonNull.INSTANCE, "expected a number, found null");
        }

        @Test
        @DisplayName("streaming output equals encoded model output for finite edge values")
        void writesEquivalentJson() {
            assertWritesEquivalent(JsonCodecs.DECIMAL, -0.0);
            assertWritesEquivalent(JsonCodecs.DECIMAL, 1e21);
            assertWritesEquivalent(JsonCodecs.DECIMAL, Double.MIN_VALUE);
        }
    }

    /**
     * Covers canonical booleans, raw identity, null contracts, and codec names.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("BOOLEAN and RAW")
    class BooleanAndRawCodecTests {

        @Test
        @DisplayName("BOOLEAN round-trips both values and rejects all other kinds")
        void handlesOnlyBooleans() {
            assertAll(
                    () -> assertThat(JsonCodecs.BOOLEAN.decode(JsonCodecs.BOOLEAN.encode(true))).isTrue(),
                    () -> assertThat(JsonCodecs.BOOLEAN.decode(JsonCodecs.BOOLEAN.encode(false))).isFalse());
            assertRootFailure(JsonCodecs.BOOLEAN, JsonObject.empty(), "expected a boolean, found an object");
            assertRootFailure(JsonCodecs.BOOLEAN, JsonArray.empty(), "expected a boolean, found an array");
            assertRootFailure(JsonCodecs.BOOLEAN, new JsonString("true"), "expected a boolean, found a string");
            assertRootFailure(JsonCodecs.BOOLEAN, JsonNumber.of(1), "expected a boolean, found a number");
            assertRootFailure(JsonCodecs.BOOLEAN, JsonNull.INSTANCE, "expected a boolean, found null");
            assertWritesEquivalent(JsonCodecs.BOOLEAN, true);
        }

        @Test
        @DisplayName("RAW encode and decode preserve every model instance")
        void preservesIdentity() {
            final JsonValue value = JsonObject.builder().put("a", JsonNull.INSTANCE).build();

            assertAll(
                    () -> assertThat(JsonCodecs.RAW.encode(value)).isSameAs(value),
                    () -> assertThat(JsonCodecs.RAW.decode(value)).isSameAs(value),
                    () -> assertThat(JsonCodecs.RAW.decode(JsonNull.INSTANCE)).isSameAs(JsonNull.INSTANCE));
            assertWritesEquivalent(JsonCodecs.RAW, value);
        }

        @Test
        @DisplayName("all scalar codecs reject null arguments by parameter name")
        void rejectsNullArguments() {
            assertRejectsNullArguments(JsonCodecs.STRING, "x");
            assertRejectsNullArguments(JsonCodecs.INT, 1);
            assertRejectsNullArguments(JsonCodecs.UINT, 1);
            assertRejectsNullArguments(JsonCodecs.LONG, 1L);
            assertRejectsNullArguments(JsonCodecs.DECIMAL, 1.0);
            assertRejectsNullArguments(JsonCodecs.BOOLEAN, true);
            assertRejectsNullArguments(JsonCodecs.RAW, JsonNull.INSTANCE);
        }

        @Test
        @DisplayName("built-in codec names are stable and bounded")
        void hasStableNames() {
            assertThat(List.of(
                    JsonCodecs.STRING.toString(),
                    JsonCodecs.INT.toString(),
                    JsonCodecs.UINT.toString(),
                    JsonCodecs.LONG.toString(),
                    JsonCodecs.DECIMAL.toString(),
                    JsonCodecs.BOOLEAN.toString(),
                    JsonCodecs.RAW.toString()))
                    .containsExactly(
                            "JsonCodecs.STRING",
                            "JsonCodecs.INT",
                            "JsonCodecs.UINT",
                            "JsonCodecs.LONG",
                            "JsonCodecs.DECIMAL",
                            "JsonCodecs.BOOLEAN",
                            "JsonCodecs.RAW");
        }
    }

    /**
     * Covers ordered list composition, nested paths, mutability barriers, and iteration.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("listOf")
    class ListCodecTests {

        @Test
        @DisplayName("decodes compact int-backed arrays and preserves order")
        void decodesIntBackedArrays() {
            final List<Integer> decoded = JsonCodecs.listOf(JsonCodecs.INT)
                    .decode(JsonArray.ofInts(new int[] {1, 2}));

            assertThat(decoded).containsExactly(1, 2);
        }

        @Test
        @DisplayName("reports the first failing index and composes nested array indices")
        void composesFailurePointers() {
            assertFailureAt(
                    JsonCodecs.listOf(JsonCodecs.INT),
                    Json.parse("[1, \"x\", 3.5]"),
                    "expected an integer, found a string at /1",
                    "1");
            assertFailureAt(
                    JsonCodecs.listOf(JsonCodecs.listOf(JsonCodecs.INT)),
                    Json.parse("[[1],[2,true]]"),
                    "expected an integer, found a boolean at /1/1",
                    "1",
                    "1");
        }

        @Test
        @DisplayName("requires an array and returns an empty unmodifiable list")
        void enforcesArrayShapeAndUnmodifiableResult() {
            assertRootFailure(JsonCodecs.listOf(JsonCodecs.INT), JsonObject.empty(),
                    "expected an array, found an object");
            final List<Integer> empty = JsonCodecs.listOf(JsonCodecs.INT).decode(JsonArray.empty());
            final List<Integer> values = JsonCodecs.listOf(JsonCodecs.INT).decode(Json.parse("[1,2]"));

            assertAll(
                    () -> assertThat(empty).isEmpty(),
                    () -> assertThatThrownBy(() -> values.add(3))
                            .isInstanceOf(UnsupportedOperationException.class),
                    () -> assertThatThrownBy(() -> values.set(0, 3))
                            .isInstanceOf(UnsupportedOperationException.class),
                    () -> assertThatThrownBy(() -> values.remove(0))
                            .isInstanceOf(UnsupportedOperationException.class));
        }

        @Test
        @DisplayName("encode rejects null elements and null results with exact indices")
        void rejectsBrokenEncodeInputs() {
            final JsonCodec<List<Integer>> integers = JsonCodecs.listOf(JsonCodecs.INT);
            assertThatNullPointerException()
                    .isThrownBy(() -> integers.encode(Arrays.asList(1, null)))
                    .withMessage("list element 1 is null");

            final JsonCodec<List<Integer>> broken = JsonCodecs.listOf(new NullReturningCodec());
            assertThatNullPointerException()
                    .isThrownBy(() -> broken.encode(List.of(1)))
                    .withMessage("codec returned null for list element 0");
            assertThatNullPointerException()
                    .isThrownBy(() -> integers.write(JsonWriter.compact(), Arrays.asList(1, null)))
                    .withMessage("list element 1 is null");
        }

        @Test
        @DisplayName("a nested write failure leaves its writer incomplete")
        void leavesWriterIncompleteAfterElementWriteFailure() {
            final JsonCodec<List<Integer>> codec = JsonCodecs.listOf(JsonCodecs.UINT);
            final JsonWriter writer = JsonWriter.compact();

            assertThatIllegalArgumentException()
                    .isThrownBy(() -> codec.write(writer, List.of(1, -1)))
                    .withMessage("UINT cannot encode -1: expected an integer in [0, 2147483647]");
            assertThatThrownBy(writer::toJson)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("the JSON document is incomplete");
        }

        @Test
        @DisplayName("decode rejects a null element-codec result with its exact index")
        void rejectsBrokenDecodeResult() {
            final JsonCodec<List<Integer>> broken = JsonCodecs.listOf(new NullReturningCodec());

            assertThatNullPointerException()
                    .isThrownBy(() -> broken.decode(JsonArray.ofInts(new int[] {1})))
                    .withMessage("codec returned null for element 0");
        }

        @Test
        @DisplayName("non-decode exceptions from an element codec propagate unchanged")
        void propagatesElementExceptions() {
            final IllegalStateException failure = new IllegalStateException("broken");
            final JsonCodec<List<Integer>> codec = JsonCodecs.listOf(new ThrowingCodec(failure));

            assertAll(
                    () -> assertThatThrownBy(() -> codec.encode(List.of(1))).isSameAs(failure),
                    () -> assertThatThrownBy(() -> codec.decode(JsonArray.ofInts(new int[] {1}))).isSameAs(failure));
        }

        @Test
        @DisplayName("encoding a large linked list uses iteration and preserves every element")
        void encodesLinkedListInOrder() {
            final List<Integer> values = new LinkedList<>();
            for (int value = 0; value < 100_000; value++) {
                values.add(value);
            }

            final JsonArray encoded = (JsonArray) JsonCodecs.listOf(JsonCodecs.INT).encode(values);

            assertAll(
                    () -> assertThat(encoded.size()).isEqualTo(100_000),
                    () -> assertThat(encoded.get(0)).isEqualTo(JsonNumber.of(0)),
                    () -> assertThat(encoded.get(99_999)).isEqualTo(JsonNumber.of(99_999)));
        }

        @Test
        @DisplayName("write streams compact and pretty arrays identically to model serialization")
        void writesEquivalentArrays() {
            final JsonCodec<List<String>> codec = JsonCodecs.listOf(JsonCodecs.STRING);
            final List<String> values = List.of("a", "b");
            final JsonWriter compact = JsonWriter.compact();
            final JsonWriter pretty = JsonWriter.pretty();

            codec.write(compact, values);
            codec.write(pretty, values);

            assertAll(
                    () -> assertThat(compact.toJson()).isEqualTo("[\"a\",\"b\"]"),
                    () -> assertThat(pretty.toJson()).isEqualTo("""
                            [
                              "a",
                              "b"
                            ]"""),
                    () -> assertThat(compact.toJson()).isEqualTo(codec.encode(values).toJson()));
        }

        @Test
        @DisplayName("write exactly matches model serialization for nested pretty object members")
        void writesNestedPrettyObjectMembersExactly() {
            final JsonCodec<List<List<String>>> codec = JsonCodecs.listOf(JsonCodecs.listOf(JsonCodecs.STRING));
            final List<List<String>> values = List.of(List.of(), List.of("a", "b"), List.of());
            final JsonValue encoded = codec.encode(values);
            final JsonWriter actual = JsonWriter.pretty();
            final JsonWriter expected = JsonWriter.pretty();

            actual.beginObject().name("items");
            codec.write(actual, values);
            actual.endObject();
            expected.beginObject().name("items").value(encoded).endObject();

            assertThat(actual.toJson()).isEqualTo(expected.toJson());
        }

        @Test
        @DisplayName("factory rejects null and returns a fresh codec each time")
        @SuppressWarnings("NullArgumentForNonNullParameter")
        void validatesFactoryArgumentAndFreshness() {
            assertThatNullPointerException()
                    .isThrownBy(() -> JsonCodecs.listOf(null))
                    .withMessage("element");
            assertThat(JsonCodecs.listOf(JsonCodecs.INT))
                    .isNotSameAs(JsonCodecs.listOf(JsonCodecs.INT));
            assertRejectsNullArguments(JsonCodecs.listOf(JsonCodecs.INT), List.of(1));
        }

        @Test
        @DisplayName("factory does not invoke a user codec's toString during initialization")
        void doesNotInvokeElementToStringWhileConstructingCodec() {
            assertThatCode(() -> {
                final SelfReferentialCodec codec = new SelfReferentialCodec();
                assertThat(codec.children).isNotNull();
            }).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("ten thousand nested codec names build without recursive string conversion")
        @SuppressWarnings({"rawtypes", "unchecked"})
        void boundsDeeplyNestedNames() {
            JsonCodec codec = JsonCodecs.STRING;
            for (int depth = 0; depth < 10_000; depth++) {
                codec = JsonCodecs.listOf(codec);
            }

            assertThat(codec.toString())
                    .startsWith("JsonCodecs.listOf(")
                    .hasSizeLessThanOrEqualTo(219);
        }
    }

    /**
     * Covers eager enum table validation, exact lookup, and heap-pollution defenses.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("enum codecs")
    class EnumCodecTests {

        @Test
        @DisplayName("wire functions run once per constant in ordinal order and never again")
        void capturesWireFunctionsOnce() {
            final List<String> calls = new ArrayList<>();
            final JsonCodec<Kind> integers = JsonCodecs.intEnum(Kind.class, value -> {
                calls.add("i:" + value.name());
                return value.number();
            });
            final JsonCodec<Kind> strings = JsonCodecs.stringEnum(Kind.class, value -> {
                calls.add("s:" + value.name());
                return value.name().toLowerCase(java.util.Locale.ROOT);
            });

            assertThat(calls).containsExactly("i:A", "i:B", "i:C", "s:A", "s:B", "s:C");
            assertAll(
                    () -> assertThat(integers.decode(JsonNumber.of(2))).isSameAs(Kind.B),
                    () -> assertThat(integers.encode(Kind.C)).isEqualTo(JsonNumber.of(3)),
                    () -> assertThat(strings.decode(new JsonString("a"))).isSameAs(Kind.A),
                    () -> assertThat(strings.encode(Kind.B)).isEqualTo(new JsonString("b")));
            assertWritesEquivalent(integers, Kind.A);
            assertWritesEquivalent(strings, Kind.B);
            assertRejectsNullArguments(integers, Kind.A);
            assertRejectsNullArguments(strings, Kind.A);
            assertThat(calls).containsExactly("i:A", "i:B", "i:C", "s:A", "s:B", "s:C");
        }

        @Test
        @DisplayName("duplicate integer wires name the first and second constants")
        void rejectsDuplicateIntegerWires() {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> JsonCodecs.intEnum(Kind.class, value -> value == Kind.C ? 2 : value.number()))
                    .withMessage("duplicate wire value 2 for B and C");
        }

        @Test
        @DisplayName("string wires reject null and display duplicate text safely")
        void validatesStringWires() {
            assertThatNullPointerException()
                    .isThrownBy(() -> JsonCodecs.stringEnum(Kind.class, value -> value == Kind.B ? null : value.name()))
                    .withMessage("wire value of B is null");
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> JsonCodecs.stringEnum(Kind.class,
                            value -> value == Kind.C ? "a\n" : value == Kind.A ? "a\n" : "b"))
                    .withMessage("duplicate wire value \"a\\n\" for A and C");
        }

        @Test
        @DisplayName("integer enum accepts integral spellings and distinguishes unknown values from range failures")
        void decodesIntegerWires() {
            final JsonCodec<Kind> codec = JsonCodecs.intEnum(Kind.class, Kind::number);

            assertThat(codec.decode(JsonNumber.parse("1.0"))).isSameAs(Kind.A);
            assertRootFailure(codec, JsonNumber.of(27), "expected a known Kind value, found 27");
            assertRootFailure(
                    codec,
                    JsonNumber.parse("3000000000"),
                    "expected an integer in [-2147483648, 2147483647], found 3000000000");
        }

        @Test
        @DisplayName("string enum lookup is case-sensitive and safely bounds unknown text")
        void decodesExactStringWires() {
            final JsonCodec<Kind> codec = JsonCodecs.stringEnum(
                    Kind.class,
                    value -> value.name().toLowerCase(java.util.Locale.ROOT));

            assertThat(codec.decode(new JsonString("a"))).isSameAs(Kind.A);
            assertRootFailure(codec, JsonNumber.of(1), "expected a string, found a number");
            assertRootFailure(codec, new JsonString("A"), "expected a known Kind value, found \"A\"");
            assertRootFailure(
                    codec,
                    new JsonString("\n\ud800"),
                    "expected a known Kind value, found \"\\n\\ud800\"");
            final JsonDecodeException longFailure = catchThrowableOfType(
                    () -> codec.decode(new JsonString("z".repeat(10_000))),
                    JsonDecodeException.class);
            assertThat(longFailure.getMessage())
                    .startsWith("expected a known Kind value, found \"")
                    .hasSizeLessThanOrEqualTo(100);
        }

        @Test
        @DisplayName("constant-body enums work when the declaring enum class is supplied")
        void supportsConstantBodies() {
            final JsonCodec<Bodied> codec = JsonCodecs.intEnum(Bodied.class, value -> value == Bodied.A ? 1 : 2);

            assertAll(
                    () -> assertThat(codec.decode(JsonNumber.of(1))).isSameAs(Bodied.A),
                    () -> assertThat(codec.encode(Bodied.B)).isEqualTo(JsonNumber.of(2)));
        }

        @Test
        @DisplayName("an empty enum constructs and reports every wire value as unknown")
        void supportsEmptyEnums() {
            final JsonCodec<Empty> codec = JsonCodecs.intEnum(Empty.class, value -> 1);

            assertRootFailure(codec, JsonNumber.of(1), "expected a known Empty value, found 1");
        }

        @Test
        @DisplayName("a constant-specific class is rejected when passed through an unchecked call")
        @SuppressWarnings({"rawtypes", "unchecked"})
        void rejectsNonEnumClass() {
            final Class rawType = Bodied.A.getClass();

            assertThatIllegalArgumentException()
                    .isThrownBy(() -> JsonCodecs.intEnum(rawType, value -> 1))
                    .withMessage(rawType.getName() + " is not an enum class");
        }

        @Test
        @DisplayName("encode and write reject a heap-polluted foreign enum constant")
        @SuppressWarnings({"rawtypes", "unchecked"})
        void rejectsForeignConstants() {
            final JsonCodec raw = JsonCodecs.intEnum(Kind.class, Kind::number);

            assertAll(
                    () -> assertThatThrownBy(() -> raw.encode(Other.X))
                            .isInstanceOf(ClassCastException.class),
                    () -> assertThatThrownBy(() -> raw.write(JsonWriter.compact(), Other.X))
                            .isInstanceOf(ClassCastException.class));
        }

        @Test
        @DisplayName("enum codec factories validate arguments and expose stable names")
        @SuppressWarnings("NullArgumentForNonNullParameter")
        void validatesFactoryArgumentsAndNames() {
            assertAll(
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> JsonCodecs.intEnum(null, Kind::number))
                            .withMessage("type"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> JsonCodecs.intEnum(Kind.class, null))
                            .withMessage("wire"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> JsonCodecs.stringEnum(null, Kind::name))
                            .withMessage("type"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> JsonCodecs.stringEnum(Kind.class, null))
                            .withMessage("wire"),
                    () -> assertThat(JsonCodecs.intEnum(Kind.class, Kind::number).toString())
                            .isEqualTo("JsonCodecs.intEnum(Kind)"),
                    () -> assertThat(JsonCodecs.stringEnum(Kind.class, Kind::name).toString())
                            .isEqualTo("JsonCodecs.stringEnum(Kind)"));
        }
    }

    /**
     * Asserts the shared kind failures of one exact-integer codec.
     *
     * @param codec exact-integer codec under test
     */
    private static void assertIntegralKindFailures(@NotNull final JsonCodec<?> codec) {
        assertRootFailure(codec, JsonObject.empty(), "expected an integer, found an object");
        assertRootFailure(codec, JsonArray.empty(), "expected an integer, found an array");
        assertRootFailure(codec, new JsonString("1"), "expected an integer, found a string");
        assertRootFailure(codec, JsonBoolean.TRUE, "expected an integer, found a boolean");
        assertRootFailure(codec, JsonNull.INSTANCE, "expected an integer, found null");
    }

    /**
     * Asserts a root-relative decode failure with exact stable wording.
     *
     * @param codec codec expected to reject the value
     * @param value candidate JSON value
     * @param expectedMessage exact expected reason and message
     */
    private static void assertRootFailure(@NotNull final JsonCodec<?> codec,
            @NotNull final JsonValue value,
            @NotNull final String expectedMessage) {
        final JsonDecodeException failure = catchThrowableOfType(
                () -> codec.decode(value),
                JsonDecodeException.class);
        assertAll(
                () -> assertThat(failure.getMessage()).isEqualTo(expectedMessage),
                () -> assertThat(failure.reason()).isEqualTo(expectedMessage),
                () -> assertThat(failure.path().isRoot()).isTrue());
    }

    /**
     * Asserts an indexed decode failure with exact message and pointer segments.
     *
     * @param codec codec expected to reject one nested value
     * @param value candidate JSON value
     * @param expectedMessage exact path-qualified message
     * @param expectedSegments literal outermost-to-innermost path segments
     */
    private static void assertFailureAt(@NotNull final JsonCodec<?> codec,
            @NotNull final JsonValue value,
            @NotNull final String expectedMessage,
            @NotNull final String... expectedSegments) {
        final JsonDecodeException failure = catchThrowableOfType(
                () -> codec.decode(value),
                JsonDecodeException.class);
        assertAll(
                () -> assertThat(failure.getMessage()).isEqualTo(expectedMessage),
                () -> assertThat(failure.path().segments()).containsExactly(expectedSegments));
    }

    /**
     * Compares compact and pretty streaming output with model serialization.
     *
     * @param <T> Java value type
     * @param codec codec under test
     * @param value representative non-null value
     */
    private static <T> void assertWritesEquivalent(@NotNull final JsonCodec<T> codec,
            @NotNull final T value) {
        final JsonValue encoded = codec.encode(value);
        final JsonWriter compact = JsonWriter.compact();
        final JsonWriter pretty = JsonWriter.pretty();
        codec.write(compact, value);
        codec.write(pretty, value);

        final JsonWriter expectedPretty = JsonWriter.pretty();
        expectedPretty.value(encoded);

        assertAll(
                () -> assertThat(compact.toJson()).isEqualTo(encoded.toJson()),
                () -> assertThat(pretty.toJson()).isEqualTo(expectedPretty.toJson()));
    }

    /**
     * Asserts the common null contract of a built-in codec.
     *
     * @param <T> Java value type
     * @param codec codec under test
     * @param sample representative non-null value used when testing a null writer
     */
    @SuppressWarnings("NullArgumentForNonNullParameter")
    private static <T> void assertRejectsNullArguments(@NotNull final JsonCodec<T> codec,
            @NotNull final T sample) {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> codec.encode(null))
                        .withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> codec.decode(null))
                        .withMessage("json"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> codec.write(null, sample))
                        .withMessage("writer"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> codec.write(JsonWriter.compact(), null))
                        .withMessage("value"));
    }

    /**
     * Reproduces construction of a codec that refers to itself before all of its state is initialized.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SelfReferentialCodec implements JsonCodec<Object> {

        /**
         * Nested codec constructed before {@link #label} is initialized.
         */
        @NotNull
        private final JsonCodec<List<Object>> children;

        /**
         * State deliberately unavailable while {@link #children} is constructed.
         */
        @NotNull
        private final List<String> label;

        /**
         * Creates the self-referential codec in the order that exposes premature string conversion.
         */
        private SelfReferentialCodec() {
            this.children = JsonCodecs.listOf(this);
            this.label = new ArrayList<>();
        }

        /**
         * Encodes a placeholder value because the test exercises only construction.
         *
         * @param value ignored non-null Java value
         * @return JSON null
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final Object value) {
            Objects.requireNonNull(value, "value");
            return JsonNull.INSTANCE;
        }

        /**
         * Decodes a placeholder value because the test exercises only construction.
         *
         * @param json ignored non-null JSON value
         * @return a fresh Java object
         * @throws NullPointerException if {@code json} is {@code null}
         */
        @NotNull
        @Override
        public Object decode(@NotNull final JsonValue json) {
            Objects.requireNonNull(json, "json");
            return new Object();
        }

        /**
         * Reads state that is unavailable during nested-codec construction.
         *
         * @return a state-dependent diagnostic name
         */
        @NotNull
        @Override
        public String toString() {
            return "SelfReferentialCodec(" + this.label.size() + ")";
        }
    }

    /**
     * Violates the codec result contract to exercise defensive list checks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NullReturningCodec implements JsonCodec<Integer> {

        /**
         * Creates the deliberately broken codec.
         */
        private NullReturningCodec() {
        }

        /**
         * Returns a forbidden Java null.
         *
         * @param value ignored non-null value
         * @return Java {@code null}, deliberately violating the codec contract
         */
        @NotNull
        @Override
        @SuppressWarnings("DataFlowIssue")
        public JsonValue encode(@NotNull final Integer value) {
            Objects.requireNonNull(value, "value");
            return null;
        }

        /**
         * Returns a forbidden Java null.
         *
         * @param json ignored non-null value
         * @return Java {@code null}, deliberately violating the codec contract
         */
        @NotNull
        @Override
        @SuppressWarnings("DataFlowIssue")
        public Integer decode(@NotNull final JsonValue json) {
            Objects.requireNonNull(json, "json");
            return null;
        }
    }

    /**
     * Throws one retained exception from both directions to verify identity-preserving propagation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingCodec implements JsonCodec<Integer> {

        /**
         * Exception propagated by both codec operations.
         */
        @NotNull
        private final RuntimeException failure;

        /**
         * Captures the exception that both operations throw.
         *
         * @param failure retained test exception
         */
        private ThrowingCodec(@NotNull final RuntimeException failure) {
            this.failure = failure;
        }

        /**
         * Throws the retained exception.
         *
         * @param value ignored value
         * @return never returns
         * @throws RuntimeException always, using the retained instance
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final Integer value) {
            throw this.failure;
        }

        /**
         * Throws the retained exception.
         *
         * @param json ignored value
         * @return never returns
         * @throws RuntimeException always, using the retained instance
         */
        @NotNull
        @Override
        public Integer decode(@NotNull final JsonValue json) {
            throw this.failure;
        }
    }

    /**
     * Supplies stable distinct wire values for enum codec tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Kind {

        /**
         * First constant with wire integer 1.
         */
        A(1),

        /**
         * Second constant with wire integer 2.
         */
        B(2),

        /**
         * Third constant with wire integer 3.
         */
        C(3);

        /**
         * Stable integer wire value.
         */
        private final int number;

        /**
         * Creates one test constant.
         *
         * @param number stable integer wire value
         */
        Kind(final int number) {
            this.number = number;
        }

        /**
         * Returns the stable test wire integer.
         *
         * @return integer in the range 1 through 3
         */
        private int number() {
            return this.number;
        }
    }

    /**
     * Verifies that constant-specific subclasses remain encodable through the declared enum class.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Bodied {

        /**
         * Constant with a constant-specific class body.
         */
        A {
        },

        /**
         * Ordinary enum constant.
         */
        B
    }

    /**
     * Exercises the valid zero-constant enum case.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Empty {
    }

    /**
     * Supplies a foreign enum constant for heap-polluted calls.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Other {

        /**
         * The foreign constant.
         */
        X
    }
}
