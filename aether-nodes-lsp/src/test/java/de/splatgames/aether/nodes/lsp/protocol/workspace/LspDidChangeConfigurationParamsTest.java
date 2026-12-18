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
package de.splatgames.aether.nodes.lsp.protocol.workspace;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies required raw configuration settings and deterministic hashes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspDidChangeConfigurationParamsTest {

    @Test
    @DisplayName("configuration settings preserve JSON null and reject absence")
    void preservesRequiredRawNull() {
        final LspDidChangeConfigurationParams value = LspDidChangeConfigurationParams.CODEC.decode(
                Json.parse("{\"settings\":null}"));

        assertAll(
                () -> assertThat(value.settings()).isSameAs(JsonNull.INSTANCE),
                () -> assertThat(Json.write(LspDidChangeConfigurationParams.CODEC.encode(value)))
                        .isEqualTo("{\"settings\":null}"),
                () -> assertThatThrownBy(() -> LspDidChangeConfigurationParams.CODEC.decode(Json.parse("{}")))
                        .isInstanceOf(JsonDecodeException.class)
                        .hasMessage("missing required member at /settings"));
    }

    @Test
    @DisplayName("configuration hash uses deterministic raw JSON constants and separates numbers")
    void hashesDeterministicallyAndApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int value = 0; value < 256; value++) {
            hashes.add(new LspDidChangeConfigurationParams(JsonNumber.of(value)).hashCode());
        }

        assertAll(
                () -> assertThat(new LspDidChangeConfigurationParams(JsonBoolean.TRUE).hashCode())
                        .isEqualTo(1_231),
                () -> assertThat(new LspDidChangeConfigurationParams(JsonNull.INSTANCE).hashCode())
                        .isEqualTo(0x6e756c6c),
                () -> assertThat(hashes).hasSizeGreaterThanOrEqualTo(250));
    }
}
