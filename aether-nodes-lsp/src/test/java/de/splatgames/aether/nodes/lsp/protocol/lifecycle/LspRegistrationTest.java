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
package de.splatgames.aether.nodes.lsp.protocol.lifecycle;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies dynamic registration raw options and deterministic hashes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspRegistrationTest {

    @Test
    @DisplayName("registration distinguishes absent and explicit-null options")
    void preservesRawOptions() {
        final LspRegistration absent = new LspRegistration("i", "m", null);
        final LspRegistration nil = LspRegistration.CODEC.decode(
                Json.parse("{\"id\":\"i\",\"method\":\"m\",\"registerOptions\":null}"));

        assertAll(
                () -> assertThat(Json.write(LspRegistration.CODEC.encode(absent)))
                        .isEqualTo("{\"id\":\"i\",\"method\":\"m\"}"),
                () -> assertThat(nil.registerOptions()).isSameAs(JsonNull.INSTANCE),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspRegistration(null, "m", null))
                        .withMessage("id"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspRegistration("i", null, null))
                        .withMessage("method"));
    }

    @Test
    @DisplayName("registration hash uses deterministic raw JSON constants and separates options")
    void hashesDeterministicallyAndApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int value = 0; value < 256; value++) {
            hashes.add(new LspRegistration("i", "m", JsonNumber.of(value)).hashCode());
        }

        assertAll(
                () -> assertThat(new LspRegistration("i", "m", JsonBoolean.TRUE).hashCode())
                        .isEqualTo(105_515),
                () -> assertThat(new LspRegistration("i", "m", JsonNull.INSTANCE).hashCode())
                        .isEqualTo(1_853_293_512),
                () -> assertThat(hashes).hasSizeGreaterThanOrEqualTo(250));
    }
}
