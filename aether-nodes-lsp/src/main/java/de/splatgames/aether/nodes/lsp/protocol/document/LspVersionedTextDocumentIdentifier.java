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
 * Identifies a text document and its monotonically client-assigned LSP version.
 *
 * <p>The wire shape is {@code {"uri":"file:///a","version":7}}. The protocol version is a signed integer; negative
 * values remain representable. URI text is retained verbatim and unknown members are ignored. Values are immutable and
 * thread-safe.
 *
 * @param uri exact document URI text
 * @param version client-assigned signed document version
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspVersionedTextDocumentIdentifier(@NotNull String uri, int version) {

    /**
     * Codec for required {@code uri} and signed {@code version} members.
     */
    @NotNull
    public static final JsonCodec<LspVersionedTextDocumentIdentifier> CODEC = Wire.codec(
            "LspVersionedTextDocumentIdentifier",
            LspVersionedTextDocumentIdentifier::encode,
            LspVersionedTextDocumentIdentifier::decode);

    /**
     * Rejects a missing URI and accepts every signed version.
     *
     * @throws NullPointerException if {@code uri} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspVersionedTextDocumentIdentifier {
        Objects.requireNonNull(uri, "uri");
    }

    /**
     * Encodes identifier members in protocol order.
     *
     * @param value identifier value
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspVersionedTextDocumentIdentifier value) {
        return JsonObject.builder().put("uri", value.uri).put("version", value.version).build();
    }

    /**
     * Decodes required identifier members.
     *
     * @param json candidate JSON value
     * @return decoded identifier
     */
    @NotNull
    private static LspVersionedTextDocumentIdentifier decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspVersionedTextDocumentIdentifier(
                JsonFields.require(object, "uri", JsonCodecs.STRING),
                JsonFields.require(object, "version", JsonCodecs.INT));
    }

    /**
     * Renders the verbatim URI through its bounded JSON spelling.
     *
     * @return bounded versioned identifier summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspVersionedTextDocumentIdentifier[uri=" + Texts.text(this.uri)
                + ", version=" + this.version + ']';
    }
}
