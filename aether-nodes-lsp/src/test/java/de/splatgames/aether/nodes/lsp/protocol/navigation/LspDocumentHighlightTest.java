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
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies LSP document-highlight validation and wire shape.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspDocumentHighlightTest {

    @Test
    @DisplayName("document highlight round trips its exact shape with and without a kind")
    void roundTrips() {
        final LspRange range = new LspRange(new LspPosition(1, 2), new LspPosition(1, 5));
        final LspDocumentHighlight write = new LspDocumentHighlight(range, LspDocumentHighlight.WRITE);
        final LspDocumentHighlight plain = new LspDocumentHighlight(range, null);
        final String rangeJson = "{\"start\":{\"line\":1,\"character\":2},\"end\":{\"line\":1,\"character\":5}}";

        assertAll(
                () -> assertThat(Json.write(LspDocumentHighlight.CODEC.encode(write)))
                        .isEqualTo("{\"range\":" + rangeJson + ",\"kind\":3}"),
                () -> assertThat(Json.write(LspDocumentHighlight.CODEC.encode(plain)))
                        .isEqualTo("{\"range\":" + rangeJson + "}"),
                () -> assertThat(LspDocumentHighlight.CODEC.decode(
                        Json.parse("{\"range\":" + rangeJson + ",\"kind\":3}"))).isEqualTo(write),
                () -> assertThat(LspDocumentHighlight.CODEC.decode(
                        Json.parse("{\"range\":" + rangeJson + ",\"extra\":true}"))).isEqualTo(plain),
                () -> assertThat(LspDocumentHighlight.TEXT).isEqualTo(1),
                () -> assertThat(LspDocumentHighlight.READ).isEqualTo(2),
                () -> assertThat(LspDocumentHighlight.WRITE).isEqualTo(3));
    }

    @Test
    @DisplayName("document highlight rejects a missing range and kinds outside the closed enumeration")
    void validates() {
        final LspRange range = new LspRange(new LspPosition(0, 0), new LspPosition(0, 1));
        final String rangeJson = "{\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":0,\"character\":1}}";

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new LspDocumentHighlight(null, 1))
                        .withMessage("range"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new LspDocumentHighlight(range, 0))
                        .withMessage("kind must be in [1, 3]: 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new LspDocumentHighlight(range, 4))
                        .withMessage("kind must be in [1, 3]: 4"),
                () -> assertThatThrownBy(() -> LspDocumentHighlight.CODEC.decode(
                        Json.parse("{\"range\":" + rangeJson + ",\"kind\":4}")))
                        .isInstanceOf(JsonDecodeException.class)
                        .hasMessage("expected a DocumentHighlightKind in [1, 3], found 4 at /kind"),
                () -> assertThatThrownBy(() -> LspDocumentHighlight.CODEC.decode(Json.parse("{\"kind\":1}")))
                        .isInstanceOf(JsonDecodeException.class));
    }
}
