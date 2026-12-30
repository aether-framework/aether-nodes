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

package de.splatgames.aether.nodes.lsp.protocol.internal;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies shared protocol wire helpers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WireTest {

    @Test
    @DisplayName("named codecs enforce null contracts and retain their display name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void codecEnforcesNullContracts() {
        final JsonCodec<String> codec = Wire.codec("Text", value -> Json.parse('"' + value + '"'), json -> "ok");
        final JsonCodec<String> broken = Wire.codec("Broken", value -> null, json -> "ok");

        assertAll(
                () -> assertThat(codec.toString()).isEqualTo("Text.CODEC"),
                () -> assertThatNullPointerException().isThrownBy(() -> codec.encode(null)).withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> codec.decode(null)).withMessage("json"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> broken.encode("x"))
                        .withMessage("encode returned null"));
    }

    @Test
    @DisplayName("the raw object codec retains objects and rejects other shapes")
    void rawObjectCodecValidatesShape() {
        final JsonObject object = JsonObject.builder().put("member", true).build();

        assertAll(
                () -> assertThat(Wire.OBJECT_CODEC.toString()).isEqualTo("JsonObject.CODEC"),
                () -> assertThat(Wire.OBJECT_CODEC.encode(object)).isSameAs(object),
                () -> assertThat(Wire.OBJECT_CODEC.decode(object)).isSameAs(object),
                () -> assertThatThrownBy(() -> Wire.OBJECT_CODEC.decode(Json.parse("[]")))
                        .isInstanceOf(JsonDecodeException.class)
                        .hasMessage("expected an object, found an array"));
    }

    @Test
    @DisplayName("integer range helpers preserve exact codec wording and member paths")
    void integerRangesPreserveFailures() {
        final JsonObject object = JsonObject.builder().put("n", 6).build();

        assertAll(
                () -> assertThat(Wire.intIn(Json.parse("1.0"), 1, 5, "level")).isEqualTo(1),
                () -> assertThat(Wire.intIn(Json.parse("5"), 1, 5, "level")).isEqualTo(5),
                () -> assertThatThrownBy(() -> Wire.intIn(Json.parse("0"), 1, 5, "level"))
                        .isInstanceOf(JsonDecodeException.class)
                        .hasMessage("expected a level in [1, 5], found 0"),
                () -> assertThatThrownBy(() -> Wire.requireIntIn(object, "n", 1, 5, "level"))
                        .isInstanceOf(JsonDecodeException.class)
                        .hasMessage("expected a level in [1, 5], found 6 at /n"),
                () -> assertThat(Wire.findIntIn(JsonObject.empty(), "n", 1, 5, "level")).isNull(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Wire.intIn(Json.parse("1"), 5, 1, "level"))
                        .withMessage("min must not exceed max: 5 > 1"));
    }

    @Test
    @DisplayName("integer or string members decode to stable text")
    void integerOrStringDecodes() {
        assertAll(
                () -> assertThat(Wire.findIntegerOrString(
                                JsonObject.builder().put("code", -7).build(), "code"))
                        .isEqualTo("-7"),
                () -> assertThat(Wire.findIntegerOrString(
                                JsonObject.builder().put("code", "E1").build(), "code"))
                        .isEqualTo("E1"),
                () -> assertThatThrownBy(() -> Wire.findIntegerOrString(
                                JsonObject.builder().put("code", true).build(), "code"))
                        .isInstanceOf(JsonDecodeException.class)
                        .hasMessage("expected an integer or a string, found a boolean at /code"));
    }

    @Test
    @DisplayName("a member is replaced in its place or added at the end, and the others stay as they are")
    void setsMember() {
        final JsonObject object = (JsonObject) Json.parse("{\"z\":1,\"a\":null,\"b\":[true]}");

        assertThat(Json.write(Wire.withMember(object, "a", Json.parse("2"))))
                .isEqualTo("{\"z\":1,\"a\":2,\"b\":[true]}");
        assertThat(Json.write(Wire.withMember(object, "c", Json.parse("2"))))
                .isEqualTo("{\"z\":1,\"a\":null,\"b\":[true],\"c\":2}");
        assertThat(Json.write(object)).isEqualTo("{\"z\":1,\"a\":null,\"b\":[true]}");
        assertThatNullPointerException().isThrownBy(() -> Wire.withMember(object, "a", null)).withMessage("value");
    }

    @Test
    @DisplayName("raw JSON hashes and kind names are deterministic")
    void hashesAndNamesRawValues() {
        final JsonValue[] values = {
                JsonObject.empty(), Json.parse("[]"), Json.parse("\"x\""),
                Json.parse("1"), JsonBoolean.TRUE, JsonNull.INSTANCE
        };
        final String[] names = {"an object", "an array", "a string", "a number", "a boolean", "null"};

        assertAll(
                () -> assertThat(Wire.hash(null)).isZero(),
                () -> assertThat(Wire.hash(JsonNull.INSTANCE)).isEqualTo(0x6e756c6c),
                () -> assertThat(Wire.hash(JsonBoolean.TRUE)).isEqualTo(1231),
                () -> assertThat(values).extracting(Wire::kind).containsExactly(names));
    }
}
