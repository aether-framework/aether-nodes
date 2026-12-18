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
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Carries ordered dynamic registrations in LSP {@code RegistrationParams}.
 *
 * <p>The required list may be empty, preserves order, and is copied. Unknown members are ignored. Values are immutable
 * and thread-safe; codec work is linear in registration count and descriptions show at most three registrations.
 *
 * @param registrations copied ordered registrations
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspRegistrationParams(@NotNull @Unmodifiable List<LspRegistration> registrations) {

    /**
     * List codec preserving registration order and indexed failure paths.
     */
    @NotNull
    private static final JsonCodec<List<LspRegistration>> REGISTRATIONS = JsonCodecs.listOf(LspRegistration.CODEC);

    /**
     * Codec for the required registration list.
     */
    @NotNull
    public static final JsonCodec<LspRegistrationParams> CODEC =
            Wire.codec("LspRegistrationParams", LspRegistrationParams::encode, LspRegistrationParams::decode);

    /**
     * Copies registrations and rejects a null list or element.
     *
     * @throws NullPointerException if {@code registrations} or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspRegistrationParams {
        registrations = List.copyOf(Objects.requireNonNull(registrations, "registrations"));
    }

    /**
     * Encodes the ordered registration list.
     *
     * @param value parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspRegistrationParams value) {
        return JsonObject.builder().put("registrations", value.registrations, REGISTRATIONS).build();
    }

    /**
     * Decodes the required ordered registration list.
     *
     * @param json candidate JSON value
     * @return decoded parameters
     */
    @NotNull
    private static LspRegistrationParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspRegistrationParams(JsonFields.require(object, "registrations", REGISTRATIONS));
    }

    /**
     * Renders at most three registrations.
     *
     * @return bounded registration summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspRegistrationParams[registrations=" + Texts.list(this.registrations) + ']';
    }
}
