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

package de.splatgames.aether.nodes.lsp.protocol;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies LSP position validation, codec behavior, and hash distribution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspPositionTest {

    @Test
    @DisplayName("constructor rejects negative unsigned coordinates")
    void rejectsNegativeCoordinates() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspPosition(-1, 0))
                        .withMessage("line must be non-negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspPosition(0, -1))
                        .withMessage("character must be non-negative: -1"));
    }

    @Test
    @DisplayName("codec round trips integral numbers and drops unknown members")
    void codecRoundTrips() {
        final LspPosition value = LspPosition.CODEC.decode(Json.parse("{\"line\":1.0,\"character\":2,\"x\":true}"));

        assertAll(
                () -> assertThat(value).isEqualTo(new LspPosition(1, 2)),
                () -> assertThat(Json.write(LspPosition.CODEC.encode(value)))
                        .isEqualTo("{\"line\":1,\"character\":2}"),
                () -> assertThat(LspPosition.CODEC.toString()).isEqualTo("LspPosition.CODEC"));
    }

    @Test
    @DisplayName("codec reports unsigned range and fractional failures at the member")
    void codecReportsFailures() {
        assertAll(
                () -> assertThatThrownBy(() -> LspPosition.CODEC.decode(
                                Json.parse("{\"line\":-1,\"character\":0}")))
                        .isInstanceOf(JsonDecodeException.class)
                        .hasMessage("expected an integer in [0, 2147483647], found -1 at /line"),
                () -> assertThatThrownBy(() -> LspPosition.CODEC.decode(
                                Json.parse("{\"line\":1.5,\"character\":0}")))
                        .isInstanceOf(JsonDecodeException.class)
                        .hasMessage("expected an integer, found 1.5 at /line"));
    }

    @Test
    @DisplayName("dense position grid has one hash per value")
    void hashSeparatesDenseGrid() {
        final Set<Integer> hashes = new HashSet<>();
        for (int line = 0; line < 2_000; line++) {
            for (int character = 0; character < 200; character++) {
                hashes.add(new LspPosition(line, character).hashCode());
            }
        }

        assertThat(hashes).hasSize(400_000);
    }
}
