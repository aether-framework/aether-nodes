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
package de.splatgames.aether.nodes.lsp.protocol.lifecycle;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Carries the shared shape of LSP {@code LogMessageParams} and {@code ShowMessageParams}.
 *
 * <p>Type values are 1 error, 2 warning, 3 information, 4 log, and 5 debug. Debug was introduced in 3.18, so a sender
 * gates it on the peer protocol version. Unknown members are ignored. Values are immutable and thread-safe; codec work
 * is linear in message length and descriptions are bounded.
 *
 * @param type closed message type in {@code 1..5}
 * @param message user-facing message text
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspMessageParams(@Range(from = 1, to = 5) int type, @NotNull String message) {

    /**
     * Codec validating the closed message-type range before construction.
     */
    @NotNull
    public static final JsonCodec<LspMessageParams> CODEC =
            Wire.codec("LspMessageParams", LspMessageParams::encode, LspMessageParams::decode);

    /**
     * Validates the closed message type and rejects missing message text.
     *
     * @throws IllegalArgumentException if {@code type} is outside {@code 1..5}
     * @throws NullPointerException if {@code message} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspMessageParams {
        if (type < 1 || type > 5) {
            throw new IllegalArgumentException("type must be in [1, 5]: " + type);
        }
        Objects.requireNonNull(message, "message");
    }

    /**
     * Encodes message type and text in protocol order.
     *
     * @param value parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspMessageParams value) {
        return JsonObject.builder().put("type", value.type).put("message", value.message).build();
    }

    /**
     * Decodes and validates the closed message-type range before construction.
     *
     * @param json candidate JSON value
     * @return decoded parameters
     */
    @NotNull
    private static LspMessageParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspMessageParams(
                Wire.requireIntIn(object, "type", 1, 5, "MessageType"),
                JsonFields.require(object, "message", JsonCodecs.STRING));
    }

    /**
     * Renders message text through bounded escaped JSON text.
     *
     * @return bounded message summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspMessageParams[type=" + this.type + ", message=" + Texts.text(this.message) + ']';
    }
}
