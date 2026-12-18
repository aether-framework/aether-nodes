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
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Identifies a zero-based position in an LSP text document.
 *
 * <p>The wire structure is {@code {"line":4,"character":2}}. Both values use the LSP {@code uinteger} range.
 * {@code character} counts UTF-16 code units, matching Java string offsets; it never counts Unicode code points.
 * Decoding ignores unknown object members and reports malformed members with their JSON pointer.
 *
 * <h2>Thread safety</h2>
 * Values are immutable and thread-safe. Encoding and decoding are linear in the fixed-size JSON value.
 *
 * @param line the zero-based line number
 * @param character the zero-based UTF-16 code-unit offset within the line
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LspRange
 */
public record LspPosition(@Range(from = 0, to = Integer.MAX_VALUE) int line,
        @Range(from = 0, to = Integer.MAX_VALUE) int character) {

    /**
     * Codec for the required {@code line} and {@code character} members in protocol order.
     */
    @NotNull
    public static final JsonCodec<LspPosition> CODEC =
            Wire.codec("LspPosition", LspPosition::encode, LspPosition::decode);

    /**
     * Validates both LSP unsigned integers.
     *
     * @throws IllegalArgumentException if {@code line} or {@code character} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspPosition {
        if (line < 0) {
            throw new IllegalArgumentException("line must be non-negative: " + line);
        }
        if (character < 0) {
            throw new IllegalArgumentException("character must be non-negative: " + character);
        }
    }

    /**
     * Encodes members in LSP declaration order.
     *
     * @param value the position
     * @return the two-member JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspPosition value) {
        return JsonObject.builder()
                .put("line", value.line)
                .put("character", value.character)
                .build();
    }

    /**
     * Decodes and validates both LSP unsigned integers before construction.
     *
     * @param json the candidate JSON value
     * @return the decoded position
     */
    @NotNull
    private static LspPosition decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspPosition(
                JsonFields.require(object, "line", JsonCodecs.UINT),
                JsonFields.require(object, "character", JsonCodecs.UINT));
    }

    /**
     * Compares both coordinates with record value semantics.
     *
     * @param other the candidate value
     * @return {@code true} for an equal position
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other
                || other instanceof LspPosition position
                && this.line == position.line
                && this.character == position.character;
    }

    /**
     * Mixes coordinates so dense line and character grids do not collapse into overlapping hash runs.
     *
     * @return the deterministic mixed coordinate hash
     */
    @Override
    public int hashCode() {
        return this.line * 0x9E3779B1 + this.character;
    }
}
