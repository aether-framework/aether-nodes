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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies JSON diagnostic declarations, templates, explanations, and lock allocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonCodesTest {

    @Test
    @DisplayName("the JSON code range and lock contain every active declaration")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                JsonCodes.class,
                Path.of("src/test/resources/aether-codes/AN/JsonCodes.codes"),
                new CodeRange(920, 939, "JSON"));

        final String[] ids = {
            "AN0920", "AN0921", "AN0922", "AN0923", "AN0924",
            "AN0925", "AN0926", "AN0927", "AN0928", "AN0929"
        };
        final String[] summaries = {
            "unexpected character in JSON",
            "unexpected end of JSON input",
            "invalid escape sequence in a JSON string",
            "unescaped control character in a JSON string",
            "duplicate member name in a JSON object",
            "invalid JSON number",
            "JSON nesting exceeds the limit",
            "JSON input exceeds a length limit",
            "unexpected content after the JSON value",
            "malformed UTF-8 in JSON input"
        };
        final List<List<String>> parameters = List.of(
                List.of("character", "expected"),
                List.of("expected"),
                List.of("sequence"),
                List.of("codePoint"),
                List.of("name"),
                List.of("lexeme", "reason"),
                List.of("limit"),
                List.of("part", "limit"),
                List.of(),
                List.of("byteOffset"));
        final JsonCodes[] codes = JsonCodes.values();
        assertThat(codes).hasSize(10);
        for (int index = 0; index < codes.length; index++) {
            final JsonCodes code = codes[index];
            final int current = index;
            assertAll(
                    () -> assertThat(code.id()).isEqualTo(ids[current]),
                    () -> assertThat(code.toString()).isEqualTo(ids[current]),
                    () -> assertThat(code.summary()).isEqualTo(summaries[current]),
                    () -> assertThat(code.defaultSeverity()).isSameAs(Severity.ERROR),
                    () -> assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK),
                    () -> assertThat(code.template().parameterNames())
                            .containsExactlyElementsOf(parameters.get(current)));
        }
    }
}
