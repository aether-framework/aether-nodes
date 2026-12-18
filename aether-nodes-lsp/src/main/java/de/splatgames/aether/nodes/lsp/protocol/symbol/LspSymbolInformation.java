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
package de.splatgames.aether.nodes.lsp.protocol.symbol;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Represents the flat LSP {@code SymbolInformation} form of a document symbol.
 *
 * <p>Servers return this form to clients that do not support hierarchical document symbols. The location names the full
 * symbol range, and {@code containerName} names the immediate parent when one exists. The deprecated boolean is the
 * protocol's older spelling of symbol tag {@code 1}; both forms are valid and may be set at the same time. Empty tags,
 * a false deprecated flag and an absent container name are omitted on the wire. Unknown members are ignored.
 *
 * <p>Values are immutable and thread-safe. Construction copies the ordered tag list. String rendering bounds
 * peer-controlled text and list contents.
 *
 * @param name symbol display name
 * @param kind closed LSP symbol kind in {@code 1..26}
 * @param tags immutable closed symbol tags
 * @param deprecated whether the older deprecation flag is set
 * @param location full symbol location
 * @param containerName optional immediate parent name
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LspDocumentSymbol
 */
public record LspSymbolInformation(@NotNull String name,
        @Range(from = 1, to = 26) int kind,
        @NotNull @Unmodifiable List<Integer> tags,
        boolean deprecated,
        @NotNull LspLocation location,
        @Nullable String containerName) {

    /**
     * Codec for flat symbol information in protocol member order.
     */
    @NotNull
    public static final JsonCodec<LspSymbolInformation> CODEC =
            Wire.codec("LspSymbolInformation", LspSymbolInformation::encode, LspSymbolInformation::decode);

    /**
     * Codec for one closed symbol tag; {@link LspDocumentSymbol} maintains the equivalent hierarchical-form codec.
     */
    @NotNull
    private static final JsonCodec<Integer> TAG =
            Wire.codec("SymbolTag", JsonCodecs.INT::encode, value -> Wire.intIn(value, 1, 1, "SymbolTag"));

    /**
     * Codec for an optional ordered symbol-tag list.
     */
    @NotNull
    private static final JsonCodec<List<Integer>> TAGS = JsonCodecs.listOf(TAG);

    /**
     * Copies and validates the required flat-symbol state.
     *
     * @throws NullPointerException if {@code name}, {@code tags}, a tag or {@code location} is {@code null}
     * @throws IllegalArgumentException if {@code kind} or a tag is outside its closed range
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspSymbolInformation {
        Objects.requireNonNull(name, "name");
        if (kind < 1 || kind > 26) {
            throw new IllegalArgumentException("kind must be in [1, 26]: " + kind);
        }
        tags = copyTags(tags);
        Objects.requireNonNull(location, "location");
    }

    /**
     * Encodes members in protocol order while omitting defaulted members.
     *
     * @param value flat symbol information
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspSymbolInformation value) {
        final JsonObject.Builder builder = JsonObject.builder()
                .put("name", value.name)
                .put("kind", value.kind);
        if (!value.tags.isEmpty()) {
            builder.put("tags", value.tags, TAGS);
        }
        builder.putIfNotNull("containerName", value.containerName, JsonCodecs.STRING);
        if (value.deprecated) {
            builder.put("deprecated", true);
        }
        return builder.put("location", value.location, LspLocation.CODEC).build();
    }

    /**
     * Decodes required and optional flat-symbol members.
     *
     * @param json candidate JSON value
     * @return decoded flat symbol information
     */
    @NotNull
    private static LspSymbolInformation decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspSymbolInformation(
                JsonFields.require(object, "name", JsonCodecs.STRING),
                Wire.requireIntIn(object, "kind", 1, 26, "SymbolKind"),
                JsonFields.findOr(object, "tags", TAGS, List.of()),
                JsonFields.findOr(object, "deprecated", JsonCodecs.BOOLEAN, false),
                JsonFields.require(object, "location", LspLocation.CODEC),
                JsonFields.find(object, "containerName", JsonCodecs.STRING));
    }

    /**
     * Copies and validates closed symbol tags; {@link LspDocumentSymbol} performs the same validation for its builder.
     *
     * @param tags candidate tags
     * @return immutable validated copy
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if a tag is not {@code 1}
     */
    @NotNull
    private static List<Integer> copyTags(@NotNull final List<Integer> tags) {
        final List<Integer> copy = List.copyOf(Objects.requireNonNull(tags, "tags"));
        for (final int tag : copy) {
            if (tag != 1) {
                throw new IllegalArgumentException("tag must be in [1, 1]: " + tag);
            }
        }
        return copy;
    }

    /**
     * Renders bounded peer-controlled text and tag contents.
     *
     * @return bounded flat-symbol summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspSymbolInformation[name=" + Texts.text(this.name)
                + ", kind=" + this.kind
                + ", tags=" + Texts.list(this.tags)
                + ", deprecated=" + this.deprecated
                + ", location=" + this.location
                + ", containerName=" + Texts.text(this.containerName) + ']';
    }
}
