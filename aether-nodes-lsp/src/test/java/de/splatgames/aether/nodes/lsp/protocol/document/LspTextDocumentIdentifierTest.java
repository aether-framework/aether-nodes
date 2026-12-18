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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies verbatim LSP text-document identifiers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspTextDocumentIdentifierTest {

    @Test
    @DisplayName("identifier retains any non-null URI spelling verbatim")
    void retainsUriVerbatim() {
        final LspTextDocumentIdentifier identifier = new LspTextDocumentIdentifier("FILE:///a/../b%20c");

        assertAll(
                () -> assertThat(identifier.uri()).isEqualTo("FILE:///a/../b%20c"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspTextDocumentIdentifier(null))
                        .withMessage("uri"));
    }

    @Test
    @DisplayName("codec ignores unknown members and writes only the URI")
    void codecRoundTrips() {
        final LspTextDocumentIdentifier value = LspTextDocumentIdentifier.CODEC.decode(
                Json.parse("{\"uri\":\"file:///x\",\"extra\":1}"));

        assertAll(
                () -> assertThat(value).isEqualTo(new LspTextDocumentIdentifier("file:///x")),
                () -> assertThat(Json.write(LspTextDocumentIdentifier.CODEC.encode(value)))
                        .isEqualTo("{\"uri\":\"file:///x\"}"));
    }

    @Test
    @DisplayName("identifier descriptions bound document-sized URIs")
    void boundsDocumentSizedUri() {
        final LspTextDocumentIdentifier identifier = new LspTextDocumentIdentifier("x".repeat(1_000_000));

        assertThat(identifier.toString()).hasSizeLessThan(400);
    }
}
