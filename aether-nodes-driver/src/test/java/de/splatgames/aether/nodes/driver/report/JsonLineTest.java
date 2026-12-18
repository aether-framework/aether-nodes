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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.json.JsonWriter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.StringWriter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies line framing around compact JSON records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonLineTest {

    @Test
    @DisplayName("escapes Unicode line separators and appends one line feed")
    void escapesLineSeparators() {
        final String separators = String.valueOf((char) 0x2028) + (char) 0x2029;
        final JsonWriter json = JsonWriter.compact().beginObject().name("m").value("a" + separators + "b").endObject();

        assertThat(JsonLine.line(json)).isEqualTo("{\"m\":\"a\\u2028\\u2029b\"}\n");
    }

    @Test
    @DisplayName("retains ordinary JSON escaping on exactly one physical line")
    void retainsOrdinaryJsonEscaping() {
        final String message = "a\n" + (char) 0x22 + "b";
        final JsonWriter json = JsonWriter.compact()
                .beginObject().name("m").value(message).endObject();
        final String line = JsonLine.line(json);

        assertAll(
                () -> assertThat(line).isEqualTo("{\"m\":\"a\\n\\\"b\"}\n"),
                () -> assertThat(line.chars().filter(value -> value == '\n')).hasSize(1));
    }

    @Test
    @DisplayName("writes a prepared line in one destination operation")
    void writesPreparedLine() throws Exception {
        final StringWriter out = new StringWriter();

        JsonLine.write(out, "{}\n");

        assertThat(out.toString()).isEqualTo("{}\n");
    }

    @Test
    @DisplayName("rejects null and incomplete inputs")
    void rejectsInvalidInputs() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonLine.line(null))
                        .withMessage("compactWriter"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> JsonLine.line(JsonWriter.compact().beginObject()))
                        .withMessageContaining("incomplete"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonLine.write(null, "{}\n"))
                        .withMessage("out"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonLine.write(new StringWriter(), null))
                        .withMessage("line"));
    }
}
