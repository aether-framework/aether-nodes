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

package de.splatgames.aether.nodes.lsp.protocol.action;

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
 * Carries document, range and context of a {@code textDocument/codeAction} request.
 *
 * <p>The optional progress tokens are deliberately omitted; unknown members are ignored. No range-order check is
 * imposed. Values are immutable and thread-safe.
 *
 * @param textDocument asked document
 * @param range selected range, empty for a caret
 * @param context what the client shows and wants
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record LspCodeActionParams(@NotNull LspTextDocumentIdentifier textDocument,
        @NotNull LspRange range,
        @NotNull LspCodeActionContext context) {

    /**
     * Codec for the required document, range and context.
     */
    @NotNull
    public static final JsonCodec<LspCodeActionParams> CODEC =
            Wire.codec("LspCodeActionParams", LspCodeActionParams::encode, LspCodeActionParams::decode);

    /**
     * Rejects missing components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspCodeActionParams {
        Objects.requireNonNull(textDocument, "textDocument");
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(context, "context");
    }

    /**
     * Encodes document, range and context in protocol order.
     *
     * @param value parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspCodeActionParams value) {
        return JsonObject.builder()
                .put("textDocument", value.textDocument, LspTextDocumentIdentifier.CODEC)
                .put("range", value.range, LspRange.CODEC)
                .put("context", value.context, LspCodeActionContext.CODEC)
                .build();
    }

    /**
     * Decodes the required document, range and context.
     *
     * @param json candidate JSON value
     * @return decoded parameters
     */
    @NotNull
    private static LspCodeActionParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspCodeActionParams(
                JsonFields.require(object, "textDocument", LspTextDocumentIdentifier.CODEC),
                JsonFields.require(object, "range", LspRange.CODEC),
                JsonFields.require(object, "context", LspCodeActionContext.CODEC));
    }
}
