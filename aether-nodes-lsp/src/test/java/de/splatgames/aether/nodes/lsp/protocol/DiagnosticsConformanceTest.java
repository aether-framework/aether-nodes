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

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspRelatedInformation;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspDocumentFormattingParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspDocumentRangeFormattingParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspFormattingOptions;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokens;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokensLegend;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokensParams;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokensRangeParams;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks diagnostics, semantic tokens, edits, and formatting codecs against both official meta models.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticsConformanceTest {

    @TestFactory
    @NotNull
    List<DynamicTest> diagnosticAndFormattingCasesConform() {
        return cases().stream()
                .map(testCase -> DynamicTest.dynamicTest(
                        testCase.type().getSimpleName(), () -> MetaModelAssertions.assertConforms(testCase)))
                .toList();
    }

    /**
     * Returns the explicit diagnostics and formatting coverage table.
     *
     * @return immutable conformance cases
     */
    @NotNull
    public static List<ConformanceCase<?>> cases() {
        final LspPosition zero = new LspPosition(0, 0);
        final LspPosition position = new LspPosition(1, 2);
        final LspRange zeroRange = new LspRange(zero, zero);
        final LspRange range = new LspRange(position, new LspPosition(3, 4));
        final LspLocation location = new LspLocation("file:///full.lang", range);
        final LspRelatedInformation related = new LspRelatedInformation(location, "related");
        final LspDiagnostic fullDiagnostic = new LspDiagnostic(
                range, 1, "E1", "https://example.test/E1", "compiler", "message", List.of(1), List.of(related),
                JsonObject.builder().put("fix", true).build());
        final LspDiagnostic minimalDiagnostic = new LspDiagnostic(
                zeroRange, null, null, null, null, "", List.of(), List.of(), null);
        final LspTextDocumentIdentifier document = new LspTextDocumentIdentifier("file:///full.lang");
        final LspTextDocumentIdentifier minimalDocument = new LspTextDocumentIdentifier("");
        final LspFormattingOptions fullOptions = new LspFormattingOptions(
                4, true, true, true, true, JsonObject.empty());
        final LspFormattingOptions minimalOptions = new LspFormattingOptions(
                0, false, null, null, null, JsonObject.empty());
        final Map<String, String> tokensOmitted = Map.of(
                "workDoneToken", "progress tokens are outside the protocol basis",
                "partialResultToken", "progress tokens are outside the protocol basis");
        return List.of(
                new ConformanceCase<>(LspRelatedInformation.class,
                        "DiagnosticRelatedInformation", "DiagnosticRelatedInformation",
                        LspRelatedInformation.CODEC, related,
                        new LspRelatedInformation(new LspLocation("", zeroRange), ""), Map.of(), Set.of()),
                new ConformanceCase<>(LspDiagnostic.class, "Diagnostic", "Diagnostic", LspDiagnostic.CODEC,
                        fullDiagnostic, minimalDiagnostic, Map.of(), Set.of()),
                new ConformanceCase<>(LspPublishDiagnosticsParams.class,
                        "PublishDiagnosticsParams", "PublishDiagnosticsParams", LspPublishDiagnosticsParams.CODEC,
                        new LspPublishDiagnosticsParams("file:///full.lang", 3, List.of(fullDiagnostic)),
                        new LspPublishDiagnosticsParams("", null, List.of()), Map.of(), Set.of()),
                new ConformanceCase<>(LspSemanticTokensLegend.class,
                        "SemanticTokensLegend", "SemanticTokensLegend", LspSemanticTokensLegend.CODEC,
                        new LspSemanticTokensLegend(List.of("type"), List.of("declaration")),
                        new LspSemanticTokensLegend(List.of(), List.of()), Map.of(), Set.of()),
                new ConformanceCase<>(LspSemanticTokensParams.class,
                        "SemanticTokensParams", "SemanticTokensParams", LspSemanticTokensParams.CODEC,
                        new LspSemanticTokensParams(document), new LspSemanticTokensParams(minimalDocument),
                        tokensOmitted, Set.of()),
                new ConformanceCase<>(LspSemanticTokensRangeParams.class,
                        "SemanticTokensRangeParams", "SemanticTokensRangeParams", LspSemanticTokensRangeParams.CODEC,
                        new LspSemanticTokensRangeParams(document, range),
                        new LspSemanticTokensRangeParams(minimalDocument, zeroRange), tokensOmitted, Set.of()),
                new ConformanceCase<>(LspSemanticTokens.class, "SemanticTokens", "SemanticTokens",
                        LspSemanticTokens.CODEC, LspSemanticTokens.of("r", new int[]{0, 0, 1, 0, 0}),
                        LspSemanticTokens.of(null, new int[0]), Map.of(), Set.of()),
                new ConformanceCase<>(LspTextEdit.class, "TextEdit", "TextEdit", LspTextEdit.CODEC,
                        new LspTextEdit(range, "replacement"), new LspTextEdit(zeroRange, ""), Map.of(), Set.of()),
                new ConformanceCase<>(LspFormattingOptions.class,
                        "FormattingOptions", "FormattingOptions", LspFormattingOptions.CODEC,
                        fullOptions, minimalOptions, Map.of(), Set.of()),
                new ConformanceCase<>(LspDocumentFormattingParams.class,
                        "DocumentFormattingParams", "DocumentFormattingParams", LspDocumentFormattingParams.CODEC,
                        new LspDocumentFormattingParams(document, fullOptions),
                        new LspDocumentFormattingParams(minimalDocument, minimalOptions),
                        Map.of("workDoneToken", "progress tokens are outside the protocol basis"), Set.of()),
                new ConformanceCase<>(LspDocumentRangeFormattingParams.class,
                        "DocumentRangeFormattingParams", "DocumentRangeFormattingParams",
                        LspDocumentRangeFormattingParams.CODEC,
                        new LspDocumentRangeFormattingParams(document, range, fullOptions),
                        new LspDocumentRangeFormattingParams(minimalDocument, zeroRange, minimalOptions),
                        Map.of("workDoneToken", "progress tokens are outside the protocol basis"), Set.of()));
    }
}
