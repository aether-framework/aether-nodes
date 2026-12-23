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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Names client capabilities that gate optional server behavior.
 *
 * <p>The set is open: later protocol versions add constants, so every switch over the feature set must include a
 * default branch. Each constant retains the exact dotted path used by {@link ClientCapabilities} and the shape of the
 * enabling value.
 *
 * <h2>Thread safety</h2>
 * Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClientCapabilities#supports(ProtocolFeature)
 */
public enum ProtocolFeature {

    /**
     * Gates semantic-token refresh requests at {@code workspace.semanticTokens.refreshSupport}, introduced in 3.16.
     */
    SEMANTIC_TOKENS_REFRESH("workspace.semanticTokens.refreshSupport", Check.FLAG),

    /**
     * Gates folding-range refresh requests at {@code workspace.foldingRange.refreshSupport}, stable in 3.18.
     */
    FOLDING_RANGE_REFRESH("workspace.foldingRange.refreshSupport", Check.FLAG),

    /**
     * Gates watched-file dynamic registration at {@code workspace.didChangeWatchedFiles.dynamicRegistration}.
     */
    WATCHED_FILES_DYNAMIC_REGISTRATION("workspace.didChangeWatchedFiles.dynamicRegistration", Check.FLAG),

    /**
     * Gates related diagnostic information at {@code textDocument.publishDiagnostics.relatedInformation}.
     */
    RELATED_INFORMATION("textDocument.publishDiagnostics.relatedInformation", Check.FLAG),

    /**
     * Gates diagnostic tags at {@code textDocument.publishDiagnostics.tagSupport}, introduced in 3.15.
     */
    DIAGNOSTIC_TAGS("textDocument.publishDiagnostics.tagSupport", Check.NON_EMPTY_VALUE_SET),

    /**
     * Gates diagnostic code-description links at {@code textDocument.publishDiagnostics.codeDescriptionSupport}.
     */
    CODE_DESCRIPTION("textDocument.publishDiagnostics.codeDescriptionSupport", Check.FLAG),

    /**
     * Gates Markdown hover content through {@code textDocument.hover.contentFormat}.
     */
    HOVER_MARKDOWN("textDocument.hover.contentFormat", Check.CONTAINS_MARKDOWN),

    /**
     * Gates hierarchical symbols at {@code textDocument.documentSymbol.hierarchicalDocumentSymbolSupport}.
     */
    HIERARCHICAL_DOCUMENT_SYMBOLS(
            "textDocument.documentSymbol.hierarchicalDocumentSymbolSupport", Check.FLAG),

    /**
     * Gates line-only folding ranges at {@code textDocument.foldingRange.lineFoldingOnly}.
     */
    LINE_FOLDING_ONLY("textDocument.foldingRange.lineFoldingOnly", Check.FLAG),

    /**
     * Gates work-done progress at {@code window.workDoneProgress}, introduced in 3.15.
     */
    WORK_DONE_PROGRESS("window.workDoneProgress", Check.FLAG),

    /**
     * Gates definition links at {@code textDocument.definition.linkSupport}, introduced in 3.14.
     */
    DEFINITION_LINK("textDocument.definition.linkSupport", Check.FLAG),

    /**
     * Gates symbol tags at {@code textDocument.documentSymbol.tagSupport}, introduced in 3.16.
     */
    DOCUMENT_SYMBOL_TAGS("textDocument.documentSymbol.tagSupport", Check.NON_EMPTY_VALUE_SET),

    /**
     * Gates link tooltips at {@code textDocument.documentLink.tooltipSupport}, introduced in 3.15.
     */
    DOCUMENT_LINK_TOOLTIP("textDocument.documentLink.tooltipSupport", Check.FLAG),

    /**
     * Gates collapsed fold text at {@code textDocument.foldingRange.foldingRange.collapsedText}, since 3.17.
     */
    FOLDING_COLLAPSED_TEXT("textDocument.foldingRange.foldingRange.collapsedText", Check.FLAG),

