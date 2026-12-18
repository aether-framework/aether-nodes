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
package de.splatgames.aether.nodes.lsp.protocol.semantic;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Declares the ordered token-type and token-modifier tables of an LSP semantic-token provider.
 *
 * <p>Both arrays are required, may be empty, preserve duplicates and order, and are copied. Unknown members are
 * ignored.
 * Values are immutable and thread-safe; codec work is linear in both table sizes and string lengths.
 *
 * @param tokenTypes ordered token-type spellings
 * @param tokenModifiers ordered token-modifier spellings
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspSemanticTokensLegend(@NotNull @Unmodifiable List<String> tokenTypes,
        @NotNull @Unmodifiable List<String> tokenModifiers) {

    /**
     * Shared codec for ordered string lists.
     */
    @NotNull
    private static final JsonCodec<List<String>> STRINGS = JsonCodecs.listOf(JsonCodecs.STRING);

    /**
     * Codec for both required legend arrays.
     */
    @NotNull
    public static final JsonCodec<LspSemanticTokensLegend> CODEC = Wire.codec(
            "LspSemanticTokensLegend", LspSemanticTokensLegend::encode, LspSemanticTokensLegend::decode);

    /**
     * Copies both tables and rejects null lists or elements.
     *
     * @throws NullPointerException if a list or element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspSemanticTokensLegend {
        tokenTypes = List.copyOf(Objects.requireNonNull(tokenTypes, "tokenTypes"));
        tokenModifiers = List.copyOf(Objects.requireNonNull(tokenModifiers, "tokenModifiers"));
    }

    /**
     * Encodes both ordered tables.
     *
     * @param value legend
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspSemanticTokensLegend value) {
        return JsonObject.builder()
                .put("tokenTypes", value.tokenTypes, STRINGS)
                .put("tokenModifiers", value.tokenModifiers, STRINGS)
                .build();
    }

    /**
     * Decodes both required ordered tables.
     *
     * @param json candidate JSON value
     * @return decoded legend
     */
    @NotNull
    private static LspSemanticTokensLegend decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspSemanticTokensLegend(
                JsonFields.require(object, "tokenTypes", STRINGS),
                JsonFields.require(object, "tokenModifiers", STRINGS));
    }
}
