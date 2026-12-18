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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests workspace-folder-change notification parameters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspDidChangeWorkspaceFoldersParamsTest {

    @Test
    @DisplayName("required event round-trips and missing event reports its pointer")
    void roundTripsAndRejectsMissingEvent() {
        final LspDidChangeWorkspaceFoldersParams value = new LspDidChangeWorkspaceFoldersParams(
                new LspWorkspaceFoldersChangeEvent(List.of(), List.of()));

        assertThat(Json.write(LspDidChangeWorkspaceFoldersParams.CODEC.encode(value)))
                .isEqualTo("{\"event\":{\"added\":[],\"removed\":[]}}");
        assertThat(LspDidChangeWorkspaceFoldersParams.CODEC.decode(
                LspDidChangeWorkspaceFoldersParams.CODEC.encode(value))).isEqualTo(value);
        assertThatThrownBy(() -> LspDidChangeWorkspaceFoldersParams.CODEC.decode(Json.parse("{}")))
                .isInstanceOf(JsonDecodeException.class)
                .hasMessageContaining("missing required member at /event");
    }

    @Test
    @DisplayName("event rejects Java null")
    void rejectsNullEvent() {
        assertThatNullPointerException()
                .isThrownBy(() -> new LspDidChangeWorkspaceFoldersParams(null))
                .withMessage("event");
    }

    @Test
    @DisplayName("description bounds document-sized folder text through its event")
    void boundsDescription() {
        final String large = "x".repeat(1_048_576);
        final LspDidChangeWorkspaceFoldersParams value = new LspDidChangeWorkspaceFoldersParams(
                new LspWorkspaceFoldersChangeEvent(
                        List.of(new LspWorkspaceFolder("file:///a", large)), List.of()));

        assertThat(value.toString()).hasSizeLessThan(1_000)
                .startsWith("LspDidChangeWorkspaceFoldersParams[event=");
    }
}
