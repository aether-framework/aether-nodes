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
package de.splatgames.aether.nodes.lsp.protocol.formatting;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies typed and extension formatting-option members.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspFormattingOptionsTest {

    @Test
    @DisplayName("formatting options retain unknown members and their order")
    void retainsExtensionsInOrder() {
        final String json = "{\"tabSize\":4,\"insertSpaces\":true,\"custom\":\"x\",\"n\":2}";
        final LspFormattingOptions value = LspFormattingOptions.CODEC.decode(Json.parse(json));

        assertAll(
                () -> assertThat(value.properties().members().keySet()).containsExactly("custom", "n"),
                () -> assertThat(Json.write(LspFormattingOptions.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(value).isEqualTo(new LspFormattingOptions(
                        4, true, null, null, null,
                        JsonObject.builder().put("custom", "x").put("n", 2).build())));
    }

    @Test
    @DisplayName("formatting options validate tab size and property ownership")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesConstruction() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspFormattingOptions(-1, true, null, null, null, JsonObject.empty()))
                        .withMessage("tabSize must be non-negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspFormattingOptions(
                                4, true, null, null, null, JsonObject.builder().put("tabSize", 2).build()))
                        .withMessage("properties must not contain the known option tabSize"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspFormattingOptions(4, true, null, null, null, null))
                        .withMessage("properties"));
    }

    @Test
    @DisplayName("formatting option ownership failures use the first extension in wire order")
    void reportsKnownPropertiesDeterministically() {
        final JsonObject properties = JsonObject.builder()
                .put("tabSize", 1)
                .put("insertSpaces", true)
                .put("trimTrailingWhitespace", true)
                .put("insertFinalNewline", true)
                .put("trimFinalNewlines", true)
                .build();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new LspFormattingOptions(4, true, null, null, null, properties))
                .withMessage("properties must not contain the known option tabSize");
    }

    @Test
    @DisplayName("formatting options preserve optional boolean members")
    void roundTripsFullOptions() {
        final LspFormattingOptions value = new LspFormattingOptions(
                2, false, true, false, true, JsonObject.empty());
        final String json = "{\"tabSize\":2,\"insertSpaces\":false,\"trimTrailingWhitespace\":true,"
                + "\"insertFinalNewline\":false,\"trimFinalNewlines\":true}";
        assertAll(
                () -> assertThat(Json.write(LspFormattingOptions.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspFormattingOptions.CODEC.decode(Json.parse(json))).isEqualTo(value));
    }
}
