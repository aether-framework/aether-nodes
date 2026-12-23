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
package de.splatgames.aether.nodes.lsp.testing;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests stable test-client capability presets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClientCapabilityPresetsTest {

    @Test
    @DisplayName("minimal preset is the shared empty object and enables no optional feature")
    void providesMinimalPreset() {
        final ClientCapabilities capabilities = ClientCapabilities.of(ClientCapabilityPresets.minimal());

        assertThat(Json.write(ClientCapabilityPresets.minimal())).isEqualTo("{}");
        assertThat(ProtocolFeature.values()).allSatisfy(feature ->
                assertThat(capabilities.supports(feature)).as(feature.name()).isFalse());
    }

    @Test
    @DisplayName("VS Code-like preset has stable wire order and enables every declared optional feature")
    void providesVsCodeLikePreset() {
        final ClientCapabilities capabilities = ClientCapabilities.of(ClientCapabilityPresets.vscodeLike());

        assertThat(Json.write(ClientCapabilityPresets.vscodeLike())).isEqualTo("{" +
                "\"general\":{\"positionEncodings\":[\"utf-16\"]}," +
                "\"workspace\":{\"workspaceFolders\":true,\"configuration\":true," +
                "\"didChangeWatchedFiles\":{\"dynamicRegistration\":true," +
                "\"relativePatternSupport\":true},\"semanticTokens\":{\"refreshSupport\":true}," +
                "\"foldingRange\":{\"refreshSupport\":true}," +
                "\"inlayHint\":{\"refreshSupport\":true}," +
                "\"workspaceEdit\":{\"documentChanges\":true}},\"textDocument\":{" +
                "\"synchronization\":{\"dynamicRegistration\":true,\"didSave\":true}," +
                "\"publishDiagnostics\":{\"relatedInformation\":true," +
                "\"tagSupport\":{\"valueSet\":[1,2]},\"versionSupport\":true," +
                "\"codeDescriptionSupport\":true},\"completion\":{\"completionItem\":{\"deprecatedSupport\":true," +
                "\"documentationFormat\":[\"markdown\",\"plaintext\"],\"insertReplaceSupport\":true," +
                "\"preselectSupport\":true,\"insertTextModeSupport\":{\"valueSet\":[1,2]}," +
                "\"resolveSupport\":{\"properties\":[\"documentation\",\"detail\"," +
                "\"additionalTextEdits\"]},\"snippetSupport\":true," +
                "\"tagSupport\":{\"valueSet\":[1]}},\"completionItemKind\":{\"valueSet\":" +
                "[1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25]}," +
                "\"contextSupport\":true},\"hover\":{\"contentFormat\":[\"markdown\",\"plaintext\"]}," +
                "\"signatureHelp\":{\"signatureInformation\":{" +
                "\"documentationFormat\":[\"markdown\",\"plaintext\"]," +
                "\"parameterInformation\":{\"labelOffsetSupport\":true},\"activeParameterSupport\":true," +
                "\"noActiveParameterSupport\":true},\"contextSupport\":true}," +
                "\"definition\":{\"linkSupport\":true},\"documentSymbol\":{\"symbolKind\":{\"valueSet\":" +
                "[1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26]}," +
                "\"hierarchicalDocumentSymbolSupport\":true,\"tagSupport\":{\"valueSet\":[1]}}," +
                "\"documentLink\":{\"tooltipSupport\":true},\"foldingRange\":{\"rangeLimit\":5000," +
                "\"lineFoldingOnly\":true,\"foldingRange\":{\"collapsedText\":true}}," +
                "\"codeAction\":{\"codeActionLiteralSupport\":{\"codeActionKind\":{\"valueSet\":[\"\"," +
                "\"quickfix\",\"refactor\",\"refactor.extract\",\"refactor.inline\"," +
                "\"refactor.rewrite\",\"source\",\"source.organizeImports\",\"source.fixAll\"]}}," +
                "\"isPreferredSupport\":true,\"dataSupport\":true," +
                "\"resolveSupport\":{\"properties\":[\"edit\"]}}," +
                "\"rename\":{\"prepareSupport\":true}," +
                "\"inlayHint\":{\"resolveSupport\":{\"properties\":[\"tooltip\",\"textEdits\"," +
                "\"label.tooltip\",\"label.location\",\"label.command\"]}}}," +
                "\"window\":{\"workDoneProgress\":true}}");
        assertThat(ProtocolFeature.values()).allSatisfy(feature ->
                assertThat(capabilities.supports(feature)).as(feature.name()).isTrue());
    }
}
