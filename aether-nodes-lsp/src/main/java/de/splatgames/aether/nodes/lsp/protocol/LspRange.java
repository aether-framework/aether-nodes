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

package de.splatgames.aether.nodes.lsp.protocol;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies an LSP half-open document range using a start and end position.
 *
 * <p>The wire structure is {@code {"start":{"line":1,"character":2},"end":{"line":3,"character":4}}}.
 * No ordering constraint is imposed: reversed ranges remain representable as peer data. Unknown members are ignored.
 *
 * <h2>Thread safety</h2>
 * Values are immutable and thread-safe. Encoding and decoding are linear in the fixed-size JSON value.
 *
 * @param start the inclusive start position
 * @param end the exclusive end position
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LspPosition
 */
public record LspRange(@NotNull LspPosition start, @NotNull LspPosition end) {

    /**
     * Codec for required {@code start} and {@code end} members in protocol order.
     */
    @NotNull
    public static final JsonCodec<LspRange> CODEC = Wire.codec("LspRange", LspRange::encode, LspRange::decode);

    /**
     * Rejects missing endpoint values without imposing an ordering constraint.
     *
     * @throws NullPointerException if {@code start} or {@code end} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspRange {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
    }

    /**
     * Encodes both endpoints in protocol order.
     *
     * @param value the range
     * @return the JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspRange value) {
        return JsonObject.builder()
                .put("start", value.start, LspPosition.CODEC)
                .put("end", value.end, LspPosition.CODEC)
                .build();
    }

    /**
     * Decodes both required endpoint objects.
     *
     * @param json the candidate JSON value
     * @return the decoded range
     */
    @NotNull
    private static LspRange decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspRange(
                JsonFields.require(object, "start", LspPosition.CODEC),
                JsonFields.require(object, "end", LspPosition.CODEC));
    }
}
