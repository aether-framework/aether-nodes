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

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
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
 * Identifies a text document and the version an edit was made for, or a document the client has not opened.
 *
 * <p>The wire shape is {@code {"uri":"file:///a","version":7}} for an open document and
 * {@code {"uri":"file:///a","version":null}} for one that only exists on disk or whose version at the client is
 * unknown. A client applies an edit with a version only to exactly this version of the document. The member is always
 * written, because the protocol requires it. Unknown members are ignored. Values are immutable and thread-safe.
 *
 * @param uri exact document URI text
 * @param version client-assigned signed document version, or {@code null} for a document that is not open or
 *                whose version at the client is unknown
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record LspOptionalVersionedTextDocumentIdentifier(@NotNull String uri, @Nullable Integer version) {

    /**
     * Codec for the required {@code uri} and the required, nullable {@code version} member.
     */
    @NotNull
    public static final JsonCodec<LspOptionalVersionedTextDocumentIdentifier> CODEC = Wire.codec(
            "LspOptionalVersionedTextDocumentIdentifier",
            LspOptionalVersionedTextDocumentIdentifier::encode,
            LspOptionalVersionedTextDocumentIdentifier::decode);

    /**
     * Rejects a missing URI and accepts every signed version.
     *
     * @throws NullPointerException if {@code uri} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspOptionalVersionedTextDocumentIdentifier {
        Objects.requireNonNull(uri, "uri");
    }

    /**
     * Encodes both members in protocol order, an unknown version as JSON null.
     *
     * @param value identifier value
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspOptionalVersionedTextDocumentIdentifier value) {
        return JsonObject.builder()
                .put("uri", value.uri)
                .put("version", value.version == null ? JsonNull.INSTANCE : JsonNumber.of(value.version))
                .build();
    }

    /**
     * Decodes the required members.
     *
     * @param json candidate JSON value
     * @return decoded identifier
     */
    @NotNull
    private static LspOptionalVersionedTextDocumentIdentifier decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        object.require("version");
        return new LspOptionalVersionedTextDocumentIdentifier(
                JsonFields.require(object, "uri", JsonCodecs.STRING),
                JsonFields.find(object, "version", JsonCodecs.INT));
    }

    /**
     * Renders the verbatim URI through its bounded JSON spelling.
     *
     * @return bounded identifier summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspOptionalVersionedTextDocumentIdentifier[uri=" + Texts.text(this.uri)
                + ", version=" + this.version + ']';
    }
}
