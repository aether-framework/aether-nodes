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

package de.splatgames.aether.nodes.lsp.protocol.action;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Represents the supported basis of an LSP {@code CodeAction}: a titled change the user can pick.
 *
 * <p>An action has either an {@code edit} or {@code data} from which {@code codeAction/resolve} computes the edit; the
 * wire does not forbid other combinations, and neither does this value. The diagnostics an action resolves are raw
 * objects, because an answer repeats exactly what the client sent. They are omitted when empty. Commands, disabled
 * actions and tags are not represented. Unknown members are ignored.
 *
 * <p>Values are immutable and thread-safe. Codec and equality work is linear in the edit, the diagnostics and the data.
 *
 * @param title one-line text shown to the user
 * @param kind optional dot-separated action kind
 * @param diagnostics copied raw diagnostics the action resolves
 * @param isPreferred optional mark for the action an editor may run without a choice
 * @param edit optional change
 * @param data optional raw resolution data; a present JSON null may be retained
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record LspCodeAction(@NotNull String title,
        @Nullable String kind,
        @NotNull @Unmodifiable List<JsonObject> diagnostics,
        @Nullable Boolean isPreferred,
        @Nullable LspWorkspaceEdit edit,
        @Nullable JsonValue data) {

    /**
     * Codec for raw diagnostics.
     */
    @NotNull
    private static final JsonCodec<List<JsonObject>> DIAGNOSTICS = JsonCodecs.listOf(Wire.OBJECT_CODEC);

    /**
     * Codec for the required title and the represented optional members.
     */
    @NotNull
    public static final JsonCodec<LspCodeAction> CODEC =
            Wire.codec("LspCodeAction", LspCodeAction::encode, LspCodeAction::decode);

    /**
     * Copies the diagnostics and rejects a missing title.
     *
     * @throws NullPointerException if {@code title}, {@code diagnostics} or a diagnostic is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspCodeAction {
        Objects.requireNonNull(title, "title");
        diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
    }

    /**
     * Encodes the title and the present optional members in protocol order.
     *
     * @param value code action
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspCodeAction value) {
        return JsonObject.builder()
                .put("title", value.title)
                .putIfNotNull("kind", value.kind, JsonCodecs.STRING)
                .putIfNotNull("diagnostics", value.diagnostics.isEmpty() ? null : value.diagnostics, DIAGNOSTICS)
                .putIfNotNull("isPreferred", value.isPreferred, JsonCodecs.BOOLEAN)
                .putIfNotNull("edit", value.edit, LspWorkspaceEdit.CODEC)
                .putIfNotNull("data", value.data, JsonCodecs.RAW)
                .build();
    }

    /**
     * Decodes the required title and the represented optional members.
     *
     * @param json candidate JSON value
     * @return decoded code action
     */
    @NotNull
    private static LspCodeAction decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspCodeAction(
                JsonFields.require(object, "title", JsonCodecs.STRING),
                JsonFields.find(object, "kind", JsonCodecs.STRING),
                JsonFields.findOr(object, "diagnostics", DIAGNOSTICS, List.of()),
                JsonFields.find(object, "isPreferred", JsonCodecs.BOOLEAN),
                JsonFields.find(object, "edit", LspWorkspaceEdit.CODEC),
                JsonFields.find(object, "data", JsonCodecs.RAW));
    }

    /**
     * Compares every component with raw JSON value semantics.
     *
     * @param other candidate value
     * @return {@code true} for component-wise equality
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof LspCodeAction action
                && this.title.equals(action.title)
                && Objects.equals(this.kind, action.kind)
                && this.diagnostics.equals(action.diagnostics)
                && Objects.equals(this.isPreferred, action.isPreferred)
                && Objects.equals(this.edit, action.edit)
                && Objects.equals(this.data, action.data));
    }

    /**
     * Hashes every component without JSON enum singleton identity.
     *
     * @return deterministic component hash
     */
    @Override
    public int hashCode() {
        int result = this.title.hashCode();
        result = 31 * result + Objects.hashCode(this.kind);
        result = 31 * result + this.diagnostics.hashCode();
        result = 31 * result + Objects.hashCode(this.isPreferred);
        result = 31 * result + Objects.hashCode(this.edit);
        return 31 * result + Wire.hash(this.data);
    }

    /**
     * Renders kind and shape, never the title or an edit's text, which may quote the document.
     *
     * @return bounded action summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspCodeAction[kind=" + Texts.text(this.kind)
                + ", diagnostics=" + this.diagnostics.size()
                + ", isPreferred=" + this.isPreferred
                + ", edit=" + this.edit
                + ", data=" + (this.data != null) + ']';
    }
}
