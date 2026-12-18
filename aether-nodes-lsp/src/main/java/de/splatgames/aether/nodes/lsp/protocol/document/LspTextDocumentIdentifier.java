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
 * Carries the URI of an LSP text document.
 *
 * <p>The wire structure is {@code {"uri":"file:///workspace/main.lang"}}. URI text is retained verbatim: no
 * normalization, decoding, or file-system conversion occurs. Unknown members are ignored while decoding.
 *
 * <h2>Thread safety</h2>
 * Values are immutable and thread-safe. Codec work is linear in the URI length.
 *
 * @param uri the exact document URI text
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspTextDocumentIdentifier(@NotNull String uri) {

    /**
     * Codec for the required verbatim {@code uri} member.
     */
    @NotNull
    public static final JsonCodec<LspTextDocumentIdentifier> CODEC = Wire.codec(
            "LspTextDocumentIdentifier", LspTextDocumentIdentifier::encode, LspTextDocumentIdentifier::decode);

    /**
     * Rejects a missing URI while preserving every non-null spelling.
     *
     * @throws NullPointerException if {@code uri} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspTextDocumentIdentifier {
        Objects.requireNonNull(uri, "uri");
    }

    /**
     * Encodes the URI without normalization.
     *
     * @param value the identifier
     * @return the JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspTextDocumentIdentifier value) {
        return JsonObject.builder().put("uri", value.uri).build();
    }

    /**
     * Decodes the required URI string.
     *
     * @param json the candidate JSON value
     * @return the decoded identifier
     */
    @NotNull
    private static LspTextDocumentIdentifier decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspTextDocumentIdentifier(JsonFields.require(object, "uri", JsonCodecs.STRING));
    }

    /**
     * Renders the verbatim URI through its bounded JSON spelling.
     *
     * @return bounded identifier summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspTextDocumentIdentifier[uri=" + Texts.text(this.uri) + ']';
    }
}
