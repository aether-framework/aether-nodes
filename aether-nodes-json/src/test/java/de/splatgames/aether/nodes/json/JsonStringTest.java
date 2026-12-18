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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact string content, deterministic hashing, and JSON string form.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonStringTest {

    @Test
    @DisplayName("stores arbitrary UTF-16 and renders a quoted compact value")
    void storesAndRendersContent() {
        final String content = "a\"" + (char) 0xd800;
        final JsonString value = new JsonString(content);
        assertAll(
                () -> assertThat(value.value().toCharArray()).containsExactly('a', '"', (char) 0xd800),
                () -> assertThat(value.toString()).isEqualTo("\"a\\\"\\ud800\""),
                () -> assertThat(value.hashCode()).isEqualTo(149_567),
                () -> assertThat(new JsonString("a").hashCode()).isEqualTo(97));
    }

    @Test
    @DisplayName("equal strings compare by exact UTF-16 content and null is rejected")
    void comparesAndRejectsNull() {
        assertThat(new JsonString("x")).isEqualTo(new JsonString("x")).isNotEqualTo(new JsonString("X"));
        assertThatNullPointerException().isThrownBy(() -> new JsonString(null)).withMessage("value");
    }
}
