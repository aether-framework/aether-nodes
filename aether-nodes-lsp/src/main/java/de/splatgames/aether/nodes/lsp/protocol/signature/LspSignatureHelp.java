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
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Answers a signature help request in the shape of LSP {@code SignatureHelp}.
 *
 * <h2>The active parameter</h2>
 * The protocol knows three forms. A number marks a parameter, and one outside the signature counts as 0. A missing
 * member also counts as 0. Since 3.18 an explicit {@code null} says that no parameter is active, which a client has to
 * declare. {@code noActiveParameter} stands for that last form.
 *
 * <p>Unknown members are ignored. Values are immutable and thread-safe. Construction copies the ordered signatures.
 *
 * @param signatures immutable signatures in display order
 * @param activeSignature index of the active signature, or {@code null} when absent
 * @param activeParameter index of the active parameter, or {@code null} when absent
 * @param noActiveParameter whether the wire says explicitly that no parameter is active
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LspSignatureHelpParams
 */
public record LspSignatureHelp(@NotNull @Unmodifiable List<LspSignatureInformation> signatures,
        @Nullable Integer activeSignature,
        @Nullable Integer activeParameter,
        boolean noActiveParameter) {

    /**
     * Codec for an ordered signature list.
     */
    @NotNull
    private static final JsonCodec<List<LspSignatureInformation>> SIGNATURES =
            JsonCodecs.listOf(LspSignatureInformation.CODEC);

    /**
     * Codec for the signatures and both indexes.
     */
    @NotNull
    public static final JsonCodec<LspSignatureHelp> CODEC =
            Wire.codec("LspSignatureHelp", LspSignatureHelp::encode, LspSignatureHelp::decode);

    /**
     * Copies the signatures and checks the indexes.
     *
     * @throws NullPointerException if {@code signatures} or a signature is {@code null}
     * @throws IllegalArgumentException if an index is negative, or if a parameter is active and declared absent
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspSignatureHelp {
        signatures = List.copyOf(Objects.requireNonNull(signatures, "signatures"));
        requireIndex(activeSignature, "activeSignature");
        requireIndex(activeParameter, "activeParameter");
        if (noActiveParameter && activeParameter != null) {
            throw new IllegalArgumentException("a parameter cannot be active and declared absent");
        }
    }

    /**
     * Rejects a negative index.
     *
     * @param index candidate index, or {@code null}
     * @param name component name for the message
     * @throws IllegalArgumentException if {@code index} is negative
     */
    private static void requireIndex(@Nullable final Integer index, @NotNull final String name) {
        if (index != null && index < 0) {
            throw new IllegalArgumentException(name + " must not be negative: " + index);
        }
    }

    /**
     * Encodes the signatures and the present indexes in protocol order.
     *
     * @param value signature help
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspSignatureHelp value) {
        final JsonObject.Builder result = JsonObject.builder()
                .put("signatures", value.signatures, SIGNATURES)
                .putIfNotNull("activeSignature", value.activeSignature, JsonCodecs.UINT);
        if (value.noActiveParameter) {
            result.put("activeParameter", JsonNull.INSTANCE);
        } else {
            result.putIfNotNull("activeParameter", value.activeParameter, JsonCodecs.UINT);
        }
        return result.build();
    }

    /**
     * Decodes the signatures and both indexes.
     *
     * @param json candidate JSON value
     * @return decoded signature help
     */
    @NotNull
    private static LspSignatureHelp decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspSignatureHelp(
                JsonFields.require(object, "signatures", SIGNATURES),
                JsonFields.find(object, "activeSignature", JsonCodecs.UINT),
                JsonFields.find(object, "activeParameter", JsonCodecs.UINT),
                object.find("activeParameter") == JsonNull.INSTANCE);
    }

    /**
     * Reports the number of signatures and both indexes.
     *
     * @return bounded help summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspSignatureHelp[signatures=" + this.signatures.size() + ", activeSignature=" + this.activeSignature
                + ", activeParameter=" + this.activeParameter + ", noActiveParameter=" + this.noActiveParameter + ']';
    }
}
