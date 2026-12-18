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
package de.splatgames.aether.nodes.lsp.protocol.formatting;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies whole-document formatting parameters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspDocumentFormattingParamsTest {

    @Test
    @DisplayName("document formatting parameters round-trip required members")
    void roundTripsRequiredMembers() {
        final LspDocumentFormattingParams value = new LspDocumentFormattingParams(
                new LspTextDocumentIdentifier("file:///x"), options());
        final String json = "{\"textDocument\":{\"uri\":\"file:///x\"},"
                + "\"options\":{\"tabSize\":4,\"insertSpaces\":true}}";
        assertAll(
                () -> assertThat(Json.write(LspDocumentFormattingParams.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspDocumentFormattingParams.CODEC.decode(Json.parse(json))).isEqualTo(value));
    }

    @Test
    @DisplayName("document formatting parameters reject null required values")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullComponents() {
        final LspTextDocumentIdentifier document = new LspTextDocumentIdentifier("");
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspDocumentFormattingParams(null, options()))
                        .withMessage("textDocument"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspDocumentFormattingParams(document, null))
                        .withMessage("options"));
    }

    /**
     * Returns minimal valid formatting options.
     *
     * @return formatting options
     */
    @org.jetbrains.annotations.NotNull
    private static LspFormattingOptions options() {
        return new LspFormattingOptions(4, true, null, null, null, JsonObject.empty());
    }
}
