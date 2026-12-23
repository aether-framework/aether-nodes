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

package de.splatgames.aether.nodes.lsp.protocol.hint;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspMarkupContent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents an LSP {@code InlayHint} whose label is one text.
 *
 * <p>A label of several parts fails decoding, and the edits that some editors apply on a double click are not
 * represented. A plain-text tooltip is written as a JSON string and a Markdown tooltip as markup content; both forms
 * are read. Absent members and false flags are omitted on the wire, and unknown members are ignored. Values are
 * immutable and thread-safe.
 *
 * @param position position in front of which the text stands
 * @param label text of the hint
 * @param kind optional closed kind, {@value #TYPE} or {@value #PARAMETER}
 * @param tooltip optional text for the user who points at the hint
 * @param paddingLeft whether the client leaves a gap before the hint
 * @param paddingRight whether the client leaves a gap after the hint
 * @param data optional value that the client sends back when it resolves the hint
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record LspInlayHint(@NotNull LspPosition position, @NotNull String label, @Nullable Integer kind,
                           @Nullable LspMarkupContent tooltip, boolean paddingLeft, boolean paddingRight,
                           @Nullable JsonValue data) {

    /**
     * Kind of a hint that shows a type.
     */
    public static final int TYPE = 1;

    /**
     * Kind of a hint that shows the name of a parameter.
     */
    public static final int PARAMETER = 2;

    /**
     * Codec for the two wire forms of a tooltip.
     */
    @NotNull
    private static final JsonCodec<LspMarkupContent> TOOLTIP = Wire.codec("InlayHintTooltip",
            LspInlayHint::encodeTooltip, LspInlayHint::decodeTooltip);

    /**
     * Codec in protocol member order.
     */
    @NotNull
    public static final JsonCodec<LspInlayHint> CODEC =
            Wire.codec("LspInlayHint", LspInlayHint::encode, LspInlayHint::decode);

    /**
     * Rejects missing required components and an unknown kind.
     *
     * @throws NullPointerException if {@code position} or {@code label} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is present and neither {@value #TYPE} nor {@value #PARAMETER}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspInlayHint {
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(label, "label");
        if (kind != null && kind != TYPE && kind != PARAMETER) {
            throw new IllegalArgumentException("kind must be in [" + TYPE + ", " + PARAMETER + "]: " + kind);
        }
    }

    /**
     * Encodes the required members and each present optional one.
     *
     * @param value inlay hint
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspInlayHint value) {
        final JsonObject.Builder result = JsonObject.builder()
                .put("position", value.position, LspPosition.CODEC)
                .put("label", value.label)
                .putIfNotNull("kind", value.kind, JsonCodecs.INT)
                .putIfNotNull("tooltip", value.tooltip, TOOLTIP);
        if (value.paddingLeft) {
            result.put("paddingLeft", true);
        }
        if (value.paddingRight) {
            result.put("paddingRight", true);
        }
        return result.putIfNotNull("data", value.data, JsonCodecs.RAW).build();
    }

    /**
     * Decodes the represented members.
     *
     * @param json candidate JSON value
     * @return decoded inlay hint
     */
    @NotNull
    private static LspInlayHint decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspInlayHint(
                JsonFields.require(object, "position", LspPosition.CODEC),
                JsonFields.require(object, "label", JsonCodecs.STRING),
                Wire.findIntIn(object, "kind", TYPE, PARAMETER, "InlayHintKind"),
                JsonFields.find(object, "tooltip", TOOLTIP),
                JsonFields.findOr(object, "paddingLeft", JsonCodecs.BOOLEAN, false),
                JsonFields.findOr(object, "paddingRight", JsonCodecs.BOOLEAN, false),
                JsonFields.find(object, "data", JsonCodecs.RAW));
    }

    /**
     * Encodes a tooltip in the shortest form that keeps its meaning.
     *
     * <p>A resolved hint gets its tooltip in the same form as a complete one.
     *
     * @param tooltip tooltip of a hint
     * @return a JSON string for plain text, otherwise a markup object
     * @throws NullPointerException if {@code tooltip} is {@code null}
     */
    @NotNull
    public static JsonValue encodeTooltip(@NotNull final LspMarkupContent tooltip) {
        Objects.requireNonNull(tooltip, "tooltip");
        return LspMarkupContent.PLAINTEXT.equals(tooltip.kind())
                ? new JsonString(tooltip.value()) : LspMarkupContent.CODEC.encode(tooltip);
    }

    /**
     * Decodes either form of a tooltip.
     *
     * @param json candidate JSON value
     * @return decoded tooltip
     */
    @NotNull
    private static LspMarkupContent decodeTooltip(@NotNull final JsonValue json) {
        return json instanceof JsonString text
                ? LspMarkupContent.plainText(text.value()) : LspMarkupContent.CODEC.decode(json);
    }

    /**
     * Names place and kind only, because label, tooltip and data can repeat text of the document.
     *
     * @return short summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspInlayHint[position=" + this.position + ", kind=" + this.kind + ']';
    }
}
