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
 * Carries ordered file events in an LSP {@code workspace/didChangeWatchedFiles} notification.
 *
 * <p>The required list may be empty, preserves order, and is copied. Unknown members are ignored. Values are immutable
 * and thread-safe; codec work is linear in event count and descriptions show at most three events.
 *
 * @param changes copied ordered file events
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspDidChangeWatchedFilesParams(@NotNull @Unmodifiable List<LspFileEvent> changes) {

    /**
     * List codec preserving event order and indexed failure paths.
     */
    @NotNull
    private static final JsonCodec<List<LspFileEvent>> CHANGES = JsonCodecs.listOf(LspFileEvent.CODEC);

    /**
     * Codec for the required file-event list.
     */
    @NotNull
    public static final JsonCodec<LspDidChangeWatchedFilesParams> CODEC = Wire.codec(
            "LspDidChangeWatchedFilesParams",
            LspDidChangeWatchedFilesParams::encode,
            LspDidChangeWatchedFilesParams::decode);

    /**
     * Copies file events and rejects a null list or element.
     *
     * @throws NullPointerException if {@code changes} or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspDidChangeWatchedFilesParams {
        changes = List.copyOf(Objects.requireNonNull(changes, "changes"));
    }

    /**
     * Encodes the ordered file-event list.
     *
     * @param value parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspDidChangeWatchedFilesParams value) {
        return JsonObject.builder().put("changes", value.changes, CHANGES).build();
    }

    /**
     * Decodes the required ordered file-event list.
     *
     * @param json candidate JSON value
     * @return decoded parameters
     */
    @NotNull
    private static LspDidChangeWatchedFilesParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspDidChangeWatchedFilesParams(JsonFields.require(object, "changes", CHANGES));
    }

    /**
     * Renders at most three file events.
     *
     * @return bounded watched-files summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspDidChangeWatchedFilesParams[changes=" + Texts.list(this.changes) + ']';
    }
}
