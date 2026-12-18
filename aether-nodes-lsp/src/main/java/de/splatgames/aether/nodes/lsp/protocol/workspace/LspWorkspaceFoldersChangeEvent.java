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
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Carries ordered workspace folders added to and removed from an LSP session.
 *
 * <p>Both lists are required, may be empty, preserve client order and are copied. Unknown wire members are ignored.
 * Values are immutable and thread-safe; codec work is linear in the number and length of folder descriptions.
 *
 * @param added copied folders added to the workspace
 * @param removed copied folders removed from the workspace
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspWorkspaceFoldersChangeEvent(@NotNull @Unmodifiable List<LspWorkspaceFolder> added,
        @NotNull @Unmodifiable List<LspWorkspaceFolder> removed) {

    /**
     * List codec preserving folder order.
     */
    @NotNull
    private static final JsonCodec<List<LspWorkspaceFolder>> FOLDERS = JsonCodecs.listOf(LspWorkspaceFolder.CODEC);

    /**
     * Codec for both required folder lists.
     */
    @NotNull
    public static final JsonCodec<LspWorkspaceFoldersChangeEvent> CODEC = Wire.codec(
            "LspWorkspaceFoldersChangeEvent",
            LspWorkspaceFoldersChangeEvent::encode,
            LspWorkspaceFoldersChangeEvent::decode);

    /**
     * Copies both folder lists and rejects null elements.
     *
     * @throws NullPointerException if a list or element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspWorkspaceFoldersChangeEvent {
        added = List.copyOf(Objects.requireNonNull(added, "added"));
        removed = List.copyOf(Objects.requireNonNull(removed, "removed"));
    }

    /**
     * Encodes members in protocol order.
     *
     * @param value workspace-folder event
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspWorkspaceFoldersChangeEvent value) {
        return JsonObject.builder()
                .put("added", value.added, FOLDERS)
                .put("removed", value.removed, FOLDERS)
                .build();
    }

    /**
     * Decodes both required lists.
     *
     * @param json candidate JSON value
     * @return decoded event
     */
    @NotNull
    private static LspWorkspaceFoldersChangeEvent decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspWorkspaceFoldersChangeEvent(
                JsonFields.require(object, "added", FOLDERS),
                JsonFields.require(object, "removed", FOLDERS));
    }

    /**
     * Renders at most three entries from each list.
     *
     * @return bounded event summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspWorkspaceFoldersChangeEvent[added=" + Texts.list(this.added)
                + ", removed=" + Texts.list(this.removed) + ']';
    }
}
