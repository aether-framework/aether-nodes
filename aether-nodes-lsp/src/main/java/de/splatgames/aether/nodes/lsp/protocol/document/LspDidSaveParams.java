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

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries an LSP {@code textDocument/didSave} document and optional complete text.
 *
 * <p>Java null and incoming JSON null both mean that the client omitted saved text; encode omits the member in that
 * case. Unknown members are ignored. Values are immutable and thread-safe; codec work is linear in optional text
 * length.
 *
 * @param textDocument saved document identifier
 * @param text optional complete saved text
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspDidSaveParams(@NotNull LspTextDocumentIdentifier textDocument, @Nullable String text) {

    /**
     * Codec for required document identifier and omitted-when-null text.
     */
    @NotNull
    public static final JsonCodec<LspDidSaveParams> CODEC =
            Wire.codec("LspDidSaveParams", LspDidSaveParams::encode, LspDidSaveParams::decode);

    /**
     * Rejects a missing document identifier while accepting absent saved text.
     *
     * @throws NullPointerException if {@code textDocument} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspDidSaveParams {
        Objects.requireNonNull(textDocument, "textDocument");
    }

    /**
     * Encodes the document and omits Java-null text.
     *
     * @param value notification parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspDidSaveParams value) {
        return JsonObject.builder()
                .put("textDocument", value.textDocument, LspTextDocumentIdentifier.CODEC)
                .putIfNotNull("text", value.text, JsonCodecs.STRING)
                .build();
    }

    /**
     * Decodes required document and optional-null text.
     *
     * @param json candidate JSON value
     * @return decoded notification parameters
     */
    @NotNull
    private static LspDidSaveParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspDidSaveParams(
                JsonFields.require(object, "textDocument", LspTextDocumentIdentifier.CODEC),
                JsonFields.find(object, "text", JsonCodecs.STRING));
    }

    /**
     * Renders optional saved text through bounded JSON string text.
     *
     * @return bounded notification summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspDidSaveParams[textDocument=" + this.textDocument + ", text=" + Texts.text(this.text) + ']';
    }
}
