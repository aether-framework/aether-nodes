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

package de.splatgames.aether.nodes.lsp.protocol.rename;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries the place and the new name of an LSP rename request.
 *
 * <p>The work-done token is deliberately omitted and unknown members are ignored. Values are immutable and thread-safe.
 *
 * @param textDocument document identifier
 * @param position UTF-16 document position
 * @param newName name that the user typed, as it is
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record LspRenameParams(@NotNull LspTextDocumentIdentifier textDocument, @NotNull LspPosition position,
                              @NotNull String newName) {

    /**
     * Codec in protocol member order.
     */
    @NotNull
    public static final JsonCodec<LspRenameParams> CODEC =
            Wire.codec("LspRenameParams", LspRenameParams::encode, LspRenameParams::decode);

    /**
     * Rejects missing components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspRenameParams {
        Objects.requireNonNull(textDocument, "textDocument");
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(newName, "newName");
    }

    /**
     * Encodes the request parameters.
     *
     * @param value rename parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspRenameParams value) {
        return JsonObject.builder()
                .put("textDocument", value.textDocument, LspTextDocumentIdentifier.CODEC)
                .put("position", value.position, LspPosition.CODEC)
                .put("newName", value.newName)
                .build();
    }

    /**
     * Decodes the request parameters.
     *
     * @param json candidate JSON value
     * @return decoded rename parameters
     */
    @NotNull
    private static LspRenameParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspRenameParams(
                JsonFields.require(object, "textDocument", LspTextDocumentIdentifier.CODEC),
                JsonFields.require(object, "position", LspPosition.CODEC),
                JsonFields.require(object, "newName", JsonCodecs.STRING));
    }
}
