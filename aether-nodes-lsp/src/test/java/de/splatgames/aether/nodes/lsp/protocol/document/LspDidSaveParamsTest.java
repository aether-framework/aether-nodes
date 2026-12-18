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
 * Verifies optional saved-text notification parameters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspDidSaveParamsTest {

    @Test
    @DisplayName("did-save omits absent or JSON-null text and preserves present text")
    void handlesOptionalText() {
        final LspTextDocumentIdentifier document = new LspTextDocumentIdentifier("file:///x");
        final LspDidSaveParams absent = new LspDidSaveParams(document, null);
        final String minimal = "{\"textDocument\":{\"uri\":\"file:///x\"}}";
        final String full = "{\"textDocument\":{\"uri\":\"file:///x\"},\"text\":\"saved\"}";

        assertAll(
                () -> assertThat(Json.write(LspDidSaveParams.CODEC.encode(absent))).isEqualTo(minimal),
                () -> assertThat(LspDidSaveParams.CODEC.decode(Json.parse(
                                "{\"textDocument\":{\"uri\":\"file:///x\"},\"text\":null}")))
                        .isEqualTo(absent),
                () -> assertThat(LspDidSaveParams.CODEC.decode(Json.parse(full)))
                        .isEqualTo(new LspDidSaveParams(document, "saved")),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspDidSaveParams(null, null))
                        .withMessage("textDocument"));
    }
}
