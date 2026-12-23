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

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies client-capability path and feature queries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClientCapabilitiesTest {

    @Test
    @DisplayName("find distinguishes JSON null and stops at absent or non-object members")
    void findWalksObjects() {
        final ClientCapabilities capabilities = capabilities("""
                {"a":{"b":null},"textDocument":[],"truth":"true","yes":true,"no":false,"number":1}
                """);

        assertAll(
                () -> assertThat(capabilities.find("a.b")).isSameAs(JsonNull.INSTANCE),
                () -> assertThat(capabilities.find("a.missing")).isNull(),
                () -> assertThat(capabilities.find("textDocument.hover")).isNull(),
                () -> assertThat(capabilities.flag("truth")).isFalse(),
                () -> assertThat(capabilities.flag("yes")).isTrue(),
                () -> assertThat(capabilities.flag("no")).isFalse(),
                () -> assertThat(capabilities.flag("number")).isFalse());
    }

    @Test
    @DisplayName("find rejects every empty path segment")
    void findRejectsInvalidPaths() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClientCapabilities.empty().find(null))
                        .withMessage("dottedPath"),
                () -> assertInvalidPath(""),
                () -> assertInvalidPath("a..b"),
                () -> assertInvalidPath(".a"),
                () -> assertInvalidPath("a."));
    }

    @Test
    @DisplayName("shape-sensitive feature checks require exact supported forms")
    void supportsShapeSensitiveFeatures() {
        assertAll(
                () -> assertThat(capabilities("""
                        {"textDocument":{"hover":{"contentFormat":["plaintext","markdown"]}}}
                        """).supports(ProtocolFeature.HOVER_MARKDOWN)).isTrue(),
                () -> assertThat(capabilities("""
                        {"textDocument":{"hover":{"contentFormat":["Markdown"]}}}
                        """).supports(ProtocolFeature.HOVER_MARKDOWN)).isFalse(),
                () -> assertThat(capabilities("""
                        {"textDocument":{"hover":{"contentFormat":"markdown"}}}
                        """).supports(ProtocolFeature.HOVER_MARKDOWN)).isFalse(),
                () -> assertThat(capabilities("""
                        {"textDocument":{"publishDiagnostics":{"tagSupport":{"valueSet":[1]}}}}
                        """).supports(ProtocolFeature.DIAGNOSTIC_TAGS)).isTrue(),
                () -> assertThat(capabilities("""
                        {"textDocument":{"publishDiagnostics":{"tagSupport":{"valueSet":[]}}}}
                        """).supports(ProtocolFeature.DIAGNOSTIC_TAGS)).isFalse(),
                () -> assertThat(capabilities("""
                        {"textDocument":{"publishDiagnostics":{"tagSupport":{}}}}
                        """).supports(ProtocolFeature.DIAGNOSTIC_TAGS)).isFalse(),
                () -> assertThat(capabilities("""
                        {"textDocument":{"publishDiagnostics":{"tagSupport":true}}}
                        """).supports(ProtocolFeature.DIAGNOSTIC_TAGS)).isFalse());
    }

    @Test
    @DisplayName("capability values compare, hash, and render from their raw object")
    void valueMethodsUseRawCapabilities() {
        final ClientCapabilities first = capabilities("{\"a\":1}");
        final ClientCapabilities same = capabilities("{\"a\":1}");
        final ClientCapabilities other = capabilities("{\"a\":2}");

        assertAll(
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first).hasSameHashCodeAs(same),
                () -> assertThat(first).isNotEqualTo(other),
                () -> assertThat(first.toString()).isEqualTo("ClientCapabilities{\"a\":1}"));
    }

    @Test
    @DisplayName("every declared feature has an enabling fixture and is disabled by an empty object")
    void everyFeatureHasFixture() {
        final Map<ProtocolFeature, String> enabling = new EnumMap<>(ProtocolFeature.class);
        enabling.put(ProtocolFeature.SEMANTIC_TOKENS_REFRESH,
                "{\"workspace\":{\"semanticTokens\":{\"refreshSupport\":true}}}");
        enabling.put(ProtocolFeature.FOLDING_RANGE_REFRESH,
                "{\"workspace\":{\"foldingRange\":{\"refreshSupport\":true}}}");
        enabling.put(ProtocolFeature.WATCHED_FILES_DYNAMIC_REGISTRATION,
                "{\"workspace\":{\"didChangeWatchedFiles\":{\"dynamicRegistration\":true}}}");
        enabling.put(ProtocolFeature.RELATED_INFORMATION,
                "{\"textDocument\":{\"publishDiagnostics\":{\"relatedInformation\":true}}}");
        enabling.put(ProtocolFeature.DIAGNOSTIC_TAGS,
                "{\"textDocument\":{\"publishDiagnostics\":{\"tagSupport\":{\"valueSet\":[1]}}}}");
        enabling.put(ProtocolFeature.CODE_DESCRIPTION,
                "{\"textDocument\":{\"publishDiagnostics\":{\"codeDescriptionSupport\":true}}}");
        enabling.put(ProtocolFeature.HOVER_MARKDOWN,
                "{\"textDocument\":{\"hover\":{\"contentFormat\":[\"markdown\"]}}}");
        enabling.put(ProtocolFeature.HIERARCHICAL_DOCUMENT_SYMBOLS,
                "{\"textDocument\":{\"documentSymbol\":{\"hierarchicalDocumentSymbolSupport\":true}}}");
        enabling.put(ProtocolFeature.LINE_FOLDING_ONLY,
                "{\"textDocument\":{\"foldingRange\":{\"lineFoldingOnly\":true}}}");
        enabling.put(ProtocolFeature.WORK_DONE_PROGRESS, "{\"window\":{\"workDoneProgress\":true}}");
        enabling.put(ProtocolFeature.DEFINITION_LINK,
                "{\"textDocument\":{\"definition\":{\"linkSupport\":true}}}");
        enabling.put(ProtocolFeature.DOCUMENT_SYMBOL_TAGS,
                "{\"textDocument\":{\"documentSymbol\":{\"tagSupport\":{\"valueSet\":[1]}}}}");
        enabling.put(ProtocolFeature.DOCUMENT_LINK_TOOLTIP,
                "{\"textDocument\":{\"documentLink\":{\"tooltipSupport\":true}}}");
        enabling.put(ProtocolFeature.FOLDING_COLLAPSED_TEXT,
                "{\"textDocument\":{\"foldingRange\":{\"foldingRange\":{\"collapsedText\":true}}}}");
        enabling.put(ProtocolFeature.CODE_ACTION_LITERALS, "{\"textDocument\":{\"codeAction\":{"
                + "\"codeActionLiteralSupport\":{\"codeActionKind\":{\"valueSet\":[\"\"]}}}}}");
        enabling.put(ProtocolFeature.CODE_ACTION_PREFERRED,
                "{\"textDocument\":{\"codeAction\":{\"isPreferredSupport\":true}}}");
        enabling.put(ProtocolFeature.CODE_ACTION_DATA,
                "{\"textDocument\":{\"codeAction\":{\"dataSupport\":true}}}");
        enabling.put(ProtocolFeature.CODE_ACTION_RESOLVE_EDIT,
                "{\"textDocument\":{\"codeAction\":{\"resolveSupport\":{\"properties\":[\"command\",\"edit\"]}}}}");
        enabling.put(ProtocolFeature.WORKSPACE_DOCUMENT_CHANGES,
                "{\"workspace\":{\"workspaceEdit\":{\"documentChanges\":true}}}");
        enabling.put(ProtocolFeature.RENAME_PREPARE, "{\"textDocument\":{\"rename\":{\"prepareSupport\":true}}}");
        enabling.put(ProtocolFeature.INLAY_HINT_RESOLVE_TOOLTIP,
                "{\"textDocument\":{\"inlayHint\":{\"resolveSupport\":{\"properties\":[\"label\",\"tooltip\"]}}}}");
        enabling.put(ProtocolFeature.INLAY_HINT_REFRESH,
                "{\"workspace\":{\"inlayHint\":{\"refreshSupport\":true}}}");

        enabling.put(ProtocolFeature.COMPLETION_DOCUMENTATION_MARKDOWN,
                "{\"textDocument\":{\"completion\":{\"completionItem\":{\"documentationFormat\":[\"markdown\"]}}}}");
        enabling.put(ProtocolFeature.COMPLETION_INSERT_REPLACE,
                "{\"textDocument\":{\"completion\":{\"completionItem\":{\"insertReplaceSupport\":true}}}}");
        enabling.put(ProtocolFeature.COMPLETION_TAGS,
                "{\"textDocument\":{\"completion\":{\"completionItem\":{\"tagSupport\":{\"valueSet\":[1]}}}}}");
        enabling.put(ProtocolFeature.COMPLETION_DEPRECATED,
                "{\"textDocument\":{\"completion\":{\"completionItem\":{\"deprecatedSupport\":true}}}}");
        enabling.put(ProtocolFeature.COMPLETION_PRESELECT,
                "{\"textDocument\":{\"completion\":{\"completionItem\":{\"preselectSupport\":true}}}}");
        enabling.put(ProtocolFeature.COMPLETION_SNIPPETS,
                "{\"textDocument\":{\"completion\":{\"completionItem\":{\"snippetSupport\":true}}}}");
        enabling.put(ProtocolFeature.COMPLETION_LAZY_EDITS, "{\"textDocument\":{\"completion\":{\"completionItem\":{"
                + "\"resolveSupport\":{\"properties\":[\"documentation\",\"additionalTextEdits\"]}}}}}");
        enabling.put(ProtocolFeature.SIGNATURE_DOCUMENTATION_MARKDOWN, "{\"textDocument\":{\"signatureHelp\":{"
                + "\"signatureInformation\":{\"documentationFormat\":[\"markdown\"]}}}}");
        enabling.put(ProtocolFeature.SIGNATURE_LABEL_OFFSETS, "{\"textDocument\":{\"signatureHelp\":{"
                + "\"signatureInformation\":{\"parameterInformation\":{\"labelOffsetSupport\":true}}}}}");
        enabling.put(ProtocolFeature.SIGNATURE_NO_ACTIVE_PARAMETER, "{\"textDocument\":{\"signatureHelp\":{"
                + "\"signatureInformation\":{\"noActiveParameterSupport\":true}}}}");
        assertThat(enabling).hasSize(ProtocolFeature.values().length);
        for (final ProtocolFeature feature : ProtocolFeature.values()) {
            assertAll(
                    () -> assertThat(capabilities(enabling.get(feature)).supports(feature)).as(feature.name()).isTrue(),
                    () -> assertThat(ClientCapabilities.empty().supports(feature)).as(feature.name()).isFalse());
        }
    }

    @Test
    @DisplayName("resolve support without additional edits, or of another shape, does not allow late edits")
    void requiresAdditionalEditsInResolveSupport() {
        for (final String support : List.of("{\"properties\":[]}", "{\"properties\":[\"documentation\"]}",
                "{\"properties\":\"additionalTextEdits\"}", "{\"properties\":[\"AdditionalTextEdits\"]}", "true")) {
            assertThat(capabilities("{\"textDocument\":{\"completion\":{\"completionItem\":{\"resolveSupport\":"
                    + support + "}}}}").supports(ProtocolFeature.COMPLETION_LAZY_EDITS)).as(support).isFalse();
        }
    }

    /**
     * Parses one object fixture and wraps it as capabilities.
     *
     * @param json object JSON text
     * @return the capability view
     */
    @org.jetbrains.annotations.NotNull
    private static ClientCapabilities capabilities(@org.jetbrains.annotations.NotNull final String json) {
        return ClientCapabilities.of(JsonFields.requireObject(Json.parse(json)));
    }

    /**
     * Asserts the stable invalid-path exception contract.
     *
     * @param path invalid path text
     */
    private static void assertInvalidPath(@org.jetbrains.annotations.NotNull final String path) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ClientCapabilities.empty().find(path))
                .withMessage("invalid capability path: " + path);
    }
}
