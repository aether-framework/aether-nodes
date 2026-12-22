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
package de.splatgames.aether.nodes.lsp.protocol.completion;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Asks for completion at a position of a document, in the shape of LSP {@code CompletionParams}.
 *
 * <p>The members of the protocol's optional {@code context} are components of this record; both are {@code null} when
 * the client sent no context. The trigger kind is an open number, because a later protocol version may add one: 1
 * stands for an invocation by the user or by typing a word, 2 for a trigger character and 3 for a repeated request
 * after an incomplete list. The trigger character is taken as the client sent it.
 *
 * <p>Work-done and partial-result progress members are deliberately not represented; unknown members are ignored.
 * Values are immutable and thread-safe.
 *
 * @param textDocument document identifier
 * @param position UTF-16 document position
 * @param triggerKind number that tells how the request came about, or {@code null} without a context
 * @param triggerCharacter character that caused the request, or {@code null}
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LspCompletionList
 */
public record LspCompletionParams(@NotNull LspTextDocumentIdentifier textDocument,
        @NotNull LspPosition position,
        @Nullable Integer triggerKind,
        @Nullable String triggerCharacter) {

    /**
     * Codec for the document, the position and the optional context.
     */
    @NotNull
    public static final JsonCodec<LspCompletionParams> CODEC =
            Wire.codec("LspCompletionParams", LspCompletionParams::encode, LspCompletionParams::decode);

    /**
     * Rejects missing coordinates and a trigger character without a trigger kind.
     *
     * @throws NullPointerException if {@code textDocument} or {@code position} is {@code null}
     * @throws IllegalArgumentException if {@code triggerCharacter} is present without {@code triggerKind}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspCompletionParams {
        Objects.requireNonNull(textDocument, "textDocument");
        Objects.requireNonNull(position, "position");
        if (triggerKind == null && triggerCharacter != null) {
            throw new IllegalArgumentException("a trigger character needs a trigger kind");
        }
    }

    /**
     * Encodes the request in protocol order.
     *
     * @param value request parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspCompletionParams value) {
        final JsonObject.Builder result = JsonObject.builder()
                .put("textDocument", value.textDocument, LspTextDocumentIdentifier.CODEC)
                .put("position", value.position, LspPosition.CODEC);
        if (value.triggerKind != null) {
            result.put("context", JsonObject.builder()
                    .put("triggerKind", value.triggerKind, JsonCodecs.INT)
                    .putIfNotNull("triggerCharacter", value.triggerCharacter, JsonCodecs.STRING)
                    .build());
        }
        return result.build();
    }

    /**
     * Decodes the required coordinates and the optional context.
     *
     * @param json candidate JSON value
     * @return decoded request parameters
     */
    @NotNull
    private static LspCompletionParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        final LspTextDocumentIdentifier document =
                JsonFields.require(object, "textDocument", LspTextDocumentIdentifier.CODEC);
        final LspPosition position = JsonFields.require(object, "position", LspPosition.CODEC);
        final JsonObject context = JsonFields.find(object, "context", Wire.OBJECT_CODEC);
        if (context == null) {
            return new LspCompletionParams(document, position, null, null);
        }
        try {
            return new LspCompletionParams(document, position,
                    JsonFields.require(context, "triggerKind", JsonCodecs.INT),
                    JsonFields.find(context, "triggerCharacter", JsonCodecs.STRING));
        } catch (final JsonDecodeException failure) {
            throw failure.within("context");
        }
    }

    /**
     * Renders the trigger character through bounded escaped JSON text.
     *
     * @return bounded request summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspCompletionParams[textDocument=" + this.textDocument + ", position=" + this.position
                + ", triggerKind=" + this.triggerKind + ", triggerCharacter=" + Texts.text(this.triggerCharacter) + ']';
    }
}
