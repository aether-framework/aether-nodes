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
package de.splatgames.aether.nodes.lsp.protocol.lifecycle;

import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.SyntaxProvider;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspTestLanguage;
import de.splatgames.aether.nodes.lsp.protocol.MetaModel;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Tests core server capability construction and meta-model conformance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ServerCapabilitiesBuilderTest {

    @Test
    @DisplayName("core capabilities have deterministic protocol member order")
    void buildsLiteralCapabilities() {
        final LanguageFeatures features = LspTestLanguage.features();
        final ServerCapabilitiesBuilder builder = ServerCapabilitiesBuilder.of(
                features, ClientCapabilities.empty());
        final JsonObject first = builder.build();
        final JsonObject second = builder.build();

        assertThat(Json.write(first)).isEqualTo("""
                {"positionEncoding":"utf-16","textDocumentSync":{"openClose":true,"change":2},\
                "selectionRangeProvider":true,"workspace":{"workspaceFolders":{"supported":true,\
                "changeNotifications":true}}}"""
                .replace("\\\n", ""));
        assertThat(second).isEqualTo(first).isNotSameAs(first);
        assertThat(builder).hasToString("ServerCapabilitiesBuilder[language=tiny]");

        final JsonObject type = JsonObject.builder()
                .put("kind", "reference")
                .put("name", "ServerCapabilities")
                .build();
        assertThat(MetaModel.v317().check(first, type, "")).isEmpty();
        assertThat(MetaModel.v317().postBaselinePaths(first, type)).isEmpty();
        assertThat(MetaModel.v318().check(first, type, "")).isEmpty();
        assertThat(MetaModel.v318().postBaselinePaths(first, type)).isEmpty();
    }

    @Test
    @DisplayName("highlighting advertises full and range semantic tokens with the complete legend")
    void buildsSemanticTokenCapabilities() {
        final JsonObject capabilities = ServerCapabilitiesBuilder.of(
                LspTestLanguage.highlightingFeatures(), ClientCapabilities.empty()).build();
        final String expected = "{\"positionEncoding\":\"utf-16\","
                + "\"textDocumentSync\":{\"openClose\":true,\"change\":2},"
                + "\"selectionRangeProvider\":true,"
                + "\"semanticTokensProvider\":{\"legend\":{\"tokenTypes\":["
                + "\"namespace\",\"type\",\"class\",\"enum\",\"interface\",\"struct\","
                + "\"typeParameter\",\"parameter\",\"variable\",\"property\",\"enumMember\","
                + "\"event\",\"function\",\"method\",\"macro\",\"keyword\",\"modifier\","
                + "\"comment\",\"string\",\"number\",\"regexp\",\"operator\",\"decorator\",\"label\"],"
                + "\"tokenModifiers\":[\"declaration\",\"definition\",\"readonly\",\"static\","
                + "\"deprecated\",\"abstract\",\"async\",\"modification\",\"documentation\","
                + "\"defaultLibrary\"]},\"range\":true,\"full\":true},"
                + "\"workspace\":{\"workspaceFolders\":{\"supported\":true,"
                + "\"changeNotifications\":true}}}";
        final JsonObject type = JsonObject.builder()
                .put("kind", "reference")
                .put("name", "ServerCapabilities")
                .build();

        assertThat(Json.write(capabilities)).isEqualTo(expected);
        assertThat(MetaModel.v317().check(capabilities, type, "")).isEmpty();
        assertThat(MetaModel.v317().postBaselinePaths(capabilities, type)).isEmpty();
        assertThat(MetaModel.v318().check(capabilities, type, "")).isEmpty();
        assertThat(MetaModel.v318().postBaselinePaths(capabilities, type)).isEmpty();
    }

    @Test
    @DisplayName("completion is announced after synchronization with its sorted trigger characters")
    void buildsCompletionCapabilities() {
        final JsonObject capabilities = ServerCapabilitiesBuilder.of(
                LspTestLanguage.completionFeatures(), ClientCapabilities.empty()).build();
        final JsonObject type = JsonObject.builder()
                .put("kind", "reference")
                .put("name", "ServerCapabilities")
                .build();

        assertThat(Json.write(capabilities)).isEqualTo("{\"positionEncoding\":\"utf-16\","
                + "\"textDocumentSync\":{\"openClose\":true,\"change\":2},"
                + "\"completionProvider\":{\"triggerCharacters\":[\"#\",\".\",\"[\"],\"resolveProvider\":true},"
                + "\"selectionRangeProvider\":true,"
                + "\"workspace\":{\"workspaceFolders\":{\"supported\":true,"
                + "\"changeNotifications\":true}}}");
        assertThat(MetaModel.v317().check(capabilities, type, "")).isEmpty();
        assertThat(MetaModel.v318().check(capabilities, type, "")).isEmpty();
    }

    @Test
    @DisplayName("signature help is announced with its characters, and an empty set is left out")
    void buildsSignatureHelpCapabilities() {
        final LanguageFeatures.Builder features = LanguageFeatures.builder("tiny")
                .syntax(LspTestLanguage.features().syntaxProvider());
        final JsonObject full = ServerCapabilitiesBuilder.of(features.signatureHelp(
                (context, offset, trigger) -> null, Set.of(',', '('), Set.of(')')).build(),
                ClientCapabilities.empty()).build();
        final JsonObject plain = ServerCapabilitiesBuilder.of(features.signatureHelp(
                (context, offset, trigger) -> null, Set.of()).build(), ClientCapabilities.empty()).build();
        final JsonObject type = JsonObject.builder().put("kind", "reference").put("name", "ServerCapabilities").build();

        assertThat(Json.write(full.require("signatureHelpProvider"))).isEqualTo(
                "{\"triggerCharacters\":[\"(\",\",\"],\"retriggerCharacters\":[\")\"]}");
        assertThat(Json.write(plain.require("signatureHelpProvider"))).isEqualTo("{}");
        assertThat(MetaModel.v317().check(full, type, "")).isEmpty();
        assertThat(MetaModel.v318().check(full, type, "")).isEmpty();
    }

    @Test
    @DisplayName("registered structure, navigation and formatting providers advertise protocol members in order")
    void buildsLanguageFeatureCapabilities() {
        final JsonObject capabilities = ServerCapabilitiesBuilder.of(
                LspTestLanguage.allFeatures(), ClientCapabilities.empty()).build();
        final String expected = "{\"positionEncoding\":\"utf-16\","
                + "\"textDocumentSync\":{\"openClose\":true,\"change\":2},"
                + "\"hoverProvider\":true,\"definitionProvider\":true,\"referencesProvider\":true,"
                + "\"documentHighlightProvider\":true,"
                + "\"documentSymbolProvider\":true,\"documentLinkProvider\":{\"resolveProvider\":false},"
                + "\"documentFormattingProvider\":true,\"documentRangeFormattingProvider\":true,"
                + "\"foldingRangeProvider\":true,\"selectionRangeProvider\":true,"
                + "\"workspace\":{\"workspaceFolders\":{\"supported\":true,"
                + "\"changeNotifications\":true}}}";
        final JsonObject type = JsonObject.builder()
                .put("kind", "reference")
                .put("name", "ServerCapabilities")
                .build();

        assertThat(Json.write(capabilities)).isEqualTo(expected);
        assertThat(MetaModel.v317().check(capabilities, type, "")).isEmpty();
        assertThat(MetaModel.v317().postBaselinePaths(capabilities, type)).isEmpty();
        assertThat(MetaModel.v318().check(capabilities, type, "")).isEmpty();
        assertThat(MetaModel.v318().postBaselinePaths(capabilities, type)).isEmpty();
    }

    @Test
    @DisplayName("document highlights are advertised for a highlight provider or references, and only then")
    void advertisesDocumentHighlights() {
        final SyntaxProvider syntax = LspTestLanguage.features().syntaxProvider();
        final LanguageFeatures referencesOnly = LanguageFeatures.builder("tiny")
                .syntax(syntax)
                .references((context, offset, includeDeclaration) -> List.of())
                .build();
        final LanguageFeatures highlightsOnly = LanguageFeatures.builder("tiny")
                .syntax(syntax)
                .documentHighlights((context, offset) -> List.of())
                .build();
        final LanguageFeatures hoverOnly = LanguageFeatures.builder("tiny")
                .syntax(syntax)
                .hover((context, offset) -> null)
                .build();
        final JsonObject type = JsonObject.builder()
                .put("kind", "reference")
                .put("name", "ServerCapabilities")
                .build();

        for (final LanguageFeatures features : List.of(referencesOnly, highlightsOnly)) {
            final JsonObject capabilities = ServerCapabilitiesBuilder.of(features, ClientCapabilities.empty()).build();
            assertThat(Json.write(capabilities.require("documentHighlightProvider"))).isEqualTo("true");
            assertThat(MetaModel.v317().check(capabilities, type, "")).isEmpty();
            assertThat(MetaModel.v317().postBaselinePaths(capabilities, type)).isEmpty();
        }
        assertThat(ServerCapabilitiesBuilder.of(hoverOnly, ClientCapabilities.empty()).build()
                .find("documentHighlightProvider")).isNull();
        assertThat(ServerCapabilitiesBuilder.of(LspTestLanguage.features(), ClientCapabilities.empty()).build()
                .find("documentHighlightProvider")).isNull();
    }

    @Test
    @DisplayName("code actions follow document symbols, with sorted kinds and late edits only when both sides can")
    void buildsCodeActionCapabilities() {
        final ClientCapabilities capable = ClientCapabilities.of(ClientCapabilityPresets.vscodeLike());

        final JsonObject registered = ServerCapabilitiesBuilder.of(
                LspTestLanguage.codeActionFeatures(), capable).build();
        assertThat(Json.write(registered.require("codeActionProvider"))).isEqualTo("{\"codeActionKinds\":"
                + "[\"quickfix\",\"refactor.rewrite\",\"source.fixAll\"],\"resolveProvider\":true}");
        final JsonObject all = ServerCapabilitiesBuilder.of(LspTestLanguage.allFeatures(), capable).build();
        assertThat(Json.write(all.require("codeActionProvider")))
                .isEqualTo("{\"codeActionKinds\":[\"quickfix\"],\"resolveProvider\":false}");
        assertThat(all.members().keySet()).containsSequence(
                "documentSymbolProvider", "codeActionProvider", "documentLinkProvider");
        assertThat(ServerCapabilitiesBuilder.of(LspTestLanguage.codeActionFeatures(), ClientCapabilities.empty())
                .build().has("codeActionProvider")).isFalse();
    }

    @Test
    @DisplayName("rename follows range formatting and names the check only to a client that knows it")
    void buildsRenameCapability() {
        final JsonObject plain = ServerCapabilitiesBuilder.of(
                LspTestLanguage.renameFeatures(), ClientCapabilities.empty()).build();
        final JsonObject capable = ServerCapabilitiesBuilder.of(LspTestLanguage.renameFeatures(),
                ClientCapabilities.of(ClientCapabilityPresets.vscodeLike())).build();

        assertThat(Json.write(plain.require("renameProvider"))).isEqualTo("true");
        assertThat(Json.write(capable.require("renameProvider"))).isEqualTo("{\"prepareProvider\":true}");
        assertThat(capable.members().keySet()).containsSequence(
                "codeActionProvider", "renameProvider", "selectionRangeProvider");
    }

    @Test
    @DisplayName("inlay hints follow the semantic tokens and announce late tooltips to a client that asks for them")
    void buildsInlayHintCapability() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(LspTestLanguage.features().syntaxProvider())
                .semanticHighlighting((context, range, sink) -> {
                })
                .inlayHints((context, range) -> List.of())
                .build();
        final JsonObject plain = ServerCapabilitiesBuilder.of(features, ClientCapabilities.empty()).build();
        final JsonObject capable = ServerCapabilitiesBuilder.of(features,
                ClientCapabilities.of(ClientCapabilityPresets.vscodeLike())).build();

        assertThat(Json.write(plain.require("inlayHintProvider"))).isEqualTo("{\"resolveProvider\":false}");
        assertThat(Json.write(capable.require("inlayHintProvider"))).isEqualTo("{\"resolveProvider\":true}");
        assertThat(capable.members().keySet()).containsSequence(
                "selectionRangeProvider", "semanticTokensProvider", "inlayHintProvider", "workspace");
        assertThat(ServerCapabilitiesBuilder.of(LspTestLanguage.allFeatures(), ClientCapabilities.empty())
                .build().has("inlayHintProvider")).isFalse();
    }

    @Test
    @DisplayName("capability builder rejects missing feature and client values")
    void rejectsNullInputs() {
        assertThatNullPointerException()
                .isThrownBy(() -> ServerCapabilitiesBuilder.of(null, ClientCapabilities.empty()))
                .withMessage("features");
        assertThatNullPointerException()
                .isThrownBy(() -> ServerCapabilitiesBuilder.of(LspTestLanguage.features(), null))
                .withMessage("client");
    }
}
