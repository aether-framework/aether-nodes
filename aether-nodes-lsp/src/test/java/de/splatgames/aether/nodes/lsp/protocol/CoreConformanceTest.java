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

import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks foundational protocol codecs against both official meta models.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CoreConformanceTest {

    @TestFactory
    @NotNull
    List<DynamicTest> coreCasesConform() {
        return cases().stream()
                .map(testCase -> DynamicTest.dynamicTest(
                        testCase.type().getSimpleName(), () -> MetaModelAssertions.assertConforms(testCase)))
                .toList();
    }

    /**
     * Returns the explicit foundational coverage table.
     *
     * @return immutable conformance cases
     */
    @NotNull
    public static List<ConformanceCase<?>> cases() {
        final LspPosition positionFull = new LspPosition(10, 20);
        final LspPosition positionMinimal = new LspPosition(0, 0);
        final LspRange rangeFull = new LspRange(positionFull, new LspPosition(11, 3));
        final LspRange rangeMinimal = new LspRange(positionMinimal, positionMinimal);
        return List.of(
                new ConformanceCase<>(
                        LspPosition.class,
                        "Position",
                        "Position",
                        LspPosition.CODEC,
                        positionFull,
                        positionMinimal,
                        Map.of(),
                        Set.of()),
                new ConformanceCase<>(
                        LspRange.class,
                        "Range",
                        "Range",
                        LspRange.CODEC,
                        rangeFull,
                        rangeMinimal,
                        Map.of(),
                        Set.of()),
                new ConformanceCase<>(
                        LspTextDocumentIdentifier.class,
                        "TextDocumentIdentifier",
                        "TextDocumentIdentifier",
                        LspTextDocumentIdentifier.CODEC,
                        new LspTextDocumentIdentifier("file:///workspace/full.lang"),
                        new LspTextDocumentIdentifier(""),
                        Map.of(),
                        Set.of()));
    }
}
