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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact closed trace-enumeration wire values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspTraceValueTest {

    @Test
    @DisplayName("trace values encode and decode exact lower-case spellings")
    void usesExactWireValues() {
        assertAll(
                () -> assertThat(LspTraceValue.values()).extracting(LspTraceValue::wire)
                        .containsExactly("off", "messages", "verbose"),
                () -> assertThat(Json.write(LspTraceValue.CODEC.encode(LspTraceValue.VERBOSE)))
                        .isEqualTo("\"verbose\""),
                () -> assertThat(LspTraceValue.CODEC.decode(Json.parse("\"messages\"")))
                        .isSameAs(LspTraceValue.MESSAGES),
                () -> assertThatThrownBy(() -> LspTraceValue.CODEC.decode(Json.parse("\"Verbose\"")))
                        .isInstanceOf(JsonDecodeException.class)
                        .hasMessage("expected a known LspTraceValue value, found \"Verbose\""));
    }
}
