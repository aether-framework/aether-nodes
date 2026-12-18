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
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies closed message-type range and bounded message rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspMessageParamsTest {

    @Test
    @DisplayName("message type accepts one through five and rejects values outside the closed set")
    void validatesMessageType() {
        final LspMessageParams debug = new LspMessageParams(5, "debug");

        assertAll(
                () -> assertThat(Json.write(LspMessageParams.CODEC.encode(debug)))
                        .isEqualTo("{\"type\":5,\"message\":\"debug\"}"),
                () -> assertThat(LspMessageParams.CODEC.decode(LspMessageParams.CODEC.encode(debug)))
                        .isEqualTo(debug),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspMessageParams(0, "x"))
                        .withMessage("type must be in [1, 5]: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspMessageParams(6, "x"))
                        .withMessage("type must be in [1, 5]: 6"),
                () -> assertThatThrownBy(() -> LspMessageParams.CODEC.decode(
                                Json.parse("{\"type\":0,\"message\":\"x\"}")))
                        .isInstanceOf(JsonDecodeException.class)
                        .hasMessage("expected a MessageType in [1, 5], found 0 at /type"));
    }
}
