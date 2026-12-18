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
package de.splatgames.aether.nodes.lsp.protocol.document;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies did-change notification ordering, copying, and nested failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspDidChangeParamsTest {

    @Test
    @DisplayName("did-change copies and preserves an ordered change list")
    void copiesOrderedChanges() {
        final List<LspContentChange> source = new ArrayList<>();
        source.add(new LspContentChange(null, "a"));
        final LspDidChangeParams value = new LspDidChangeParams(
                new LspVersionedTextDocumentIdentifier("file:///x", 2), source);
        source.add(new LspContentChange(null, "b"));
        final String json = "{\"textDocument\":{\"uri\":\"file:///x\",\"version\":2},"
                + "\"contentChanges\":[{\"text\":\"a\"}]}";

        assertAll(
                () -> assertThat(value.contentChanges()).containsExactly(new LspContentChange(null, "a")),
                () -> assertThatThrownBy(() -> value.contentChanges().add(new LspContentChange(null, "x")))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(Json.write(LspDidChangeParams.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspDidChangeParams.CODEC.decode(Json.parse(json))).isEqualTo(value));
    }

    @Test
    @DisplayName("did-change descriptions bound a document-sized identifier URI")
    void boundsDocumentSizedIdentifierUri() {
        final LspDidChangeParams value = new LspDidChangeParams(
                new LspVersionedTextDocumentIdentifier("x".repeat(1_000_000), 1), List.of());

        assertThat(value.toString()).hasSizeLessThan(450);
    }

    @Test
    @DisplayName("nested decode failure carries every content-change and range segment")
    void reportsNestedFailurePath() {
        final String json = "{\"textDocument\":{\"uri\":\"x\",\"version\":1},"
                + "\"contentChanges\":[{\"text\":\"ok\"},{\"range\":{"
                + "\"start\":{\"line\":0,\"character\":0},"
                + "\"end\":{\"line\":0,\"character\":-1}},\"text\":\"bad\"}]}";

        assertThatThrownBy(() -> LspDidChangeParams.CODEC.decode(Json.parse(json)))
                .isInstanceOf(JsonDecodeException.class)
                .hasMessage("expected an integer in [0, 2147483647], found -1 "
                        + "at /contentChanges/1/range/end/character");
    }
}
