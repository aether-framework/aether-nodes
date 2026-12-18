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
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents an LSP {@code DocumentLink} before or after target resolution.
 *
 * <p>The range is required. Target and tooltip are optional strings. Raw data preserves a present JSON null separately
 * from an absent member and supports later resolution. Unknown members are ignored. Values are immutable and
 * thread-safe.
 *
 * @param range source range containing the link
 * @param target optional target URI text
 * @param tooltip optional human-readable tooltip
 * @param data optional raw resolution data; a present JSON null may be retained
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspDocumentLink(@NotNull LspRange range,
        @Nullable String target,
        @Nullable String tooltip,
        @Nullable JsonValue data) {

    /**
     * Codec for required range and optional target, tooltip, and raw data.
     */
    @NotNull
    public static final JsonCodec<LspDocumentLink> CODEC =
            Wire.codec("LspDocumentLink", LspDocumentLink::encode, LspDocumentLink::decode);

    /**
     * Rejects a missing range.
     *
     * @throws NullPointerException if {@code range} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspDocumentLink {
        Objects.requireNonNull(range, "range");
    }

    /**
     * Encodes the required range and each present optional member.
     *
     * @param value document link
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspDocumentLink value) {
        return JsonObject.builder()
                .put("range", value.range, LspRange.CODEC)
                .putIfNotNull("target", value.target, JsonCodecs.STRING)
                .putIfNotNull("tooltip", value.tooltip, JsonCodecs.STRING)
                .putIfNotNull("data", value.data, JsonCodecs.RAW)
                .build();
    }

    /**
     * Decodes the required range and optional-null string or raw members.
     *
     * @param json candidate JSON value
     * @return decoded document link
     */
    @NotNull
    private static LspDocumentLink decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspDocumentLink(
                JsonFields.require(object, "range", LspRange.CODEC),
                JsonFields.find(object, "target", JsonCodecs.STRING),
                JsonFields.find(object, "tooltip", JsonCodecs.STRING),
                JsonFields.find(object, "data", JsonCodecs.RAW));
    }

    /**
     * Compares every component with raw JSON value semantics.
     *
     * @param other candidate value
     * @return {@code true} for component-wise equality
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof LspDocumentLink link
                && this.range.equals(link.range)
                && Objects.equals(this.target, link.target)
                && Objects.equals(this.tooltip, link.tooltip)
                && Objects.equals(this.data, link.data);
    }

    /**
     * Hashes every component without JSON enum singleton identity.
     *
     * @return deterministic component hash
     */
    @Override
    public int hashCode() {
        int result = this.range.hashCode();
        result = 31 * result + Objects.hashCode(this.target);
        result = 31 * result + Objects.hashCode(this.tooltip);
        return 31 * result + Wire.hash(this.data);
    }
}
