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
package de.splatgames.aether.nodes.lsp.protocol.signature;

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Asks for the signature of the call around a position, in the shape of LSP {@code SignatureHelpParams}.
 *
 * <p>Work-done progress members are deliberately not represented; unknown members are ignored. Values are immutable
 * and thread-safe.
 *
 * @param textDocument document identifier
 * @param position UTF-16 document position
 * @param context how the request came about, or {@code null} when the client did not say
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LspSignatureHelp
 */
public record LspSignatureHelpParams(@NotNull LspTextDocumentIdentifier textDocument,
        @NotNull LspPosition position,
        @Nullable Context context) {

    /**
     * Codec for the document, the position and the optional context.
     */
    @NotNull
    public static final JsonCodec<LspSignatureHelpParams> CODEC =
            Wire.codec("LspSignatureHelpParams", LspSignatureHelpParams::encode, LspSignatureHelpParams::decode);

    /**
     * Rejects missing coordinates.
     *
     * @throws NullPointerException if {@code textDocument} or {@code position} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspSignatureHelpParams {
        Objects.requireNonNull(textDocument, "textDocument");
        Objects.requireNonNull(position, "position");
    }

    /**
     * Encodes the request in protocol order.
     *
     * @param value request parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspSignatureHelpParams value) {
        final JsonObject.Builder result = JsonObject.builder()
                .put("textDocument", value.textDocument, LspTextDocumentIdentifier.CODEC)
                .put("position", value.position, LspPosition.CODEC);
        if (value.context != null) {
            result.put("context", value.context.encode());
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
    private static LspSignatureHelpParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        final LspTextDocumentIdentifier document =
                JsonFields.require(object, "textDocument", LspTextDocumentIdentifier.CODEC);
        final LspPosition position = JsonFields.require(object, "position", LspPosition.CODEC);
        final JsonObject context = JsonFields.find(object, "context", Wire.OBJECT_CODEC);
        try {
            return new LspSignatureHelpParams(document, position, context == null ? null : Context.decode(context));
        } catch (final JsonDecodeException failure) {
            throw failure.within("context");
        }
    }

    /**
     * Tells how the request came about, in the shape of LSP {@code SignatureHelpContext}.
     *
     * <p>The trigger kind is an open number, because a later protocol version may add one: 1 stands for an explicit
     * request, 2 for a trigger character and 3 for a moved caret or changed text while help is shown. The help that
     * the client shows is only a hint, so it stays raw JSON and never makes a request invalid.
     *
     * @param triggerKind number that tells how the request came about
     * @param triggerCharacter character that caused the request, or {@code null}
     * @param isRetrigger whether the client already shows help
     * @param activeSignatureHelp help that the client shows, or {@code null}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Context(int triggerKind, @Nullable String triggerCharacter, boolean isRetrigger,
            @Nullable JsonValue activeSignatureHelp) {

        /**
         * Encodes the context in protocol order.
         *
         * @return JSON object
         */
        @NotNull
        private JsonObject encode() {
            return JsonObject.builder()
                    .put("triggerKind", this.triggerKind)
                    .putIfNotNull("triggerCharacter", this.triggerCharacter, JsonCodecs.STRING)
                    .put("isRetrigger", this.isRetrigger)
                    .putIfNotNull("activeSignatureHelp", this.activeSignatureHelp, JsonCodecs.RAW)
                    .build();
        }

        /**
         * Decodes a context. A missing retrigger flag counts as false.
         *
         * @param object candidate JSON object
         * @return decoded context
         * @throws JsonDecodeException if a represented member has another type
         */
        @NotNull
        private static Context decode(@NotNull final JsonObject object) {
            final JsonValue shown = object.find("activeSignatureHelp");
            return new Context(
                    JsonFields.require(object, "triggerKind", JsonCodecs.INT),
                    JsonFields.find(object, "triggerCharacter", JsonCodecs.STRING),
                    JsonFields.findOr(object, "isRetrigger", JsonCodecs.BOOLEAN, false),
                    shown == JsonNull.INSTANCE ? null : shown);
        }

        /**
         * Reports the kind and the retrigger flag, and leaves out the help, which holds text of the user.
         *
         * @return bounded context summary
         */
        @NotNull
        @Override
        public String toString() {
            return "Context[triggerKind=" + this.triggerKind + ", isRetrigger=" + this.isRetrigger + ']';
        }

        /**
         * Hashes all components so that the value is the same in every process.
         *
         * @return deterministic hash
         */
        @Override
        public int hashCode() {
            return 31 * Objects.hash(this.triggerKind, this.triggerCharacter, this.isRetrigger)
                    + Wire.hash(this.activeSignatureHelp);
        }

        /**
         * Compares all components.
         *
         * @param other candidate value
         * @return whether all components are equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof Context context
                    && this.triggerKind == context.triggerKind
                    && this.isRetrigger == context.isRetrigger
                    && Objects.equals(this.triggerCharacter, context.triggerCharacter)
                    && Objects.equals(this.activeSignatureHelp, context.activeSignatureHelp);
        }
    }
}
