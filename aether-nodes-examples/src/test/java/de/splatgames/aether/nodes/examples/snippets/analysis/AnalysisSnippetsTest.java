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

package de.splatgames.aether.nodes.examples.snippets.analysis;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.Symbol;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every compiled semantic-analysis snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AnalysisSnippetsTest {

    @Test
    @DisplayName("semantic-analysis snippets produce their documented literal results")
    void snippetsProduceDocumentedResults() {
        assertAll(
                () -> assertEquals("function count", AnalysisSnippets.analysisSymbols()),
                () -> assertEquals(
                        "cannot find lenght, did you mean length",
                        AnalysisSnippets.analysisResolution()),
                () -> assertEquals("length 2", AnalysisSnippets.analysisScope()),
                () -> assertEquals("0 1 length", AnalysisSnippets.analysisLexicalEnv()),
                () -> assertEquals("AN0521 true", AnalysisSnippets.analysisResolutionDiagnostics()),
                () -> assertEquals("AN0523", AnalysisSnippets.inaccessibleName()),
                () -> assertEquals("length", AnalysisSnippets.analysisSuggestions()),
                () -> assertEquals("true 0 1 y", AnalysisSnippets.analysisInterner()));
    }

    @Test
    @DisplayName("the exhaustive resolution switch handles a missing name without suggestions")
    void handlesMissingNameWithoutSuggestions() {
        final Resolution<ExampleSymbol> resolution = new Resolution.NotFound<>(Name.of("zzz"), List.of());

        final String text = switch (resolution) {
            case Resolution.Found<ExampleSymbol>(final ExampleSymbol symbol) -> "found " + symbol.name();
            case Resolution.Overloaded<ExampleSymbol>(final List<ExampleSymbol> candidates) ->
                    "overloaded " + candidates.size();
            case Resolution.Ambiguous<ExampleSymbol>(final List<ExampleSymbol> candidates) ->
                    "ambiguous " + candidates.size();
            case Resolution.NotFound<ExampleSymbol>(final Name name, final List<ExampleSymbol> suggestions) ->
                    suggestions.isEmpty()
                            ? "cannot find " + name
                            : "cannot find " + name + ", did you mean " + suggestions.getFirst().name();
            case Resolution.Inaccessible<ExampleSymbol>(final ExampleSymbol symbol, final String reason) ->
                    "cannot access " + symbol.name() + ": " + reason;
        };

        assertEquals("cannot find zzz", text);
    }

    /**
     * Defines the symbol type needed to compile the exhaustive switch example.
     *
     * @param name the symbol name
     * @param namespace the symbol namespace
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ExampleSymbol(@NotNull Name name, @NotNull Namespace namespace) implements Symbol {
    }
}
