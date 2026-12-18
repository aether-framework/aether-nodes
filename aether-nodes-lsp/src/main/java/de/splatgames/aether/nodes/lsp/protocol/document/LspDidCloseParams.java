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
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries the document identifier of an LSP {@code textDocument/didClose} notification.
 *
 * <p>The wire object has one required {@code textDocument} member. Unknown members are ignored. Values are
 * immutable and thread-safe.
 *
 * @param textDocument closed document identifier
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspDidCloseParams(@NotNull LspTextDocumentIdentifier textDocument) {

    /**
     * Codec for the required document identifier.
     */
    @NotNull
    public static final JsonCodec<LspDidCloseParams> CODEC =
            Wire.codec("LspDidCloseParams", LspDidCloseParams::encode, LspDidCloseParams::decode);

    /**
     * Rejects a missing document identifier.
     *
     * @throws NullPointerException if {@code textDocument} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspDidCloseParams {
        Objects.requireNonNull(textDocument, "textDocument");
    }

    /**
     * Encodes the nested identifier.
     *
     * @param value notification parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspDidCloseParams value) {
        return JsonObject.builder()
                .put("textDocument", value.textDocument, LspTextDocumentIdentifier.CODEC)
                .build();
    }

    /**
     * Decodes the required nested identifier.
     *
     * @param json candidate JSON value
     * @return decoded notification parameters
     */
    @NotNull
    private static LspDidCloseParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspDidCloseParams(JsonFields.require(object, "textDocument", LspTextDocumentIdentifier.CODEC));
    }
}
