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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.testkit.Golden;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the exact results documented by the compiled diagnostic-rendering snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RenderSnippetsTest {

    @Test
    @DisplayName("shortRender writes the documented compact diagnostic")
    void shortRenderWritesCompactDiagnostic() {
        final String rendered = RenderSnippets.shortRender();
        assertEquals("config.mc:1:8: error: invalid port\n", rendered);
        Golden.assertMatches(Path.of("src/test/resources/examples/snippets/render/short.txt"), rendered);
    }

    @Test
    @DisplayName("humanRender writes the documented annotated diagnostic")
    void humanRenderWritesAnnotatedDiagnostic() {
        final String rendered = RenderSnippets.humanRender();
        assertEquals("""
                error: expected an expression, found `*`
                 --> input.calc:1:5
                  |
                1 | 1 + * 2
                  |     ^

                error: aborting due to 1 previous error
                """, rendered);
        Golden.assertMatches(Path.of("src/test/resources/examples/snippets/render/human.txt"), rendered);
    }

    @Test
    @DisplayName("humanRenderError matches the original human rendering")
    void humanRenderErrorMatchesOriginal() {
        assertEquals(RenderSnippets.humanRender(), RenderSnippets.humanRenderError());
    }

    @Test
    @DisplayName("proseRender writes the documented prose diagnostic")
    void proseRenderWritesTheDocumentedProseDiagnostic() {
        final String rendered = RenderSnippets.proseRender();
        assertEquals("""
                -- ERROR ------------------------------------------------------------ input.calc

                Expected an expression, found `*`.

                1| 1 + * 2
                       ^

                Error: Aborting due to 1 previous error.
                """, rendered);
        Golden.assertMatches(Path.of("src/test/resources/examples/snippets/render/prose.txt"), rendered);
    }

    @Test
    @DisplayName("proseRenderError matches the original prose rendering")
    void proseRenderErrorMatchesOriginal() {
        assertEquals(RenderSnippets.proseRender(), RenderSnippets.proseRenderError());
    }

    @Test
    @DisplayName("humanRenderLabelled writes the documented label and help child")
    void humanRenderLabelledWritesLabelAndHelp() {
        final String rendered = RenderSnippets.humanRenderLabelled();
        assertEquals("""
                error: expected an expression
                 --> input.calc:1:5
                  |
                1 | 1 + * 2
                  |     ^ expected an expression
                  |
                  | = help: insert a value before the operator

                error: aborting due to 1 previous error
                """, rendered);
        Golden.assertMatches(Path.of("src/test/resources/examples/snippets/render/labels.txt"), rendered);
    }

    @Test
    @DisplayName("humanRenderHelp matches the original labelled rendering")
    void humanRenderHelpMatchesOriginal() {
        assertEquals(RenderSnippets.humanRenderLabelled(), RenderSnippets.humanRenderHelp());
    }

    @Test
    @DisplayName("renderSuggestion shows the machine-applicable replacement")
    void renderSuggestionShowsReplacement() {
        Golden.assertMatches(
                Path.of("src/test/resources/examples/snippets/render/suggestion.txt"),
                RenderSnippets.renderSuggestion());
    }

    @Test
    @DisplayName("humanPalette applies the documented custom error colour")
    void humanPaletteAppliesCustomErrorColor() {
        assertEquals("\u001B[1;35merror\u001B[0m: invalid input\n\n"
                + "\u001B[1;35merror:\u001B[0m aborting due to 1 previous error\n",
                RenderSnippets.humanPalette());
    }

    @Test
    @DisplayName("rawRender writes the documented semantic diagnostic")
    void rawRenderWritesSemanticDiagnostic() {
        final String rendered = RenderSnippets.rawRender();
        assertEquals("config.mc:1:8-1:10: error - \"invalid port\"\n", rendered);
        Golden.assertMatches(Path.of("src/test/resources/examples/snippets/render/raw.txt"), rendered);
    }

    @Test
    @DisplayName("resolveProvenance finds the copied argument spelling")
    void resolveProvenanceFindsArgumentSpelling() {
        assertEquals("#0:2..7 EXPANDED", RenderSnippets.resolveProvenance());
    }

    @Test
    @DisplayName("measureWidth counts mixed terminal cells")
    void measureWidthCountsTerminalCells() {
        assertEquals("10", RenderSnippets.measureWidth());
    }

    @Test
    @DisplayName("elideFrames keeps balanced ends around the skipped middle")
    void elideFramesKeepsSequenceEnds() {
        assertEquals("[1, 2, 3] | 4 | [8, 9, 10]", RenderSnippets.elideFrames());
    }

    @Test
    @DisplayName("relativePaths uses slash-separated project-relative names")
    void relativePathsUsesProjectRelativeNames() {
        assertEquals("src/app.cfg", RenderSnippets.relativePaths());
    }
}
