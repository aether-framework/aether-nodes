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

import java.util.Objects;

/**
 * Carries the complete content of a newly opened LSP text document.
 *
 * <p>The {@code TextDocumentItem} wire object requires {@code uri}, {@code languageId}, signed {@code version}, and
 * {@code text}. Language identifiers are accepted as arbitrary strings, including custom 3.18 values. Unknown members
 * are ignored. Values are immutable and thread-safe; codec work is linear in URI, identifier, and document text length.
 *
 * @param uri exact document URI text
 * @param languageId client-reported language identifier
 * @param version client-assigned signed document version
 * @param text complete document text
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspTextDocumentItem(@NotNull String uri,
        @NotNull String languageId,
        int version,
        @NotNull String text) {

    /**
     * Codec for all required {@code TextDocumentItem} members in protocol order.
     */
    @NotNull
    public static final JsonCodec<LspTextDocumentItem> CODEC =
            Wire.codec("LspTextDocumentItem", LspTextDocumentItem::encode, LspTextDocumentItem::decode);

    /**
     * Rejects missing text components while accepting every signed version.
     *
     * @throws NullPointerException if {@code uri}, {@code languageId}, or {@code text} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspTextDocumentItem {
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(languageId, "languageId");
        Objects.requireNonNull(text, "text");
    }

    /**
     * Encodes every required item member in protocol order.
     *
     * @param value document item
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspTextDocumentItem value) {
        return JsonObject.builder()
                .put("uri", value.uri)
                .put("languageId", value.languageId)
                .put("version", value.version)
                .put("text", value.text)
                .build();
    }

    /**
     * Decodes every required item member.
     *
     * @param json candidate JSON value
     * @return decoded document item
     */
    @NotNull
    private static LspTextDocumentItem decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspTextDocumentItem(
                JsonFields.require(object, "uri", JsonCodecs.STRING),
                JsonFields.require(object, "languageId", JsonCodecs.STRING),
                JsonFields.require(object, "version", JsonCodecs.INT),
                JsonFields.require(object, "text", JsonCodecs.STRING));
    }

    /**
     * Renders peer-controlled strings with bounded escaped descriptions.
     *
     * @return bounded item summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspTextDocumentItem[uri=" + Texts.text(this.uri)
                + ", languageId=" + Texts.text(this.languageId)
                + ", version=" + this.version
                + ", text=" + Texts.text(this.text) + ']';
    }
}
