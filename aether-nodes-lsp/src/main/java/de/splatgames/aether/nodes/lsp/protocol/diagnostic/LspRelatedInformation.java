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
package de.splatgames.aether.nodes.lsp.protocol.diagnostic;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Attaches a message to a secondary LSP diagnostic location.
 *
 * <p>The {@code DiagnosticRelatedInformation} wire shape requires {@code location} followed by {@code message}.
 * Unknown members are ignored. Values are immutable and thread-safe; codec work is linear in message and URI length.
 *
 * @param location secondary diagnostic location
 * @param message related message text
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspRelatedInformation(@NotNull LspLocation location, @NotNull String message) {

    /**
     * Codec for required secondary location and message.
     */
    @NotNull
    public static final JsonCodec<LspRelatedInformation> CODEC = Wire.codec(
            "LspRelatedInformation", LspRelatedInformation::encode, LspRelatedInformation::decode);

    /**
     * Rejects missing location or message values.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspRelatedInformation {
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(message, "message");
    }

    /**
     * Encodes related-information members in protocol order.
     *
     * @param value related information
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspRelatedInformation value) {
        return JsonObject.builder()
                .put("location", value.location, LspLocation.CODEC)
                .put("message", value.message)
                .build();
    }

    /**
     * Decodes required location and message.
     *
     * @param json candidate JSON value
     * @return decoded related information
     */
    @NotNull
    private static LspRelatedInformation decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspRelatedInformation(
                JsonFields.require(object, "location", LspLocation.CODEC),
                JsonFields.require(object, "message", JsonCodecs.STRING));
    }

    /**
     * Renders the related message through its bounded JSON spelling.
     *
     * @return bounded related-information summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspRelatedInformation[location=" + this.location + ", message=" + Texts.text(this.message) + ']';
    }
}
