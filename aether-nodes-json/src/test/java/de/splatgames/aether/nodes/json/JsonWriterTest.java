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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies streaming writer layout, escaping, primitive paths, and state misuse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonWriterTest {

    @Test
    @DisplayName("compact writer emits every scalar kind with exact deterministic escaping")
    void writesCompactScalars() {
        final String text = JsonWriter.compact()
                .beginArray()
                .value(1L)
                .value(1.5)
                .value("a\"b\\c\001" + (char) 0x2028 + "/")
                .nullValue()
                .value(true)
                .endArray()
                .toJson();
        assertThat(text).isEqualTo("[1,1.5,\"a\\\"b\\\\c\\u0001" + (char) 0x2028 + "/\",null,true]");
    }

    @Test
    @DisplayName("pretty writer uses two spaces, inline empties, and no trailing line feed")
    void writesExactPrettyLayout() {
        final String text = JsonWriter.pretty()
                .beginObject()
                .name("a").beginArray().value(1).value(2).endArray()
                .name("b").beginObject().endObject()
                .name("c").value("x")
                .endObject()
                .toJson();
        assertThat(text).isEqualTo("""
                {
                  "a": [
                    1,
                    2
                  ],
                  "b": {},
                  "c": "x"
                }""");
    }

    @Test
    @DisplayName("primitive range writing avoids boxing and validates indexes before writer mutation")
    void writesPrimitiveRange() {
        final JsonWriter writer = JsonWriter.compact();
        assertThat(writer.ints(new int[] {Integer.MIN_VALUE, 0, 7}, 0, 3).toJson())
                .isEqualTo("[-2147483648,0,7]");
        final JsonWriter invalid = JsonWriter.compact();
        assertThatIndexOutOfBoundsException().isThrownBy(() -> invalid.ints(new int[] {1}, 1, 0));
        assertThat(invalid.toString()).isEqualTo("JsonWriter[compact, depth=0, 0 chars]");
    }

    @Test
    @DisplayName("UTF-8 output preserves valid non-ASCII scalar content exactly")
    void writesUtf8() {
        final byte[] bytes = JsonWriter.compact().value("é😀").toUtf8();
        assertThat(bytes).containsExactly(0x22, 0xc3, 0xa9, 0xf0, 0x9f, 0x98, 0x80, 0x22);
        assertThat(new String(bytes, StandardCharsets.UTF_8)).isEqualTo("\"é😀\"");
    }

    @Test
    @DisplayName("rejects every invalid grammar transition with no silent recovery")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsStateMisuse() {
        assertThatIllegalStateException().isThrownBy(() -> JsonWriter.compact().value(1).value(2))
                .withMessage("the document is already complete");
        assertThatIllegalStateException().isThrownBy(() -> JsonWriter.compact().beginArray().name("a"));
        assertThatIllegalStateException().isThrownBy(() -> JsonWriter.compact().beginObject().value(1))
                .withMessage("name(...) is required before a value inside an object");
        assertThatIllegalStateException().isThrownBy(() -> JsonWriter.compact().beginObject().endArray())
                .withMessage("endArray() does not match the open object");
        assertThatIllegalStateException().isThrownBy(() -> JsonWriter.compact().beginArray().toJson())
                .withMessage("the JSON document is incomplete");
        assertThatIllegalStateException().isThrownBy(() -> JsonWriter.compact().toJson())
                .withMessage("the JSON document is incomplete");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JsonWriter.compact().beginObject().name("a").value(1).name("a"));
        assertThatIllegalArgumentException().isThrownBy(() -> JsonWriter.compact().value(Double.NaN));
        assertThatNullPointerException().isThrownBy(() -> JsonWriter.compact().name(null));
        assertThatNullPointerException().isThrownBy(() -> JsonWriter.compact().value((String) null));
        assertThatNullPointerException().isThrownBy(() -> JsonWriter.compact().value((JsonValue) null));
        assertThatNullPointerException().isThrownBy(() -> JsonWriter.compact().ints(null, 0, 0));
    }

    @Test
    @DisplayName("completion and bounded toString reflect writer state rather than document content")
    void reportsCompletionAndState() {
        final JsonWriter writer = JsonWriter.compact();
        assertAll(
                () -> assertThat(writer.isComplete()).isFalse(),
                () -> assertThat(writer.toString()).isEqualTo("JsonWriter[compact, depth=0, 0 chars]"));
        writer.beginArray().endArray();
        assertAll(
                () -> assertThat(writer.isComplete()).isTrue(),
                () -> assertThat(writer.toString()).isEqualTo("JsonWriter[compact, depth=0, 2 chars]"));
    }
}
