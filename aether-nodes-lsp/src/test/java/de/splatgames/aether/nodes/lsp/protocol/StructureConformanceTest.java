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
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentHighlight;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentLink;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentLinkParams;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspHover;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspLocationLink;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspMarkupContent;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspFoldingRange;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspFoldingRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspSelectionRange;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspSelectionRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspDocumentSymbol;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspDocumentSymbolParams;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspSymbolInformation;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks structure and navigation codecs against both official meta models.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StructureConformanceTest {

    @TestFactory
    @NotNull
    List<DynamicTest> structureAndNavigationCasesConform() {
        return cases().stream()
                .map(testCase -> DynamicTest.dynamicTest(
                        testCase.type().getSimpleName(), () -> MetaModelAssertions.assertConforms(testCase)))
                .toList();
    }

    /**
     * Returns the explicit structure and navigation coverage table.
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
        final LspTextDocumentIdentifier document = new LspTextDocumentIdentifier("file:///full.lang");
        final LspTextDocumentIdentifier minimalDocument = new LspTextDocumentIdentifier("");
        final LspSelectionRange parent = LspSelectionRange.of(range, null);
        final LspDocumentSymbol child = LspDocumentSymbol.builder("child", 1, zeroRange, zeroRange).build();
        final LspDocumentSymbol fullSymbol = LspDocumentSymbol.builder("root", 5, range, range)
                .detail("detail")
                .tags(List.of(1))
                .children(List.of(child))
                .build();
        final LspDocumentSymbol minimalSymbol =
                LspDocumentSymbol.builder("", 1, zeroRange, zeroRange).build();
        final LspSymbolInformation fullSymbolInformation =
                new LspSymbolInformation("symbol", 26, List.of(1), true, location, "container");
        final LspSymbolInformation minimalSymbolInformation =
                new LspSymbolInformation("", 1, List.of(), false, new LspLocation("", zeroRange), null);
        final LspLocationLink fullLocationLink =
                new LspLocationLink(zeroRange, "file:///full.lang", range, zeroRange);
        final LspLocationLink minimalLocationLink =
                new LspLocationLink(null, "", zeroRange, zeroRange);
        final Map<String, String> progressOmitted = Map.of(
                "workDoneToken", "progress tokens are outside the protocol basis",
                "partialResultToken", "progress tokens are outside the protocol basis");
        return List.of(
                new ConformanceCase<>(LspMarkupContent.class, "MarkupContent", "MarkupContent",
                        LspMarkupContent.CODEC, LspMarkupContent.markdown("**text**"),
                        LspMarkupContent.plainText(""), Map.of(), Set.of()),
                new ConformanceCase<>(LspHover.class, "Hover", "Hover", LspHover.CODEC,
                        new LspHover(LspMarkupContent.markdown("**text**"), range),
                        new LspHover(LspMarkupContent.plainText(""), null), Map.of(), Set.of()),
                new ConformanceCase<>(LspFoldingRange.class, "FoldingRange", "FoldingRange", LspFoldingRange.CODEC,
                        new LspFoldingRange(1, 2, 3, 4, LspFoldingRange.REGION, "region"),
                        new LspFoldingRange(0, null, 0, null, null, null), Map.of(), Set.of()),
                new ConformanceCase<>(LspFoldingRangeParams.class,
                        "FoldingRangeParams", "FoldingRangeParams", LspFoldingRangeParams.CODEC,
                        new LspFoldingRangeParams(document), new LspFoldingRangeParams(minimalDocument),
                        progressOmitted, Set.of()),
                new ConformanceCase<>(LspSelectionRange.class,
                        "SelectionRange", "SelectionRange", LspSelectionRange.CODEC,
                        LspSelectionRange.of(zeroRange, parent), LspSelectionRange.of(zeroRange, null),
                        Map.of(), Set.of()),
                new ConformanceCase<>(LspSelectionRangeParams.class,
                        "SelectionRangeParams", "SelectionRangeParams", LspSelectionRangeParams.CODEC,
                        new LspSelectionRangeParams(document, List.of(position)),
                        new LspSelectionRangeParams(minimalDocument, List.of()), progressOmitted, Set.of()),
                new ConformanceCase<>(LspDocumentLink.class, "DocumentLink", "DocumentLink", LspDocumentLink.CODEC,
                        new LspDocumentLink(
                                range, "https://example.test", "open", JsonObject.builder().put("id", 1).build()),
                        new LspDocumentLink(zeroRange, null, null, null), Map.of(), Set.of()),
                new ConformanceCase<>(LspDocumentLinkParams.class,
                        "DocumentLinkParams", "DocumentLinkParams", LspDocumentLinkParams.CODEC,
                        new LspDocumentLinkParams(document), new LspDocumentLinkParams(minimalDocument),
                        progressOmitted, Set.of()),
                new ConformanceCase<>(LspDocumentSymbolParams.class,
                        "DocumentSymbolParams", "DocumentSymbolParams", LspDocumentSymbolParams.CODEC,
                        new LspDocumentSymbolParams(document), new LspDocumentSymbolParams(minimalDocument),
                        progressOmitted, Set.of()),
                new ConformanceCase<>(LspDocumentSymbol.class,
                        "DocumentSymbol", "DocumentSymbol", LspDocumentSymbol.CODEC,
                        fullSymbol, minimalSymbol,
                        Map.of("deprecated", "deprecated boolean is replaced by tags"), Set.of()),
                new ConformanceCase<>(LspSymbolInformation.class,
                        "SymbolInformation", "SymbolInformation", LspSymbolInformation.CODEC,
                        fullSymbolInformation, minimalSymbolInformation, Map.of(), Set.of()),
                new ConformanceCase<>(LspLocationLink.class,
                        "LocationLink", "LocationLink", LspLocationLink.CODEC,
                        fullLocationLink, minimalLocationLink, Map.of(), Set.of()),
                new ConformanceCase<>(LspDocumentHighlight.class,
                        "DocumentHighlight", "DocumentHighlight", LspDocumentHighlight.CODEC,
                        new LspDocumentHighlight(range, LspDocumentHighlight.WRITE),
                        new LspDocumentHighlight(zeroRange, null), Map.of(), Set.of()));
    }
}
