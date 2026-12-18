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

import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.JsonWriter;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies explicit codec conversion and the default writer path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonCodecTest {

    @Test
    @DisplayName("a codec round-trips a record and default write delegates through encode")
    void encodesDecodesAndWrites() {
        final PointCodec codec = new PointCodec();
        final Point point = new Point(2, 3);
        final JsonValue encoded = codec.encode(point);
        final JsonWriter writer = JsonWriter.compact();
        codec.write(writer, point);
        assertThat(codec.decode(encoded)).isEqualTo(point);
        assertThat(writer.toJson()).isEqualTo("{\"x\":2,\"y\":3}");
    }

    @Test
    @DisplayName("codec methods and default writing reject null reference arguments")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNulls() {
        final PointCodec codec = new PointCodec();
        assertThatNullPointerException().isThrownBy(() -> codec.encode(null)).withMessage("value");
        assertThatNullPointerException().isThrownBy(() -> codec.decode(null)).withMessage("json");
        assertThatNullPointerException().isThrownBy(() -> codec.write(null, new Point(1, 2)));
        assertThatNullPointerException().isThrownBy(() -> codec.write(JsonWriter.compact(), null));
    }

    /**
     * Small immutable value used by the codec contract test.
     *
     * @param x horizontal coordinate
     * @param y vertical coordinate
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Point(int x, int y) {
    }

    /**
     * Converts the test point through a two-member JSON object.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PointCodec implements JsonCodec<Point> {

        /**
         * Creates the stateless test codec.
         */
        private PointCodec() {
        }

        /**
         * Encodes both coordinates as exact integers.
         *
         * @param value non-null point
         * @return two-member object
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final Point value) {
            Objects.requireNonNull(value, "value");
            return JsonObject.builder().put("x", value.x()).put("y", value.y()).build();
        }

        /**
         * Decodes both required integer coordinates.
         *
         * @param json candidate object
         * @return decoded point
         * @throws NullPointerException if {@code json} is {@code null}
         * @throws JsonDecodeException if the shape is not a point
         */
        @NotNull
        @Override
        public Point decode(@NotNull final JsonValue json) {
            Objects.requireNonNull(json, "json");
            if (!(json instanceof JsonObject object)) {
                throw new JsonDecodeException("expected an object");
            }
            try {
                return new Point(
                        ((JsonNumber) object.require("x")).intValueExact(),
                        ((JsonNumber) object.require("y")).intValueExact());
            } catch (final ClassCastException exception) {
                throw new JsonDecodeException("expected an integer coordinate");
            }
        }
    }
}
