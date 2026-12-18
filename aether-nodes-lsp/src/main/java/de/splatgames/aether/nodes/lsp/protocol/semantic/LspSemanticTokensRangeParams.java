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
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries document and range for an LSP range semantic-tokens request.
 *
 * <p>Work-done and partial-result tokens are deliberately omitted; unknown members are ignored. No range-order check is
 * imposed. Values are immutable and thread-safe.
 *
 * @param textDocument target document identifier
 * @param range requested document range
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspSemanticTokensRangeParams(@NotNull LspTextDocumentIdentifier textDocument,
        @NotNull LspRange range) {

    /**
     * Codec for required document and range members.
     */
    @NotNull
    public static final JsonCodec<LspSemanticTokensRangeParams> CODEC = Wire.codec(
            "LspSemanticTokensRangeParams", LspSemanticTokensRangeParams::encode,
            LspSemanticTokensRangeParams::decode);

    /**
     * Rejects missing document or range components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspSemanticTokensRangeParams {
        Objects.requireNonNull(textDocument, "textDocument");
        Objects.requireNonNull(range, "range");
    }

    /**
     * Encodes document and range in protocol order.
     *
     * @param value parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspSemanticTokensRangeParams value) {
        return JsonObject.builder()
                .put("textDocument", value.textDocument, LspTextDocumentIdentifier.CODEC)
                .put("range", value.range, LspRange.CODEC)
                .build();
    }

    /**
     * Decodes required document and range.
     *
     * @param json candidate JSON value
     * @return decoded parameters
     */
    @NotNull
    private static LspSemanticTokensRangeParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspSemanticTokensRangeParams(
                JsonFields.require(object, "textDocument", LspTextDocumentIdentifier.CODEC),
                JsonFields.require(object, "range", LspRange.CODEC));
    }
}
