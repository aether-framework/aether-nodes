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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies JSON string decoding, escaping, control errors, and long-string paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonStringsTest {

    @Test
    @DisplayName("decodes case-insensitive Unicode escapes and preserves surrogate units")
    void decodesUnicodeEscapes() {
        assertAll(
                () -> assertThat(Json.read("\"\\u0041\\u00e9\\uD83D\\uDE00\"").value())
                        .isEqualTo(new JsonString("Aé😀")),
                () -> assertThat(Json.read("\"\\u00E9\"").value())
                        .isEqualTo(Json.read("\"\\u00e9\"").value()),
                () -> assertThat(Json.read("\"\\uD800\"").valueOrThrow().toJson())
                        .isEqualTo("\"\\ud800\""),
                () -> assertThat(Json.read("\"\\uDFFF\\uD800\"").valueOrThrow().toJson())
                        .isEqualTo("\"\\udfff\\ud800\""));
    }

    @Test
    @DisplayName("accepts raw lone surrogates and non-control Unicode but escapes lone surrogates on write")
    void handlesRawUnicode() {
        final String loneContent = Character.toString((char) 0xd800);
        final String lone = '"' + loneContent + '"';
        final String visible = "\"" + (char) 0x007f + (char) 0x2028 + (char) 0x2029 + "\"";
        assertAll(
                () -> assertThat(Json.read(lone).valueOrThrow()).isEqualTo(new JsonString(loneContent)),
                () -> assertThat(Json.read(lone).valueOrThrow().toJson()).isEqualTo("\"\\ud800\""),
                () -> assertThat(Json.read(visible).valueOrThrow().toJson()).isEqualTo(visible),
                () -> assertThat(Json.read("\"\\/\"").value()).isEqualTo(new JsonString("/")));
    }

    @Test
    @DisplayName("reports raw controls and invalid or incomplete escapes at exact offsets")
    void reportsStringErrors() {
        assertError("\"a\tb\"", JsonCodes.CONTROL_CHARACTER, 2,
                "unescaped control character U+0009 in JSON string");
        assertError("\"\\x\"", JsonCodes.INVALID_ESCAPE, 1,
                "invalid escape sequence `\\x` in JSON string");
        assertError("\"\\\0\"", JsonCodes.INVALID_ESCAPE, 1,
                "invalid escape sequence `\\\0` in JSON string");
        assertError("\"\\u12G4\"", JsonCodes.INVALID_ESCAPE, 1,
                "invalid escape sequence `\\u12G` in JSON string");
        assertError("\"\\u１２３４\"", JsonCodes.INVALID_ESCAPE, 1,
                "invalid escape sequence `\\u１` in JSON string");
        assertError("\"\\U0041\"", JsonCodes.INVALID_ESCAPE, 1,
                "invalid escape sequence `\\U` in JSON string");
        assertError("\"\\", JsonCodes.UNEXPECTED_END, 2,
                "unexpected end of JSON input, expected an escape sequence");
        assertError("\"\\u12", JsonCodes.UNEXPECTED_END, 5,
                "unexpected end of JSON input, expected 4 hex digits");
        assertError("\"abc", JsonCodes.UNEXPECTED_END, 4,
                "unexpected end of JSON input, expected '\"'");
    }

    @Test
    @DisplayName("reads ten-million-unit strings on plain and escaped paths")
    void readsLongStringsLinearly() {
        final String plainContent = "a".repeat(10_000_000);
        final JsonString plain = (JsonString) Json.read('"' + plainContent + '"').valueOrThrow();
        assertThat(plain.value()).hasSize(10_000_000).startsWith("aaaa").endsWith("aaaa");

        final String escapedContent = "a".repeat(98) + "\\n";
        final String escapedText = '"' + escapedContent.repeat(100_000) + '"';
        final JsonString escaped = (JsonString) Json.read(escapedText).valueOrThrow();
        assertAll(
                () -> assertThat(escaped.value()).hasSize(9_900_000),
                () -> assertThat(escaped.value().charAt(98)).isEqualTo('\n'),
                () -> assertThat(escaped.value().charAt(197)).isEqualTo('\n'));
    }

    /**
     * Asserts one literal string-reading failure.
     *
     * @param text malformed JSON text
     * @param code expected code
     * @param offset expected UTF-16 offset
     * @param message expected plain message
     */
    private static void assertError(@NotNull final String text,
            @NotNull final JsonCodes code,
            final int offset,
            @NotNull final String message) {
        final JsonError error = Json.read(text).error();
        assertAll(
                () -> assertThat(error).isNotNull(),
                () -> assertThat(error.code()).isSameAs(code),
                () -> assertThat(error.offset()).isEqualTo(offset),
                () -> assertThat(error.message().toPlainString()).isEqualTo(message));
    }
}
