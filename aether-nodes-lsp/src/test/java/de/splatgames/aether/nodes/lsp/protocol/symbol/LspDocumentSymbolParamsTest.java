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
package de.splatgames.aether.nodes.lsp.protocol.symbol;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies document-symbol request parameters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspDocumentSymbolParamsTest {

    @Test
    @DisplayName("document symbol parameters round-trip only the target document")
    void roundTripsDocument() {
        final LspDocumentSymbolParams value =
                new LspDocumentSymbolParams(new LspTextDocumentIdentifier("file:///x"));
        final String json = "{\"textDocument\":{\"uri\":\"file:///x\"}}";

        assertAll(
                () -> assertThat(Json.write(LspDocumentSymbolParams.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspDocumentSymbolParams.CODEC.decode(Json.parse(json))).isEqualTo(value));
    }

    @Test
    @DisplayName("document symbol parameters reject a missing document")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullDocument() {
        assertThatNullPointerException().isThrownBy(() -> new LspDocumentSymbolParams(null))
                .withMessage("textDocument");
    }
}
