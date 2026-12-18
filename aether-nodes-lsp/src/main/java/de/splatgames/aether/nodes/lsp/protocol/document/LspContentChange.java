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
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes one incremental or whole-document LSP content change.
 *
 * <p>A Java-null {@code range} means whole-document replacement and is omitted on encode. A present range means that
 * only the half-open range is replaced. The deprecated wire member {@code rangeLength} is ignored because the range is
 * authoritative. JSON null for {@code range} is treated like absence. Values are immutable and thread-safe; text
 * rendering is bounded and codec work is linear in replacement text length.
 *
 * @param range changed range, or {@code null} for whole-document replacement
 * @param text replacement text
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspContentChange(@Nullable LspRange range, @NotNull String text) {

    /**
     * Codec for optional {@code range} followed by required {@code text}; deprecated length is never emitted.
     */
    @NotNull
    public static final JsonCodec<LspContentChange> CODEC =
            Wire.codec("LspContentChange", LspContentChange::encode, LspContentChange::decode);

    /**
     * Rejects missing replacement text while allowing a whole-document sentinel range.
     *
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspContentChange {
        Objects.requireNonNull(text, "text");
    }

    /**
     * Omits a Java-null range and always writes replacement text.
     *
     * @param value content change
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspContentChange value) {
        return JsonObject.builder()
                .putIfNotNull("range", value.range, LspRange.CODEC)
                .put("text", value.text)
                .build();
    }

    /**
     * Decodes optional-null range and required text while ignoring deprecated range length.
     *
     * @param json candidate JSON value
     * @return decoded content change
     */
    @NotNull
    private static LspContentChange decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspContentChange(
                JsonFields.find(object, "range", LspRange.CODEC),
                JsonFields.require(object, "text", JsonCodecs.STRING));
    }

    /**
     * Renders replacement text through the bounded JSON string representation.
     *
     * @return bounded change summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspContentChange[range=" + this.range + ", text=" + Texts.text(this.text) + ']';
    }
}
