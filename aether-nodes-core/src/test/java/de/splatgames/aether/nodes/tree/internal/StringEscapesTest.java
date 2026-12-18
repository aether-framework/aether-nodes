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

package de.splatgames.aether.nodes.tree.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic UTF-16 escaping, surrogate handling and quoting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StringEscapesTest {

    @Test
    @DisplayName("short and hexadecimal escapes follow the complete code-unit table")
    void escapesCompleteTable() {
        final String[] inputs = {
                "\\", "\"", "\n", "\r", "\t", "\u0000", "\u0008", "\u000B", "\u000C", "\u001F",
                "\u007F", "\u0085", "\u009F", "\u00AD", "\u061C", "\u200B", "\u200F", "\u2028",
                "\u2029", "\u202A", "\u202E", "\u2060", "\u2064", "\u2066", "\u2069", "\uFEFF"
        };
        final String[] expected = {
                "\\\\", "\\\"", "\\n", "\\r", "\\t", "\\u{0000}", "\\u{0008}",
                "\\u{000B}", "\\u{000C}", "\\u{001F}", "\\u{007F}", "\\u{0085}",
                "\\u{009F}", "\\u{00AD}", "\\u{061C}", "\\u{200B}", "\\u{200F}",
                "\\u{2028}", "\\u{2029}", "\\u{202A}", "\\u{202E}", "\\u{2060}",
                "\\u{2064}", "\\u{2066}", "\\u{2069}", "\\u{FEFF}"
        };

        for (int index = 0; index < inputs.length; index++) {
            assertThat(StringEscapes.escape(inputs[index])).isEqualTo(expected[index]);
        }
    }

    @Test
    @DisplayName("unpaired surrogates escape while valid pairs remain literal")
    void handlesSurrogatesByPairing() {
        assertAll(
                () -> assertThat(StringEscapes.escape("a\uD800b")).isEqualTo("a\\u{D800}b"),
                () -> assertThat(StringEscapes.escape("\uDC00")).isEqualTo("\\u{DC00}"),
                () -> assertThat(StringEscapes.escape("\uD801\uDC00")).isEqualTo("𐐀"),
                () -> assertThat(StringEscapes.escape("x\uD800")).isEqualTo("x\\u{D800}"));
    }

    @Test
    @DisplayName("U+2065 stays literal between escaped neighboring ranges")
    void preservesUnassignedGap() {
        assertThat(StringEscapes.escape("\u2064\u2065\u2066"))
                .isEqualTo("\\u{2064}\u2065\\u{2066}");
    }

    @Test
    @DisplayName("literal runs and escapes preserve exact order and round trip")
    void preservesOrderAndRoundTrips() {
        final String input = "a\\\"\u0000b\t\uD800𐐀";
        final String escaped = StringEscapes.escape(input);

        assertAll(
                () -> assertThat(escaped).isEqualTo("a\\\\\\\"\\u{0000}b\\t\\u{D800}𐐀"),
                () -> assertThat(unescape(escaped)).isEqualTo(input),
                () -> assertThat(StringEscapes.escape(input)).isEqualTo(escaped));
    }

    @Test
    @DisplayName("appendQuoted includes outer quotes and appendEscaped keeps existing output")
    void appendsQuotedAndEscapedText() {
        final StringBuilder quoted = new StringBuilder("prefix:");
        final StringBuilder escaped = new StringBuilder("prefix:");

        StringEscapes.appendQuoted(quoted, "a\"b");
        StringEscapes.appendEscaped(escaped, "a\"b");

        assertAll(
                () -> assertThat(quoted).hasToString("prefix:\"a\\\"b\""),
                () -> assertThat(escaped).hasToString("prefix:a\\\"b"),
                () -> assertThat(StringEscapes.escape("")).isEmpty(),
                () -> assertThat(StringEscapes.escape("plain")).isEqualTo("plain"));
    }

    @Test
    @DisplayName("all public helper arguments reject null")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> StringEscapes.escape(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> StringEscapes.appendEscaped(null, "x")),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> StringEscapes.appendEscaped(new StringBuilder(), null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> StringEscapes.appendQuoted(null, "x")),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> StringEscapes.appendQuoted(new StringBuilder(), null)));
    }

    /**
     * Decodes only the escape vocabulary emitted by {@link StringEscapes}.
     *
     * @param escaped the escaped text without outer quotes
     * @return the original UTF-16 content
     */
    @NotNull
    static String unescape(@NotNull final String escaped) {
        final StringBuilder result = new StringBuilder();
        int index = 0;
        while (index < escaped.length()) {
            final char unit = escaped.charAt(index++);
            if (unit != '\\') {
                result.append(unit);
                continue;
            }
            final char marker = escaped.charAt(index++);
            switch (marker) {
                case '\\' -> result.append('\\');
                case '"' -> result.append('"');
                case 'n' -> result.append('\n');
                case 'r' -> result.append('\r');
                case 't' -> result.append('\t');
                case 'u' -> {
                    index++;
                    final int value = Integer.parseInt(escaped, index, index + 4, 16);
                    result.append((char) value);
                    index += 5;
                }
                default -> throw new AssertionError("unknown escape marker " + marker);
            }
        }
        return result.toString();
    }
}
