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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies folding-range validation and custom kinds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspFoldingRangeTest {

    @Test
    @DisplayName("folding ranges round-trip full and minimal forms")
    void roundTripsWireForms() {
        final LspFoldingRange full = new LspFoldingRange(1, 2, 3, 4, "custom", "...");
        final String json = "{\"startLine\":1,\"startCharacter\":2,\"endLine\":3,"
                + "\"endCharacter\":4,\"kind\":\"custom\",\"collapsedText\":\"...\"}";
        assertAll(
                () -> assertThat(Json.write(LspFoldingRange.CODEC.encode(full))).isEqualTo(json),
                () -> assertThat(LspFoldingRange.CODEC.decode(Json.parse(json))).isEqualTo(full),
                () -> assertThat(Json.write(LspFoldingRange.CODEC.encode(
                        new LspFoldingRange(3, null, 1, null, null, null))))
                        .isEqualTo("{\"startLine\":3,\"endLine\":1}"));
    }

    @Test
    @DisplayName("optional character decoding uses the unsigned-integer failure wording")
    void decodesOptionalCharactersAsUnsignedIntegers() {
        assertAll(
                () -> assertThatThrownBy(() -> LspFoldingRange.CODEC.decode(
                                Json.parse("{\"startLine\":0,\"startCharacter\":-1,\"endLine\":1}")))
                        .hasMessage("expected an integer in [0, 2147483647], found -1 at /startCharacter"),
                () -> assertThatThrownBy(() -> LspFoldingRange.CODEC.decode(
                                Json.parse("{\"startLine\":0,\"endLine\":1,\"endCharacter\":-1}")))
                        .hasMessage("expected an integer in [0, 2147483647], found -1 at /endCharacter"));
    }

    @Test
    @DisplayName("folding ranges reject every negative coordinate")
    void rejectsNegativeCoordinates() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspFoldingRange(-1, null, 0, null, null, null))
                        .withMessage("startLine must be non-negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspFoldingRange(0, -1, 0, null, null, null))
                        .withMessage("startCharacter must be non-negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspFoldingRange(0, null, -1, null, null, null))
                        .withMessage("endLine must be non-negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspFoldingRange(0, null, 0, -1, null, null))
                        .withMessage("endCharacter must be non-negative: -1"));
    }
}
