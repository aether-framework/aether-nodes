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
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies range semantic-token parameter encoding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspSemanticTokensRangeParamsTest {

    @Test
    @DisplayName("range semantic token parameters round-trip coordinates")
    void roundTripsCoordinates() {
        final LspSemanticTokensRangeParams value = new LspSemanticTokensRangeParams(
                new LspTextDocumentIdentifier("file:///x"),
                new LspRange(new LspPosition(1, 2), new LspPosition(3, 4)));
        final String json = "{\"textDocument\":{\"uri\":\"file:///x\"},\"range\":{"
                + "\"start\":{\"line\":1,\"character\":2},\"end\":{\"line\":3,\"character\":4}}}";
        assertAll(
                () -> assertThat(Json.write(LspSemanticTokensRangeParams.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspSemanticTokensRangeParams.CODEC.decode(Json.parse(json))).isEqualTo(value));
    }

    @Test
    @DisplayName("range semantic token parameters reject null required values")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullComponents() {
        final LspTextDocumentIdentifier document = new LspTextDocumentIdentifier("");
        final LspRange range = new LspRange(new LspPosition(0, 0), new LspPosition(0, 0));
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspSemanticTokensRangeParams(null, range))
                        .withMessage("textDocument"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspSemanticTokensRangeParams(document, null))
                        .withMessage("range"));
    }
}
