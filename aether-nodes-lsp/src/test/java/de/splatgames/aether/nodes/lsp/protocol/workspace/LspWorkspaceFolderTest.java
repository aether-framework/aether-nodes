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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies workspace-folder protocol values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspWorkspaceFolderTest {

    @Test
    @DisplayName("workspace folder retains verbatim URI and required display name")
    void validatesAndRoundTrips() {
        final LspWorkspaceFolder value = new LspWorkspaceFolder("FILE:///x", "workspace");
        final String json = "{\"uri\":\"FILE:///x\",\"name\":\"workspace\"}";

        assertAll(
                () -> assertThat(Json.write(LspWorkspaceFolder.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspWorkspaceFolder.CODEC.decode(Json.parse(json))).isEqualTo(value),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspWorkspaceFolder(null, "x"))
                        .withMessage("uri"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspWorkspaceFolder("x", null))
                        .withMessage("name"));
    }
}
