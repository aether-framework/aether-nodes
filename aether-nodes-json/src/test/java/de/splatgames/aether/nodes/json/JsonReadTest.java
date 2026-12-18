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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies facade reading across grammar, number, duplicate, depth, and size contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonReadTest {

    @Test
    @DisplayName("string-reading facade overloads reject every null reference argument")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final JsonLimits limits = JsonLimits.defaults();
        assertThatNullPointerException().isThrownBy(() -> Json.read(null)).withMessage("text");
        assertThatNullPointerException().isThrownBy(() -> Json.read(null, limits)).withMessage("text");
        assertThatNullPointerException().isThrownBy(() -> Json.read("1", null)).withMessage("limits");
        assertThatNullPointerException()
                .isThrownBy(() -> Json.read(null, limits, Cancellation.NONE))
                .withMessage("text");
        assertThatNullPointerException()
                .isThrownBy(() -> Json.read("1", limits, null))
                .withMessage("cancellation");
        assertThatNullPointerException().isThrownBy(() -> Json.parse(null)).withMessage("text");
    }

    @Test
    @DisplayName("empty and whitespace-only texts report unexpected end at the exact UTF-16 offset")
    void reportsEmptyInput() {
        assertError("", JsonCodes.UNEXPECTED_END, 0, "unexpected end of JSON input, expected a value");
        assertError(" \t\r\n", JsonCodes.UNEXPECTED_END, 4, "unexpected end of JSON input, expected a value");
    }

    @Test
    @DisplayName("accepts every scalar kind as a top-level JSON text")
    void acceptsTopLevelScalars() {
        assertAll(
                () -> assertThat(Json.read("1").value()).isEqualTo(JsonNumber.of(1)),
                () -> assertThat(Json.read("\"a\"").value()).isEqualTo(new JsonString("a")),
                () -> assertThat(Json.read("true").value()).isSameAs(JsonBoolean.TRUE),
                () -> assertThat(Json.read("null").value()).isSameAs(JsonNull.INSTANCE),
                () -> assertThat(Json.read(" false ").value()).isSameAs(JsonBoolean.FALSE));
    }

    @ParameterizedTest(name = "{0} reports {1} at {2}")
    @CsvSource(delimiter = '|', value = {
        "[1,] | UNEXPECTED_CHARACTER | 3 | unexpected character `]` in JSON, expected a value",
        "{\"a\":1,} | UNEXPECTED_CHARACTER | 7 | unexpected character `}` in JSON, expected a member name",
        "[1 2] | UNEXPECTED_CHARACTER | 3 | unexpected character `2` in JSON, expected ',' or ']'",
        "{\"a\" 1} | UNEXPECTED_CHARACTER | 5 | unexpected character `1` in JSON, expected ':'",
        "{1:2} | UNEXPECTED_CHARACTER | 1 | unexpected character `1` in JSON, expected a member name or '}'",
        "[,1] | UNEXPECTED_CHARACTER | 1 | unexpected character `,` in JSON, expected a value or ']'",
        "{} {} | TRAILING_CONTENT | 3 | unexpected content after the JSON value",
        "nulls | TRAILING_CONTENT | 4 | unexpected content after the JSON value"
    })
    @DisplayName("reports exact punctuation and trailing-content errors")
    void reportsPunctuationErrors(@NotNull final String text,
            @NotNull final JsonCodes code,
            final int offset,
            @NotNull final String message) {
        assertError(text, code, offset, message);
    }

    @Test
    @DisplayName("incomplete containers report the exact construct expected at input end")
    void reportsIncompleteContainers() {
        assertError("[1", JsonCodes.UNEXPECTED_END, 2,
                "unexpected end of JSON input, expected ',' or ']'");
        assertError("{\"a\":", JsonCodes.UNEXPECTED_END, 5,
                "unexpected end of JSON input, expected a value");
        assertError("{", JsonCodes.UNEXPECTED_END, 1,
                "unexpected end of JSON input, expected a member name or '}'");
        assertError("[nulls]", JsonCodes.UNEXPECTED_CHARACTER, 5,
                "unexpected character `s` in JSON, expected ',' or ']'");
    }

    @Test
    @DisplayName("accepts only the four JSON whitespace characters and rejects a byte-order mark")
    void validatesWhitespace() {
        assertError((char) 0x00a0 + "{}", JsonCodes.UNEXPECTED_CHARACTER, 0,
                "unexpected character U+00A0 in JSON, expected a value");
        assertError("{}" + (char) 0x000b, JsonCodes.TRAILING_CONTENT, 2,
                "unexpected content after the JSON value");
        assertError((char) 0x000c + "1", JsonCodes.UNEXPECTED_CHARACTER, 0,
                "unexpected character U+000C in JSON, expected a value");
        assertError((char) 0xfeff + "{}", JsonCodes.UNEXPECTED_CHARACTER, 0,
                "unexpected character U+FEFF in JSON, expected a value");
    }

    @Test
    @DisplayName("reports precise literal and number grammar failures")
    void validatesLiteralsAndNumbers() {
        assertError("tru", JsonCodes.UNEXPECTED_END, 3, "unexpected end of JSON input, expected 'true'");
        assertError("trve", JsonCodes.UNEXPECTED_CHARACTER, 2,
                "unexpected character `v` in JSON, expected 'true'");
        assertError("01", JsonCodes.INVALID_NUMBER, 0,
                "invalid JSON number `01`: leading zeros are not allowed");
        assertError("1.", JsonCodes.INVALID_NUMBER, 0,
                "invalid JSON number `1.`: expected a digit after the decimal point");
        assertError("1e+", JsonCodes.INVALID_NUMBER, 0,
                "invalid JSON number `1e+`: expected a digit in the exponent");
        assertError("1.2.3", JsonCodes.INVALID_NUMBER, 0,
                "invalid JSON number `1.2.3`: unexpected character after the number");
        assertError("1e1000000000", JsonCodes.INVALID_NUMBER, 0,
                "invalid JSON number `1e1000000000`: the exponent magnitude exceeds 999999999");
        assertError("-", JsonCodes.INVALID_NUMBER, 0,
                "invalid JSON number `-`: expected a digit");
        assertError("-01", JsonCodes.INVALID_NUMBER, 0,
                "invalid JSON number `-01`: leading zeros are not allowed");
        assertError("[1-2]", JsonCodes.INVALID_NUMBER, 1,
                "invalid JSON number `1-2`: unexpected character after the number");
        assertError(".5", JsonCodes.UNEXPECTED_CHARACTER, 0,
                "unexpected character `.` in JSON, expected a value");
        assertError("+1", JsonCodes.UNEXPECTED_CHARACTER, 0,
                "unexpected character `+` in JSON, expected a value");
        assertError("NaN", JsonCodes.UNEXPECTED_CHARACTER, 0,
                "unexpected character `N` in JSON, expected a value");
        assertError("Infinity", JsonCodes.UNEXPECTED_CHARACTER, 0,
                "unexpected character `I` in JSON, expected a value");
        assertError("-Infinity", JsonCodes.INVALID_NUMBER, 0,
                "invalid JSON number `-`: expected a digit");
        assertError("True", JsonCodes.UNEXPECTED_CHARACTER, 0,
                "unexpected character `T` in JSON, expected a value");
        assertError("NULL", JsonCodes.UNEXPECTED_CHARACTER, 0,
                "unexpected character `N` in JSON, expected a value");
    }

    @Test
    @DisplayName("invalid unicode escapes retain a complete supplementary character in the diagnostic")
    void reportsSupplementaryCharacterAfterInvalidUnicodeEscape() {
        assertError("\"\\u12😀\"", JsonCodes.INVALID_ESCAPE, 1,
                "invalid escape sequence `\\u12😀` in JSON string");
    }

    @Test
    @DisplayName("enforces number, text, and nesting limits at and one beyond each boundary")
    void enforcesLimits() {
        final String numberAtLimit = "1".repeat(1_024);
        assertThat(Json.read(numberAtLimit).isSuccess()).isTrue();
        assertError("1".repeat(1_025), JsonCodes.LENGTH_LIMIT, 0,
                "JSON number exceeds the limit of 1024 characters");

        final JsonLimits lengthFive = JsonLimits.defaults().withMaxLength(5);
        assertThat(Json.read("[1,2]", lengthFive).isSuccess()).isTrue();
        assertError("[1, 2]", lengthFive, JsonCodes.LENGTH_LIMIT, 5,
                "JSON text exceeds the limit of 5 characters");

        final String depth512 = "[".repeat(512) + "]".repeat(512);
        assertThat(Json.read(depth512).isSuccess()).isTrue();
        assertError("[".repeat(513), JsonCodes.DEPTH_LIMIT, 512,
                "JSON nesting exceeds the limit of 512");
        assertError("[".repeat(1_000_000), JsonCodes.DEPTH_LIMIT, 512,
                "JSON nesting exceeds the limit of 512");

        final JsonLimits depthOne = JsonLimits.defaults().withMaxDepth(1);
        assertThat(Json.read("[1]", depthOne).isSuccess()).isTrue();
        assertThat(Json.read("1", depthOne).isSuccess()).isTrue();
        assertError("[[1]]", depthOne, JsonCodes.DEPTH_LIMIT, 1,
                "JSON nesting exceeds the limit of 1");

        final JsonLimits lengthZero = JsonLimits.defaults().withMaxLength(0);
        assertError("", lengthZero, JsonCodes.UNEXPECTED_END, 0,
                "unexpected end of JSON input, expected a value");
        assertError(" ", lengthZero, JsonCodes.LENGTH_LIMIT, 0,
                "JSON text exceeds the limit of 0 characters");
    }

    @Test
    @DisplayName("the maximum configurable number length remains exact without BigDecimal construction")
    void readsMaximumLengthNumberExactly() {
        final String digits = "1".repeat(100_000);
        final JsonLimits limits = JsonLimits.defaults().withMaxNumberLength(100_000);
        final JsonNumber first = (JsonNumber) Json.read(digits, limits).valueOrThrow();
        final JsonNumber second = (JsonNumber) Json.read(digits, limits).valueOrThrow();
        assertAll(
                () -> assertThat(first.lexeme()).hasSize(100_000),
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()));
    }

    @Test
    @DisplayName("rejects decoded duplicate names by default and supports deterministic last wins")
    void handlesDuplicateNames() {
        assertError("{\"a\":1,\"\\u0061\":2}", JsonCodes.DUPLICATE_NAME, 7,
                "duplicate member name `\"a\"` in JSON object");
        final JsonLimits lastWins = JsonLimits.defaults().withDuplicateKeys(DuplicateKeyPolicy.LAST_WINS);
        final JsonObject value = (JsonObject) Json.read("{\"a\":1,\"b\":2,\"a\":3}", lastWins)
                .valueOrThrow();
        assertAll(
                () -> assertThat(value.toJson()).isEqualTo("{\"a\":3,\"b\":2}"),
                () -> assertThat(value.members().sequencedKeySet()).containsExactly("a", "b"),
                () -> assertThat(Json.read("{\"a\":{\"a\":1},\"b\":{\"a\":2}}").isSuccess()).isTrue());
        assertError(
                "{\"a0\":0,\"a1\":1,\"a2\":2,\"a3\":3,\"a4\":4,\"a5\":5,\"a6\":6,\"a7\":7,"
                        + "\"a8\":8,\"a9\":9,\"a10\":10,\"a7\":12}",
                JsonCodes.DUPLICATE_NAME,
                80,
                "duplicate member name `\"a7\"` in JSON object");
    }

    @Test
    @DisplayName("cancellation during facade tree building propagates the shared signal unwrapped")
    void propagatesCancellationDuringTreeBuilding() {
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 2;
        final String text = "[" + "0,".repeat(100_000) + "0]";
        assertThatExceptionOfType(CancelledException.class)
                .isThrownBy(() -> Json.read(text, JsonLimits.defaults(), cancellation))
                .isSameAs(CancelledException.shared());
        assertThat(polls).hasValue(2);
    }

    @Test
    @DisplayName("parses representative RFC object, array, string, number, and boolean documents")
    void parsesRepresentativeDocuments() {
        final JsonObject image = JsonObject.builder()
                .put("Image", JsonObject.builder()
                        .put("Width", 800)
                        .put("Height", 600)
                        .put("Title", "View from 15th Floor")
                        .put("Thumbnail", JsonObject.builder()
                                .put("Url", "http://www.example.com/image/481989943")
                                .put("Height", 125)
                                .put("Width", "100")
                                .build())
                        .put("Animated", false)
                        .put("IDs", JsonArray.ofInts(new int[] {116, 943, 234, 38793}))
                        .build())
                .build();
        final String text = "{\"Image\":{\"Width\":800,\"Height\":600,"
                + "\"Title\":\"View from 15th Floor\",\"Thumbnail\":{"
                + "\"Url\":\"http://www.example.com/image/481989943\",\"Height\":125,\"Width\":\"100\"},"
                + "\"Animated\":false,\"IDs\":[116,943,234,38793]}}";
        assertAll(
                () -> assertThat(Json.read(text).value()).isEqualTo(image),
                () -> assertThat(Json.read("\"Hello world!\"").value()).isEqualTo(new JsonString("Hello world!")),
                () -> assertThat(Json.read("42").value()).isEqualTo(JsonNumber.of(42)),
                () -> assertThat(Json.read("true").value()).isSameAs(JsonBoolean.TRUE));
    }

    private static void assertError(@NotNull final String text,
            @NotNull final JsonCodes code,
            final int offset,
            @NotNull final String message) {
        assertError(text, JsonLimits.defaults(), code, offset, message);
    }

    private static void assertError(@NotNull final String text,
            @NotNull final JsonLimits limits,
            @NotNull final JsonCodes code,
            final int offset,
            @NotNull final String message) {
        final JsonParseResult result = Json.read(text, limits);
        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.error()).isNotNull(),
                () -> assertThat(result.error().code()).isSameAs(code),
                () -> assertThat(result.error().offset()).isEqualTo(offset),
                () -> assertThat(result.error().message().toPlainString()).isEqualTo(message));
    }
}
