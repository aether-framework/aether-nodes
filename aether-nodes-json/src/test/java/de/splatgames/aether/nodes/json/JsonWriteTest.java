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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies facade serialization, lexeme preservation, pretty layout, and UTF-8 output.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonWriteTest {

    @Test
    @DisplayName("compact and pretty facade output preserve deterministic member order")
    void writesCompactAndPretty() {
        final JsonObject value = JsonObject.builder()
                .put("a", JsonArray.of(List.of(JsonNumber.of(1), JsonNumber.of(2))))
                .put("b", JsonObject.empty())
                .put("c", "x")
                .build();
        assertAll(
                () -> assertThat(Json.write(value)).isEqualTo("{\"a\":[1,2],\"b\":{},\"c\":\"x\"}"),
                () -> assertThat(Json.writePretty(value)).isEqualTo("""
                        {
                          "a": [
                            1,
                            2
                          ],
                          "b": {},
                          "c": "x"
                        }"""));
    }

    @Test
    @DisplayName("read and write preserve exact valid number lexemes")
    void preservesNumberLexemes() {
        for (final String text : new String[] {"1E+2", "1.0", "-0", "18446744073709551615"}) {
            assertThat(Json.write(Json.read(text).valueOrThrow())).isEqualTo(text);
        }
    }

    @Test
    @DisplayName("UTF-8 facade output equals compact text encoding and null is rejected")
    void writesUtf8AndRejectsNull() {
        final JsonString value = new JsonString("é😀");
        assertThat(Json.writeUtf8(value)).containsExactly(Json.write(value).getBytes(StandardCharsets.UTF_8));
        assertThatNullPointerException().isThrownBy(() -> Json.write(null));
        assertThatNullPointerException().isThrownBy(() -> Json.writePretty(null));
        assertThatNullPointerException().isThrownBy(() -> Json.writeUtf8(null));
    }
}
