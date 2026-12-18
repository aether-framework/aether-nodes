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
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries the document identifier for an LSP {@code DocumentSymbolParams} request.
 *
 * <p>Work-done and partial-result tokens are deliberately omitted. Unknown members are ignored. Values are immutable
 * and thread-safe.
 *
 * @param textDocument target document identifier
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LspDocumentSymbol
 * @see LspSymbolInformation
 */
public record LspDocumentSymbolParams(@NotNull LspTextDocumentIdentifier textDocument) {

    /**
     * Codec for the required target document.
     */
    @NotNull
    public static final JsonCodec<LspDocumentSymbolParams> CODEC =
            Wire.codec("LspDocumentSymbolParams", LspDocumentSymbolParams::encode, LspDocumentSymbolParams::decode);

    /**
     * Rejects a missing target document.
     *
     * @throws NullPointerException if {@code textDocument} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspDocumentSymbolParams {
        Objects.requireNonNull(textDocument, "textDocument");
    }

    /**
     * Encodes the target document.
     *
     * @param value parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspDocumentSymbolParams value) {
        return JsonObject.builder().put("textDocument", value.textDocument, LspTextDocumentIdentifier.CODEC).build();
    }

    /**
     * Decodes the required target document.
     *
     * @param json candidate JSON value
     * @return decoded parameters
     */
    @NotNull
    private static LspDocumentSymbolParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspDocumentSymbolParams(
                JsonFields.require(object, "textDocument", LspTextDocumentIdentifier.CODEC));
    }
}
