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
package de.splatgames.aether.nodes.lsp.protocol.semantic;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies full-document semantic-token parameter encoding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspSemanticTokensParamsTest {

    @Test
    @DisplayName("semantic token parameters encode only the document identifier")
    void roundTripsDocument() {
        final LspSemanticTokensParams value =
                new LspSemanticTokensParams(new LspTextDocumentIdentifier("file:///x"));
        final String json = "{\"textDocument\":{\"uri\":\"file:///x\"}}";
        assertAll(
                () -> assertThat(Json.write(LspSemanticTokensParams.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspSemanticTokensParams.CODEC.decode(Json.parse(json))).isEqualTo(value),
                () -> assertThat(LspSemanticTokensParams.CODEC.decode(Json.parse(
                        "{\"textDocument\":{\"uri\":\"file:///x\"},\"workDoneToken\":1}")))
                        .isEqualTo(value));
    }

    @Test
    @DisplayName("semantic token parameters reject a null document")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullDocument() {
        assertThatNullPointerException().isThrownBy(() -> new LspSemanticTokensParams(null))
                .withMessage("textDocument");
    }
}
