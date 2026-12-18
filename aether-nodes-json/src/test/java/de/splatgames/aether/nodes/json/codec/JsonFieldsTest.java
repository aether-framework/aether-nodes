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
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies required, optional, defaulted, and object-root field decoding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonFieldsTest {

    @Test
    @DisplayName("require reports one escaped path segment for an absent member")
    void requireReportsAbsentMemberOnce() {
        final JsonDecodeException slash = catchThrowableOfType(
                () -> JsonFields.require(JsonObject.empty(), "a/b", JsonCodecs.STRING),
                JsonDecodeException.class);
        final JsonDecodeException empty = catchThrowableOfType(
                () -> JsonFields.require(JsonObject.empty(), "", JsonCodecs.STRING),
                JsonDecodeException.class);

        assertAll(
                () -> assertThat(slash.getMessage()).isEqualTo("missing required member at /a~1b"),
                () -> assertThat(slash.path().segments()).containsExactly("a/b"),
                () -> assertThat(empty.getMessage()).isEqualTo("missing required member at /"),
                () -> assertThat(empty.path().segments()).containsExactly(""));
    }

    @Test
    @DisplayName("require passes present JSON null to the selected codec")
    void requireLetsCodecDecidePresentNull() {
        final JsonObject object = JsonObject.builder().put("n", JsonNull.INSTANCE).build();
        final JsonDecodeException failure = catchThrowableOfType(
                () -> JsonFields.require(object, "n", JsonCodecs.STRING),
                JsonDecodeException.class);

        assertAll(
                () -> assertThat(failure.getMessage()).isEqualTo("expected a string, found null at /n"),
                () -> assertThat(JsonFields.require(object, "n", JsonCodecs.RAW))
                        .isSameAs(JsonNull.INSTANCE));
    }

    @Test
    @DisplayName("find returns null only for absence or optional JSON null")
    void findAppliesOptionalNullRules() {
        final JsonObject object = JsonObject.builder()
                .put("null", JsonNull.INSTANCE)
                .put("text", "value")
                .build();

        assertAll(
                () -> assertThat(JsonFields.find(object, "absent", JsonCodecs.STRING)).isNull(),
                () -> assertThat(JsonFields.find(object, "null", JsonCodecs.STRING)).isNull(),
                () -> assertThat(JsonFields.find(object, "null", JsonCodecs.RAW)).isSameAs(JsonNull.INSTANCE),
                () -> assertThat(JsonFields.find(object, "null", JsonCodecs.listOf(JsonCodecs.RAW))).isNull(),
                () -> assertThat(JsonFields.find(object, "text", JsonCodecs.STRING)).isEqualTo("value"));
    }

    @Test
    @DisplayName("find throws for a present value that does not decode")
    void findDoesNotHidePresentFailure() {
        final JsonObject object = JsonObject.builder().put("n", "not a number").build();
        final JsonDecodeException failure = catchThrowableOfType(
                () -> JsonFields.find(object, "n", JsonCodecs.INT),
                JsonDecodeException.class);

        assertAll(
                () -> assertThat(failure.getMessage()).isEqualTo("expected an integer, found a string at /n"),
                () -> assertThat(failure.path().segments()).containsExactly("n"));
    }

    @Test
    @DisplayName("findOr returns the same fallback only for absence or optional JSON null")
    void findOrAppliesFallbackRules() {
        final JsonObject object = JsonObject.builder()
                .put("null", JsonNull.INSTANCE)
                .put("text", "value")
                .build();
        final String fallback = new String("fallback");

        assertAll(
                () -> assertThat(JsonFields.findOr(object, "absent", JsonCodecs.STRING, fallback))
                        .isSameAs(fallback),
                () -> assertThat(JsonFields.findOr(object, "null", JsonCodecs.STRING, fallback))
                        .isSameAs(fallback),
                () -> assertThat(JsonFields.findOr(object, "null", JsonCodecs.RAW, new JsonString("fallback")))
                        .isSameAs(JsonNull.INSTANCE),
                () -> assertThat(JsonFields.findOr(object, "text", JsonCodecs.STRING, fallback))
                        .isEqualTo("value"));
    }

    @Test
    @DisplayName("findOr throws for a present invalid value instead of falling back")
    void findOrDoesNotHidePresentFailure() {
        final JsonObject object = JsonObject.builder().put("n", "not a number").build();

        assertThatThrownBy(() -> JsonFields.findOr(object, "n", JsonCodecs.INT, 7))
                .isInstanceOf(JsonDecodeException.class)
                .hasMessage("expected an integer, found a string at /n");
    }

    @Test
    @DisplayName("nested user codecs compose outer and inner member paths")
    void composesNestedMemberPaths() {
        final JsonObject outer = JsonFields.requireObject(Json.parse("{\"range\":{\"start\":1.5}}"));
        final JsonDecodeException failure = catchThrowableOfType(
                () -> JsonFields.require(outer, "range", new StartCodec()),
                JsonDecodeException.class);

        assertAll(
                () -> assertThat(failure.getMessage()).isEqualTo("expected an integer, found 1.5 at /range/start"),
                () -> assertThat(failure.path().segments()).containsExactly("range", "start"));
    }

    @Test
    @DisplayName("exceptions other than decode failures propagate by identity")
    void propagatesUserExceptionsUnchanged() {
        final IllegalArgumentException problem = new IllegalArgumentException("application constructor rejected value");
        final JsonCodec<Integer> codec = new ThrowingCodec(problem);
        final JsonObject object = JsonObject.builder().put("n", 1).build();

        assertAll(
                () -> assertThatThrownBy(() -> JsonFields.require(object, "n", codec)).isSameAs(problem),
                () -> assertThatThrownBy(() -> JsonFields.find(object, "n", codec)).isSameAs(problem),
                () -> assertThatThrownBy(() -> JsonFields.findOr(object, "n", codec, 0)).isSameAs(problem));
    }

    @Test
    @DisplayName("a broken codec null result names the surrounding member")
    void rejectsCodecNullResults() {
        final JsonObject object = JsonObject.builder().put("a/b", 1).build();

        assertThatNullPointerException()
                .isThrownBy(() -> JsonFields.require(object, "a/b", new NullReturningCodec()))
                .withMessage("codec returned null for member \"a/b\"");
    }

    @Test
    @DisplayName("all arguments are checked in order before lookup or codec invocation")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesArgumentsBeforeWork() {
        final CountingCodec codec = new CountingCodec();
        final JsonObject present = JsonObject.builder().put("n", 1).build();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonFields.require(null, "n", codec))
                        .withMessage("object"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonFields.require(present, null, codec))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonFields.require(present, "n", null))
                        .withMessage("codec"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonFields.find(null, "n", codec))
                        .withMessage("object"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonFields.find(present, null, codec))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonFields.find(present, "n", null))
                        .withMessage("codec"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonFields.findOr(null, "n", codec, 0))
                        .withMessage("object"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonFields.findOr(present, null, codec, 0))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonFields.findOr(present, "n", null, 0))
                        .withMessage("codec"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonFields.findOr(present, "n", codec, null))
                        .withMessage("fallback"));
        assertThat(codec.calls()).isZero();
    }

    @Test
    @DisplayName("requireObject returns an object by identity and rejects every other kind at the root")
    void requiresObjectKind() {
        final JsonObject object = JsonObject.builder().put("extra", true).build();
        final JsonDecodeException failure = catchThrowableOfType(
                () -> JsonFields.requireObject(JsonArray.empty()),
                JsonDecodeException.class);

        assertAll(
                () -> assertThat(JsonFields.requireObject(object)).isSameAs(object),
                () -> assertThat(failure.getMessage()).isEqualTo("expected an object, found an array"),
                () -> assertThat(failure.path().isRoot()).isTrue());
    }

    @Test
    @DisplayName("requireObject rejects null by parameter name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void requireObjectRejectsNull() {
        assertThatNullPointerException()
                .isThrownBy(() -> JsonFields.requireObject(null))
                .withMessage("value");
    }

    /**
     * Decodes one required {@code start} member to exercise nested path composition.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class StartCodec implements JsonCodec<Integer> {

        /**
         * Creates the stateless test codec.
         */
        private StartCodec() {
        }

        /**
         * Encodes the value as a one-member object.
         *
         * @param value non-null start value
         * @return a new object containing {@code start}
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final Integer value) {
            return JsonObject.builder()
                    .put("start", Objects.requireNonNull(value, "value").longValue())
                    .build();
        }

        /**
         * Requires an object and its exact integer {@code start} member.
         *
         * @param json candidate object
         * @return decoded start value
         * @throws NullPointerException if {@code json} is {@code null}
         * @throws JsonDecodeException if the shape does not contain an integer start
         */
        @NotNull
        @Override
        public Integer decode(@NotNull final JsonValue json) {
            return JsonFields.require(JsonFields.requireObject(json), "start", JsonCodecs.INT);
        }
    }

    /**
     * Throws one retained application exception to verify selective wrapping.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingCodec implements JsonCodec<Integer> {

        /**
         * Exception thrown by decode.
         */
        @NotNull
        private final RuntimeException failure;

        /**
         * Captures the exception to throw.
         *
         * @param failure retained application exception
         */
        private ThrowingCodec(@NotNull final RuntimeException failure) {
            this.failure = failure;
        }

        /**
         * Encodes an integer for completeness.
         *
         * @param value non-null integer
         * @return a new exact JSON integer
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final Integer value) {
            return JsonNumber.of(Objects.requireNonNull(value, "value"));
        }

        /**
         * Throws the retained application exception.
         *
         * @param json ignored candidate value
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
     * Deliberately returns null to exercise the defensive codec-contract check.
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
         * Encodes an integer for completeness.
         *
         * @param value non-null integer
         * @return a new exact JSON integer
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final Integer value) {
            return JsonNumber.of(Objects.requireNonNull(value, "value"));
        }

        /**
         * Returns a forbidden Java null.
         *
         * @param json ignored candidate value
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
     * Counts decode invocations to prove validation precedes codec work.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingCodec implements JsonCodec<Integer> {

        /**
         * Number of decode calls.
         */
        private int calls;

        /**
         * Creates a zero-count codec.
         */
        private CountingCodec() {
        }

        /**
         * Encodes an integer for completeness.
         *
         * @param value non-null integer
         * @return a new exact JSON integer
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final Integer value) {
            return JsonNumber.of(Objects.requireNonNull(value, "value"));
        }

        /**
         * Counts and delegates exact integer decoding.
         *
         * @param json candidate value
         * @return decoded integer
         * @throws JsonDecodeException if {@code json} is not an exact integer
         */
        @NotNull
        @Override
        public Integer decode(@NotNull final JsonValue json) {
            this.calls++;
            return JsonCodecs.INT.decode(json);
        }

        /**
         * Returns the number of decode invocations.
         *
         * @return non-negative invocation count
         */
        private int calls() {
            return this.calls;
        }
    }
}
