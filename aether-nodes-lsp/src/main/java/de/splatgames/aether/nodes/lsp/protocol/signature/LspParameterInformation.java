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

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspMarkupContent;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents one parameter of a signature in the shape of LSP {@code ParameterInformation}.
 *
 * <p>The protocol names the parameter either by its text or by its place in the label of the signature. A client
 * searches a text in that label, so two parameters with the same text can only be told apart by their place. Exactly
 * one of {@code text} and {@code offsets} is present.
 *
 * <p>Documentation is supported as {@link LspMarkupContent} only; its plain string form fails decoding. Unknown members
 * are ignored. Values are immutable and thread-safe.
 *
 * @param text text of the parameter, or {@code null}
 * @param offsets half-open range of UTF-16 units in the label of the signature, or {@code null}
 * @param documentation what the parameter means, or {@code null}
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LspSignatureInformation
 */
public record LspParameterInformation(@Nullable String text,
        @Nullable TextRange offsets,
        @Nullable LspMarkupContent documentation) {

    /**
     * Codec for both label shapes and the optional documentation.
     */
    @NotNull
    public static final JsonCodec<LspParameterInformation> CODEC =
            Wire.codec("LspParameterInformation", LspParameterInformation::encode, LspParameterInformation::decode);

    /**
     * Requires exactly one label shape.
     *
     * @throws IllegalArgumentException if {@code text} and {@code offsets} are both present or both absent
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspParameterInformation {
        if ((text == null) == (offsets == null)) {
            throw new IllegalArgumentException("a parameter needs either a text or offsets");
        }
    }

    /**
     * Names a parameter by its text.
     *
     * @param text text of the parameter
     * @param documentation what the parameter means, or {@code null}
     * @return a new value
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static LspParameterInformation ofText(@NotNull final String text,
            @Nullable final LspMarkupContent documentation) {
        return new LspParameterInformation(Objects.requireNonNull(text, "text"), null, documentation);
    }

    /**
     * Names a parameter by its place in the label of the signature.
     *
     * @param offsets half-open range of UTF-16 units
     * @param documentation what the parameter means, or {@code null}
     * @return a new value
     * @throws NullPointerException if {@code offsets} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static LspParameterInformation ofOffsets(@NotNull final TextRange offsets,
            @Nullable final LspMarkupContent documentation) {
        return new LspParameterInformation(null, Objects.requireNonNull(offsets, "offsets"), documentation);
    }

    /**
     * Encodes label and documentation in protocol order.
     *
     * @param value parameter
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspParameterInformation value) {
        return JsonObject.builder()
                .put("label", value.offsets == null
                        ? new JsonString(value.text)
                        : JsonArray.ofInts(new int[]{value.offsets.start(), value.offsets.end()}))
                .putIfNotNull("documentation", value.documentation, LspMarkupContent.CODEC)
                .build();
    }

    /**
     * Decodes either label shape and the optional documentation.
     *
     * @param json candidate JSON value
     * @return decoded parameter
     */
    @NotNull
    private static LspParameterInformation decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        final JsonValue label = object.require("label");
        final LspMarkupContent documentation = JsonFields.find(object, "documentation", LspMarkupContent.CODEC);
        try {
            return label instanceof JsonArray offsets
                    ? ofOffsets(decodeOffsets(offsets), documentation)
                    : ofText(JsonCodecs.STRING.decode(label), documentation);
        } catch (final JsonDecodeException failure) {
            throw failure.within("label");
        }
    }

    /**
     * Decodes the pair of offsets.
     *
     * @param offsets candidate pair
     * @return the range
     * @throws JsonDecodeException if the array is not an ascending pair of non-negative integers
     */
    @NotNull
    private static TextRange decodeOffsets(@NotNull final JsonArray offsets) {
        if (offsets.size() == 2) {
            final int start = JsonCodecs.UINT.decode(offsets.get(0));
            final int end = JsonCodecs.UINT.decode(offsets.get(1));
            if (start <= end) {
                return TextRange.of(start, end);
            }
        }
        throw new JsonDecodeException("expected a pair of ascending offsets, found " + offsets);
    }

    /**
     * Reports which label shape is used, without the texts.
     *
     * @return bounded parameter summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspParameterInformation[" + (this.offsets == null ? "text" : "offsets=" + this.offsets) + ']';
    }
}
