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
 * Verifies literal return values from every compiled navigation and formatting snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NavigationSnippetsTest {

    @Test
    @DisplayName("navigation and formatting snippets return their documented values")
    void snippetsReturnDocumentedValues() {
        assertAll(
                () -> assertEquals("2..5 word bcd", NavigationSnippets.hoverAtOffset()),
                () -> assertEquals(List.of("0..1"), NavigationSnippets.definitionTargets()),
                () -> assertEquals(List.of("0..1", "6..7"), NavigationSnippets.referencesSorted()),
                () -> assertEquals(List.of("TEXT@0..1", "TEXT@6..7"),
                        NavigationSnippets.documentHighlightsFromReferences()),
                () -> assertEquals(List.of("WRITE@0..1", "READ@6..7"), NavigationSnippets.documentHighlightKinds()),
                () -> assertEquals("2..4 port", NavigationSnippets.completionAtCaret()),
                () -> assertEquals("The port to **listen** on.", NavigationSnippets.completionResolve()),
                () -> assertEquals("import max\n", NavigationSnippets.completionEdits()),
                () -> assertEquals("max() 4", NavigationSnippets.completionCaret()),
                () -> assertEquals("clamp(value: int, maximum: int): int 18..30",
                        NavigationSnippets.signatureFromPieces()),
                () -> assertEquals("max(a: int, b: int) 1", NavigationSnippets.signatureHelpAtCaret()),
                () -> assertEquals(List.of("0..5 -> a b\\n"), NavigationSnippets.formatReplacements()),
                () -> assertEquals(List.of("7..12 -> c d\\n"), NavigationSnippets.rangeFormatting()),
                () -> assertEquals(List.of("2..5"), NavigationSnippets.locateSpan()));
    }
}
