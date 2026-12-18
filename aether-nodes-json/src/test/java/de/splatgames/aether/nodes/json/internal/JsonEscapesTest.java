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

package de.splatgames.aether.nodes.json.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic JSON escaping and bounded diagnostic text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonEscapesTest {

    @Test
    @DisplayName("escapes controls, quotes, reverse solidus, and lone surrogates")
    void appendsRequiredEscapes() {
        final StringBuilder out = new StringBuilder();
        final String value = "\"\\/\b\f\n\r\t\000\037" + (char) 0xd800 + "😀";
        JsonEscapes.appendQuoted(out, value);
        assertThat(out.toString()).isEqualTo("\"\\\"\\\\/\\b\\f\\n\\r\\t\\u0000\\u001f\\ud800😀\"");
    }

    @Test
    @DisplayName("bounded quoting stops close to the cap without scanning a full long value")
    void boundsQuotedOutput() {
        final StringBuilder out = new StringBuilder();
        JsonEscapes.appendQuoted(out, "a".repeat(10_000_000), 64);
        assertThat(out.length()).isEqualTo(65);
    }

    @Test
    @DisplayName("truncation preserves surrogate pairs and code point formatting is stable")
    void truncatesAndFormatsCodePoints() {
        assertAll(
                () -> assertThat(JsonEscapes.truncate("a😀bcde", 5)).isEqualTo("a..."),
                () -> assertThat(JsonEscapes.uPlus(0x9)).isEqualTo("U+0009"),
                () -> assertThat(JsonEscapes.uPlus(0xfeff)).isEqualTo("U+FEFF"),
                () -> assertThat(JsonEscapes.uPlus(0x1f600)).isEqualTo("U+1F600"),
                () -> assertThat(JsonEscapes.isPrintableAscii(0x21)).isTrue(),
                () -> assertThat(JsonEscapes.isPrintableAscii(0x60)).isFalse(),
                () -> assertThat(JsonEscapes.isPrintableAscii(0x7e)).isTrue(),
                () -> assertThat(JsonEscapes.isPrintableAscii(0x7f)).isFalse());
    }

    @Test
    @DisplayName("public helpers reject invalid bounds and null references")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsInvalidArguments() {
        final StringBuilder out = new StringBuilder();
        assertThatNullPointerException().isThrownBy(() -> JsonEscapes.appendQuoted(null, "x"));
        assertThatNullPointerException().isThrownBy(() -> JsonEscapes.appendQuoted(out, null));
        assertThatNullPointerException().isThrownBy(() -> JsonEscapes.appendQuoted(null, "x", 1));
        assertThatNullPointerException().isThrownBy(() -> JsonEscapes.appendQuoted(out, null, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> JsonEscapes.appendQuoted(out, "x", -1));
        assertThatNullPointerException().isThrownBy(() -> JsonEscapes.display(null));
        assertThatNullPointerException().isThrownBy(() -> JsonEscapes.truncate(null, 4));
        assertThatIllegalArgumentException().isThrownBy(() -> JsonEscapes.truncate("a", 3));
        assertThatIllegalArgumentException().isThrownBy(() -> JsonEscapes.uPlus(-1));
        assertThatIllegalArgumentException().isThrownBy(() -> JsonEscapes.uPlus(0x110000));
    }
}
