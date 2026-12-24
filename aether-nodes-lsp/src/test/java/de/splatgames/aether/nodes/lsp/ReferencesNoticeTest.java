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

package de.splatgames.aether.nodes.lsp;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.navigation.References;
import de.splatgames.aether.nodes.ide.navigation.ReferencesProvider;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspReferenceParams;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the user reads what a language says about its references.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class ReferencesNoticeTest {

    /**
     * Primary document.
     */
    @NotNull
    private static final String URI = "file:///ws/a.tiny";

    @Test
    @DisplayName("the notice of an answer is shown once, and an answer without one or without a document shows none")
    void showsNotice() {
        try (LspTestClient client = start()) {
            client.open(URI, "tiny", "quiet");
            assertThat(JsonCodecs.listOf(LspLocation.CODEC).decode(references(client, URI))).hasSize(1);
            assertThat(references(client, "file:///ws/unknown.tiny")).isEqualTo(JsonNull.INSTANCE);

            client.change(URI, List.of(new LspContentChange(null, "key")));
            assertThat(JsonCodecs.listOf(LspLocation.CODEC).decode(references(client, URI))).hasSize(1);
            assertThat(Json.write(client.awaitNotification("window/showMessage").params()))
                    .isEqualTo("{\"type\":3,\"message\":\"code that reads the key is not searched\"}");
            assertThat(client.notifications()).extracting(RpcNotification::method)
                    .containsOnlyOnce("window/showMessage");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Asks for the references at the start of a document.
     *
     * @param client initialized client
     * @param uri document
     * @return raw result
     */
    @NotNull
    private static JsonValue references(@NotNull final LspTestClient client, @NotNull final String uri) {
        return client.request("textDocument/references", LspReferenceParams.CODEC.encode(new LspReferenceParams(
                new LspTextDocumentIdentifier(uri), new LspPosition(0, 0), true)));
    }

    /**
     * Starts and initializes a server whose references carry a notice for every text but {@code quiet}.
     *
     * @return initialized client owned by the caller
     */
    @NotNull
    private static LspTestClient start() {
        final LspTestClient result = LspTestClient.start(LanguageServer.builder(LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .references(new NoticingProvider())
                .build()));
        try {
            result.initialize(ClientCapabilityPresets.vscodeLike());
            return result;
        } catch (final RuntimeException | AssertionError failure) {
            result.close();
            throw failure;
        }
    }

    /**
     * Finds the first character and tells what it has not searched.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class NoticingProvider implements ReferencesProvider {

        /**
         * Finds the first character.
         *
         * @param context file context
         * @param offset ignored caret
         * @param includeDeclaration ignored flag
         * @return one place
         */
        @NotNull
        @Override
        public List<FileRange> references(@NotNull final FeatureContext context, final int offset,
                                          final boolean includeDeclaration) {
            return List.of(new FileRange(context.file(), TextRange.of(0, 1)));
        }

        /**
         * Adds a notice unless the text is {@code quiet}.
         *
         * @param context file context
         * @param offset the caret
         * @param includeDeclaration the flag
         * @return one place, with a notice or without
         */
        @NotNull
        @Override
        public References find(@NotNull final FeatureContext context, final int offset,
                               final boolean includeDeclaration) {
            final References found = References.of(this.references(context, offset, includeDeclaration));
            return context.text().asString().equals("quiet") ? found
                    : found.withNotice("code that reads the key is not searched");
        }
    }
}
