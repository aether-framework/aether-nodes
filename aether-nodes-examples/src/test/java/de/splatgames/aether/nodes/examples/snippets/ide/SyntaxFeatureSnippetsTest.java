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

package de.splatgames.aether.nodes.examples.snippets.ide;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies literal return values from every compiled syntax-feature snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SyntaxFeatureSnippetsTest {

    @Test
    @DisplayName("syntax feature snippets return their documented values")
    void snippetsReturnDocumentedValues() {
        assertAll(
                () -> assertEquals(List.of(
                                "variable@0..1",
                                "operator@2..3",
                                "comment@4..7",
                                "variable@10..11",
                                "operator@12..13"),
                        SyntaxFeatureSnippets.tokenClassifierMapping()),
                () -> assertEquals(
                        List.of("variable@0..1", "operator@2..3", "operator@12..13"),
                        SyntaxFeatureSnippets.highlightFilter()),
                () -> assertEquals("function@0..1", SyntaxFeatureSnippets.semanticHighlighting()),
                () -> assertEquals("domainType@24", SyntaxFeatureSnippets.customHighlightKinds()),
                () -> assertEquals(
                        List.of("0..12", "10..11"), SyntaxFeatureSnippets.foldingByNodeKinds()),
                () -> assertEquals("a/b", SyntaxFeatureSnippets.symbolsByNodeKinds()),
                () -> assertEquals(
                        List.of("10..11", "0..13", "0..14"),
                        SyntaxFeatureSnippets.selectionRangesChain()),
                () -> assertEquals("mem:///defs/a.blocks", SyntaxFeatureSnippets.documentLinks()));
    }
}
