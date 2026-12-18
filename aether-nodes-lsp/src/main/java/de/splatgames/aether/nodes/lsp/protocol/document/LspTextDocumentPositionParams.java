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
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Couples a text document with an LSP position for hover and definition-style requests.
 *
 * <p>The wire shape is {@code {"textDocument":{"uri":"..."},"position":{"line":0,"character":0}}}.
 * Work-done and partial-result progress members used by derived request structures are deliberately not represented;
 * unknown members are ignored. Values are immutable and thread-safe.
 *
 * @param textDocument document identifier
 * @param position UTF-16 document position
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspTextDocumentPositionParams(@NotNull LspTextDocumentIdentifier textDocument,
        @NotNull LspPosition position) {

    /**
     * Codec for required document and position members.
     */
    @NotNull
    public static final JsonCodec<LspTextDocumentPositionParams> CODEC = Wire.codec(
            "LspTextDocumentPositionParams",
            LspTextDocumentPositionParams::encode,
            LspTextDocumentPositionParams::decode);

    /**
     * Rejects missing document and position values.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspTextDocumentPositionParams {
        Objects.requireNonNull(textDocument, "textDocument");
        Objects.requireNonNull(position, "position");
    }

    /**
     * Encodes request coordinates in protocol order.
     *
     * @param value request parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspTextDocumentPositionParams value) {
        return JsonObject.builder()
                .put("textDocument", value.textDocument, LspTextDocumentIdentifier.CODEC)
                .put("position", value.position, LspPosition.CODEC)
                .build();
    }

    /**
     * Decodes required request coordinates.
     *
     * @param json candidate JSON value
     * @return decoded request parameters
     */
    @NotNull
    private static LspTextDocumentPositionParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspTextDocumentPositionParams(
                JsonFields.require(object, "textDocument", LspTextDocumentIdentifier.CODEC),
                JsonFields.require(object, "position", LspPosition.CODEC));
    }
}
