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

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspMarkupContent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Represents one signature in the shape of LSP {@code SignatureInformation}.
 *
 * <p>The member {@code activeParameter} of a single signature is not represented: {@link LspSignatureHelp} carries the
 * one of the active signature, which every client understands. Documentation is supported as {@link LspMarkupContent}
 * only; its plain string form fails decoding. Empty parameters are omitted on the wire, and unknown members are
 * ignored. Values are immutable and thread-safe.
 *
 * @param label complete text of the signature
 * @param documentation what the call does, or {@code null}
 * @param parameters immutable parameters in the order of the label
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LspSignatureHelp
 */
public record LspSignatureInformation(@NotNull String label,
        @Nullable LspMarkupContent documentation,
        @NotNull @Unmodifiable List<LspParameterInformation> parameters) {

    /**
     * Codec for an ordered parameter list.
     */
    @NotNull
    private static final JsonCodec<List<LspParameterInformation>> PARAMETERS =
            JsonCodecs.listOf(LspParameterInformation.CODEC);

    /**
     * Codec for label, documentation and parameters.
     */
    @NotNull
    public static final JsonCodec<LspSignatureInformation> CODEC =
            Wire.codec("LspSignatureInformation", LspSignatureInformation::encode, LspSignatureInformation::decode);

    /**
     * Copies the parameters.
     *
     * @throws NullPointerException if {@code label}, {@code parameters} or a parameter is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspSignatureInformation {
        Objects.requireNonNull(label, "label");
        parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
    }

    /**
     * Encodes the signature in protocol order.
     *
     * @param value signature
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspSignatureInformation value) {
        final JsonObject.Builder result = JsonObject.builder()
                .put("label", value.label)
                .putIfNotNull("documentation", value.documentation, LspMarkupContent.CODEC);
        if (!value.parameters.isEmpty()) {
            result.put("parameters", value.parameters, PARAMETERS);
        }
        return result.build();
    }

    /**
     * Decodes the label and the optional members.
     *
     * @param json candidate JSON value
     * @return decoded signature
     */
    @NotNull
    private static LspSignatureInformation decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspSignatureInformation(
                JsonFields.require(object, "label", JsonCodecs.STRING),
                JsonFields.find(object, "documentation", LspMarkupContent.CODEC),
                JsonFields.findOr(object, "parameters", PARAMETERS, List.of()));
    }

    /**
     * Reports the sizes instead of the texts.
     *
     * @return bounded signature summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspSignatureInformation[labelLength=" + this.label.length()
                + ", parameters=" + this.parameters.size() + ']';
    }
}
