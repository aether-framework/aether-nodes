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

package de.splatgames.aether.nodes.emit.sourcemap;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the dependency-free JSON string quoter.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonTextTest {

    @Test
    @DisplayName("controls quotes slashes and lone surrogates follow JSON stringification")
    void quotesCompleteEscapingTable() {
        final String value = new String(new char[]{
                0x0001, '\b', '\f', '\n', '\r', '\t', '"', '\\', '/', 0x2028, 0x007F,
                0xD800, 'x', 0xDC00
        });
        final StringBuilder out = new StringBuilder();

        JsonText.quote(value, out);

        assertThat(out.toString()).isEqualTo(
                "\"\\u0001\\b\\f\\n\\r\\t\\\"\\\\/ \u007f\\ud800x\\udc00\"");
    }

    @Test
    @DisplayName("valid surrogate pairs remain raw while lone pair halves are escaped")
    void distinguishesPairedSurrogates() {
        final StringBuilder paired = new StringBuilder();
        final StringBuilder lone = new StringBuilder();
        JsonText.quote("😀", paired);
        JsonText.quote(new String(new char[]{0xDC00, 0xD800}), lone);

        assertAll(
                () -> assertThat(paired.toString()).isEqualTo("\"😀\""),
                () -> assertThat(lone.toString()).isEqualTo("\"\\udc00\\ud800\""));
    }

    @Test
    @DisplayName("null values and builders are rejected")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonText.quote(null, new StringBuilder()))
                        .withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonText.quote("x", null))
                        .withMessage("out"));
    }
}
