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
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Identifies a definition target using the LSP {@code LocationLink} structure.
 *
 * <p>The optional origin selection range belongs to the requesting document. The target range covers the complete
 * declaration, while the target selection range identifies the portion to select and must be contained by the target
 * range according to the protocol. The value records peer data without enforcing that containment because no target
 * document text is available while decoding. Unknown members are ignored.
 *
 * <p>Values are immutable and thread-safe. URI text remains verbatim and its description is bounded.
 *
 * @param originSelectionRange optional range at the request origin
 * @param targetUri exact target document URI text
 * @param targetRange complete target range
 * @param targetSelectionRange target range to select and reveal
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LspLocation
 */
public record LspLocationLink(@Nullable LspRange originSelectionRange,
        @NotNull String targetUri,
        @NotNull LspRange targetRange,
        @NotNull LspRange targetSelectionRange) {

    /**
     * Codec for optional origin and required target members in protocol order.
     */
    @NotNull
    public static final JsonCodec<LspLocationLink> CODEC =
            Wire.codec("LspLocationLink", LspLocationLink::encode, LspLocationLink::decode);

    /**
     * Rejects missing target components.
     *
     * @throws NullPointerException if {@code targetUri}, {@code targetRange} or {@code targetSelectionRange} is
     *                              {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspLocationLink {
        Objects.requireNonNull(targetUri, "targetUri");
        Objects.requireNonNull(targetRange, "targetRange");
        Objects.requireNonNull(targetSelectionRange, "targetSelectionRange");
    }

    /**
     * Encodes members in protocol order.
     *
     * @param value location link
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspLocationLink value) {
        return JsonObject.builder()
                .putIfNotNull("originSelectionRange", value.originSelectionRange, LspRange.CODEC)
                .put("targetUri", value.targetUri)
                .put("targetRange", value.targetRange, LspRange.CODEC)
                .put("targetSelectionRange", value.targetSelectionRange, LspRange.CODEC)
                .build();
    }

    /**
     * Decodes optional origin and required target members.
     *
     * @param json candidate JSON value
     * @return decoded location link
     */
    @NotNull
    private static LspLocationLink decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspLocationLink(
                JsonFields.find(object, "originSelectionRange", LspRange.CODEC),
                JsonFields.require(object, "targetUri", JsonCodecs.STRING),
                JsonFields.require(object, "targetRange", LspRange.CODEC),
                JsonFields.require(object, "targetSelectionRange", LspRange.CODEC));
    }

    /**
     * Renders the target URI through its bounded JSON spelling.
     *
     * @return bounded location-link summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspLocationLink[originSelectionRange=" + this.originSelectionRange
                + ", targetUri=" + Texts.text(this.targetUri)
                + ", targetRange=" + this.targetRange
                + ", targetSelectionRange=" + this.targetSelectionRange + ']';
    }
}
