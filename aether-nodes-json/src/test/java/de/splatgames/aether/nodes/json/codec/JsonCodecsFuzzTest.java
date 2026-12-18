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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonParseResult;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.JsonWriter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes built-in codec totality, round trips, and relative failure pointers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonCodecsFuzzTest {

    /**
     * Stable codec set containing every built-in shape and both enum mappings.
     */
    @NotNull
    private static final List<JsonCodec<?>> CODECS = List.of(
            JsonCodecs.STRING,
            JsonCodecs.INT,
            JsonCodecs.UINT,
            JsonCodecs.LONG,
            JsonCodecs.DECIMAL,
            JsonCodecs.BOOLEAN,
            JsonCodecs.RAW,
            JsonCodecs.listOf(JsonCodecs.INT),
            JsonCodecs.listOf(JsonCodecs.listOf(JsonCodecs.STRING)),
            JsonCodecs.listOf(JsonCodecs.RAW),
            JsonCodecs.stringEnum(FuzzKind.class, value -> value.name().toLowerCase(java.util.Locale.ROOT)),
            JsonCodecs.intEnum(FuzzKind.class, FuzzKind::wire));

    @FuzzTest
    @DisplayName("built-in codecs either reject with JsonDecodeException or round-trip a non-null result")
    void builtInCodecsAreTotal(@NotNull final FuzzedDataProvider data) {
        final JsonValue value = parsedValue(data.consumeRemainingAsBytes());
        if (value == null) {
            return;
        }

        for (final JsonCodec<?> codec : CODECS) {
            exerciseRoundTrip(codec, value);
        }
    }

    @FuzzTest
    @DisplayName("every built-in decode failure pointer resolves inside the input model")
    void failurePointersResolve(@NotNull final FuzzedDataProvider data) {
        final JsonValue value = parsedValue(data.consumeRemainingAsBytes());
        if (value == null) {
            return;
        }

        for (final JsonCodec<?> codec : CODECS) {
            try {
                codec.decode(value);
            } catch (final JsonDecodeException failure) {
                assertThat(resolve(value, failure.path())).isNotNull();
                final String expected = failure.path().isRoot()
                        ? failure.reason()
                        : failure.reason() + " at " + failure.path();
                assertThat(failure.getMessage()).isEqualTo(expected);
            }
        }
    }

    @FuzzTest
    @DisplayName("field helpers are total and optional null rules agree with direct member lookup")
    void fieldsAreTotal(@NotNull final FuzzedDataProvider data) {
        final byte[] input = data.consumeRemainingAsBytes();
        final int separator = separator(input);
        if (separator < 0) {
            return;
        }
        final JsonValue value = parsedValue(Arrays.copyOf(input, separator));
        if (!(value instanceof JsonObject object)) {
            return;
        }
        final int nameLength = Math.min(input.length - separator - 1, 64);
        final String name = new String(input, separator + 1, nameLength, StandardCharsets.UTF_8);
        final JsonValue member = object.find(name);

        exerciseFieldOperations(
                object,
                name,
                JsonCodecs.INT,
                Integer.valueOf(0),
                member == null || member == JsonNull.INSTANCE);
        exerciseFieldOperations(
                object,
                name,
                JsonCodecs.RAW,
                JsonNull.INSTANCE,
                member == null);
        try {
            final JsonValue raw = JsonFields.find(object, name, JsonCodecs.RAW);
            assertThat(raw).isSameAs(member);
        } catch (final JsonDecodeException failure) {
            throw new AssertionError("RAW must decode every present member", failure);
        }
    }

    /**
     * Parses fuzzer bytes through the forgiving result API.
     *
     * @param bytes arbitrary byte sequence interpreted as UTF-8 text with replacement
     * @return parsed immutable value, or {@code null} for malformed JSON
     */
    @Nullable
    private static JsonValue parsedValue(@NotNull final byte @NotNull [] bytes) {
        final String text = new String(bytes, StandardCharsets.UTF_8);
        return Json.read(text).value();
    }

    /**
     * Finds the first byte that separates a JSON document from its fuzzed field name.
     *
     * <p>A literal NUL cannot occur in valid JSON text, so the separator leaves the leading byte range unchanged for
     * {@link #parsedValue(byte[])} and permits the trailing member name to exercise {@link JsonFields}.
     *
     * @param input arbitrary fuzz input
     * @return the first NUL offset, or {@code -1} when the input has no field-name suffix
     */
    private static int separator(@NotNull final byte @NotNull [] input) {
        for (int index = 0; index < input.length; index++) {
            if (input[index] == 0) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Exercises decode, re-encode, repeated decode, and streaming for one codec.
     *
     * @param codec codec under test
     * @param input parsed input model
     */
    @SuppressWarnings({"ReferenceEquality", "unchecked"})
    private static void exerciseRoundTrip(@NotNull final JsonCodec<?> codec,
            @NotNull final JsonValue input) {
        final JsonCodec<Object> unchecked = (JsonCodec<Object>) codec;
        final Object decoded;
        try {
            decoded = Objects.requireNonNull(unchecked.decode(input), "decoded");
        } catch (final JsonDecodeException expected) {
            assertThat(expected.path()).isNotNull();
            return;
        }
        final JsonValue encoded = Objects.requireNonNull(unchecked.encode(decoded), "encoded");
        final Object decodedAgain = unchecked.decode(encoded);
        assertThat(decodedAgain).isEqualTo(decoded);
        if (codec == JsonCodecs.STRING
                || codec == JsonCodecs.BOOLEAN
                || codec == JsonCodecs.RAW
                || codec == JsonCodecs.INT
                || codec == JsonCodecs.LONG
                || codec == JsonCodecs.UINT) {
            assertThat(encoded).isEqualTo(input);
        }
        final JsonWriter writer = JsonWriter.compact();
        unchecked.write(writer, decoded);
        final JsonParseResult written = Json.read(writer.toJson());
        assertThat(written.value()).isEqualTo(encoded);
    }

    /**
     * Exercises all three field access modes and pins the optional-null predicate on successful find.
     *
     * @param object fuzzed source object
     * @param name fuzzed exact member name
     * @param <T> Java field type
     * @param codec codec under test
     * @param fallback type-correct fallback for defaulted lookup
     * @param findShouldBeNull whether successful optional lookup must return Java null
     */
    private static <T> void exerciseFieldOperations(@NotNull final JsonObject object,
            @NotNull final String name,
            @NotNull final JsonCodec<T> codec,
            @NotNull final T fallback,
            final boolean findShouldBeNull) {
        try {
            final T found = JsonFields.find(object, name, codec);
            assertThat(found == null).isEqualTo(findShouldBeNull);
        } catch (final JsonDecodeException expected) {
            assertThat(expected.path().segments()).startsWith(name);
        }
        try {
            JsonFields.require(object, name, codec);
        } catch (final JsonDecodeException expected) {
            assertThat(expected.path().segments()).startsWith(name);
        }
        try {
            final T result = JsonFields.findOr(object, name, codec, fallback);
            assertThat(result).isNotNull();
        } catch (final JsonDecodeException expected) {
            assertThat(expected.path().segments()).startsWith(name);
        }
    }

    /**
     * Resolves a relative pointer by exact object names and canonical decimal array indices.
     *
     * @param root input model at the pointer root
     * @param pointer relative failure pointer
     * @return the addressed existing value, or {@code null} if the pointer is invalid
     */
    @Nullable
    private static JsonValue resolve(@NotNull final JsonValue root, @NotNull final JsonPointer pointer) {
        JsonValue current = root;
        for (final String segment : pointer.segments()) {
            if (current instanceof JsonObject object) {
                current = object.find(segment);
            } else if (current instanceof JsonArray array) {
                final int index;
                try {
                    index = Integer.parseInt(segment);
                } catch (final NumberFormatException exception) {
                    return null;
                }
                if (index < 0 || index >= array.size() || !Integer.toString(index).equals(segment)) {
                    return null;
                }
                current = array.get(index);
            } else {
                return null;
            }
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    /**
     * Supplies stable integer and lower-case string wire values to fuzzed enum codecs.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum FuzzKind {

        /**
         * First known value.
         */
        LOW(1),

        /**
         * Second known value.
         */
        HIGH(2);

        /**
         * Stable integer wire value.
         */
        private final int wire;

        /**
         * Creates one known value.
         *
         * @param wire stable integer wire value
         */
        FuzzKind(final int wire) {
            this.wire = wire;
        }

        /**
         * Returns the stable integer wire value.
         *
         * @return 1 or 2
         */
        private int wire() {
            return this.wire;
        }
    }
}
