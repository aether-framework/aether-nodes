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

package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.hint.LspInlayHint;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies the wire form of inlay hints and the data that ties a hint to a text.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class InlayHintConversionsTest {

    /**
     * Client that reads Markdown and resolves tooltips.
     */
    private static final String CAPABLE = "{\"textDocument\":{\"hover\":{\"contentFormat\":[\"markdown\"]},"
            + "\"inlayHint\":{\"resolveSupport\":{\"properties\":[\"tooltip\"]}}}}";

    /**
     * Client that reads Markdown and does not resolve anything.
     */
    private static final String MARKDOWN = "{\"textDocument\":{\"hover\":{\"contentFormat\":[\"markdown\"]}}}";

    @Test
    @DisplayName("every form of a hint has its members, and the end of a line stands for an offset inside its break")
    void writesHints() {
        assertThat(converted("ab\r\nc", CAPABLE,
                InlayHint.type(2, ": int"),
                InlayHint.parameter(3, "size:"),
                InlayHint.of(4, "= 6000").withPaddingBefore(),
                InlayHint.of(5, "end").withPaddingBefore().withPaddingAfter())).isEqualTo("""
                [{"position":{"line":0,"character":2},"label":": int","kind":1},\
                {"position":{"line":0,"character":2},"label":"size:","kind":2,"paddingRight":true},\
                {"position":{"line":1,"character":0},"label":"= 6000","paddingLeft":true},\
                {"position":{"line":1,"character":1},"label":"end","paddingLeft":true,"paddingRight":true}]""");
        assertThat(converted("", CAPABLE)).isEqualTo("[]");
    }

    @Test
    @DisplayName("tooltip and data fit what the client can read and resolve")
    void fitsClient() {
        final InlayHint complete = InlayHint.of(0, "a").withTooltip(Markup.markdown("**t**"));
        final InlayHint lazy = InlayHint.of(0, "a").withData("7");
        final InlayHint both = complete.withData("7");
        final String start = "[{\"position\":{\"line\":0,\"character\":0},\"label\":\"a\"";
        final String markdown = ",\"tooltip\":{\"kind\":\"markdown\",\"value\":\"**t**\"}";
        final String plain = ",\"tooltip\":\"**t**\"";
        final String data = ",\"data\":{\"an\":1,\"uri\":\"file:///a\",\"data\":\"7\",\"text\":3105,\"length\":2}";

        assertThat(converted("ab", CAPABLE, complete)).isEqualTo(start + markdown + "}]");
        assertThat(converted("ab", CAPABLE, lazy)).isEqualTo(start + data + "}]");
        assertThat(converted("ab", CAPABLE, both)).isEqualTo(start + markdown + data + "}]");
        assertThat(converted("ab", MARKDOWN, complete)).isEqualTo(start + markdown + "}]");
        assertThat(converted("ab", MARKDOWN, lazy)).isEqualTo(start + "}]");
        assertThat(converted("ab", MARKDOWN, both)).isEqualTo(start + markdown + "}]");
        assertThat(converted("ab", "{}", both)).isEqualTo(start + plain + "}]");
        assertThat(converted("ab", CAPABLE, InlayHint.of(0, "a").withTooltip(Markup.plaintext("t"))))
                .isEqualTo(start + ",\"tooltip\":\"t\"}]");
    }

    @Test
    @DisplayName("the data fits a text with the same hash and length only")
    void comparesTexts() {
        final InlayHintConversions.LazyTooltip lazy = InlayHintConversions.LazyTooltip.of(hint(
                "{\"an\":1,\"uri\":\"file:///a\",\"text\":3105,\"length\":2,\"data\":\"7\"}"));

        assertThat(lazy).isEqualTo(new InlayHintConversions.LazyTooltip("file:///a", 3105, 2, "7"));
        assertThat(lazy.isFor(SourceText.of("a", "ab"))).isTrue();
        assertThat(lazy.isFor(SourceText.of("a", "ba"))).as("other hash").isFalse();
        assertThat(lazy.isFor(SourceText.of("a", "\0ab"))).as("same hash, other length").isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "null", "7", "\"x\"", "[]", "{}",
            "{\"an\":2,\"uri\":\"file:///a\",\"text\":1,\"length\":2,\"data\":\"7\"}",
            "{\"an\":\"1\",\"uri\":\"file:///a\",\"text\":1,\"length\":2,\"data\":\"7\"}",
            "{\"uri\":\"file:///a\",\"text\":1,\"length\":2,\"data\":\"7\"}",
            "{\"an\":1,\"text\":1,\"length\":2,\"data\":\"7\"}",
            "{\"an\":1,\"uri\":null,\"text\":1,\"length\":2,\"data\":\"7\"}",
            "{\"an\":1,\"uri\":\"file:///a\",\"length\":2,\"data\":\"7\"}",
            "{\"an\":1,\"uri\":\"file:///a\",\"text\":1.5,\"length\":2,\"data\":\"7\"}",
            "{\"an\":1,\"uri\":\"file:///a\",\"text\":4294967297,\"length\":2,\"data\":\"7\"}",
            "{\"an\":1,\"uri\":\"file:///a\",\"text\":1,\"data\":\"7\"}",
            "{\"an\":1,\"uri\":\"file:///a\",\"text\":1,\"length\":2,\"data\":7}"})
    @DisplayName("data of another shape is not from this server")
    void rejectsForeignData(@NotNull final String data) {
        assertThat(InlayHintConversions.LazyTooltip.of(hint(data))).isNull();
    }

    @Test
    @DisplayName("a hint without data and data longer than any hint's are not from this server")
    void rejectsMissingAndLongData() {
        final String start = "{\"an\":1,\"uri\":\"file:///a\",\"text\":1,\"length\":2,\"data\":\"";
        assertThat(InlayHintConversions.LazyTooltip.of(JsonObject.empty())).isNull();
        assertThat(InlayHintConversions.LazyTooltip.of(hint(start + "x".repeat(4_096) + "\"}"))).isNotNull();
        assertThat(InlayHintConversions.LazyTooltip.of(hint(start + "x".repeat(4_097) + "\"}"))).isNull();
    }

    @Test
    @DisplayName("a cancelled request stops the conversion")
    void obeysCancellation() {
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertThatExceptionOfType(CancelledException.class).isThrownBy(() -> InlayHintConversions.hints(
                    List.of(InlayHint.of(0, "a")), "file:///a", positions("a"), ClientCapabilities.empty(),
                    source.token()));
        }
    }

    /**
     * Converts hints for one client and writes them.
     *
     * @param text text of the document
     * @param client client capabilities as JSON
     * @param hints hints of the document
     * @return compact JSON
     */
    @NotNull
    private static String converted(@NotNull final String text, @NotNull final String client,
                                    @NotNull final InlayHint... hints) {
        return Json.write(JsonCodecs.listOf(LspInlayHint.CODEC).encode(InlayHintConversions.hints(
                List.of(hints), "file:///a", positions(text),
                ClientCapabilities.of(JsonFields.requireObject(Json.parse(client))), Cancellation.NONE)));
    }

    /**
     * Creates a converter.
     *
     * @param text text of the document
     * @return position converter of the text
     */
    @NotNull
    private static PositionConverter positions(@NotNull final String text) {
        return PositionConverter.of(SourceText.of("a", text));
    }

    /**
     * Creates a raw hint with data.
     *
     * @param data data as JSON
     * @return raw hint
     */
    @NotNull
    private static JsonObject hint(@NotNull final String data) {
        return JsonObject.builder().put("data", Json.parse(data)).build();
    }
}
