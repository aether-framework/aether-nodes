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
package de.splatgames.aether.nodes.lsp.protocol.workspace;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies an LSP workspace folder by URI and display name.
 *
 * <p>The wire shape is {@code {"uri":"file:///workspace","name":"workspace"}}. URI text is retained verbatim and
 * unknown members are ignored. Values are immutable and thread-safe; codec work is linear in string lengths.
 *
 * @param uri exact workspace-folder URI text
 * @param name workspace-folder display name
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspWorkspaceFolder(@NotNull String uri, @NotNull String name) {

    /**
     * Codec for required URI and name members.
     */
    @NotNull
    public static final JsonCodec<LspWorkspaceFolder> CODEC =
            Wire.codec("LspWorkspaceFolder", LspWorkspaceFolder::encode, LspWorkspaceFolder::decode);

    /**
     * Rejects missing workspace-folder components.
     *
     * @throws NullPointerException if {@code uri} or {@code name} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspWorkspaceFolder {
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(name, "name");
    }

    /**
     * Encodes members in protocol order.
     *
     * @param value workspace folder
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspWorkspaceFolder value) {
        return JsonObject.builder().put("uri", value.uri).put("name", value.name).build();
    }

    /**
     * Decodes required workspace-folder members.
     *
     * @param json candidate JSON value
     * @return decoded workspace folder
     */
    @NotNull
    private static LspWorkspaceFolder decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspWorkspaceFolder(
                JsonFields.require(object, "uri", JsonCodecs.STRING),
                JsonFields.require(object, "name", JsonCodecs.STRING));
    }

    /**
     * Renders folder URI and display name through bounded JSON spellings.
     *
     * @return bounded workspace-folder summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspWorkspaceFolder[uri=" + Texts.text(this.uri) + ", name=" + Texts.text(this.name) + ']';
    }
}
