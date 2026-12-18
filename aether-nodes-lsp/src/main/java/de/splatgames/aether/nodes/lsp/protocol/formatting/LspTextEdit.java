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
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Replaces one document range with new text using the LSP {@code TextEdit} shape.
 *
 * <p>No range-order check is imposed. Unknown members are ignored. Values are immutable and thread-safe; codec work is
 * linear in replacement text length and descriptions are bounded.
 *
 * @param range range to replace
 * @param newText replacement text
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspTextEdit(@NotNull LspRange range, @NotNull String newText) {

    /**
     * Codec for required range and replacement text.
     */
    @NotNull
    public static final JsonCodec<LspTextEdit> CODEC =
            Wire.codec("LspTextEdit", LspTextEdit::encode, LspTextEdit::decode);

    /**
     * Rejects missing range or replacement text.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspTextEdit {
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(newText, "newText");
    }

    /**
     * Encodes range and replacement text in protocol order.
     *
     * @param value text edit
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspTextEdit value) {
        return JsonObject.builder().put("range", value.range, LspRange.CODEC).put("newText", value.newText).build();
    }

    /**
     * Decodes required range and replacement text.
     *
     * @param json candidate JSON value
     * @return decoded text edit
     */
    @NotNull
    private static LspTextEdit decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspTextEdit(
                JsonFields.require(object, "range", LspRange.CODEC),
                JsonFields.require(object, "newText", JsonCodecs.STRING));
    }

    /**
     * Renders replacement text through bounded escaped JSON text.
     *
     * @return bounded edit summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspTextEdit[range=" + this.range + ", newText=" + Texts.text(this.newText) + ']';
    }
}
