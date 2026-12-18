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
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Carries ordered content changes for an LSP {@code textDocument/didChange} notification.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=didChangeDecode :
 * final LspDidChangeParams params = LspDidChangeParams.CODEC.decode(Json.parse("""
 *         {"textDocument":{"uri":"file:///main.lang","version":4},
 *          "contentChanges":[{"text":"let answer = 42;"}]}
 *         """));
 * return params.textDocument().version() + ":" + params.contentChanges().getFirst().text();
 * }
 * <!-- @formatter:on -->
 *
 * <p>Changes preserve wire order and may be empty. The list is copied and unmodifiable. Unknown members are ignored.
 * Values are immutable and thread-safe; codec work is linear in the number and text size of changes.
 *
 * @param textDocument versioned document identifier
 * @param contentChanges ordered content changes, possibly empty
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspDidChangeParams(@NotNull LspVersionedTextDocumentIdentifier textDocument,
        @NotNull @Unmodifiable List<LspContentChange> contentChanges) {

    /**
     * List codec preserving content-change order and nested failure indices.
     */
    @NotNull
    private static final JsonCodec<List<LspContentChange>> CHANGES = JsonCodecs.listOf(LspContentChange.CODEC);

    /**
     * Codec for required versioned document and ordered changes.
     */
    @NotNull
    public static final JsonCodec<LspDidChangeParams> CODEC =
            Wire.codec("LspDidChangeParams", LspDidChangeParams::encode, LspDidChangeParams::decode);

    /**
     * Copies changes and rejects missing components or null list elements.
     *
     * @throws NullPointerException if a component or change is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspDidChangeParams {
        Objects.requireNonNull(textDocument, "textDocument");
        contentChanges = List.copyOf(Objects.requireNonNull(contentChanges, "contentChanges"));
    }

    /**
     * Encodes the document and ordered change list.
     *
     * @param value notification parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspDidChangeParams value) {
        return JsonObject.builder()
                .put("textDocument", value.textDocument, LspVersionedTextDocumentIdentifier.CODEC)
                .put("contentChanges", value.contentChanges, CHANGES)
                .build();
    }

    /**
     * Decodes the document and ordered change list with complete nested paths.
     *
     * @param json candidate JSON value
     * @return decoded notification parameters
     */
    @NotNull
    private static LspDidChangeParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspDidChangeParams(
                JsonFields.require(object, "textDocument", LspVersionedTextDocumentIdentifier.CODEC),
                JsonFields.require(object, "contentChanges", CHANGES));
    }

    /**
     * Renders at most three content changes.
     *
     * @return bounded notification summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspDidChangeParams[textDocument=" + this.textDocument
                + ", contentChanges=" + Texts.list(this.contentChanges) + ']';
    }
}
