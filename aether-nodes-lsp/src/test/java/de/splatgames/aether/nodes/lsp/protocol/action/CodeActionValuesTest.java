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

package de.splatgames.aether.nodes.lsp.protocol.action;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies wire shapes, copies and descriptions of the code-action value types.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class CodeActionValuesTest {

    /**
     * Edit whose text must not appear in a description.
     */
    @NotNull
    private static final LspTextEdit EDIT =
            new LspTextEdit(new LspRange(new LspPosition(0, 1), new LspPosition(0, 2)), "secret");

    @Test
    @DisplayName("a document that is not open has the version null, and the member is required")
    void keepsMissingVersion() {
        final var codec = LspOptionalVersionedTextDocumentIdentifier.CODEC;

        assertThat(Json.write(codec.encode(new LspOptionalVersionedTextDocumentIdentifier("file:///a", null))))
                .isEqualTo("{\"uri\":\"file:///a\",\"version\":null}");
        assertThat(codec.decode(Json.parse("{\"uri\":\"file:///a\",\"version\":-3}")).version()).isEqualTo(-3);
        assertThatThrownBy(() -> codec.decode(Json.parse("{\"uri\":\"file:///a\"}")))
                .isInstanceOf(JsonDecodeException.class);
        assertThatThrownBy(() -> codec.decode(Json.parse("{\"uri\":\"file:///a\",\"version\":\"1\"}")))
                .isInstanceOf(JsonDecodeException.class);
    }

    @Test
    @DisplayName("changes keep the order of the documents and are copied")
    void copiesChanges() {
        final Map<String, List<LspTextEdit>> changes = new LinkedHashMap<>();
        changes.put("file:///b", new ArrayList<>(List.of(EDIT)));
        changes.put("file:///a", List.of());
        final LspWorkspaceEdit edit = new LspWorkspaceEdit(changes, null);
        changes.get("file:///b").clear();
        changes.clear();

        assertThat(Json.write(LspWorkspaceEdit.CODEC.encode(edit))).isEqualTo(
                "{\"changes\":{\"file:///b\":[{\"range\":{\"start\":{\"line\":0,\"character\":1},"
                        + "\"end\":{\"line\":0,\"character\":2}},\"newText\":\"secret\"}],\"file:///a\":[]}}");
    }

    @Test
    @DisplayName("creating a file is no text change and is rejected at its place")
    void rejectsFileOperations() {
        assertThatThrownBy(() -> LspWorkspaceEdit.CODEC.decode(Json.parse(
                "{\"documentChanges\":[{\"kind\":\"create\",\"uri\":\"file:///a\"}]}")))
                .isInstanceOf(JsonDecodeException.class)
                .hasMessageContaining("/documentChanges/0");
        assertThatThrownBy(() -> LspWorkspaceEdit.CODEC.decode(Json.parse("{\"changes\":{\"file:///a\":1}}")))
                .isInstanceOf(JsonDecodeException.class);
    }

    @Test
    @DisplayName("an empty filter is not written, and a later trigger kind survives")
    void readsContext() {
        final LspCodeActionContext context = LspCodeActionContext.CODEC.decode(Json.parse(
                "{\"diagnostics\":[{\"own\":1}],\"only\":[],\"triggerKind\":9,\"unknown\":true}"));

        assertThat(context.only()).isEmpty();
        assertThat(context.triggerKind()).isEqualTo(9);
        assertThat(Json.write(LspCodeActionContext.CODEC.encode(context)))
                .isEqualTo("{\"diagnostics\":[{\"own\":1}],\"triggerKind\":9}");
        assertThatThrownBy(() -> LspCodeActionContext.CODEC.decode(Json.parse("{\"diagnostics\":[1]}")))
                .isInstanceOf(JsonDecodeException.class);
        assertThatThrownBy(() -> LspCodeActionContext.CODEC.decode(Json.parse("{}")))
                .isInstanceOf(JsonDecodeException.class);
    }

    @Test
    @DisplayName("descriptions contain neither titles nor edit texts")
    void hidesTexts() {
        final LspWorkspaceEdit edit = new LspWorkspaceEdit(Map.of("file:///a", List.of(EDIT)), null);
        final LspCodeAction action = new LspCodeAction("set secret", "quickfix", List.of(), true, edit, null);
        final LspTextDocumentEdit document = new LspTextDocumentEdit(
                new LspOptionalVersionedTextDocumentIdentifier("file:///a", 2), List.of(EDIT));

        assertThat(action).hasToString("LspCodeAction[kind=\"quickfix\", diagnostics=0, isPreferred=true, "
                + "edit=LspWorkspaceEdit[changes=1, documentChanges=none], data=false]");
        assertThat(document).hasToString("LspTextDocumentEdit[textDocument="
                + "LspOptionalVersionedTextDocumentIdentifier[uri=\"file:///a\", version=2], edits=1]");
        assertThat(new LspCodeActionContext(List.of(), List.of("a", "b"), null))
                .hasToString("LspCodeActionContext[diagnostics=0, only=[\"a\", \"b\"], triggerKind=null]");
    }

    @Test
    @DisplayName("actions compare every component, and JSON null data has a stable hash")
    void comparesActions() {
        final LspCodeAction action = new LspCodeAction("a", "b", List.of(), null, null, JsonNull.INSTANCE);

        assertThat(action).isEqualTo(new LspCodeAction("a", "b", List.of(), null, null, JsonNull.INSTANCE))
                .hasSameHashCodeAs(new LspCodeAction("a", "b", List.of(), null, null, JsonNull.INSTANCE))
                .isNotEqualTo(new LspCodeAction("a", "b", List.of(), null, null, null))
                .isNotEqualTo(new LspCodeAction("a", "b", List.of(), true, null, JsonNull.INSTANCE))
                .isNotEqualTo(new LspCodeAction("a", null, List.of(), null, null, JsonNull.INSTANCE));
    }

    @Test
    @DisplayName("missing required components are rejected by name")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> new LspOptionalVersionedTextDocumentIdentifier(null, 1))
                .withMessage("uri");
        assertThatNullPointerException().isThrownBy(() -> new LspTextDocumentEdit(null, List.of()))
                .withMessage("textDocument");
        assertThatNullPointerException().isThrownBy(() -> new LspTextDocumentEdit(
                new LspOptionalVersionedTextDocumentIdentifier("a", 1), null)).withMessage("edits");
        assertThatNullPointerException().isThrownBy(() -> new LspCodeActionContext(null, List.of(), 1))
                .withMessage("diagnostics");
        assertThatNullPointerException().isThrownBy(() -> new LspCodeActionContext(List.of(), null, 1))
                .withMessage("only");
        assertThatNullPointerException().isThrownBy(() -> new LspCodeActionParams(null, EDIT.range(),
                new LspCodeActionContext(List.of(), List.of(), 1))).withMessage("textDocument");
        assertThatNullPointerException().isThrownBy(() -> new LspCodeAction(null, null, List.of(), null, null, null))
                .withMessage("title");
        assertThatNullPointerException().isThrownBy(() -> new LspCodeAction("a", null, null, null, null, null))
                .withMessage("diagnostics");
    }
}
