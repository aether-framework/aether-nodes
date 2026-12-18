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
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Represents the supported LSP {@code MarkupContent} form.
 *
 * <p>{@code kind} is the closed protocol {@code MarkupKind} spelling {@value #PLAINTEXT} or {@value #MARKDOWN}.
 * Content is retained verbatim and can be document-sized. Unknown object members are ignored. Values are immutable and
 * thread-safe; codec work is linear in value length and the description bounds rendered content.
 *
 * @param kind closed markup-kind spelling
 * @param value markup source text
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspMarkupContent(@NotNull String kind, @NotNull String value) {

    /**
     * Plain-text markup-kind spelling.
     */
    public static final String PLAINTEXT = "plaintext";

    /**
     * Markdown markup-kind spelling.
     */
    public static final String MARKDOWN = "markdown";

    /**
     * Codec for closed markup kind followed by required content.
     */
    @NotNull
    public static final JsonCodec<LspMarkupContent> CODEC =
            Wire.codec("LspMarkupContent", LspMarkupContent::encode, LspMarkupContent::decode);

    /**
     * Validates the closed kind and rejects missing content.
     *
     * @throws NullPointerException if {@code kind} or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not {@value #PLAINTEXT} or {@value #MARKDOWN}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspMarkupContent {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(value, "value");
        if (!PLAINTEXT.equals(kind) && !MARKDOWN.equals(kind)) {
            throw new IllegalArgumentException("kind must be in [plaintext, markdown]: " + kind);
        }
    }

    /**
     * Creates plain-text markup.
     *
     * @param value plain text
     * @return plain-text markup value
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static LspMarkupContent plainText(@NotNull final String value) {
        return new LspMarkupContent(PLAINTEXT, value);
    }

    /**
     * Creates Markdown markup.
     *
     * @param value Markdown source
     * @return Markdown markup value
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static LspMarkupContent markdown(@NotNull final String value) {
        return new LspMarkupContent(MARKDOWN, value);
    }

    /**
     * Encodes kind and value in protocol order.
     *
     * @param content markup content
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspMarkupContent content) {
        return JsonObject.builder().put("kind", content.kind).put("value", content.value).build();
    }

    /**
     * Decodes and validates the closed markup kind.
     *
     * @param json candidate JSON value
     * @return decoded markup content
     */
    @NotNull
    private static LspMarkupContent decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        final String kind = JsonFields.require(object, "kind", JsonCodecs.STRING);
        if (!PLAINTEXT.equals(kind) && !MARKDOWN.equals(kind)) {
            throw new JsonDecodeException(
                    "expected a MarkupKind in [plaintext, markdown], found " + Texts.text(kind)).within("kind");
        }
        return new LspMarkupContent(kind, JsonFields.require(object, "value", JsonCodecs.STRING));
    }

    /**
     * Renders markup with bounded content text.
     *
     * @return bounded markup summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspMarkupContent[kind=" + Texts.text(this.kind) + ", value=" + Texts.text(this.value) + ']';
    }
}
