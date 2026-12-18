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
package de.splatgames.aether.nodes.lsp.protocol.workspace;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries arbitrary settings from an LSP {@code workspace/didChangeConfiguration} notification.
 *
 * <p>The required {@code settings} member may be JSON null and is preserved verbatim. Absence is a decode failure.
 * Unknown outer members are ignored. Values are immutable and thread-safe; codec work is linear in the raw JSON value.
 *
 * @param settings required raw settings value, including JSON null
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspDidChangeConfigurationParams(@NotNull JsonValue settings) {

    /**
     * Codec for the required raw settings member.
     */
    @NotNull
    public static final JsonCodec<LspDidChangeConfigurationParams> CODEC = Wire.codec(
            "LspDidChangeConfigurationParams",
            LspDidChangeConfigurationParams::encode,
            LspDidChangeConfigurationParams::decode);

    /**
     * Rejects Java null while accepting JSON null.
     *
     * @throws NullPointerException if {@code settings} is Java {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspDidChangeConfigurationParams {
        Objects.requireNonNull(settings, "settings");
    }

    /**
     * Encodes the required raw settings value.
     *
     * @param value parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspDidChangeConfigurationParams value) {
        return JsonObject.builder().put("settings", value.settings).build();
    }

    /**
     * Decodes the required raw settings value, including JSON null.
     *
     * @param json candidate JSON value
     * @return decoded parameters
     */
    @NotNull
    private static LspDidChangeConfigurationParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspDidChangeConfigurationParams(JsonFields.require(object, "settings", JsonCodecs.RAW));
    }

    /**
     * Compares the raw settings value with ordinary JSON value semantics.
     *
     * @param other candidate value
     * @return {@code true} for equal settings
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other
                || other instanceof LspDidChangeConfigurationParams params && this.settings.equals(params.settings);
    }

    /**
     * Hashes raw settings without JSON enum singleton identity.
     *
     * @return deterministic raw-value hash
     */
    @Override
    public int hashCode() {
        return Wire.hash(this.settings);
    }
}
