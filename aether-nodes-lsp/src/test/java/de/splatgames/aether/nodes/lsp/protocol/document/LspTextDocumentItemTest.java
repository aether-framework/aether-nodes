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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies complete text-document item behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspTextDocumentItemTest {

    @Test
    @DisplayName("document item round trips all required members and bounds document text rendering")
    void roundTripsAndBoundsText() {
        final LspTextDocumentItem value = new LspTextDocumentItem("file:///x", "custom", 4, "x".repeat(1_000_000));
        final LspTextDocumentItem small = new LspTextDocumentItem("file:///x", "custom", 4, "text");
        final String json = "{\"uri\":\"file:///x\",\"languageId\":\"custom\",\"version\":4,\"text\":\"text\"}";

        assertAll(
                () -> assertThat(Json.write(LspTextDocumentItem.CODEC.encode(small))).isEqualTo(json),
                () -> assertThat(LspTextDocumentItem.CODEC.decode(Json.parse(json))).isEqualTo(small),
                () -> assertThat(value.toString()).hasSizeLessThan(600),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspTextDocumentItem(null, "x", 0, ""))
                        .withMessage("uri"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspTextDocumentItem("x", null, 0, ""))
                        .withMessage("languageId"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspTextDocumentItem("x", "x", 0, null))
                        .withMessage("text"));
    }
}
