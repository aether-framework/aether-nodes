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
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes a created, changed, or deleted file in an LSP watched-files notification.
 *
 * <p>The wire shape is {@code {"uri":"file:///a","type":1}}. URI text stays verbatim and the closed
 * {@code FileChangeType} range is validated. Unknown members are ignored. Values are immutable and thread-safe.
 *
 * @param uri exact changed-resource URI text
 * @param type one of {@link #CREATED}, {@link #CHANGED}, or {@link #DELETED}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspFileEvent(@NotNull String uri, @Range(from = 1, to = 3) int type) {

    /**
     * Wire value for a created resource.
     */
    public static final int CREATED = 1;

    /**
     * Wire value for a changed resource.
     */
    public static final int CHANGED = 2;

    /**
     * Wire value for a deleted resource.
     */
    public static final int DELETED = 3;

    /**
     * Codec validating the closed file-change type before construction.
     */
    @NotNull
    public static final JsonCodec<LspFileEvent> CODEC =
            Wire.codec("LspFileEvent", LspFileEvent::encode, LspFileEvent::decode);

    /**
     * Rejects a missing URI or type outside the closed range.
     *
     * @throws NullPointerException if {@code uri} is {@code null}
     * @throws IllegalArgumentException if {@code type} is outside {@code 1..3}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspFileEvent {
        Objects.requireNonNull(uri, "uri");
        if (type < CREATED || type > DELETED) {
            throw new IllegalArgumentException("type must be in [1, 3]: " + type);
        }
    }

    /**
     * Encodes URI and closed file-change type.
     *
     * @param value file event
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspFileEvent value) {
        return JsonObject.builder().put("uri", value.uri).put("type", value.type).build();
    }

    /**
     * Decodes URI and validates the closed file-change type before construction.
     *
     * @param json candidate JSON value
     * @return decoded file event
     */
    @NotNull
    private static LspFileEvent decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspFileEvent(
                JsonFields.require(object, "uri", JsonCodecs.STRING),
                Wire.requireIntIn(object, "type", CREATED, DELETED, "FileChangeType"));
    }

    /**
     * Renders the changed-resource URI through its bounded JSON spelling.
     *
     * @return bounded file-event summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspFileEvent[uri=" + Texts.text(this.uri) + ", type=" + this.type + ']';
    }
}
