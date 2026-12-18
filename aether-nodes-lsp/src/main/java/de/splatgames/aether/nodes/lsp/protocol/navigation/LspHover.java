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
package de.splatgames.aether.nodes.lsp.protocol.navigation;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents the object-markup basis of an LSP {@code Hover} result.
 *
 * <p>Only the modern {@link LspMarkupContent} branch of the protocol's contents union is supported; legacy string and
 * marked-string array forms fail decoding. The optional range is omitted for Java null. Unknown members are ignored.
 * Values are immutable and thread-safe.
 *
 * @param contents required markup content
 * @param range optional source range to highlight
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspHover(@NotNull LspMarkupContent contents, @Nullable LspRange range) {

    /**
     * Codec for modern markup contents and an optional range.
     */
    @NotNull
    public static final JsonCodec<LspHover> CODEC = Wire.codec("LspHover", LspHover::encode, LspHover::decode);

    /**
     * Rejects missing markup content.
     *
     * @throws NullPointerException if {@code contents} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspHover {
        Objects.requireNonNull(contents, "contents");
    }

    /**
     * Encodes contents and an optional range in protocol order.
     *
     * @param value hover result
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspHover value) {
        return JsonObject.builder()
                .put("contents", value.contents, LspMarkupContent.CODEC)
                .putIfNotNull("range", value.range, LspRange.CODEC)
                .build();
    }

    /**
     * Decodes modern markup contents and an optional range.
     *
     * @param json candidate JSON value
     * @return decoded hover result
     */
    @NotNull
    private static LspHover decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspHover(
                JsonFields.require(object, "contents", LspMarkupContent.CODEC),
                JsonFields.find(object, "range", LspRange.CODEC));
    }
}
