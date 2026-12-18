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
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Identifies an LSP server by name and optional version.
 *
 * <p>The 3.17 inline literal and 3.18 {@code ServerInfo} structure share the shape
 * {@code {"name":"server","version":"1.0"}}. A null version is omitted and incoming JSON null is treated as absent.
 * Unknown members are ignored. Values are immutable and thread-safe; codec work is linear in string lengths.
 *
 * @param name server display name
 * @param version optional server version text
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspServerInfo(@NotNull String name, @Nullable String version) {

    /**
     * Codec for required name and omitted-when-null version.
     */
    @NotNull
    public static final JsonCodec<LspServerInfo> CODEC =
            Wire.codec("LspServerInfo", LspServerInfo::encode, LspServerInfo::decode);

    /**
     * Rejects a missing server name.
     *
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspServerInfo {
        Objects.requireNonNull(name, "name");
    }

    /**
     * Encodes server information in protocol order.
     *
     * @param value server information
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspServerInfo value) {
        return JsonObject.builder()
                .put("name", value.name)
                .putIfNotNull("version", value.version, JsonCodecs.STRING)
                .build();
    }

    /**
     * Decodes required name and optional-null version.
     *
     * @param json candidate JSON value
     * @return decoded server information
     */
    @NotNull
    private static LspServerInfo decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspServerInfo(
                JsonFields.require(object, "name", JsonCodecs.STRING),
                JsonFields.find(object, "version", JsonCodecs.STRING));
    }
}
