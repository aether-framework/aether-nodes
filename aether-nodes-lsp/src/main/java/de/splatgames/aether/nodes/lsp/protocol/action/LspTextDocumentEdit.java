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

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Changes one version of one document.
 *
 * <p>The wire shape is {@code {"textDocument":{"uri":...,"version":7},"edits":[...]}}. All ranges refer to the text
 * before any of the edits. Annotated edits and snippet edits are read as plain text edits where their members allow it;
 * unknown members are ignored. Values are immutable and thread-safe.
 *
 * @param textDocument changed document and the version the edits were made for
 * @param edits copied text edits in protocol order
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record LspTextDocumentEdit(@NotNull LspOptionalVersionedTextDocumentIdentifier textDocument,
        @NotNull @Unmodifiable List<LspTextEdit> edits) {

    /**
     * Codec for ordered text edits.
     */
    @NotNull
    private static final JsonCodec<List<LspTextEdit>> EDITS = JsonCodecs.listOf(LspTextEdit.CODEC);

    /**
     * Codec for the required document and edits.
     */
    @NotNull
    public static final JsonCodec<LspTextDocumentEdit> CODEC =
            Wire.codec("LspTextDocumentEdit", LspTextDocumentEdit::encode, LspTextDocumentEdit::decode);

    /**
     * Copies the edits and rejects missing components.
     *
     * @throws NullPointerException if a component or an edit is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspTextDocumentEdit {
        Objects.requireNonNull(textDocument, "textDocument");
        edits = List.copyOf(Objects.requireNonNull(edits, "edits"));
    }

    /**
     * Encodes document and edits in protocol order.
     *
     * @param value document edit
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspTextDocumentEdit value) {
        return JsonObject.builder()
                .put("textDocument", value.textDocument, LspOptionalVersionedTextDocumentIdentifier.CODEC)
                .put("edits", value.edits, EDITS)
                .build();
    }

    /**
     * Decodes the required document and edits.
     *
     * @param json candidate JSON value
     * @return decoded document edit
     */
    @NotNull
    private static LspTextDocumentEdit decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspTextDocumentEdit(
                JsonFields.require(object, "textDocument", LspOptionalVersionedTextDocumentIdentifier.CODEC),
                JsonFields.require(object, "edits", EDITS));
    }

    /**
     * Renders the document and the number of edits, never their text.
     *
     * @return bounded edit summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspTextDocumentEdit[textDocument=" + this.textDocument + ", edits=" + this.edits.size() + ']';
    }
}
