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
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Carries one complete replacement set for LSP push diagnostics.
 *
 * <p>The document URI is retained verbatim. Version is optional and signed. The required diagnostic list may be empty;
 * an empty array clears the client's existing diagnostic set. The list is copied and order is preserved.
 * Unknown members are ignored. Values are immutable and thread-safe; codec work is linear in diagnostics and the
 * description shows at most three diagnostics.
 *
 * @param uri exact document URI text
 * @param version optional signed document version
 * @param diagnostics copied ordered replacement diagnostic set
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspPublishDiagnosticsParams(@NotNull String uri,
        @Nullable Integer version,
        @NotNull @Unmodifiable List<LspDiagnostic> diagnostics) {

    /**
     * Codec for the ordered diagnostic array.
     */
    @NotNull
    private static final JsonCodec<List<LspDiagnostic>> DIAGNOSTICS = JsonCodecs.listOf(LspDiagnostic.CODEC);

    /**
     * Codec for URI, optional version, and required replacement diagnostics.
     */
    @NotNull
    public static final JsonCodec<LspPublishDiagnosticsParams> CODEC = Wire.codec(
            "LspPublishDiagnosticsParams", LspPublishDiagnosticsParams::encode,
            LspPublishDiagnosticsParams::decode);

    /**
     * Copies diagnostics and rejects a missing URI, list, or list element.
     *
     * @throws NullPointerException if {@code uri}, {@code diagnostics}, or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspPublishDiagnosticsParams {
        Objects.requireNonNull(uri, "uri");
        diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
    }

    /**
     * Encodes URI, optional version, and required diagnostics in protocol order.
     *
     * @param value parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspPublishDiagnosticsParams value) {
        return JsonObject.builder()
                .put("uri", value.uri)
                .putIfNotNull("version", value.version, JsonCodecs.INT)
                .put("diagnostics", value.diagnostics, DIAGNOSTICS)
                .build();
    }

    /**
     * Decodes URI, optional-null version, and required diagnostics.
     *
     * @param json candidate JSON value
     * @return decoded parameters
     */
    @NotNull
    private static LspPublishDiagnosticsParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspPublishDiagnosticsParams(
                JsonFields.require(object, "uri", JsonCodecs.STRING),
                JsonFields.find(object, "version", JsonCodecs.INT),
                JsonFields.require(object, "diagnostics", DIAGNOSTICS));
    }

    /**
     * Renders URI and at most three diagnostics.
     *
     * @return bounded publication summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspPublishDiagnosticsParams[uri=" + Texts.text(this.uri)
                + ", version=" + this.version
                + ", diagnostics=" + Texts.list(this.diagnostics) + ']';
    }
}
