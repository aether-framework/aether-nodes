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

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests workspace-folder change-event protocol values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspWorkspaceFoldersChangeEventTest {

    @Test
    @DisplayName("folder lists copy and round-trip in protocol order")
    void copiesAndRoundTrips() {
        final List<LspWorkspaceFolder> source = new ArrayList<>();
        source.add(new LspWorkspaceFolder("file:///a", "a"));
        final LspWorkspaceFoldersChangeEvent value = new LspWorkspaceFoldersChangeEvent(source, List.of());
        source.clear();

        assertThat(Json.write(LspWorkspaceFoldersChangeEvent.CODEC.encode(value)))
                .isEqualTo("{" +
                        "\"added\":[{\"uri\":\"file:///a\",\"name\":\"a\"}],\"removed\":[]}");
        assertThat(value.added()).hasSize(1).isUnmodifiable();
        assertThat(value.removed()).isEmpty();
        assertThat(value.removed()).isUnmodifiable();
        assertThat(LspWorkspaceFoldersChangeEvent.CODEC.decode(
                LspWorkspaceFoldersChangeEvent.CODEC.encode(value))).isEqualTo(value);
    }

    @Test
    @DisplayName("both folder lists are required on the wire")
    void rejectsMissingMembers() {
        assertAll(
                () -> assertThatThrownBy(() -> LspWorkspaceFoldersChangeEvent.CODEC.decode(
                        Json.parse("{\"removed\":[]}")))
                        .isInstanceOf(JsonDecodeException.class)
                        .hasMessageContaining("missing required member at /added"),
                () -> assertThatThrownBy(() -> LspWorkspaceFoldersChangeEvent.CODEC.decode(
                        Json.parse("{\"added\":[]}")))
                        .isInstanceOf(JsonDecodeException.class)
                        .hasMessageContaining("missing required member at /removed"));
    }

    @Test
    @DisplayName("folder lists reject null containers and elements")
    void rejectsNulls() {
        final List<LspWorkspaceFolder> withNull = new ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspWorkspaceFoldersChangeEvent(null, List.of()))
                        .withMessage("added"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspWorkspaceFoldersChangeEvent(List.of(), null))
                        .withMessage("removed"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspWorkspaceFoldersChangeEvent(withNull, List.of())));
    }

    @Test
    @DisplayName("descriptions bound document-sized folder text")
    void boundsDescription() {
        final String large = "x".repeat(1_048_576);
        final LspWorkspaceFoldersChangeEvent value = new LspWorkspaceFoldersChangeEvent(
                List.of(new LspWorkspaceFolder("file:///a", large)), List.of());

        assertThat(value.toString()).hasSizeLessThan(1_000)
                .startsWith("LspWorkspaceFoldersChangeEvent[added=");
    }
}
