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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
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
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspTraceValue;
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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;

import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes every public protocol codec for total decoding and stable value round trips.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProtocolCodecFuzzTest {

    /**
     * Fixed codec inventory; protocol additions require explicit fuzz coverage.
     */
    @NotNull
    private static final List<JsonCodec<?>> CODECS = List.of(
            LspPosition.CODEC,
            LspRange.CODEC,
            LspTextDocumentIdentifier.CODEC,
            LspLocation.CODEC,
            LspVersionedTextDocumentIdentifier.CODEC,
            LspTextDocumentItem.CODEC,
            LspTextDocumentPositionParams.CODEC,
            LspReferenceParams.CODEC,
            LspDocumentHighlight.CODEC,
            LspContentChange.CODEC,
            LspDidOpenParams.CODEC,
            LspDidChangeParams.CODEC,
            LspDidCloseParams.CODEC,
            LspDidSaveParams.CODEC,
            LspClientInfo.CODEC,
            LspServerInfo.CODEC,
            LspWorkspaceFolder.CODEC,
            LspWorkspaceFoldersChangeEvent.CODEC,
            LspDidChangeWorkspaceFoldersParams.CODEC,
            LspInitializeParams.CODEC,
            LspInitializeResult.CODEC,
            LspTraceValue.CODEC,
            LspSetTraceParams.CODEC,
            LspLogTraceParams.CODEC,
            LspMessageParams.CODEC,
            LspDidChangeConfigurationParams.CODEC,
            LspRegistration.CODEC,
            LspRegistrationParams.CODEC,
            LspFileSystemWatcher.CODEC,
            LspFileEvent.CODEC,
            LspDidChangeWatchedFilesParams.CODEC,
            LspRelatedInformation.CODEC,
            LspDiagnostic.CODEC,
            LspPublishDiagnosticsParams.CODEC,
            LspSemanticTokensLegend.CODEC,
            LspSemanticTokensParams.CODEC,
            LspSemanticTokensRangeParams.CODEC,
            LspSemanticTokens.CODEC,
            LspTextEdit.CODEC,
            LspFormattingOptions.CODEC,
            LspDocumentFormattingParams.CODEC,
            LspDocumentRangeFormattingParams.CODEC,
            LspMarkupContent.CODEC,
            LspHover.CODEC,
            LspFoldingRange.CODEC,
            LspFoldingRangeParams.CODEC,
            LspSelectionRange.CODEC,
            LspSelectionRangeParams.CODEC,
            LspDocumentLink.CODEC,
            LspDocumentLinkParams.CODEC,
            LspDocumentSymbol.CODEC,
            LspDocumentSymbolParams.CODEC,
            LspSymbolInformation.CODEC,
            LspLocationLink.CODEC,
            LspCompletionParams.CODEC,
            LspCompletionItem.CODEC,
            LspCompletionList.CODEC,
            LspSignatureHelpParams.CODEC,
            LspSignatureHelp.CODEC,
            LspSignatureInformation.CODEC,
            LspParameterInformation.CODEC,
            LspCodeAction.CODEC,
            LspCodeActionContext.CODEC,
            LspCodeActionParams.CODEC,
            LspOptionalVersionedTextDocumentIdentifier.CODEC,
            LspTextDocumentEdit.CODEC,
            LspWorkspaceEdit.CODEC,
            LspRenameParams.CODEC,
            LspPrepareRenameResult.CODEC,
            LspInlayHintParams.CODEC,
            LspInlayHint.CODEC);

    @FuzzTest
    @DisplayName("protocol codecs reject with JsonDecodeException or return stable round-trip values")
    void decodeNeverThrowsUnexpectedly(@NotNull final byte @NotNull [] bytes) {
        final JsonValue input = parsedValue(bytes);
        if (input == null) {
            return;
        }
        for (final JsonCodec<?> codec : CODECS) {
            exercise(codec, input);
        }
    }

    /**
     * Reads arbitrary bytes with the strict UTF-8 JSON facade.
     *
     * @param bytes arbitrary fuzzer bytes
     * @return parsed value, or {@code null} for malformed UTF-8 or JSON
     */
    @Nullable
    private static JsonValue parsedValue(@NotNull final byte @NotNull [] bytes) {
        return Json.readUtf8(bytes).value();
    }

    /**
     * Exercises one codec with a parsed value and captures only its specified decode failure.
     *
     * @param codec protocol codec
     * @param input parsed input value
     */
    @SuppressWarnings("unchecked")
    private static void exercise(@NotNull final JsonCodec<?> codec, @NotNull final JsonValue input) {
        final JsonCodec<Object> unchecked = (JsonCodec<Object>) codec;
        final Object decoded;
        try {
            decoded = Objects.requireNonNull(unchecked.decode(input), "decoded");
        } catch (final JsonDecodeException expected) {
            assertThat(expected.path()).isNotNull();
            return;
        }
        final JsonValue encoded = Objects.requireNonNull(unchecked.encode(decoded), "encoded");
        final Object decodedAgain = unchecked.decode(encoded);
        assertThat(decodedAgain).isEqualTo(decoded);
    }
}
