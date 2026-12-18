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

package de.splatgames.aether.nodes.examples.minic;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.hygiene.HygieneTable;
import de.splatgames.aether.nodes.preprocess.ide.ExpansionNavigator;
import de.splatgames.aether.nodes.preprocess.ide.RenameFeasibility;
import de.splatgames.aether.nodes.preprocess.pattern.Fragment;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the fixed MiniC pattern definitions, recursive expansion and provenance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PatternMacrosTest {

    @Test
    @DisplayName("builds both fixed pattern macros with deterministic sorted names")
    void buildsWithoutDiagnostics() {
        assertAll(
                () -> assertEquals("swap", PatternMacros.swap().name()),
                () -> assertEquals("sum", PatternMacros.sum().name()),
                () -> assertEquals(List.of("sum", "swap"), PatternMacros.table().names()));
    }

    @Test
    @DisplayName("swap expands with a semi-opaque body temporary and root-context arguments")
    void swapExpandsHygienically() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c().withMacros(PatternMacros.table()),
                "main.c",
                "int main(int x) { int tmp = 1; swap!(tmp, x); }\n",
                Map.of(),
                diagnostics);
        final TokenBuffer tokens = parsed.tokens();
        final HygieneTable table = HygieneTable.create(parsed.sources());
        final ArrayList<Integer> tmpContexts = new ArrayList<>();
        for (int index = 0; index < tokens.size() - 1; index++) {
            if (tokens.text(index).equals("tmp")) {
                tmpContexts.add(table.contextOf(tokens, index));
            }
        }

        assertAll(
                () -> assertTrue(MiniCTesting.spellings(parsed.expanded()).contains(
                        "{ int tmp = tmp ; tmp = x ; x = tmp ; }")),
                () -> assertEquals(5, tmpContexts.size()),
                () -> assertEquals(SyntaxContext.ROOT, tmpContexts.get(0)),
                () -> assertFalse(table.marks(tmpContexts.get(1)).isEmpty()),
                () -> assertEquals(SyntaxContext.ROOT, tmpContexts.get(2)),
                () -> assertTrue(table.marks(tmpContexts.get(1)).getFirst().toString().contains("SEMI_OPAQUE")),
                () -> assertEquals(List.of(), diagnostics.snapshot().all()));
    }

    @Test
    @DisplayName("sum recursively expands empty, singleton, expression and assignment lists")
    void sumExpandsRecursively() {
        assertAll(
                () -> assertEquals("int v = 0 ;", sumSpellings("int v = sum!();\n")),
                () -> assertEquals("int v = ( 7 ) ;", sumSpellings("int v = sum!(7);\n")),
                () -> assertEquals(
                        "int v = ( 1 + 2 ) + ( x * 3 ) + ( f ( 4 , 5 ) ) ;",
                        sumSpellings("int v = sum!(1 + 2, x * 3, f(4, 5));\n")),
                () -> assertEquals(
                        "int v = ( a = 1 ) + ( 2 ) ;",
                        sumSpellings("int v = sum!(a = 1, 2);\n")),
                () -> assertEquals(
                        "int v = ( 1 ) + ( 2 ) + ( 3 ) + ( 4 ) + ( 5 ) + ( 6 ) + ( 7 ) + ( 8 ) + ( 9 ) + ( 10 ) ;",
                        sumSpellings("int v = sum!(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);\n")));
    }

    @Test
    @DisplayName("sum reports three rule failures and retains a non-matching invocation verbatim")
    void sumReportsNoMatchingRule() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c().withMacros(PatternMacros.table()),
                "main.c",
                "int v = sum!(1 2);\n",
                Map.of(),
                diagnostics);

        assertAll(
                () -> assertEquals("AN0460", MiniCTesting.codes(diagnostics.snapshot()).getFirst()),
                () -> assertEquals(3, diagnostics.snapshot().all().getFirst().notes().size()),
                () -> assertEquals("int v = sum!(1 2) ;", MiniCTesting.spellings(parsed.expanded())));
    }

    @Test
    @DisplayName("sum reports the configured recursive expansion-depth boundary")
    void sumHitsTheExpansionDepthLimit() {
        final String source = "int v = sum!(1, 2, 3, 4);\n";
        final Diagnostics limitedDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed limited = MiniCTesting.parse(
                MiniCFrontEnd.c()
                        .withMacros(PatternMacros.table())
                        .withLimits(PreprocessLimits.defaults().withMaxExpansionDepth(3)),
                "main.c", source, Map.of(), limitedDiagnostics);
        final Diagnostics completeDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed complete = MiniCTesting.parse(
                MiniCFrontEnd.c()
                        .withMacros(PatternMacros.table())
                        .withLimits(PreprocessLimits.defaults().withMaxExpansionDepth(4)),
                "main.c", source, Map.of(), completeDiagnostics);

        assertAll(
                () -> assertTrue(MiniCTesting.codes(limitedDiagnostics.snapshot()).contains("AN0483")),
                () -> assertEquals(
                        "int v = ( 1 ) + ( 2 ) + ( 3 ) + sum!(4)",
                        MiniCTesting.spellings(limited.expanded())),
                () -> assertEquals(
                        "int v = ( 1 ) + ( 2 ) + ( 3 ) + ( 4 ) ;",
                        MiniCTesting.spellings(complete.expanded())),
                () -> assertFalse(MiniCTesting.codes(completeDiagnostics.snapshot()).contains("AN0483")));
    }

    @Test
    @DisplayName("an argument copied through recursive sum maps to its one editable source span")
    void renamesAnArgumentInsideSum() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c().withMacros(PatternMacros.table()),
                "main.c",
                "int v = sum!(1, 2, 3, 4);\n",
                Map.of(),
                diagnostics);
        final TokenBuffer tokens = parsed.tokens();
        Span occurrence = null;
        for (int index = 0; index < tokens.size() - 1; index++) {
            if (tokens.text(index).equals("2")) {
                occurrence = tokens.span(index);
                break;
            }
        }
        final RenameFeasibility result = ExpansionNavigator.of(parsed.sources())
                .renameFeasibility(List.of(java.util.Objects.requireNonNull(occurrence, "occurrence")));
        final RenameFeasibility.Allowed allowed = assertInstanceOf(RenameFeasibility.Allowed.class, result);

        assertEquals(List.of(Span.of(parsed.sources().units().getFirst().id(), 16, 17)), allowed.edits());
    }

    @Test
    @DisplayName("the expression fragment stops before the invocation comma")
    void expressionFragmentStopsAtComma() {
        final TokenBuffer tokens = Tokenizer.tokenize(
                SourceText.of("fragment.c", "1 + 2, 3"),
                MiniCKind.KINDS.vocabulary(),
                MiniCLexer.LEXER);
        final Fragment fragment = PatternMacros.expression();

        assertEquals(5, fragment.match(tokens, 0, tokens.size() - 1, Cancellation.NONE));
    }

    /**
     * Expands one complete statement with the fixed pattern table.
     *
     * @param source MiniC source
     * @return normalized expanded spellings
     */
    @NotNull
    private static String sumSpellings(@NotNull final String source) {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c().withMacros(PatternMacros.table()),
                "main.c", source, Map.of(), diagnostics);
        assertEquals(List.of(), diagnostics.snapshot().all());
        return MiniCTesting.spellings(parsed.expanded());
    }
}
