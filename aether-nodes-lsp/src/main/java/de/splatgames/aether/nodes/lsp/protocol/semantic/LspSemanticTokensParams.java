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
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries a document identifier for an LSP full semantic-tokens request.
 *
 * <p>Work-done and partial-result tokens are deliberately omitted; unknown members are ignored. Values are immutable
 * and thread-safe.
 *
 * @param textDocument target document identifier
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspSemanticTokensParams(@NotNull LspTextDocumentIdentifier textDocument) {

    /**
     * Codec for the required document identifier.
     */
    @NotNull
    public static final JsonCodec<LspSemanticTokensParams> CODEC = Wire.codec(
            "LspSemanticTokensParams", LspSemanticTokensParams::encode, LspSemanticTokensParams::decode);

    /**
     * Rejects a missing document identifier.
     *
     * @throws NullPointerException if {@code textDocument} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspSemanticTokensParams {
        Objects.requireNonNull(textDocument, "textDocument");
    }

    /**
     * Encodes the target document.
     *
     * @param value parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspSemanticTokensParams value) {
        return JsonObject.builder()
                .put("textDocument", value.textDocument, LspTextDocumentIdentifier.CODEC)
                .build();
    }

    /**
     * Decodes the required target document.
     *
     * @param json candidate JSON value
     * @return decoded parameters
     */
    @NotNull
    private static LspSemanticTokensParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspSemanticTokensParams(
                JsonFields.require(object, "textDocument", LspTextDocumentIdentifier.CODEC));
    }
}
