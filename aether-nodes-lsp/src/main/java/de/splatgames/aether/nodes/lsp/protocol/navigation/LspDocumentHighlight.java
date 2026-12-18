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


package de.splatgames.aether.nodes.lsp.protocol.navigation;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents an LSP {@code DocumentHighlight}: one occurrence of the symbol under the caret.
 *
 * <p>The wire shape is {@code {"range":{...},"kind":2}}. The kind is the closed {@code DocumentHighlightKind}
 * enumeration {@link #TEXT}, {@link #READ} or {@link #WRITE}; it is optional on the wire, an absent kind means
 * {@link #TEXT}, and Java null omits it. Unknown members are ignored. Values are immutable and thread-safe.
 *
 * @param range range of the occurrence in the requested document
 * @param kind optional highlight kind in {@code 1..3}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LspRange
 */
public record LspDocumentHighlight(@NotNull LspRange range, @Nullable Integer kind) {

    /**
     * Protocol kind of a textual occurrence.
     */
    public static final int TEXT = 1;

    /**
     * Protocol kind of a read access.
     */
    public static final int READ = 2;

    /**
     * Protocol kind of a write access.
     */
    public static final int WRITE = 3;

    /**
     * Codec for the required range and the optional closed kind.
     */
    @NotNull
    public static final JsonCodec<LspDocumentHighlight> CODEC =
            Wire.codec("LspDocumentHighlight", LspDocumentHighlight::encode, LspDocumentHighlight::decode);

    /**
     * Rejects a missing range and a kind outside the closed enumeration.
     *
     * @throws NullPointerException if {@code range} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is present and outside {@code 1..3}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspDocumentHighlight {
        Objects.requireNonNull(range, "range");
        if (kind != null && (kind < TEXT || kind > WRITE)) {
            throw new IllegalArgumentException("kind must be in [1, 3]: " + kind);
        }
    }

    /**
     * Encodes the range and a present kind in protocol order.
     *
     * @param value document highlight
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspDocumentHighlight value) {
        return JsonObject.builder()
                .put("range", value.range, LspRange.CODEC)
                .putIfNotNull("kind", value.kind, JsonCodecs.INT)
                .build();
    }

    /**
     * Decodes the required range and the optional closed kind.
     *
     * @param json candidate JSON value
     * @return decoded document highlight
     */
    @NotNull
    private static LspDocumentHighlight decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspDocumentHighlight(
                JsonFields.require(object, "range", LspRange.CODEC),
                Wire.findIntIn(object, "kind", TEXT, WRITE, "DocumentHighlightKind"));
    }
}
