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

import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fail-fast JSON exception diagnostics, location text, and decoded-prefix handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonSyntaxExceptionTest {

    @Test
    @DisplayName("parse converts one syntax error to a specific diagnostic exception")
    void convertsSyntaxFailure() {
        final JsonSyntaxException exception = catchThrowableOfType(
                JsonSyntaxException.class,
                () -> Json.parse("[1,]"));
        assertAll(
                () -> assertThat(exception).isInstanceOf(DiagnosticException.class),
                () -> assertThat(exception.getMessage()).isEqualTo(
                        "<json>:1:4: error[AN0920]: unexpected character `]` in JSON, expected a value"),
                () -> assertThat(exception.diagnostics()).hasSize(1),
                () -> assertThat(exception.error().offset()).isEqualTo(3));
    }

    @Test
    @DisplayName("empty input uses a valid one-unit source limit and reports line one column one")
    void locatesEmptyInput() {
        final JsonSyntaxException exception = catchThrowableOfType(
                JsonSyntaxException.class,
                () -> Json.parse(""));
        assertThat(exception.getMessage()).isEqualTo(
                "<json>:1:1: error[AN0921]: unexpected end of JSON input, expected a value");
    }

    @Test
    @DisplayName("malformed UTF-8 exceptions locate the decoded prefix rather than the byte offset")
    void locatesMalformedUtf8Prefix() {
        final JsonParseResult result = Json.readUtf8(
                new byte[] {0x22, (byte) 0xed, (byte) 0xa0, (byte) 0x80, 0x22});
        final JsonSyntaxException exception = catchThrowableOfType(
                JsonSyntaxException.class,
                result::valueOrThrow);
        assertThat(exception.getMessage())
                .startsWith("<json>:1:2: error[AN0929]: malformed UTF-8 in JSON input at byte 1");
    }
}
