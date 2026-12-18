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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes JSON text, strict UTF-8, pull reading, skipping, and arbitrary UTF-16 content.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonFuzzTest {

    @FuzzTest
    @DisplayName("string reading never throws and successful values serialize canonically")
    void readNeverThrows(@NotNull final FuzzedDataProvider data) {
        final String text = new String(data.consumeRemainingAsBytes(), StandardCharsets.UTF_8);
        final JsonParseResult first = Json.read(text);
        final JsonParseResult second = Json.read(text);

        assertWellFormedResult(first, text.length());
        assertEquivalent(first, second);
        if (first.value() != null) {
            final String compact = Json.write(first.value());
            final JsonParseResult compactRead = Json.read(compact);
            final String pretty = Json.writePretty(first.value());
            final JsonParseResult prettyRead = Json.read(pretty);
            assertAll(
                    () -> assertThat(compactRead.value()).isEqualTo(first.value()),
                    () -> assertThat(Json.write(compactRead.value())).isEqualTo(compact),
                    () -> assertThat(prettyRead.value()).isEqualTo(first.value()));
        }
    }

    @FuzzTest
    @DisplayName("strict UTF-8 reading agrees with the JDK decoder and string reader")
    void readUtf8NeverThrows(@NotNull final FuzzedDataProvider data) {
        final byte[] bytes = data.consumeRemainingAsBytes();
        final JsonParseResult actual = Json.readUtf8(bytes);
        final String decoded = decodeStrict(bytes);

        assertWellFormedResult(actual, decoded == null ? Integer.MAX_VALUE : decoded.length());
        if (decoded == null) {
            assertAll(
                    () -> assertThat(actual.value()).isNull(),
                    () -> assertThat(actual.error()).isNotNull(),
                    () -> assertThat(actual.error().code()).isSameAs(JsonCodes.MALFORMED_UTF8));
        } else {
            assertEquivalent(actual, Json.read(decoded));
        }
    }

    @FuzzTest
    @DisplayName("pull tokens independently rebuild the facade result and skipping reaches the same terminal state")
    void pullMatchesTree(@NotNull final FuzzedDataProvider data) {
        final String text = new String(data.consumeRemainingAsBytes(), StandardCharsets.UTF_8);
        final JsonParseResult expected = Json.read(text);
        final JsonParseResult rebuilt = FuzzTreeBuilder.build(JsonReader.of(text), text);
        final JsonReader skipping = JsonReader.of(text);

        skipping.skipValue();
        final JsonToken terminal = skipping.peek();

        assertEquivalent(rebuilt, expected);
        if (expected.value() != null) {
            assertThat(terminal).isSameAs(JsonToken.END);
        } else {
            assertAll(
                    () -> assertThat(terminal).isSameAs(JsonToken.ERROR),
                    () -> assertThat(skipping.error()).isEqualTo(expected.error()));
        }
    }

    @FuzzTest
    @DisplayName("arbitrary UTF-16 never throws and successful output contains no unpaired surrogate")
    void arbitraryUtf16(@NotNull final FuzzedDataProvider data) {
        final String text = arbitraryUtf16(data.consumeRemainingAsBytes());
        final JsonParseResult result = Json.read(text);

        assertWellFormedResult(result, text.length());
        if (result.value() != null) {
            final String output = Json.write(result.value());
            final String decoded = decodeStrict(Json.writeUtf8(result.value()));
            assertThat(decoded).isEqualTo(output);
        }
    }

    /**
     * Verifies the disjoint result invariant and its UTF-16 error bound.
     *
     * @param result result to inspect
     * @param maximumOffset maximum valid offset, or {@link Integer#MAX_VALUE} when the decoded length is unavailable
     */
    private static void assertWellFormedResult(@NotNull final JsonParseResult result, final int maximumOffset) {
        assertThat((result.value() == null) ^ (result.error() == null)).isTrue();
        if (result.error() != null) {
            assertThat(result.error().offset()).isBetween(0, maximumOffset);
        }
    }

    /**
     * Compares two results without relying on result-carrier identity.
     *
     * @param actual first result
     * @param expected second result
     */
    private static void assertEquivalent(@NotNull final JsonParseResult actual,
            @NotNull final JsonParseResult expected) {
        assertAll(
                () -> assertThat(actual.value()).isEqualTo(expected.value()),
                () -> assertThat(actual.error()).isEqualTo(expected.error()));
    }

    /**
     * Strictly decodes UTF-8 for the independent byte-reader oracle.
     *
     * @param bytes candidate UTF-8 bytes
     * @return decoded text, or {@code null} when the JDK reports malformed or unmappable input
     */
    @Nullable
    private static String decodeStrict(@NotNull final byte @NotNull [] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (final CharacterCodingException exception) {
            return null;
        }
    }

    /**
     * Maps arbitrary bytes directly to UTF-16 code units, retaining lone surrogates and an odd trailing byte.
     *
     * @param bytes fuzzer-provided bytes
     * @return a string containing every generated code unit
     */
    @NotNull
    private static String arbitraryUtf16(@NotNull final byte @NotNull [] bytes) {
        final char[] chars = new char[(bytes.length + 1) / 2];
        for (int index = 0; index < chars.length; index++) {
            final int low = bytes[index * 2] & 0xff;
            final int high = index * 2 + 1 < bytes.length ? bytes[index * 2 + 1] & 0xff : 0;
            chars[index] = (char) (low | high << 8);
        }
        return new String(chars);
    }

    /**
     * Independently materializes a pull token stream for the facade differential oracle.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FuzzTreeBuilder {

        /**
         * Token source under test.
         */
        @NotNull
        private final JsonReader reader;

        /**
         * Exact input retained by a failure result.
         */
        @NotNull
        private final String text;

        /**
         * Open array and object frames.
         */
        @NotNull
        private final List<Frame> frames = new ArrayList<>();

        /**
         * Completed top-level value.
         */
        @Nullable
        private JsonValue root;

        /**
         * Creates an independent token consumer.
         *
         * @param reader token source
         * @param text exact input
         */
        private FuzzTreeBuilder(@NotNull final JsonReader reader, @NotNull final String text) {
            this.reader = reader;
            this.text = text;
        }

        /**
         * Rebuilds one complete token stream.
         *
         * @param reader token source
         * @param text exact input
         * @return independently materialized result
         */
        @NotNull
        private static JsonParseResult build(@NotNull final JsonReader reader, @NotNull final String text) {
            return new FuzzTreeBuilder(
                    Objects.requireNonNull(reader, "reader"),
                    Objects.requireNonNull(text, "text")).run();
        }

        /**
         * Consumes tokens until the terminal result.
         *
         * @return materialized success or reader failure
         */
        @NotNull
        private JsonParseResult run() {
            while (true) {
                final JsonToken token = this.reader.next();
                switch (token) {
                    case BEGIN_ARRAY -> this.frames.add(new ArrayFrame());
                    case BEGIN_OBJECT -> this.frames.add(new ObjectFrame());
                    case NAME -> ((ObjectFrame) this.frames.getLast()).name = this.reader.name();
                    case STRING -> this.add(new JsonString(this.reader.stringValue()));
                    case NUMBER -> this.add(this.reader.numberValue());
                    case TRUE -> this.add(JsonBoolean.TRUE);
                    case FALSE -> this.add(JsonBoolean.FALSE);
                    case NULL -> this.add(JsonNull.INSTANCE);
                    case END_ARRAY -> {
                        final ArrayFrame frame = (ArrayFrame) this.frames.removeLast();
                        this.add(JsonArray.of(frame.values));
                    }
                    case END_OBJECT -> {
                        final ObjectFrame frame = (ObjectFrame) this.frames.removeLast();
                        this.add(new JsonObject(frame.members));
                    }
                    case END -> {
                        return JsonParseResult.success(Objects.requireNonNull(this.root, "root"));
                    }
                    case ERROR -> {
                        return JsonParseResult.failure(
                                Objects.requireNonNull(this.reader.error(), "reader error"),
                                this.text);
                    }
                }
            }
        }

        /**
         * Adds one completed value to the innermost frame or to the root slot.
         *
         * @param value completed value
         */
        private void add(@NotNull final JsonValue value) {
            if (this.frames.isEmpty()) {
                this.root = value;
                return;
            }
            final Frame frame = this.frames.getLast();
            if (frame instanceof ArrayFrame array) {
                array.values.add(value);
            } else {
                final ObjectFrame object = (ObjectFrame) frame;
                object.members.put(Objects.requireNonNull(object.name, "object name"), value);
                object.name = null;
            }
        }
    }

    /**
     * Marks mutable container frames used only by the independent oracle.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface Frame {
    }

    /**
     * Collects one array's children.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ArrayFrame implements Frame {

        /**
         * Children in token order.
         */
        @NotNull
        private final List<JsonValue> values = new ArrayList<>();

        /**
         * Creates an empty array frame.
         */
        private ArrayFrame() {
        }
    }

    /**
     * Collects one object's members and pending name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ObjectFrame implements Frame {

        /**
         * Members in first-occurrence order.
         */
        @NotNull
        private final LinkedHashMap<String, JsonValue> members = new LinkedHashMap<>();

        /**
         * Pending decoded member name.
         */
        @Nullable
        private String name;

        /**
         * Creates an empty object frame.
         */
        private ObjectFrame() {
        }
    }
}
