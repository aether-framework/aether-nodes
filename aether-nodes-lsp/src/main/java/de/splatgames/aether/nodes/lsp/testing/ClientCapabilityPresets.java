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
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import org.jetbrains.annotations.NotNull;

/**
 * Provides immutable client-capability objects for minimal and VS Code-like test sessions.
 *
 * <p>The presets are shared, immutable and thread-safe. Their member order is stable for literal protocol assertions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ClientCapabilityPresets {

    /**
     * Shared empty client capabilities.
     */
    @NotNull
    private static final JsonObject MINIMAL = JsonObject.empty();

    /**
     * Shared broad LSP 3.18-compatible client capabilities.
     */
    @NotNull
    private static final JsonObject VSCODE_LIKE = JsonFields.requireObject(Json.parse("""
            {"general":{"positionEncodings":["utf-16"]},"workspace":{"workspaceFolders":true,"configuration":true,
            "didChangeWatchedFiles":{"dynamicRegistration":true,"relativePatternSupport":true},
            "semanticTokens":{"refreshSupport":true},"foldingRange":{"refreshSupport":true},
            "inlayHint":{"refreshSupport":true},"workspaceEdit":{"documentChanges":true}},"textDocument":{
            "synchronization":{"dynamicRegistration":true,"didSave":true},"publishDiagnostics":{
            "relatedInformation":true,"tagSupport":{"valueSet":[1,2]},"versionSupport":true,
            "codeDescriptionSupport":true},"completion":{"completionItem":{"deprecatedSupport":true,
            "documentationFormat":["markdown","plaintext"],"insertReplaceSupport":true,"preselectSupport":true,
            "insertTextModeSupport":{"valueSet":[1,2]},
            "resolveSupport":{"properties":["documentation","detail",
            "additionalTextEdits"]},"snippetSupport":true,"tagSupport":{"valueSet":[1]}},
            "completionItemKind":{"valueSet":[1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25]},
            "contextSupport":true},"hover":{"contentFormat":["markdown","plaintext"]},"signatureHelp":{
            "signatureInformation":{"documentationFormat":["markdown","plaintext"],"parameterInformation":{
            "labelOffsetSupport":true},"activeParameterSupport":true,"noActiveParameterSupport":true},
            "contextSupport":true},"definition":{
            "linkSupport":true},"documentSymbol":{"symbolKind":{"valueSet":[1,2,3,4,5,6,7,8,9,10,11,12,13,14,
            15,16,17,18,19,20,21,22,23,24,25,26]},"hierarchicalDocumentSymbolSupport":true,"tagSupport":{
            "valueSet":[1]}},"documentLink":{"tooltipSupport":true},"foldingRange":{"rangeLimit":5000,
            "lineFoldingOnly":true,"foldingRange":{"collapsedText":true}},"codeAction":{
            "codeActionLiteralSupport":{"codeActionKind":{"valueSet":["","quickfix","refactor","refactor.extract",
            "refactor.inline","refactor.rewrite","source","source.organizeImports","source.fixAll"]}},
            "isPreferredSupport":true,"dataSupport":true,"resolveSupport":{"properties":["edit"]}},
            "rename":{"prepareSupport":true},"inlayHint":{"resolveSupport":{"properties":["tooltip","textEdits",
            "label.tooltip","label.location","label.command"]}}},
            "window":{"workDoneProgress":true}}
            """));

    /**
     * Prevents construction of a preset namespace.
     */
    private ClientCapabilityPresets() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns capabilities enabling no optional feature.
     *
     * @return shared empty JSON object
     */
    @NotNull
    public static JsonObject minimal() {
        return MINIMAL;
    }

    /**
     * Returns a broad capability set shaped like a current VS Code language client.
     *
     * <p>The preset enables synchronization, diagnostics, completion with all item kinds and Markdown documentation,
     * Markdown hover, signature help with label offsets, definition links, all symbol kinds, hierarchical symbols and
     * symbol tags, document-link tooltips, line-only folding with collapsed text and a range hint, semantic-token,
     * folding and inlay-hint refreshes, code-action literals with preferred marks and lazily resolved edits, the check
     * before a rename, lazily resolved inlay hints, versioned workspace edits, workspace folders, watched-file
     * registration and work-done progress.
     *
     * @return shared immutable capability object
     */
    @NotNull
    public static JsonObject vscodeLike() {
        return VSCODE_LIKE;
    }
}
