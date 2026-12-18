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
package de.splatgames.aether.nodes.lsp.protocol.formatting;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Carries standard and extension LSP {@code FormattingOptions} members.
 *
 * <p>The five known members are typed. Every other member is retained verbatim and in wire order in
 * {@code properties} because the protocol structure has an index signature that the meta model omits. Decode accepts
 * any JSON extension value for interoperability, even though the specification narrows values to boolean, integer, or
 * string. Encode writes known members first, then extensions in retained order. Values are immutable and thread-safe;
 * codec work is linear in extension count.
 *
 * @param tabSize non-negative preferred tab width
 * @param insertSpaces whether spaces replace tabs
 * @param trimTrailingWhitespace optional trailing-whitespace policy
 * @param insertFinalNewline optional final-newline policy
 * @param trimFinalNewlines optional final-newline trimming policy
 * @param properties immutable unknown members in wire order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspFormattingOptions(@Range(from = 0, to = Integer.MAX_VALUE) int tabSize,
        boolean insertSpaces,
        @Nullable Boolean trimTrailingWhitespace,
        @Nullable Boolean insertFinalNewline,
        @Nullable Boolean trimFinalNewlines,
        @NotNull JsonObject properties) {

    /**
     * Known member names excluded from extension properties.
     */
    @NotNull
    private static final Set<String> KNOWN = Set.of(
            "tabSize", "insertSpaces", "trimTrailingWhitespace", "insertFinalNewline", "trimFinalNewlines");

    /**
     * Codec for known options plus insertion-ordered extension members.
     */
    @NotNull
    public static final JsonCodec<LspFormattingOptions> CODEC =
            Wire.codec("LspFormattingOptions", LspFormattingOptions::encode, LspFormattingOptions::decode);

    /**
     * Validates tab size and prevents duplicate ownership of known members.
     *
     * @throws NullPointerException if {@code properties} is {@code null}
     * @throws IllegalArgumentException if {@code tabSize} is negative or properties contains a known member
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspFormattingOptions {
        if (tabSize < 0) {
            throw new IllegalArgumentException("tabSize must be non-negative: " + tabSize);
        }
        Objects.requireNonNull(properties, "properties");
        for (final String name : properties.members().keySet()) {
            if (KNOWN.contains(name)) {
                throw new IllegalArgumentException("properties must not contain the known option " + name);
            }
        }
    }

    /**
     * Encodes known members before all retained extension members.
     *
     * @param value formatting options
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspFormattingOptions value) {
        final JsonObject.Builder builder = JsonObject.builder()
                .put("tabSize", value.tabSize)
                .put("insertSpaces", value.insertSpaces)
                .putIfNotNull("trimTrailingWhitespace", value.trimTrailingWhitespace, JsonCodecs.BOOLEAN)
                .putIfNotNull("insertFinalNewline", value.insertFinalNewline, JsonCodecs.BOOLEAN)
                .putIfNotNull("trimFinalNewlines", value.trimFinalNewlines, JsonCodecs.BOOLEAN);
        for (final Map.Entry<String, JsonValue> member : value.properties.members().entrySet()) {
            builder.put(member.getKey(), member.getValue());
        }
        return builder.build();
    }

    /**
     * Decodes known members and copies every unknown member in encounter order.
     *
     * @param json candidate JSON value
     * @return decoded formatting options
     */
    @NotNull
    private static LspFormattingOptions decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        final JsonObject.Builder properties = JsonObject.builder();
        for (final Map.Entry<String, JsonValue> member : object.members().entrySet()) {
            if (!KNOWN.contains(member.getKey())) {
                properties.put(member.getKey(), member.getValue());
            }
        }
        return new LspFormattingOptions(
                JsonFields.require(object, "tabSize", JsonCodecs.UINT),
                JsonFields.require(object, "insertSpaces", JsonCodecs.BOOLEAN),
                JsonFields.find(object, "trimTrailingWhitespace", JsonCodecs.BOOLEAN),
                JsonFields.find(object, "insertFinalNewline", JsonCodecs.BOOLEAN),
                JsonFields.find(object, "trimFinalNewlines", JsonCodecs.BOOLEAN),
                properties.build());
    }
}
