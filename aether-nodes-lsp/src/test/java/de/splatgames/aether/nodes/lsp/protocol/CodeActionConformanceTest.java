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

import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspTestLanguage;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeAction;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeActionContext;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeActionParams;
import de.splatgames.aether.nodes.lsp.protocol.action.LspOptionalVersionedTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.action.LspTextDocumentEdit;
import de.splatgames.aether.nodes.lsp.protocol.action.LspWorkspaceEdit;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.ServerCapabilitiesBuilder;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks code-action and workspace-edit codecs and the capability against both official meta models.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class CodeActionConformanceTest {

    @TestFactory
    @NotNull
    List<DynamicTest> codeActionCasesConform() {
        return cases().stream()
                .map(testCase -> DynamicTest.dynamicTest(
                        testCase.type().getSimpleName(), () -> MetaModelAssertions.assertConforms(testCase)))
                .toList();
    }

    @Test
    @DisplayName("the options of the capability conform to both models")
    void capabilityConforms() {
        final JsonObject type = JsonObject.builder().put("kind", "reference").put("name", "ServerCapabilities").build();
        for (final LanguageFeatures features : List.of(
                LspTestLanguage.features(), LspTestLanguage.codeActionFeatures())) {
            final JsonObject capabilities = ServerCapabilitiesBuilder.of(
                    features, ClientCapabilities.of(ClientCapabilityPresets.vscodeLike())).build();

            assertThat(capabilities.has("codeActionProvider")).isTrue();
            assertThat(MetaModel.v317().check(capabilities, type, "")).isEmpty();
            assertThat(MetaModel.v317().postBaselinePaths(capabilities, type)).isEmpty();
            assertThat(MetaModel.v318().check(capabilities, type, "")).isEmpty();
        }
    }

    /**
     * Returns the explicit code-action coverage table.
     *
     * @return immutable conformance cases
     */
    @NotNull
    public static List<ConformanceCase<?>> cases() {
        final LspPosition zero = new LspPosition(0, 0);
        final LspRange zeroRange = new LspRange(zero, zero);
        final LspRange range = new LspRange(new LspPosition(1, 2), new LspPosition(3, 4));
        final LspTextDocumentIdentifier document = new LspTextDocumentIdentifier("file:///full.lang");
        final JsonObject diagnostic = JsonObject.builder()
                .put("range", range, LspRange.CODEC)
                .put("message", "problem")
                .build();
        final LspTextEdit textEdit = new LspTextEdit(range, "new");
        final LspOptionalVersionedTextDocumentIdentifier open =
                new LspOptionalVersionedTextDocumentIdentifier("file:///full.lang", 7);
        final LspOptionalVersionedTextDocumentIdentifier onDisk =
                new LspOptionalVersionedTextDocumentIdentifier("", null);
        final LspTextDocumentEdit documentEdit = new LspTextDocumentEdit(open, List.of(textEdit));
        final LspWorkspaceEdit workspaceEdit = new LspWorkspaceEdit(
                Map.of("file:///full.lang", List.of(textEdit)), List.of(documentEdit));
        final LspCodeActionContext fullContext = new LspCodeActionContext(
                List.of(diagnostic), List.of("quickfix", "own.kind"), LspCodeActionContext.AUTOMATIC);
        final LspCodeActionContext minimalContext = new LspCodeActionContext(List.of(), List.of(), null);
        return List.of(
                new ConformanceCase<>(LspOptionalVersionedTextDocumentIdentifier.class,
                        "OptionalVersionedTextDocumentIdentifier", "OptionalVersionedTextDocumentIdentifier",
                        LspOptionalVersionedTextDocumentIdentifier.CODEC, open, onDisk, Map.of(), Set.of()),
                new ConformanceCase<>(LspTextDocumentEdit.class,
                        "TextDocumentEdit", "TextDocumentEdit", LspTextDocumentEdit.CODEC,
                        documentEdit, new LspTextDocumentEdit(onDisk, List.of()), Map.of(), Set.of()),
                new ConformanceCase<>(LspWorkspaceEdit.class,
                        "WorkspaceEdit", "WorkspaceEdit", LspWorkspaceEdit.CODEC,
                        workspaceEdit, new LspWorkspaceEdit(null, null),
                        Map.of("changeAnnotations", "edits need no confirmation by the user"), Set.of()),
                new ConformanceCase<>(LspCodeActionContext.class,
                        "CodeActionContext", "CodeActionContext", LspCodeActionContext.CODEC,
                        fullContext, minimalContext, Map.of(), Set.of()),
                new ConformanceCase<>(LspCodeActionParams.class,
                        "CodeActionParams", "CodeActionParams", LspCodeActionParams.CODEC,
                        new LspCodeActionParams(document, range, fullContext),
                        new LspCodeActionParams(new LspTextDocumentIdentifier(""), zeroRange, minimalContext),
                        Map.of("workDoneToken", "progress tokens are outside the protocol basis",
                                "partialResultToken", "progress tokens are outside the protocol basis"), Set.of()),
                new ConformanceCase<>(LspCodeAction.class,
                        "CodeAction", "CodeAction", LspCodeAction.CODEC,
                        new LspCodeAction("title", "quickfix", List.of(diagnostic), true, workspaceEdit,
                                JsonObject.builder().put("id", 1).build()),
                        new LspCodeAction("", null, List.of(), null, null, null),
                        Map.of("disabled", "an action that cannot run is not offered",
                                "command", "actions carry edits only",
                                "tags", "actions are not marked as generated"), Set.of()));
    }
}
