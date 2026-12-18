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
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Carries document positions for an LSP {@code SelectionRangeParams} request.
 *
 * <p>The required ordered position list is copied and may be empty. Work-done and partial-result tokens are
 * deliberately omitted. Unknown members are ignored. Values are immutable and thread-safe; the description shows at
 * most three positions.
 *
 * @param textDocument target document identifier
 * @param positions copied ordered positions
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspSelectionRangeParams(@NotNull LspTextDocumentIdentifier textDocument,
        @NotNull @Unmodifiable List<LspPosition> positions) {

    /**
     * Codec for the ordered position list.
     */
    @NotNull
    private static final JsonCodec<List<LspPosition>> POSITIONS = JsonCodecs.listOf(LspPosition.CODEC);

    /**
     * Codec for the target document and required positions.
     */
    @NotNull
    public static final JsonCodec<LspSelectionRangeParams> CODEC =
            Wire.codec("LspSelectionRangeParams", LspSelectionRangeParams::encode, LspSelectionRangeParams::decode);

    /**
     * Rejects a missing document and copies positions while rejecting null elements.
     *
     * @throws NullPointerException if a required component or position is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspSelectionRangeParams {
        Objects.requireNonNull(textDocument, "textDocument");
        positions = List.copyOf(Objects.requireNonNull(positions, "positions"));
    }

    /**
     * Encodes the target document and required ordered positions.
     *
     * @param value parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspSelectionRangeParams value) {
        return JsonObject.builder()
                .put("textDocument", value.textDocument, LspTextDocumentIdentifier.CODEC)
                .put("positions", value.positions, POSITIONS)
                .build();
    }

    /**
     * Decodes the required document and position list.
     *
     * @param json candidate JSON value
     * @return decoded parameters
     */
    @NotNull
    private static LspSelectionRangeParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspSelectionRangeParams(
                JsonFields.require(object, "textDocument", LspTextDocumentIdentifier.CODEC),
                JsonFields.require(object, "positions", POSITIONS));
    }

    /**
     * Renders the document and at most three positions.
     *
     * @return bounded parameter summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspSelectionRangeParams[textDocument=" + this.textDocument
                + ", positions=" + Texts.list(this.positions) + ']';
    }
}
