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
package de.splatgames.aether.nodes.lsp.protocol;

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
 * Identifies a range in a document using the LSP {@code Location} structure.
 *
 * <p>The wire shape is {@code {"uri":"file:///a","range":{...}}}. URI text stays verbatim and unknown members are
 * ignored. Values are immutable and thread-safe; codec work is linear in the URI and fixed range shape.
 *
 * @param uri exact document URI text
 * @param range range within the document
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LspRange
 */
public record LspLocation(@NotNull String uri, @NotNull LspRange range) {

    /**
     * Codec for required {@code uri} and {@code range} members.
     */
    @NotNull
    public static final JsonCodec<LspLocation> CODEC =
            Wire.codec("LspLocation", LspLocation::encode, LspLocation::decode);

    /**
     * Rejects missing location components.
     *
     * @throws NullPointerException if {@code uri} or {@code range} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspLocation {
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(range, "range");
    }

    /**
     * Encodes members in protocol order.
     *
     * @param value location value
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspLocation value) {
        return JsonObject.builder().put("uri", value.uri).put("range", value.range, LspRange.CODEC).build();
    }

    /**
     * Decodes required location members.
     *
     * @param json candidate JSON value
     * @return decoded location
     */
    @NotNull
    private static LspLocation decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspLocation(
                JsonFields.require(object, "uri", JsonCodecs.STRING),
                JsonFields.require(object, "range", LspRange.CODEC));
    }

    /**
     * Renders the URI through its bounded JSON spelling.
     *
     * @return bounded location summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspLocation[uri=" + Texts.text(this.uri) + ", range=" + this.range + ']';
    }
}
