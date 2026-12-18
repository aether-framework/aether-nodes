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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies document-position request parameters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspTextDocumentPositionParamsTest {

    @Test
    @DisplayName("document-position parameters round trip and reject null components")
    void validatesAndRoundTrips() {
        final LspTextDocumentIdentifier document = new LspTextDocumentIdentifier("file:///x");
        final LspPosition position = new LspPosition(1, 2);
        final LspTextDocumentPositionParams value = new LspTextDocumentPositionParams(document, position);
        final String json = "{\"textDocument\":{\"uri\":\"file:///x\"},"
                + "\"position\":{\"line\":1,\"character\":2}}";

        assertAll(
                () -> assertThat(Json.write(LspTextDocumentPositionParams.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspTextDocumentPositionParams.CODEC.decode(Json.parse(json))).isEqualTo(value),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspTextDocumentPositionParams(null, position))
                        .withMessage("textDocument"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspTextDocumentPositionParams(document, null))
                        .withMessage("position"));
    }
}
