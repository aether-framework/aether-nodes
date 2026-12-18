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
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries the closed trace level of an LSP {@code $/setTrace} notification.
 *
 * <p>The wire shape is {@code {"value":"verbose"}}. Unknown members are ignored. Values are immutable and thread-safe.
 *
 * @param value exact trace level
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspSetTraceParams(@NotNull LspTraceValue value) {

    /**
     * Codec for the required trace value.
     */
    @NotNull
    public static final JsonCodec<LspSetTraceParams> CODEC =
            Wire.codec("LspSetTraceParams", LspSetTraceParams::encode, LspSetTraceParams::decode);

    /**
     * Rejects a missing trace level.
     *
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspSetTraceParams {
        Objects.requireNonNull(value, "value");
    }

    /**
     * Encodes the required trace value.
     *
     * @param value parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspSetTraceParams value) {
        return JsonObject.builder().put("value", value.value, LspTraceValue.CODEC).build();
    }

    /**
     * Decodes the required trace value.
     *
     * @param json candidate JSON value
     * @return decoded parameters
     */
    @NotNull
    private static LspSetTraceParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspSetTraceParams(JsonFields.require(object, "value", LspTraceValue.CODEC));
    }

    /**
     * Compares the exact closed trace constant.
     *
     * @param other candidate value
     * @return {@code true} for the same trace level
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof LspSetTraceParams params && this.value == params.value;
    }

    /**
     * Hashes by frozen protocol enumeration order rather than enum identity.
     *
     * @return deterministic trace ordinal
     */
    @Override
    @SuppressWarnings("EnumOrdinal")
    public int hashCode() {
        return this.value.ordinal();
    }
}
