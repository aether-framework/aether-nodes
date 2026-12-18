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
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries document and options for an LSP whole-document formatting request.
 *
 * <p>The optional work-done token is deliberately omitted; unknown members are ignored. Values are immutable and
 * thread-safe; codec work includes the linear extension-property cost of formatting options.
 *
 * @param textDocument target document identifier
 * @param options formatting options
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspDocumentFormattingParams(@NotNull LspTextDocumentIdentifier textDocument,
        @NotNull LspFormattingOptions options) {

    /**
     * Codec for required target document and formatting options.
     */
    @NotNull
    public static final JsonCodec<LspDocumentFormattingParams> CODEC = Wire.codec(
            "LspDocumentFormattingParams", LspDocumentFormattingParams::encode,
            LspDocumentFormattingParams::decode);

    /**
     * Rejects missing document or options components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspDocumentFormattingParams {
        Objects.requireNonNull(textDocument, "textDocument");
        Objects.requireNonNull(options, "options");
    }

    /**
     * Encodes document and options in protocol order.
     *
     * @param value parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspDocumentFormattingParams value) {
        return JsonObject.builder()
                .put("textDocument", value.textDocument, LspTextDocumentIdentifier.CODEC)
                .put("options", value.options, LspFormattingOptions.CODEC)
                .build();
    }

    /**
     * Decodes required document and options.
     *
     * @param json candidate JSON value
     * @return decoded parameters
     */
    @NotNull
    private static LspDocumentFormattingParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspDocumentFormattingParams(
                JsonFields.require(object, "textDocument", LspTextDocumentIdentifier.CODEC),
                JsonFields.require(object, "options", LspFormattingOptions.CODEC));
    }
}
