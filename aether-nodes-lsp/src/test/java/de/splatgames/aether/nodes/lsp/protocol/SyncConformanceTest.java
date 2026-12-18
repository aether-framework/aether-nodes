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

import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidChangeParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidCloseParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidOpenParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidSaveParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentItem;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspVersionedTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspReferenceParams;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks text-synchronization protocol codecs against both official meta models.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyncConformanceTest {

    @TestFactory
    @NotNull
    List<DynamicTest> synchronizationCasesConform() {
        return cases().stream()
                .map(testCase -> DynamicTest.dynamicTest(
                        testCase.type().getSimpleName(), () -> MetaModelAssertions.assertConforms(testCase)))
                .toList();
    }

    /**
     * Returns the explicit text-synchronization coverage table.
     *
     * @return immutable conformance cases
     */
    @NotNull
    public static List<ConformanceCase<?>> cases() {
        final LspPosition position = new LspPosition(2, 3);
        final LspPosition zero = new LspPosition(0, 0);
        final LspRange range = new LspRange(position, new LspPosition(2, 5));
        final LspTextDocumentIdentifier document = new LspTextDocumentIdentifier("file:///full.lang");
        final LspTextDocumentIdentifier minimalDocument = new LspTextDocumentIdentifier("");
        final LspVersionedTextDocumentIdentifier versioned =
                new LspVersionedTextDocumentIdentifier("file:///full.lang", 4);
        final LspVersionedTextDocumentIdentifier minimalVersioned =
                new LspVersionedTextDocumentIdentifier("", 0);
        final LspContentChange ranged = new LspContentChange(range, "replacement");
        final LspContentChange whole = new LspContentChange(null, "");
        return List.of(
                new ConformanceCase<>(LspLocation.class, "Location", "Location", LspLocation.CODEC,
                        new LspLocation("file:///full.lang", range),
                        new LspLocation("", new LspRange(zero, zero)), Map.of(), Set.of()),
                new ConformanceCase<>(LspVersionedTextDocumentIdentifier.class,
                        "VersionedTextDocumentIdentifier", "VersionedTextDocumentIdentifier",
                        LspVersionedTextDocumentIdentifier.CODEC, versioned, minimalVersioned, Map.of(), Set.of()),
                new ConformanceCase<>(LspTextDocumentItem.class, "TextDocumentItem", "TextDocumentItem",
                        LspTextDocumentItem.CODEC,
                        new LspTextDocumentItem("file:///full.lang", "custom", 4, "document"),
                        new LspTextDocumentItem("", "", 0, ""), Map.of(), Set.of()),
                new ConformanceCase<>(LspTextDocumentPositionParams.class,
                        "TextDocumentPositionParams", "TextDocumentPositionParams",
                        LspTextDocumentPositionParams.CODEC,
                        new LspTextDocumentPositionParams(document, position),
                        new LspTextDocumentPositionParams(minimalDocument, zero), Map.of(), Set.of()),
                new ConformanceCase<>(LspReferenceParams.class, "ReferenceParams", "ReferenceParams",
                        LspReferenceParams.CODEC,
                        new LspReferenceParams(document, position, true),
                        new LspReferenceParams(minimalDocument, zero, false),
                        Map.of(
                                "workDoneToken", "progress tokens are outside the protocol basis",
                                "partialResultToken", "progress tokens are outside the protocol basis"),
                        Set.of()),
                new ConformanceCase<>(LspContentChange.class,
                        "TextDocumentContentChangeEvent", "TextDocumentContentChangeEvent",
                        LspContentChange.CODEC, ranged, whole,
                        Map.of("rangeLength", "deprecated; range is authoritative"), Set.of()),
                new ConformanceCase<>(LspDidOpenParams.class,
                        "DidOpenTextDocumentParams", "DidOpenTextDocumentParams", LspDidOpenParams.CODEC,
                        new LspDidOpenParams(new LspTextDocumentItem(
                                "file:///full.lang", "custom", 4, "document")),
                        new LspDidOpenParams(new LspTextDocumentItem("", "", 0, "")), Map.of(), Set.of()),
                new ConformanceCase<>(LspDidChangeParams.class,
                        "DidChangeTextDocumentParams", "DidChangeTextDocumentParams", LspDidChangeParams.CODEC,
                        new LspDidChangeParams(versioned, List.of(ranged, whole)),
                        new LspDidChangeParams(minimalVersioned, List.of()), Map.of(), Set.of()),
                new ConformanceCase<>(LspDidCloseParams.class,
                        "DidCloseTextDocumentParams", "DidCloseTextDocumentParams", LspDidCloseParams.CODEC,
                        new LspDidCloseParams(document), new LspDidCloseParams(minimalDocument), Map.of(), Set.of()),
                new ConformanceCase<>(LspDidSaveParams.class,
                        "DidSaveTextDocumentParams", "DidSaveTextDocumentParams", LspDidSaveParams.CODEC,
                        new LspDidSaveParams(document, "saved"),
                        new LspDidSaveParams(minimalDocument, null), Map.of(), Set.of()));
    }
}
