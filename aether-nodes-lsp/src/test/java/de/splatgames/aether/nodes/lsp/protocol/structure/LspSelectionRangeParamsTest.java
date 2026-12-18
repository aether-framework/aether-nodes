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
package de.splatgames.aether.nodes.lsp.protocol.structure;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies copied selection request positions and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspSelectionRangeParamsTest {

    @Test
    @DisplayName("selection parameters copy, encode, and bound ordered positions")
    void copiesAndRoundTripsPositions() {
        final List<LspPosition> positions = new ArrayList<>();
        positions.add(new LspPosition(1, 2));
        final LspSelectionRangeParams value = new LspSelectionRangeParams(
                new LspTextDocumentIdentifier("file:///x"), positions);
        positions.add(new LspPosition(3, 4));
        final String json = "{\"textDocument\":{\"uri\":\"file:///x\"},"
                + "\"positions\":[{\"line\":1,\"character\":2}]}";
        assertAll(
                () -> assertThat(value.positions()).containsExactly(new LspPosition(1, 2)),
                () -> assertThat(Json.write(LspSelectionRangeParams.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspSelectionRangeParams.CODEC.decode(Json.parse(json))).isEqualTo(value),
                () -> assertThatThrownBy(() -> value.positions().add(new LspPosition(0, 0)))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(new LspSelectionRangeParams(
                        value.textDocument(), List.of(
                                new LspPosition(0, 0), new LspPosition(1, 0),
                                new LspPosition(2, 0), new LspPosition(3, 0))).toString())
                        .contains("...(4 items)"));
    }
    @Test
    @DisplayName("selection parameters reject null required components")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspSelectionRangeParams(null, List.of()))
                        .withMessage("textDocument"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspSelectionRangeParams(
                                new LspTextDocumentIdentifier(""), null))
                        .withMessage("positions"));
    }

}
