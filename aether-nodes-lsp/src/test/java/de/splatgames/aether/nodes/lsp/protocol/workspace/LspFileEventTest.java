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
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies closed watched-file event types.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspFileEventTest {

    @Test
    @DisplayName("file event accepts only created, changed, and deleted wire values")
    void validatesClosedType() {
        final LspFileEvent value = new LspFileEvent("file:///x", LspFileEvent.DELETED);

        assertAll(
                () -> assertThat(Json.write(LspFileEvent.CODEC.encode(value)))
                        .isEqualTo("{\"uri\":\"file:///x\",\"type\":3}"),
                () -> assertThat(LspFileEvent.CODEC.decode(LspFileEvent.CODEC.encode(value))).isEqualTo(value),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspFileEvent("x", 0))
                        .withMessage("type must be in [1, 3]: 0"),
                () -> assertThatThrownBy(() -> LspFileEvent.CODEC.decode(
                                Json.parse("{\"uri\":\"x\",\"type\":4}")))
                        .isInstanceOf(JsonDecodeException.class)
                        .hasMessage("expected a FileChangeType in [1, 3], found 4 at /type"));
    }
}
