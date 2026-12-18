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
package de.splatgames.aether.nodes.lsp.protocol.document;

import de.splatgames.aether.nodes.json.Json;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies did-open notification parameters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspDidOpenParamsTest {

    @Test
    @DisplayName("did-open wraps one complete document item")
    void wrapsDocumentItem() {
        final LspTextDocumentItem item = new LspTextDocumentItem("file:///x", "lang", 1, "text");
        final LspDidOpenParams value = new LspDidOpenParams(item);
        final String json = "{\"textDocument\":{\"uri\":\"file:///x\",\"languageId\":\"lang\","
                + "\"version\":1,\"text\":\"text\"}}";

        assertAll(
                () -> assertThat(Json.write(LspDidOpenParams.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspDidOpenParams.CODEC.decode(Json.parse(json))).isEqualTo(value),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspDidOpenParams(null))
                        .withMessage("textDocument"));
    }
}
