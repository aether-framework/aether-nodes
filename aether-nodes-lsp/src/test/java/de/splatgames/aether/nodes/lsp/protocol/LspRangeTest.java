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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies LSP range validation and codec behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspRangeTest {

    @Test
    @DisplayName("range accepts reversed endpoints and rejects null endpoints")
    void validatesEndpoints() {
        final LspPosition start = new LspPosition(3, 4);
        final LspPosition end = new LspPosition(1, 2);

        assertAll(
                () -> assertThat(new LspRange(start, end).start()).isEqualTo(start),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspRange(null, end))
                        .withMessage("start"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspRange(start, null))
                        .withMessage("end"));
    }

    @Test
    @DisplayName("codec preserves endpoint order and exact wire member order")
    void codecRoundTrips() {
        final LspRange range = new LspRange(new LspPosition(1, 2), new LspPosition(3, 4));
        final String text = "{\"start\":{\"line\":1,\"character\":2},"
                + "\"end\":{\"line\":3,\"character\":4}}";

        assertAll(
                () -> assertThat(Json.write(LspRange.CODEC.encode(range))).isEqualTo(text),
                () -> assertThat(LspRange.CODEC.decode(Json.parse(text))).isEqualTo(range));
    }

    @Test
    @DisplayName("short single-line and multi-line ranges hash apart")
    void hashesShortRangesApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int line = 0; line < 300; line++) {
            for (int character = 0; character < 40; character++) {
                final LspPosition start = new LspPosition(line, character);
                for (int distance = 0; distance < 15; distance++) {
                    hashes.add(new LspRange(start, new LspPosition(line, character + distance)).hashCode());
                }
                for (int distance = 1; distance <= 5; distance++) {
                    hashes.add(new LspRange(start, new LspPosition(line + distance, 0)).hashCode());
                }
            }
        }

        assertThat(hashes).hasSize(240_000);
    }
}
