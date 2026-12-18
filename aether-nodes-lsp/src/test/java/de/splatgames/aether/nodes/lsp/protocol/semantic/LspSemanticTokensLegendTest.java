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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies copied ordered semantic-token legend lists.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspSemanticTokensLegendTest {

    @Test
    @DisplayName("semantic token legends preserve duplicates and copy both lists")
    void copiesAndRoundTripsLists() {
        final List<String> types = new ArrayList<>(List.of("type", "type"));
        final List<String> modifiers = new ArrayList<>(List.of("declaration"));
        final LspSemanticTokensLegend value = new LspSemanticTokensLegend(types, modifiers);
        types.clear();
        modifiers.clear();
        final String json = "{\"tokenTypes\":[\"type\",\"type\"],\"tokenModifiers\":[\"declaration\"]}";

        assertAll(
                () -> assertThat(value.tokenTypes()).containsExactly("type", "type"),
                () -> assertThat(value.tokenModifiers()).containsExactly("declaration"),
                () -> assertThat(Json.write(LspSemanticTokensLegend.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspSemanticTokensLegend.CODEC.decode(Json.parse(json))).isEqualTo(value),
                () -> assertThatThrownBy(() -> value.tokenTypes().add("x"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }
    @Test
    @DisplayName("semantic token legends reject null lists")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullLists() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspSemanticTokensLegend(null, List.of()))
                        .withMessage("tokenTypes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspSemanticTokensLegend(List.of(), null))
                        .withMessage("tokenModifiers"));
    }

}
