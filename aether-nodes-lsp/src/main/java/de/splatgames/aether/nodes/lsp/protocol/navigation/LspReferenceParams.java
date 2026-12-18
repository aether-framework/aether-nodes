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
package de.splatgames.aether.nodes.lsp.protocol.navigation;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries LSP reference-request coordinates and the declaration-inclusion flag.
 *
 * <p>{@code includeDeclaration} is nested under the required {@code context} object on the wire. Work-done and
 * partial-result tokens are deliberately omitted; unknown members are ignored. Values are immutable and thread-safe.
 *
 * @param textDocument document identifier
 * @param position UTF-16 document position
 * @param includeDeclaration whether a declaration location belongs in the result
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspReferenceParams(@NotNull LspTextDocumentIdentifier textDocument,
        @NotNull LspPosition position,
        boolean includeDeclaration) {

    /**
     * Codec that keeps nested context-member failures under the {@code context} path segment.
     */
    @NotNull
    private static final JsonCodec<Boolean> CONTEXT_CODEC =
            Wire.codec("ReferenceContext", LspReferenceParams::encodeContext, LspReferenceParams::decodeContext);

    /**
     * Codec for inherited request members followed by nested reference context.
     */
    @NotNull
    public static final JsonCodec<LspReferenceParams> CODEC =
            Wire.codec("LspReferenceParams", LspReferenceParams::encode, LspReferenceParams::decode);

    /**
     * Rejects missing document and position values.
     *
     * @throws NullPointerException if a reference component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspReferenceParams {
        Objects.requireNonNull(textDocument, "textDocument");
        Objects.requireNonNull(position, "position");
    }

    /**
     * Encodes the inclusion flag under its required context object.
     *
     * @param value reference parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspReferenceParams value) {
        final JsonObject context = JsonObject.builder()
                .put("includeDeclaration", value.includeDeclaration)
                .build();
        return JsonObject.builder()
                .put("textDocument", value.textDocument, LspTextDocumentIdentifier.CODEC)
                .put("position", value.position, LspPosition.CODEC)
                .put("context", context)
                .build();
    }

    /**
     * Decodes request coordinates and the required nested context flag.
     *
     * @param json candidate JSON value
     * @return decoded reference parameters
     */
    @NotNull
    private static LspReferenceParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspReferenceParams(
                JsonFields.require(object, "textDocument", LspTextDocumentIdentifier.CODEC),
                JsonFields.require(object, "position", LspPosition.CODEC),
                JsonFields.require(object, "context", CONTEXT_CODEC));
    }

    /**
     * Encodes the nested reference context used by the member codec.
     *
     * @param includeDeclaration whether declarations are included
     * @return one-member context object
     */
    @NotNull
    private static JsonValue encodeContext(@NotNull final Boolean includeDeclaration) {
        return JsonObject.builder().put("includeDeclaration", includeDeclaration).build();
    }

    /**
     * Decodes the nested required reference-context flag.
     *
     * @param json candidate context value
     * @return declaration-inclusion flag
     */
    @NotNull
    private static Boolean decodeContext(@NotNull final JsonValue json) {
        final JsonObject context = JsonFields.requireObject(json);
        return JsonFields.require(context, "includeDeclaration", JsonCodecs.BOOLEAN);
    }
}
