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
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries message and optional verbose detail for an LSP {@code $/logTrace} notification.
 *
 * <p>Java-null verbose detail is omitted and incoming JSON null is treated as absent. Unknown members are ignored.
 * Values are immutable and thread-safe; codec work is linear in string lengths and descriptions are bounded.
 *
 * @param message trace message
 * @param verbose optional verbose detail
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspLogTraceParams(@NotNull String message, @Nullable String verbose) {

    /**
     * Codec for required message and omitted-when-null verbose detail.
     */
    @NotNull
    public static final JsonCodec<LspLogTraceParams> CODEC =
            Wire.codec("LspLogTraceParams", LspLogTraceParams::encode, LspLogTraceParams::decode);

    /**
     * Rejects a missing trace message.
     *
     * @throws NullPointerException if {@code message} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspLogTraceParams {
        Objects.requireNonNull(message, "message");
    }

    /**
     * Encodes message and optional verbose detail.
     *
     * @param value parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspLogTraceParams value) {
        return JsonObject.builder()
                .put("message", value.message)
                .putIfNotNull("verbose", value.verbose, JsonCodecs.STRING)
                .build();
    }

    /**
     * Decodes required message and optional-null verbose detail.
     *
     * @param json candidate JSON value
     * @return decoded parameters
     */
    @NotNull
    private static LspLogTraceParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspLogTraceParams(
                JsonFields.require(object, "message", JsonCodecs.STRING),
                JsonFields.find(object, "verbose", JsonCodecs.STRING));
    }

    /**
     * Renders both peer-controlled strings with bounded escaping.
     *
     * @return bounded trace summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspLogTraceParams[message=" + Texts.text(this.message)
                + ", verbose=" + Texts.text(this.verbose) + ']';
    }
}
