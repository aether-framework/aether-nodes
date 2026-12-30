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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the stable protocol-feature order and wire paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProtocolFeatureTest {

    @Test
    @DisplayName("features expose every exact dotted capability path in declaration order")
    void exposesExactPaths() {
        assertThat(ProtocolFeature.values()).extracting(ProtocolFeature::path).containsExactly(
                "workspace.semanticTokens.refreshSupport",
                "workspace.foldingRange.refreshSupport",
                "workspace.didChangeWatchedFiles.dynamicRegistration",
                "textDocument.publishDiagnostics.relatedInformation",
                "textDocument.publishDiagnostics.tagSupport",
                "textDocument.publishDiagnostics.codeDescriptionSupport",
                "textDocument.hover.contentFormat",
                "textDocument.documentSymbol.hierarchicalDocumentSymbolSupport",
                "textDocument.foldingRange.lineFoldingOnly",
                "window.workDoneProgress",
                "textDocument.definition.linkSupport",
                "textDocument.documentSymbol.tagSupport",
                "textDocument.documentLink.tooltipSupport",
                "textDocument.foldingRange.foldingRange.collapsedText",
                "textDocument.completion.completionItem.documentationFormat",
                "textDocument.completion.completionItem.insertReplaceSupport",
                "textDocument.completion.completionItem.tagSupport",
                "textDocument.completion.completionItem.deprecatedSupport",
                "textDocument.completion.completionItem.preselectSupport",
                "textDocument.completion.completionItem.resolveSupport.properties",
                "textDocument.completion.completionItem.snippetSupport",
                "textDocument.signatureHelp.signatureInformation.documentationFormat",
                "textDocument.signatureHelp.signatureInformation.parameterInformation.labelOffsetSupport",
                "textDocument.signatureHelp.signatureInformation.noActiveParameterSupport",
                "textDocument.codeAction.codeActionLiteralSupport.codeActionKind",
                "textDocument.codeAction.isPreferredSupport",
                "textDocument.codeAction.dataSupport",
                "textDocument.codeAction.resolveSupport.properties",
                "workspace.workspaceEdit.documentChanges",
                "textDocument.rename.prepareSupport",
                "textDocument.inlayHint.resolveSupport.properties",
                "workspace.inlayHint.refreshSupport");
    }
}
