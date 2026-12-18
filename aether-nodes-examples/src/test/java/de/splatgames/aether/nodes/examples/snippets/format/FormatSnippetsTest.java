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

package de.splatgames.aether.nodes.examples.snippets.format;

import de.splatgames.aether.nodes.testkit.Golden;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Verifies every compiled format document and printer snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FormatSnippetsTest {

    @Test
    @DisplayName("format snippets produce their documented literal results")
    void snippetsProduceDocumentedResults() {
        final String[] calls = FormatSnippets.printCall().split("\\|", -1);
        final String trailing = FormatSnippets.trailingComma();
        final String filled = FormatSnippets.fillWords();
        final String tabs = FormatSnippets.printOptions();
        final Path resources = Path.of("src/test/resources/examples/snippets/format");

        assertEquals(2, calls.length);
        Golden.assertMatches(resources.resolve("print-call-narrow.txt"), calls[0]);
        Golden.assertMatches(resources.resolve("print-call-wide.txt"), calls[1]);
        Golden.assertMatches(resources.resolve("trailing-comma.txt"), trailing);
        Golden.assertMatches(resources.resolve("fill-words.txt"), filled);
        Golden.assertMatches(resources.resolve("print-options-tabs.txt"), tabs);
        assertAll(
                () -> assertFalse(calls[0].endsWith("\n")),
                () -> assertFalse(calls[1].endsWith("\n")),
                () -> assertFalse(trailing.endsWith("\n")),
                () -> assertFalse(filled.endsWith("\n")),
                () -> assertFalse(tabs.endsWith("\n")),
                () -> assertEquals("x = 42; value 4..6", FormatSnippets.annotatedRegions()),
                () -> assertEquals("2 2 4", FormatSnippets.columnWidths()));
    }
}
