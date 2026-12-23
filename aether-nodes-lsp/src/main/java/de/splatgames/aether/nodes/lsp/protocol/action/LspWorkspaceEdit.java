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
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Represents an LSP {@code WorkspaceEdit}: text changes in one or several documents.
 *
 * <p>There are two forms. {@code {"documentChanges":[...]}} names the version each document must have, so a client
 * refuses an edit for a text that has changed since. {@code {"changes":{"file:///a":[...]}}} has no versions and is for
 * clients that do not declare {@code workspace.workspaceEdit.documentChanges}. An absent form is {@code null}; a value
 * with both is allowed on the wire, and a client then prefers the versioned one.
 *
 * <p>Creating, renaming and deleting files is not represented, so a {@code documentChanges} element of that kind is
 * rejected. Change annotations and unknown members are ignored. Values are immutable and thread-safe; codec work is
 * linear in the number of edits.
 *
 * @param changes copied edits by document URI in insertion order, or {@code null} when absent
 * @param documentChanges copied versioned edits in protocol order, or {@code null} when absent
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record LspWorkspaceEdit(@Nullable @Unmodifiable Map<String, List<LspTextEdit>> changes,
        @Nullable @Unmodifiable List<LspTextDocumentEdit> documentChanges) {

    /**
     * Codec for ordered text edits.
     */
    @NotNull
    private static final JsonCodec<List<LspTextEdit>> EDITS = JsonCodecs.listOf(LspTextEdit.CODEC);

    /**
     * Codec for edits by document URI.
     */
    @NotNull
    private static final JsonCodec<Map<String, List<LspTextEdit>>> CHANGES = Wire.codec(
            "WorkspaceEdit.changes", LspWorkspaceEdit::encodeChanges, LspWorkspaceEdit::decodeChanges);

    /**
     * Codec for versioned document edits.
     */
    @NotNull
    private static final JsonCodec<List<LspTextDocumentEdit>> DOCUMENT_CHANGES =
            JsonCodecs.listOf(LspTextDocumentEdit.CODEC);

    /**
     * Codec for the two optional forms.
     */
    @NotNull
    public static final JsonCodec<LspWorkspaceEdit> CODEC =
            Wire.codec("LspWorkspaceEdit", LspWorkspaceEdit::encode, LspWorkspaceEdit::decode);

    /**
     * Copies both forms.
     *
     * @throws NullPointerException if a URI, a list or an edit is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspWorkspaceEdit {
        if (changes != null) {
            final Map<String, List<LspTextEdit>> copy = LinkedHashMap.newLinkedHashMap(changes.size());
            for (final Map.Entry<String, List<LspTextEdit>> entry : changes.entrySet()) {
                copy.put(Objects.requireNonNull(entry.getKey(), "changes key"), List.copyOf(entry.getValue()));
            }
            changes = Collections.unmodifiableMap(copy);
        }
        documentChanges = documentChanges == null ? null : List.copyOf(documentChanges);
    }

    /**
     * Encodes the present forms in protocol order.
     *
     * @param value workspace edit
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspWorkspaceEdit value) {
        return JsonObject.builder()
                .putIfNotNull("changes", value.changes, CHANGES)
                .putIfNotNull("documentChanges", value.documentChanges, DOCUMENT_CHANGES)
                .build();
    }

    /**
     * Decodes the present forms.
     *
     * @param json candidate JSON value
     * @return decoded workspace edit
     */
    @NotNull
    private static LspWorkspaceEdit decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspWorkspaceEdit(
                JsonFields.find(object, "changes", CHANGES),
                JsonFields.find(object, "documentChanges", DOCUMENT_CHANGES));
    }

    /**
     * Encodes edits by document URI in map order.
     *
     * @param value edits by URI
     * @return JSON object with one member for each document
     */
    @NotNull
    private static JsonValue encodeChanges(@NotNull final Map<String, List<LspTextEdit>> value) {
        final JsonObject.Builder result = JsonObject.builder();
        for (final Map.Entry<String, List<LspTextEdit>> entry : value.entrySet()) {
            result.put(entry.getKey(), entry.getValue(), EDITS);
        }
        return result.build();
    }

    /**
     * Decodes edits by document URI in member order.
     *
     * @param json candidate JSON value
     * @return edits by URI
     */
    @NotNull
    private static Map<String, List<LspTextEdit>> decodeChanges(@NotNull final JsonValue json) {
        final Map<String, List<LspTextEdit>> result = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonValue> member : JsonFields.requireObject(json).members().entrySet()) {
            try {
                result.put(member.getKey(), EDITS.decode(member.getValue()));
            } catch (final JsonDecodeException failure) {
                throw failure.within(member.getKey());
            }
        }
        return result;
    }

    /**
     * Renders the number of changed documents, never their text.
     *
     * @return bounded edit summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspWorkspaceEdit[changes=" + (this.changes == null ? "none" : this.changes.size())
                + ", documentChanges=" + (this.documentChanges == null ? "none" : this.documentChanges.size()) + ']';
    }
}