    /**
     * Gates Markdown documentation of completion items through
     * {@code textDocument.completion.completionItem.documentationFormat}.
     *
     * @since 0.2.0
     */
    COMPLETION_DOCUMENTATION_MARKDOWN(
            "textDocument.completion.completionItem.documentationFormat", Check.CONTAINS_MARKDOWN),

    /**
     * Gates completion edits with separate insert and replace ranges at
     * {@code textDocument.completion.completionItem.insertReplaceSupport}, introduced in 3.16.
     *
     * @since 0.2.0
     */
    COMPLETION_INSERT_REPLACE("textDocument.completion.completionItem.insertReplaceSupport", Check.FLAG),

    /**
     * Gates completion item tags at {@code textDocument.completion.completionItem.tagSupport}, introduced in 3.15.
     *
     * @since 0.2.0
     */
    COMPLETION_TAGS("textDocument.completion.completionItem.tagSupport", Check.NON_EMPTY_VALUE_SET),

    /**
     * Gates the older deprecation flag of completion items at
     * {@code textDocument.completion.completionItem.deprecatedSupport}.
     *
     * @since 0.2.0
     */
    COMPLETION_DEPRECATED("textDocument.completion.completionItem.deprecatedSupport", Check.FLAG),

    /**
     * Gates preselected completion items at {@code textDocument.completion.completionItem.preselectSupport}.
     *
     * @since 0.2.0
     */
    COMPLETION_PRESELECT("textDocument.completion.completionItem.preselectSupport", Check.FLAG),

    /**
     * Gates additional edits that arrive when a completion item is resolved, through the entry
     * {@code additionalTextEdits} of {@code textDocument.completion.completionItem.resolveSupport.properties},
     * introduced in 3.16.
     *
     * @since 0.2.0
     */
    COMPLETION_LAZY_EDITS("textDocument.completion.completionItem.resolveSupport.properties",
            Check.CONTAINS_ADDITIONAL_TEXT_EDITS),

    /**
     * Gates completion items that place the caret inside their text, at
     * {@code textDocument.completion.completionItem.snippetSupport}.
     *
     * @since 0.2.0
     */
    COMPLETION_SNIPPETS("textDocument.completion.completionItem.snippetSupport", Check.FLAG),

    /**
     * Gates Markdown documentation of signatures and parameters through
     * {@code textDocument.signatureHelp.signatureInformation.documentationFormat}.
     *
     * @since 0.2.0
     */
    SIGNATURE_DOCUMENTATION_MARKDOWN(
            "textDocument.signatureHelp.signatureInformation.documentationFormat", Check.CONTAINS_MARKDOWN),

    /**
     * Gates parameter labels as offsets at
     * {@code textDocument.signatureHelp.signatureInformation.parameterInformation.labelOffsetSupport}, introduced in
     * 3.14.
     *
     * @since 0.2.0
     */
    SIGNATURE_LABEL_OFFSETS(
            "textDocument.signatureHelp.signatureInformation.parameterInformation.labelOffsetSupport", Check.FLAG),

    /**
     * Gates signature help that names no active parameter at
     * {@code textDocument.signatureHelp.signatureInformation.noActiveParameterSupport}, introduced in 3.18.
     *
     * @since 0.2.0
     */
    SIGNATURE_NO_ACTIVE_PARAMETER(
            "textDocument.signatureHelp.signatureInformation.noActiveParameterSupport", Check.FLAG),

    /**
     * Gates code actions at {@code textDocument.codeAction.codeActionLiteralSupport.codeActionKind}, introduced in 3.8.
     *
     * <p>A client without it understands only commands, which the language server does not send.
     *
     * @since 0.2.0
     */
    CODE_ACTION_LITERALS(
            "textDocument.codeAction.codeActionLiteralSupport.codeActionKind", Check.NON_EMPTY_VALUE_SET),

