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
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies nested reference-request context handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspReferenceParamsTest {

    @Test
    @DisplayName("reference parameters nest includeDeclaration under context")
    void nestsContext() {
        final LspReferenceParams value = new LspReferenceParams(
                new LspTextDocumentIdentifier("file:///x"), new LspPosition(1, 2), true);
        final String json = "{\"textDocument\":{\"uri\":\"file:///x\"},"
                + "\"position\":{\"line\":1,\"character\":2},"
                + "\"context\":{\"includeDeclaration\":true}}";

        assertAll(
                () -> assertThat(Json.write(LspReferenceParams.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspReferenceParams.CODEC.decode(Json.parse(json))).isEqualTo(value),
                () -> assertThatThrownBy(() -> LspReferenceParams.CODEC.decode(Json.parse(
                                "{\"textDocument\":{\"uri\":\"x\"},"
                                        + "\"position\":{\"line\":0,\"character\":0},"
                                        + "\"context\":{}}")))
                        .isInstanceOf(JsonDecodeException.class)
                        .hasMessage("missing required member at /context/includeDeclaration"));
    }
}
