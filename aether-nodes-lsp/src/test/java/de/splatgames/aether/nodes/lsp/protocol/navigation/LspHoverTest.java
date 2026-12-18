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
package de.splatgames.aether.nodes.lsp.protocol.navigation;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the modern markup-content hover form.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspHoverTest {

    @Test
    @DisplayName("hover encodes modern contents and optional range")
    void roundTripsModernHover() {
        final LspHover value = new LspHover(
                LspMarkupContent.markdown("**x**"),
                new LspRange(new LspPosition(1, 2), new LspPosition(3, 4)));
        final String json = "{\"contents\":{\"kind\":\"markdown\",\"value\":\"**x**\"},"
                + "\"range\":{\"start\":{\"line\":1,\"character\":2},"
                + "\"end\":{\"line\":3,\"character\":4}}}";
        assertAll(
                () -> assertThat(Json.write(LspHover.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspHover.CODEC.decode(Json.parse(json))).isEqualTo(value),
                () -> assertThat(Json.write(LspHover.CODEC.encode(
                        new LspHover(LspMarkupContent.plainText(""), null))))
                        .isEqualTo("{\"contents\":{\"kind\":\"plaintext\",\"value\":\"\"}}"));
    }

    @Test
    @DisplayName("hover rejects legacy string and array contents")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsLegacyContents() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new LspHover(null, null))
                        .withMessage("contents"),
                () -> assertThatThrownBy(() -> LspHover.CODEC.decode(Json.parse("{\"contents\":\"text\"}")))
                        .hasMessage("expected an object, found a string at /contents"),
                () -> assertThatThrownBy(() -> LspHover.CODEC.decode(Json.parse("{\"contents\":[]}")))
                        .hasMessage("expected an object, found an array at /contents"));
    }
}
