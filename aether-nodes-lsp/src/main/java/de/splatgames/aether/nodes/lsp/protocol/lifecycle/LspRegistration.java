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
 * Describes one dynamic LSP capability registration.
 *
 * <p>The wire shape requires string {@code id} and {@code method}; optional raw {@code registerOptions} preserves a
 * present JSON null but is omitted for Java null. Unknown members are ignored. Values are immutable and thread-safe;
 * codec work is linear in the raw options value.
 *
 * @param id registration identifier
 * @param method exact protocol method name
 * @param registerOptions optional raw registration options; JSON null may be preserved
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspRegistration(@NotNull String id,
        @NotNull String method,
        @Nullable JsonValue registerOptions) {

    /**
     * Codec for required identity members and optional raw options.
     */
    @NotNull
    public static final JsonCodec<LspRegistration> CODEC =
            Wire.codec("LspRegistration", LspRegistration::encode, LspRegistration::decode);

    /**
     * Rejects missing registration identity components.
     *
     * @throws NullPointerException if {@code id} or {@code method} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspRegistration {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(method, "method");
    }

    /**
     * Encodes registration members in protocol order.
     *
     * @param value registration
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspRegistration value) {
        return JsonObject.builder()
                .put("id", value.id)
                .put("method", value.method)
                .putIfNotNull("registerOptions", value.registerOptions, JsonCodecs.RAW)
                .build();
    }

    /**
     * Decodes required identity and optional raw options.
     *
     * @param json candidate JSON value
     * @return decoded registration
     */
    @NotNull
    private static LspRegistration decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspRegistration(
                JsonFields.require(object, "id", JsonCodecs.STRING),
                JsonFields.require(object, "method", JsonCodecs.STRING),
                JsonFields.find(object, "registerOptions", JsonCodecs.RAW));
    }

    /**
     * Compares registration components with raw JSON value semantics.
     *
     * @param other candidate value
     * @return {@code true} for component-wise equality
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof LspRegistration registration
                && this.id.equals(registration.id)
                && this.method.equals(registration.method)
                && Objects.equals(this.registerOptions, registration.registerOptions);
    }

    /**
     * Hashes options without JSON enum singleton identity.
     *
     * @return deterministic component hash
     */
    @Override
    public int hashCode() {
        return 31 * (31 * this.id.hashCode() + this.method.hashCode()) + Wire.hash(this.registerOptions);
    }

    /**
     * Renders peer-provided identity text through bounded JSON spellings.
     *
     * @return bounded registration summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspRegistration[id=" + Texts.text(this.id)
                + ", method=" + Texts.text(this.method)
                + ", registerOptions=" + this.registerOptions + ']';
    }
}
