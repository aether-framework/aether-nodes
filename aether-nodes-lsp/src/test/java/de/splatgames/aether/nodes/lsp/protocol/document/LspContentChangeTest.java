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
package de.splatgames.aether.nodes.lsp.protocol.document;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies incremental and whole-document content changes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspContentChangeTest {

    @Test
    @DisplayName("whole-document change omits range and ignores null or deprecated rangeLength")
    void handlesWholeDocumentChanges() {
        final LspContentChange absent = LspContentChange.CODEC.decode(Json.parse("{\"text\":\"x\"}"));
        final LspContentChange explicitNull = LspContentChange.CODEC.decode(
                Json.parse("{\"range\":null,\"rangeLength\":3,\"text\":\"x\"}"));

        assertAll(
                () -> assertThat(absent).isEqualTo(new LspContentChange(null, "x")),
                () -> assertThat(explicitNull).isEqualTo(absent),
                () -> assertThat(Json.write(LspContentChange.CODEC.encode(explicitNull)))
                        .isEqualTo("{\"text\":\"x\"}"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspContentChange(null, null))
                        .withMessage("text"));
    }

    @Test
    @DisplayName("incremental change round trips a range and bounds replacement rendering")
    void handlesIncrementalChanges() {
        final LspRange range = new LspRange(new LspPosition(0, 1), new LspPosition(0, 2));
        final LspContentChange value = new LspContentChange(range, "x".repeat(1_000_000));
        final String json = "{\"range\":{\"start\":{\"line\":0,\"character\":1},"
                + "\"end\":{\"line\":0,\"character\":2}},\"text\":\"x\"}";

        assertAll(
                () -> assertThat(LspContentChange.CODEC.decode(Json.parse(json)))
                        .isEqualTo(new LspContentChange(range, "x")),
                () -> assertThat(value.toString()).hasSizeLessThan(600));
    }
}