    /**
     * Gates the preferred mark of a code action at {@code textDocument.codeAction.isPreferredSupport}, since 3.15.
     *
     * @since 0.2.0
     */
    CODE_ACTION_PREFERRED("textDocument.codeAction.isPreferredSupport", Check.FLAG),

    /**
     * Gates data that a code action keeps until it is resolved at {@code textDocument.codeAction.dataSupport},
     * introduced in 3.16.
     *
     * @since 0.2.0
     */
    CODE_ACTION_DATA("textDocument.codeAction.dataSupport", Check.FLAG),

    /**
     * Gates code actions without an edit through {@code textDocument.codeAction.resolveSupport.properties}, introduced
     * in 3.16.
     *
     * @since 0.2.0
     */
    CODE_ACTION_RESOLVE_EDIT("textDocument.codeAction.resolveSupport.properties", Check.CONTAINS_EDIT),

    /**
     * Gates edits with document versions at {@code workspace.workspaceEdit.documentChanges}.
     *
     * @since 0.2.0
     */
    WORKSPACE_DOCUMENT_CHANGES("workspace.workspaceEdit.documentChanges", Check.FLAG),

    /**
     * Gates the check before a rename at {@code textDocument.rename.prepareSupport}, introduced in 3.12.
     *
     * @since 0.2.0
     */
    RENAME_PREPARE("textDocument.rename.prepareSupport", Check.FLAG),

    /**
     * Gates inlay hints without their tooltip through {@code textDocument.inlayHint.resolveSupport.properties},
     * introduced in 3.17.
     *
     * @since 0.2.0
     */
    INLAY_HINT_RESOLVE_TOOLTIP("textDocument.inlayHint.resolveSupport.properties", Check.CONTAINS_TOOLTIP),

    /**
     * Gates inlay-hint refresh requests at {@code workspace.inlayHint.refreshSupport}, introduced in 3.17.
     *
     * @since 0.2.0
     */
    INLAY_HINT_REFRESH("workspace.inlayHint.refreshSupport", Check.FLAG);

    /**
     * Exact dotted client-capability path.
     */
    @NotNull
    private final String path;

    /**
     * Shape-specific enabling test.
     */
    @NotNull
    private final Check check;

    /**
     * Retains one validated path and enabling test.
     *
     * @param path the exact dotted capability path
     * @param check the value-shape test
     * @throws NullPointerException if an argument is {@code null}
     */
    ProtocolFeature(@NotNull final String path, @NotNull final Check check) {
        this.path = Objects.requireNonNull(path, "path");
        this.check = Objects.requireNonNull(check, "check");
    }

    /**
     * Returns the exact dotted path of the client capability.
     *
     * @return the non-empty protocol member path
     */
    @NotNull
    @Contract(pure = true)
    public String path() {
        return this.path;
    }

    /**
     * Returns the shape-specific enabling test used by capability lookup.
     *
     * @return the retained check category
     */
    @NotNull
    @Contract(pure = true)
    Check check() {
        return this.check;
    }

    /**
     * Classifies the JSON shape that enables a protocol feature.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Check {

        /**
         * Requires the literal boolean value {@code true}.
         */
        FLAG,

        /**
         * Requires an object with a non-empty {@code valueSet} array.
         */
        NON_EMPTY_VALUE_SET,

        /**
         * Requires an array containing the exact string {@code markdown}.
         */
        CONTAINS_MARKDOWN,

        /**
         * Requires an array containing the exact string {@code additionalTextEdits}.
         *
         * @since 0.2.0
         */
        CONTAINS_ADDITIONAL_TEXT_EDITS,

        /**
         * Requires an array containing the exact string {@code edit}.
         *
         * @since 0.2.0
         */
        CONTAINS_EDIT,

        /**
         * Requires an array containing the exact string {@code tooltip}.
         *
         * @since 0.2.0
         */
        CONTAINS_TOOLTIP
    }
}
