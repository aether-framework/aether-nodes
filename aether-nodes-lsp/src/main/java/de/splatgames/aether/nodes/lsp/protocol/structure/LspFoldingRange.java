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
package de.splatgames.aether.nodes.lsp.protocol.structure;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Represents an LSP {@code FoldingRange} with optional character precision and custom kind.
 *
 * <p>Lines and characters are non-negative. Start/end ordering is deliberately not constrained. Kind is a custom-value
 * enumeration: the standard constants are provided while any string is retained. {@code collapsedText} is available
 * in the 3.17 baseline. Unknown members are ignored. Values are immutable and thread-safe.
 *
 * @param startLine non-negative first line
 * @param startCharacter optional non-negative first character
 * @param endLine non-negative last line
 * @param endCharacter optional non-negative last character
 * @param kind optional standard or custom folding kind
 * @param collapsedText optional text shown while folded
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspFoldingRange(@Range(from = 0, to = Integer.MAX_VALUE) int startLine,
        @Nullable Integer startCharacter,
        @Range(from = 0, to = Integer.MAX_VALUE) int endLine,
        @Nullable Integer endCharacter,
        @Nullable String kind,
        @Nullable String collapsedText) {

    /**
     * Standard comment folding-kind spelling.
     */
    public static final String COMMENT = "comment";

    /**
     * Standard imports folding-kind spelling.
     */
    public static final String IMPORTS = "imports";

    /**
     * Standard region folding-kind spelling.
     */
    public static final String REGION = "region";

    /**
     * Codec for line bounds, optional character bounds, kind, and collapsed text.
     */
    @NotNull
    public static final JsonCodec<LspFoldingRange> CODEC =
            Wire.codec("LspFoldingRange", LspFoldingRange::encode, LspFoldingRange::decode);

    /**
     * Validates every non-negative line and optional character without imposing endpoint order.
     *
     * @throws IllegalArgumentException if a line or present character is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspFoldingRange {
        requireNonNegative(startLine, "startLine");
        requireNonNegative(startCharacter, "startCharacter");
        requireNonNegative(endLine, "endLine");
        requireNonNegative(endCharacter, "endCharacter");
    }

    /**
     * Encodes required lines and each present optional member in protocol order.
     *
     * @param value folding range
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspFoldingRange value) {
        return JsonObject.builder()
                .put("startLine", value.startLine)
                .putIfNotNull("startCharacter", value.startCharacter, JsonCodecs.INT)
                .put("endLine", value.endLine)
                .putIfNotNull("endCharacter", value.endCharacter, JsonCodecs.INT)
                .putIfNotNull("kind", value.kind, JsonCodecs.STRING)
                .putIfNotNull("collapsedText", value.collapsedText, JsonCodecs.STRING)
                .build();
    }

    /**
     * Decodes and validates required lines and optional members.
     *
     * @param json candidate JSON value
     * @return decoded folding range
     */
    @NotNull
    private static LspFoldingRange decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspFoldingRange(
                JsonFields.require(object, "startLine", JsonCodecs.UINT),
                JsonFields.find(object, "startCharacter", JsonCodecs.UINT),
                JsonFields.require(object, "endLine", JsonCodecs.UINT),
                JsonFields.find(object, "endCharacter", JsonCodecs.UINT),
                JsonFields.find(object, "kind", JsonCodecs.STRING),
                JsonFields.find(object, "collapsedText", JsonCodecs.STRING));
    }

    /**
     * Validates one primitive non-negative value.
     *
     * @param value value
     * @param name component name
     * @throws IllegalArgumentException if {@code value} is negative
     */
    private static void requireNonNegative(final int value, @NotNull final String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must be non-negative: " + value);
        }
    }

    /**
     * Validates one optional non-negative value.
     *
     * @param value optional value
     * @param name component name
     * @throws IllegalArgumentException if {@code value} is present and negative
     */
    private static void requireNonNegative(@Nullable final Integer value, @NotNull final String name) {
        if (value != null && value < 0) {
            throw new IllegalArgumentException(name + " must be non-negative: " + value);
        }
    }
}
