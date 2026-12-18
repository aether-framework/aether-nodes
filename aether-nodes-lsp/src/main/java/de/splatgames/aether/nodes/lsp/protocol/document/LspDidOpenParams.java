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
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries the complete text-document item of an LSP {@code textDocument/didOpen} notification.
 *
 * <p>The wire object has one required {@code textDocument} member. Unknown members are ignored. Values are
 * immutable and thread-safe; codec work is linear in the nested document text.
 *
 * @param textDocument newly opened document item
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspDidOpenParams(@NotNull LspTextDocumentItem textDocument) {

    /**
     * Codec for the required document item.
     */
    @NotNull
    public static final JsonCodec<LspDidOpenParams> CODEC =
            Wire.codec("LspDidOpenParams", LspDidOpenParams::encode, LspDidOpenParams::decode);

    /**
     * Rejects a missing document item.
     *
     * @throws NullPointerException if {@code textDocument} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspDidOpenParams {
        Objects.requireNonNull(textDocument, "textDocument");
    }

    /**
     * Encodes the nested document item.
     *
     * @param value notification parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspDidOpenParams value) {
        return JsonObject.builder().put("textDocument", value.textDocument, LspTextDocumentItem.CODEC).build();
    }

    /**
     * Decodes the required nested document item.
     *
     * @param json candidate JSON value
     * @return decoded notification parameters
     */
    @NotNull
    private static LspDidOpenParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspDidOpenParams(JsonFields.require(object, "textDocument", LspTextDocumentItem.CODEC));
    }
}
