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
package de.splatgames.aether.nodes.lsp.protocol;

import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeAction;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeActionContext;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeActionParams;
import de.splatgames.aether.nodes.lsp.protocol.action.LspOptionalVersionedTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.action.LspTextDocumentEdit;
import de.splatgames.aether.nodes.lsp.protocol.action.LspWorkspaceEdit;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionItem;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionList;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionParams;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspRelatedInformation;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidChangeParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidCloseParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidOpenParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidSaveParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentItem;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspVersionedTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspDocumentFormattingParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspDocumentRangeFormattingParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspFormattingOptions;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspClientInfo;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeResult;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspLogTraceParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspMessageParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspRegistration;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspRegistrationParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspServerInfo;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspSetTraceParams;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentHighlight;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentLink;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentLinkParams;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspHover;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspLocationLink;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspMarkupContent;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspReferenceParams;
import de.splatgames.aether.nodes.lsp.protocol.hint.LspInlayHint;
import de.splatgames.aether.nodes.lsp.protocol.hint.LspInlayHintParams;
import de.splatgames.aether.nodes.lsp.protocol.rename.LspPrepareRenameResult;
import de.splatgames.aether.nodes.lsp.protocol.rename.LspRenameParams;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokens;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokensLegend;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokensParams;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokensRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.signature.LspParameterInformation;
import de.splatgames.aether.nodes.lsp.protocol.signature.LspSignatureHelp;
import de.splatgames.aether.nodes.lsp.protocol.signature.LspSignatureHelpParams;
import de.splatgames.aether.nodes.lsp.protocol.signature.LspSignatureInformation;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspFoldingRange;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspFoldingRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspSelectionRange;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspSelectionRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspDocumentSymbol;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspDocumentSymbolParams;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspSymbolInformation;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeConfigurationParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeWatchedFilesParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeWorkspaceFoldersParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspFileEvent;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspFileSystemWatcher;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFoldersChangeEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins conformance coverage for every public protocol value type except the separately checked trace enum.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProtocolCoverageTest {

    /**
     * Explicit protocol type inventory; additions require an intentional conformance case.
     */
    private static final Set<Class<?>> EXPECTED = Set.of(
            LspPosition.class,
            LspRange.class,
            LspTextDocumentIdentifier.class,
            LspLocation.class,
            LspVersionedTextDocumentIdentifier.class,
            LspTextDocumentItem.class,
            LspTextDocumentPositionParams.class,
            LspReferenceParams.class,
            LspContentChange.class,
            LspDidOpenParams.class,
            LspDidChangeParams.class,
            LspDidCloseParams.class,
            LspDidSaveParams.class,
            LspClientInfo.class,
            LspServerInfo.class,
            LspWorkspaceFolder.class,
            LspWorkspaceFoldersChangeEvent.class,
            LspDidChangeWorkspaceFoldersParams.class,
            LspInitializeParams.class,
            LspInitializeResult.class,
            LspSetTraceParams.class,
            LspLogTraceParams.class,
            LspMessageParams.class,
            LspDidChangeConfigurationParams.class,
            LspRegistration.class,
            LspRegistrationParams.class,
            LspFileSystemWatcher.class,
            LspFileEvent.class,
            LspDidChangeWatchedFilesParams.class,
            LspRelatedInformation.class,
            LspDiagnostic.class,
            LspPublishDiagnosticsParams.class,
            LspSemanticTokensLegend.class,
            LspSemanticTokensParams.class,
            LspSemanticTokensRangeParams.class,
            LspSemanticTokens.class,
            LspTextEdit.class,
            LspFormattingOptions.class,
            LspDocumentFormattingParams.class,
            LspDocumentRangeFormattingParams.class,
            LspMarkupContent.class,
            LspHover.class,
            LspFoldingRange.class,
            LspFoldingRangeParams.class,
            LspSelectionRange.class,
            LspSelectionRangeParams.class,
            LspDocumentLink.class,
            LspDocumentLinkParams.class,
            LspDocumentSymbol.class,
            LspDocumentSymbolParams.class,
            LspSymbolInformation.class,
            LspLocationLink.class,
            LspDocumentHighlight.class,
            LspCompletionParams.class,
            LspCompletionItem.class,
            LspCompletionList.class,
            LspSignatureHelpParams.class,
            LspSignatureHelp.class,
            LspSignatureInformation.class,
            LspParameterInformation.class,
            LspCodeAction.class,
            LspCodeActionContext.class,
            LspCodeActionParams.class,
            LspOptionalVersionedTextDocumentIdentifier.class,
            LspTextDocumentEdit.class,
            LspWorkspaceEdit.class,
            LspRenameParams.class,
            LspPrepareRenameResult.class,
            LspInlayHintParams.class,
            LspInlayHint.class);

    @Test
    @DisplayName("every protocol value type has an official-meta-model conformance case")
    void coversEveryProtocolType() {
        final Set<Class<?>> covered = allCases()
                .map(ConformanceCase::type)
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        assertThat(covered).isEqualTo(EXPECTED);
    }

    /**
     * Streams every staged conformance case.
     *
     * @return all conformance cases
     */
    @org.jetbrains.annotations.NotNull
    private static Stream<ConformanceCase<?>> allCases() {
        return Stream.of(
                        CoreConformanceTest.cases(),
                        SyncConformanceTest.cases(),
                        LifecycleConformanceTest.cases(),
                        DiagnosticsConformanceTest.cases(),
                        StructureConformanceTest.cases(),
                        CompletionConformanceTest.cases(),
                        SignatureConformanceTest.cases(),
                        CodeActionConformanceTest.cases(),
                        RenameConformanceTest.cases(),
                        InlayHintConformanceTest.cases())
                .flatMap(List::stream);
    }
}
