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

package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies how the wishes and the abilities of a client are read.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class CodeActionConversionsTest {

    @Test
    @DisplayName("invalid kinds select nothing, and the empty kind selects everything")
    void readsKinds() {
        assertThat(CodeActionConversions.wantedKinds(List.of())).isEmpty();
        assertThat(CodeActionConversions.wantedKinds(List.of("source", ""))).isEmpty();
        assertThat(CodeActionConversions.wantedKinds(List.of("a..b", "source")))
                .containsExactly(CodeActionKind.SOURCE);
        assertThat(CodeActionConversions.wantedKinds(List.of("a..b", " "))).isNull();
    }

    @Test
    @DisplayName("late edits need both the data and the edit property")
    void needsBothCapabilities() {
        assertThat(CodeActionConversions.resolvesEdits(ClientCapabilities.empty())).isFalse();
        assertThat(CodeActionConversions.resolvesEdits(capabilities("\"dataSupport\":true"))).isFalse();
        assertThat(CodeActionConversions.resolvesEdits(
                capabilities("\"resolveSupport\":{\"properties\":[\"edit\"]}"))).isFalse();
        assertThat(CodeActionConversions.resolvesEdits(capabilities(
                "\"dataSupport\":true,\"resolveSupport\":{\"properties\":[\"command\"]}"))).isFalse();
        assertThat(CodeActionConversions.resolvesEdits(capabilities(
                "\"dataSupport\":true,\"resolveSupport\":{\"properties\":[\"edit\"]}"))).isTrue();
    }

    /**
     * Creates capabilities with members of {@code textDocument.codeAction}.
     *
     * @param members raw members
     * @return client capabilities
     */
    @NotNull
    private static ClientCapabilities capabilities(@NotNull final String members) {
        return ClientCapabilities.of((JsonObject) Json.parse(
                "{\"textDocument\":{\"codeAction\":{" + members + "}}}"));
    }
}
