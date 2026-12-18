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
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies text-edit wire behavior and bounded descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspTextEditTest {

    @Test
    @DisplayName("text edits round-trip and bound replacement text")
    void roundTripsAndBoundsText() {
        final LspTextEdit value = new LspTextEdit(
                new LspRange(new LspPosition(1, 2), new LspPosition(3, 4)), "replacement");
        final String json = "{\"range\":{\"start\":{\"line\":1,\"character\":2},"
                + "\"end\":{\"line\":3,\"character\":4}},\"newText\":\"replacement\"}";
        assertAll(
                () -> assertThat(Json.write(LspTextEdit.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspTextEdit.CODEC.decode(Json.parse(json))).isEqualTo(value),
                () -> assertThat(new LspTextEdit(value.range(), "x".repeat(1_000)).toString())
                        .hasSizeLessThan(400));
    }

    @Test
    @DisplayName("text edits reject null required values")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullComponents() {
        final LspRange range = new LspRange(new LspPosition(0, 0), new LspPosition(0, 0));
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new LspTextEdit(null, ""))
                        .withMessage("range"),
                () -> assertThatNullPointerException().isThrownBy(() -> new LspTextEdit(range, null))
                        .withMessage("newText"));
    }
}
