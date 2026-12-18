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

import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable insertion-ordered JSON objects and reusable builders.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonObjectTest {

    @Test
    @DisplayName("equality ignores member order while serialization preserves it")
    void ignoresOrderForEquality() {
        final JsonObject first = JsonObject.builder().put("a", 1).put("b", 2).build();
        final JsonObject second = JsonObject.builder().put("b", 2).put("a", 1).build();
        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first.toJson()).isEqualTo("{\"a\":1,\"b\":2}"),
                () -> assertThat(second.toJson()).isEqualTo("{\"b\":2,\"a\":1}"));
    }

    @Test
    @DisplayName("builder rejects duplicates without mutation and build snapshots remain independent")
    void rejectsDuplicatesAndCopiesBuilds() {
        final JsonObject.Builder builder = JsonObject.builder().put("a", 1);
        assertThatIllegalArgumentException().isThrownBy(() -> builder.put("a", 2))
                .withMessage("duplicate member name \"a\"");
        final JsonObject first = builder.build();
        builder.put("b", true);
        final JsonObject second = builder.build();
        assertAll(
                () -> assertThat(builder.size()).isEqualTo(2),
                () -> assertThat(first.members()).containsOnlyKeys("a"),
                () -> assertThat(second.members()).containsOnlyKeys("a", "b"),
                () -> assertThat(JsonObject.empty()).isSameAs(JsonObject.empty()));
    }

    @Test
    @DisplayName("member access distinguishes missing names from stored JSON null")
    void accessesRequiredMembers() {
        final JsonObject object = JsonObject.builder().put("a", JsonNull.INSTANCE).build();
        assertAll(
                () -> assertThat(object.has("a")).isTrue(),
                () -> assertThat(object.find("a")).isSameAs(JsonNull.INSTANCE),
                () -> assertThat(object.require("a")).isSameAs(JsonNull.INSTANCE),
                () -> assertThat(object.find("x")).isNull());
        assertThatThrownBy(() -> object.require("a/b"))
                .isInstanceOf(JsonDecodeException.class)
                .hasMessage("missing required member at /a~1b");
    }

    @Test
    @DisplayName("member view is unmodifiable and preserves insertion order")
    void exposesProtectedInsertionOrder() {
        final JsonObject object = JsonObject.builder().put("a", 1).put("b", 2).build();
        assertThat(object.members().sequencedKeySet()).containsExactly("a", "b");
        assertThatThrownBy(() -> object.members().put("c", JsonNull.INSTANCE))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("member access and every builder overload reject non-null contract violations")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final JsonObject object = JsonObject.empty();
        final JsonObject.Builder builder = JsonObject.builder();
        final JsonCodec<String> codec = new NullCodec();
        assertThatNullPointerException().isThrownBy(() -> object.find(null)).withMessage("name");
        assertThatNullPointerException().isThrownBy(() -> object.require(null)).withMessage("name");
        assertThatNullPointerException().isThrownBy(() -> object.has(null)).withMessage("name");
        assertThatNullPointerException().isThrownBy(() -> builder.put(null, JsonNull.INSTANCE));
        assertThatNullPointerException().isThrownBy(() -> builder.put("a", (JsonValue) null));
        assertThatNullPointerException().isThrownBy(() -> builder.put(null, "x"));
        assertThatNullPointerException().isThrownBy(() -> builder.put("a", (String) null));
        assertThatNullPointerException().isThrownBy(() -> builder.put(null, 1L));
        assertThatNullPointerException().isThrownBy(() -> builder.put(null, true));
        assertThatNullPointerException().isThrownBy(() -> builder.put(null, "x", codec));
        assertThatNullPointerException().isThrownBy(() -> builder.put("a", null, codec));
        assertThatNullPointerException().isThrownBy(() -> builder.put("a", "x", null));
        assertThatNullPointerException().isThrownBy(() -> builder.putIfNotNull(null, "x", codec));
        assertThatNullPointerException().isThrownBy(() -> builder.putIfNotNull("a", "x", null));
        assertThat(builder.size()).isZero();
    }

    @Test
    @DisplayName("codec insertion checks nulls and does not add a null codec result")
    void validatesCodecInsertion() {
        final JsonObject.Builder builder = JsonObject.builder();
        final NullCodec codec = new NullCodec();
        assertThatNullPointerException().isThrownBy(() -> builder.put("a", "x", codec))
                .withMessage("codec returned null for member \"a\"");
        assertThat(builder.size()).isZero();
        assertThatNullPointerException().isThrownBy(() -> builder.putIfNotNull("a", null, null));
        builder.putIfNotNull("a", null, codec);
        assertThat(builder.size()).isZero();
    }

    @Test
    @DisplayName("codec failures propagate unchanged and duplicate detection runs before encoding")
    void preservesBuilderStateAcrossCodecFailures() {
        final JsonObject.Builder builder = JsonObject.builder();
        final FailingCodec codec = new FailingCodec();
        assertThatThrownBy(() -> builder.put("a", "x", codec)).isSameAs(codec.failure);
        assertAll(
                () -> assertThat(builder.size()).isZero(),
                () -> assertThat(codec.calls).isEqualTo(1));
        builder.put("a", 1);
        assertThatIllegalArgumentException().isThrownBy(() -> builder.put("a", "x", codec));
        assertThat(codec.calls).isEqualTo(1);
    }

    @Test
    @DisplayName("bounded string form stops while escaping a very long member name")
    void boundsLongMemberNames() {
        final JsonObject object = JsonObject.builder().put("a".repeat(1_000_000), JsonNull.INSTANCE).build();
        assertThat(object.toString()).hasSizeLessThanOrEqualTo(259).endsWith("...");
    }

    @Test
    @DisplayName("convenience overloads create the corresponding immutable value kinds")
    void usesConvenienceOverloads() {
        final JsonObject object = JsonObject.builder()
                .put("s", "x")
                .put("n", 2L)
                .put("b", true)
                .build();
        assertThat(List.copyOf(object.members().values()))
                .containsExactly(new JsonString("x"), JsonNumber.of(2), JsonBoolean.TRUE);
    }

    /**
     * Deliberately violates the non-null codec result contract.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NullCodec implements JsonCodec<String> {

        /**
         * Creates the stateless invalid codec.
         */
        private NullCodec() {
        }

        /**
         * Returns null to exercise builder contract enforcement.
         *
         * @param value ignored non-null input
         * @return {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final String value) {
            return null;
        }

        /**
         * Returns a fixed value because decoding is irrelevant to the test.
         *
         * @param json ignored non-null input
         * @return fixed text
         */
        @NotNull
        @Override
        public String decode(@NotNull final JsonValue json) {
            return "x";
        }
    }

    /**
     * Records calls and throws one stable codec failure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingCodec implements JsonCodec<String> {

        /**
         * Stable failure propagated by every encode call.
         */
        @NotNull
        private final IllegalStateException failure = new IllegalStateException("codec failed");

        /**
         * Number of attempted encodes.
         */
        private int calls;

        /**
         * Creates the recording failing codec.
         */
        private FailingCodec() {
        }

        /**
         * Records the invocation and throws the stable failure.
         *
         * @param value ignored non-null input
         * @return never returns normally
         * @throws IllegalStateException on every invocation
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final String value) {
            this.calls++;
            throw this.failure;
        }

        /**
         * Returns a fixed value because decoding is irrelevant to the test.
         *
         * @param json ignored non-null input
         * @return fixed text
         */
        @NotNull
        @Override
        public String decode(@NotNull final JsonValue json) {
            return "x";
        }
    }
}
