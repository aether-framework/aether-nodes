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
import de.splatgames.aether.nodes.json.JsonObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies initialization-result raw capabilities and optional server identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspInitializeResultTest {

    @Test
    @DisplayName("initialize result retains raw capabilities and omits absent server information")
    void handlesOptionalServerInfo() {
        final LspInitializeResult minimal = new LspInitializeResult(JsonObject.empty(), null);
        final LspInitializeResult full = new LspInitializeResult(
                JsonObject.builder().put("hoverProvider", true).build(), new LspServerInfo("server", "1"));

        assertAll(
                () -> assertThat(Json.write(LspInitializeResult.CODEC.encode(minimal)))
                        .isEqualTo("{\"capabilities\":{}}"),
                () -> assertThat(LspInitializeResult.CODEC.decode(LspInitializeResult.CODEC.encode(full)))
                        .isEqualTo(full),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspInitializeResult(null, null))
                        .withMessage("capabilities"));
    }
}
