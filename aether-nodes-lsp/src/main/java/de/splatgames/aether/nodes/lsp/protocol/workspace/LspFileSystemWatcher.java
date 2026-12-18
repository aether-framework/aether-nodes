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
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes one LSP watched-file glob and optional custom watch-kind bit mask.
 *
 * <p>Only the string {@code Pattern} form of {@code globPattern} is represented; a relative-pattern object is rejected.
 * A null {@code kind} is omitted and means the protocol default 7 (create, change, and delete), but is not
 * substituted in
 * the Java value. Any LSP {@code uinteger} kind is accepted because {@code WatchKind} supports custom values. Unknown
 * members are ignored. Values are immutable and thread-safe.
 *
 * @param globPattern glob pattern string
 * @param kind optional non-negative custom watch-kind mask; {@code null} means protocol default 7
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspFileSystemWatcher(@NotNull String globPattern, @Nullable Integer kind) {

    /**
     * Codec for required string glob and optional custom unsigned kind.
     */
    @NotNull
    public static final JsonCodec<LspFileSystemWatcher> CODEC =
            Wire.codec("LspFileSystemWatcher", LspFileSystemWatcher::encode, LspFileSystemWatcher::decode);

    /**
     * Rejects a missing glob or negative custom kind.
     *
     * @throws NullPointerException if {@code globPattern} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspFileSystemWatcher {
        Objects.requireNonNull(globPattern, "globPattern");
        if (kind != null && kind < 0) {
            throw new IllegalArgumentException("kind must be non-negative: " + kind);
        }
    }

    /**
     * Encodes the glob and omits a Java-null kind.
     *
     * @param value watcher
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspFileSystemWatcher value) {
        return JsonObject.builder()
                .put("globPattern", value.globPattern)
                .putIfNotNull("kind", value.kind, JsonCodecs.UINT)
                .build();
    }

    /**
     * Decodes the string glob and optional custom unsigned kind.
     *
     * @param json candidate JSON value
     * @return decoded watcher
     */
    @NotNull
    private static LspFileSystemWatcher decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspFileSystemWatcher(
                JsonFields.require(object, "globPattern", JsonCodecs.STRING),
                Wire.findIntIn(object, "kind", 0, Integer.MAX_VALUE, "WatchKind"));
    }
}
