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
 * Carries raw server capabilities and optional identity in an LSP {@code InitializeResult}.
 *
 * <p>The required capabilities object is retained unchanged for later typed construction. A null {@code serverInfo} is
 * omitted and incoming JSON null is treated as absent. Unknown members are ignored. Values are immutable and
 * thread-safe; codec work is linear in the raw capabilities value.
 *
 * @param capabilities raw immutable server capabilities
 * @param serverInfo optional server identity
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspInitializeResult(@NotNull JsonObject capabilities, @Nullable LspServerInfo serverInfo) {

    /**
     * Codec for required capabilities and optional server identity.
     */
    @NotNull
    public static final JsonCodec<LspInitializeResult> CODEC =
            Wire.codec("LspInitializeResult", LspInitializeResult::encode, LspInitializeResult::decode);

    /**
     * Rejects a missing capabilities object.
     *
     * @throws NullPointerException if {@code capabilities} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspInitializeResult {
        Objects.requireNonNull(capabilities, "capabilities");
    }

    /**
     * Encodes capabilities and optional server identity.
     *
     * @param value initialization result
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspInitializeResult value) {
        return JsonObject.builder()
                .put("capabilities", value.capabilities)
                .putIfNotNull("serverInfo", value.serverInfo, LspServerInfo.CODEC)
                .build();
    }

    /**
     * Decodes required raw capabilities and optional-null server identity.
     *
     * @param json candidate JSON value
     * @return decoded initialization result
     */
    @NotNull
    private static LspInitializeResult decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspInitializeResult(
                JsonFields.require(object, "capabilities", Wire.OBJECT_CODEC),
                JsonFields.find(object, "serverInfo", LspServerInfo.CODEC));
    }
}
