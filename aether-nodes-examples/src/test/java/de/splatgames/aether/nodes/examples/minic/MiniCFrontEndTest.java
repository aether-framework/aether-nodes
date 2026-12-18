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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.IncludeEdge;
import de.splatgames.aether.nodes.preprocess.IncludeEdgeKind;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.hygiene.HygieneTable;
import de.splatgames.aether.nodes.preprocess.ide.RejectReason;
import de.splatgames.aether.nodes.preprocess.ide.RenameFeasibility;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.preprocess.token.ProceduralMacro;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.testkit.dump.Dumps;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies MiniC preprocessing, parsing, hygiene, limits and cancellation as one front-end pipeline.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MiniCFrontEndTest {

    /**
     * Header used to contrast C capture with mixed-site hygiene.
     */
    @NotNull
    private static final String SWAP_HEADER = """
            #pragma once
            #define SWAP(a, b) { int tmp = a; a = b; b = tmp; }
            """;

    /**
     * Program used to contrast C capture with mixed-site hygiene.
     */
    @NotNull
    private static final String SWAP_PROGRAM = """
            #include "swap.h"
            int tmp = 1;
            int main(int x) {
              SWAP(tmp, x)
              return tmp;
            }
            """;

    @Test
    @DisplayName("C macro hygiene captures a caller argument with the macro local")
    void swapCapturesWithoutHygiene() {
        assertSwapBinding(MiniCFrontEnd.c(), 37);
    }

    @Test
    @DisplayName("mixed-site macro hygiene keeps the caller argument bound to the global")
    void swapIsHygienicWithMixedSite() {
        assertSwapBinding(MiniCFrontEnd.hygienic(), 4);
    }

    @Test
    @DisplayName("include guards enter a header once and skip its second inclusion")
    void includesGuardedHeaderOnce() {
        final String source = "#include \"a.h\"\n#include \"a.h\"\nint v = VALUE;\n";
        final String header = "#ifndef A_H\n#define A_H\n#define VALUE 42\n#endif\n";
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c(), "main.c", source, Map.of("/a.h", header), diagnostics);

        assertAll(
                () -> assertEquals("int v = 42 ;", MiniCTesting.spellings(parsed.expanded())),
                () -> assertEquals(
                        List.of(IncludeEdgeKind.ENTERED, IncludeEdgeKind.SKIPPED_GUARDED),
                        parsed.expanded().report().includes().stream().map(IncludeEdge::kind).toList()),
                () -> assertEquals(List.of(), diagnostics.snapshot().all()));
    }

    @Test
    @DisplayName("pragma once enters a header once and skips its second inclusion")
    void pragmaOnceSkipsSecondInclusion() {
        final String source = "#include \"once.h\"\n#include \"once.h\"\nint v = ONCE;\n";
        final String header = "#pragma once\n#define ONCE 7\n";
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c(), "main.c", source, Map.of("/once.h", header), diagnostics);

        assertAll(
                () -> assertEquals("int v = 7 ;", MiniCTesting.spellings(parsed.expanded())),
                () -> assertEquals(
                        List.of(IncludeEdgeKind.ENTERED, IncludeEdgeKind.SKIPPED_ONCE),
                        parsed.expanded().report().includes().stream().map(IncludeEdge::kind).toList()),
                () -> assertEquals(List.of(), diagnostics.snapshot().all()));
    }

    @Test
    @DisplayName("a missing include reports AN0400 with the attempted canonical resource")
    void reportsMissingInclude() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c(), "main.c", "#include \"nope.h\"\n", Map.of(), diagnostics);
        final DiagnosticList list = diagnostics.finish();
        final String rendered = MiniCFrontEnd.LANGUAGE.render(list, parsed.sources());

        assertAll(
                () -> assertEquals(List.of("AN0400"), MiniCTesting.codes(list)),
                () -> assertTrue(rendered.contains("cannot find include nope.h")),
                () -> assertTrue(rendered.contains("tried: mem:/nope.h")),
                () -> assertEquals(IncludeEdgeKind.FAILED, parsed.expanded().report().includes().getFirst().kind()));
    }

    @Test
    @DisplayName("line directives change presumed diagnostics and the built-in line macro")
    void expandsLineMacroAndHonoursLineDirective() {
        final String source = "int a = __LINE__;\n#line 100 \"gen.c\"\nint b = __LINE__;\nint c = ;\n";
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c(), "main.c", source, Map.of(), diagnostics);
        final DiagnosticList list = diagnostics.finish();
        final String rendered = MiniCFrontEnd.LANGUAGE.render(list, parsed.sources());

        assertAll(
                () -> assertEquals("int a = 1 ; int b = 100 ; int c = ;",
                        MiniCTesting.spellings(parsed.expanded())),
                () -> assertTrue(rendered.contains(" --> gen.c:101:8")),
                () -> assertTrue(rendered.contains("4 | int c = ;")));
    }

    @Test
    @DisplayName("malformed parameter lists remain recoverable function declarations")
    void malformedParameterListsRemainRecoverable() {
        final Diagnostics firstDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed first = MiniCTesting.parse(
                MiniCFrontEnd.c(), "first.c", "int f(+) { }", Map.of(), firstDiagnostics);
        final Diagnostics secondDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed second = MiniCTesting.parse(
                MiniCFrontEnd.c(), "second.c", "int f(int a, +) { }", Map.of(), secondDiagnostics);

        assertAll(
                () -> assertEquals(
                        MiniCKind.KINDS.kind(MiniCKind.FUNCTION), first.tree().root().children().getFirst().kind()),
                () -> assertEquals(
                        MiniCKind.KINDS.kind(MiniCKind.FUNCTION), second.tree().root().children().getFirst().kind()),
                () -> assertEquals(List.of("AN0200"), MiniCTesting.codes(firstDiagnostics.snapshot())),
                () -> assertEquals(List.of("AN0200"), MiniCTesting.codes(secondDiagnostics.snapshot())));
    }

    @Test
    @DisplayName("missing initializers name the optional equals sign among expected tokens")
    void reportsMissingInitializerEqualsSign() {
        final Diagnostics fileDiagnostics = Diagnostics.create();
        MiniCTesting.parse(MiniCFrontEnd.c(), "file.c", "int value 1;\n", Map.of(), fileDiagnostics);
        final Diagnostics localDiagnostics = Diagnostics.create();
        MiniCTesting.parse(
                MiniCFrontEnd.c(), "local.c", "int main() { int value 1; }\n", Map.of(), localDiagnostics);

        assertAll(
                () -> assertTrue(fileDiagnostics.snapshot().all().getFirst().message()
                        .toPlainString().contains("`=`")),
                () -> assertTrue(localDiagnostics.snapshot().all().getFirst().message()
                        .toPlainString().contains("`=`")));
    }

    @Test
    @DisplayName("a missing expression after an empty macro points at its use")
    void reportsMissingExpressionAfterEmptyMacroAtTheUse() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c(), "main.c", "#define E\nint v = E;\n", Map.of(), diagnostics);
        final String rendered = MiniCFrontEnd.LANGUAGE.render(diagnostics.finish(), parsed.sources());

        assertAll(
                () -> assertTrue(rendered.contains(" --> main.c:2:8")),
                () -> assertFalse(rendered.contains(" --> main.c:1:1")));
    }

    @Test
    @DisplayName("a missing expression after a partial macro body remains on the use line")
    void reportsPartialMacroExpressionAtTheUse() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c(), "main.c", "#define BAD 1 +\nint v = BAD;\n", Map.of(), diagnostics);
        final String rendered = MiniCFrontEnd.LANGUAGE.render(diagnostics.finish(), parsed.sources());

        assertAll(
                () -> assertTrue(rendered.contains(" --> main.c:2:9")),
                () -> assertFalse(rendered.contains(" --> main.c:1:1")));
    }

    @Test
    @DisplayName("lexer diagnostics are forwarded through preprocessing and parsing exactly once")
    void reportsLexerDiagnosticExactlyOnce() {
        final Diagnostics diagnostics = Diagnostics.create();
        MiniCTesting.parse(
                MiniCFrontEnd.c(), "main.c", "int v = \"abc;\nint w = 1;\n", Map.of(), diagnostics);
        final List<String> codes = MiniCTesting.codes(diagnostics.snapshot());

        assertAll(
                () -> assertEquals(1L, codes.stream().filter("AN0101"::equals).count()),
                () -> assertEquals(List.of("AN0101", "AN0200"), codes));
    }

    @Test
    @DisplayName("step-budget exhaustion reports AN0600 and returns truncated output")
    void stepBudgetTruncatesAndReports() {
        final String source = """
                #define A B B
                #define B C C
                #define C 1
                int v = A;
                """;
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = request("main.c", source, diagnostics)
                .withBudget(Budget.create(BudgetLimits.defaults().withMaxSteps(3)));
        final MiniCFrontEnd.Parsed parsed = MiniCFrontEnd.c().parse(request);
        final DiagnosticList list = diagnostics.finish();
        final String rendered = MiniCFrontEnd.LANGUAGE.render(list, parsed.sources());

        assertAll(
                () -> assertEquals("int v = A", MiniCTesting.spellings(parsed.expanded())),
                () -> assertTrue(parsed.expanded().report().budgetExhausted()),
                () -> assertEquals(3L, parsed.expanded().report().steps()),
                () -> assertTrue(MiniCTesting.codes(list).contains("AN0600")),
                () -> assertTrue(rendered.contains(" --> main.c:4:9")));
    }

    @Test
    @DisplayName("a request cancelled before preprocessing throws and leaves diagnostics open")
    void preCancelledRequestThrows() {
        final Diagnostics diagnostics = Diagnostics.create();
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        final PreprocessRequest request = request("main.c", "int v = 1;\n", diagnostics)
                .withCancellation(source.token());

        assertThrows(CancelledException.class, () -> MiniCFrontEnd.c().parse(request));
        assertFalse(diagnostics.isFinished());
    }

    @Test
    @DisplayName("cancellation requested by a macro callback propagates unchanged")
    void cancellationFromAMacroCallbackThrows() {
        final Diagnostics diagnostics = Diagnostics.create();
        final CancellationSource source = CancellationSource.create();
        final ProceduralMacro stop = ProceduralMacro.objectLike("STOP", (invocation, output) -> {
            source.cancel();
            return MacroResult.expanded();
        });
        final MiniCFrontEnd frontEnd = MiniCFrontEnd.c().withMacros(MacroTable.of(List.of(stop)));
        final PreprocessRequest request = request("main.c", "int v = STOP;\n", diagnostics)
                .withCancellation(source.token());

        assertThrows(CancelledException.class, () -> frontEnd.parse(request));
        assertFalse(diagnostics.isFinished());
    }

    @Test
    @DisplayName("parsing with a finished diagnostic collector is rejected")
    void rejectsFinishedDiagnosticCollector() {
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = request("main.c", "int v = 1;\n", diagnostics);
        diagnostics.finish();

        assertThrows(IllegalStateException.class, () -> MiniCFrontEnd.c().parse(request));
    }

    @Test
    @DisplayName("conditionals evaluate defined names and integer operators")
    void evaluatesConditionals() {
        final String source = """
                #define X 1
                #if defined(X) || 1 + 2 == 3
                int v = 1;
                #else
                int v = 2;
                #endif
                """;
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c(), "main.c", source, Map.of(), diagnostics);

        assertAll(
                () -> assertEquals("int v = 1 ;", MiniCTesting.spellings(parsed.expanded())),
                () -> assertEquals(1, parsed.expanded().report().inactiveRanges().size()),
                () -> assertEquals(List.of(), diagnostics.snapshot().all()));
    }

    @Test
    @DisplayName("CRLF splices remain lossless and mutually recursive macros terminate")
    void preservesSplicesAndStopsMutualRecursion() {
        final Diagnostics spliceDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed splice = MiniCTesting.parse(
                MiniCFrontEnd.c(),
                "splice.c",
                "#define SUM 1 +\\\r\n 2\r\nint w = SUM;\r\n",
                Map.of(),
                spliceDiagnostics);
        final Diagnostics recursiveDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed recursive = MiniCTesting.parse(
                MiniCFrontEnd.c(),
                "recursive.c",
                "#define A B\n#define B A\nint v = A + B;\n",
                Map.of(),
                recursiveDiagnostics);

        assertAll(
                () -> assertEquals("int w = 1 + 2 ;", MiniCTesting.spellings(splice.expanded())),
                () -> assertTrue(splice.tree().text().contains("\\\r\n")),
                () -> assertEquals(List.of(), spliceDiagnostics.snapshot().all()),
                () -> assertEquals("int v = A + B ;", MiniCTesting.spellings(recursive.expanded())),
                () -> assertEquals(List.of(), recursiveDiagnostics.snapshot().all()));
    }

    @Test
    @DisplayName("unknown pragmas are ignored without reaching the MiniC grammar")
    void ignoresUnknownPragmas() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c(), "main.c", "#pragma pack\nint value = 1;\n", Map.of(), diagnostics);

        assertAll(
                () -> assertEquals("int value = 1 ;", MiniCTesting.spellings(parsed.expanded())),
                () -> assertEquals(List.of(), diagnostics.snapshot().all()));
    }

    @Test
    @DisplayName("error and unknown directives report their framework codes")
    void directivesReportErrors() {
        final Diagnostics errorDiagnostics = Diagnostics.create();
        MiniCTesting.parse(MiniCFrontEnd.c(), "main.c", "#error stop here\n", Map.of(), errorDiagnostics);
        final Diagnostics unknownDiagnostics = Diagnostics.create();
        MiniCTesting.parse(MiniCFrontEnd.c(), "main.c", "#foo bar\n", Map.of(), unknownDiagnostics);

        assertAll(
                () -> assertEquals(List.of("AN0434"), MiniCTesting.codes(errorDiagnostics.snapshot())),
                () -> assertTrue(errorDiagnostics.snapshot().all().getFirst().message()
                        .toPlainString().contains("stop here")),
                () -> assertEquals(List.of("AN0420"), MiniCTesting.codes(unknownDiagnostics.snapshot())));
    }

    @Test
    @DisplayName("stringize paste and variadic optional groups preserve their token semantics")
    void stringizesPastesAndVariadics() {
        final String source = """
                #define STR(x) #x
                #define CAT(a, b) a##b
                #define F(fmt, ...) f(fmt __VA_OPT__(,) __VA_ARGS__)
                int foo = 1;
                int v = F(1) + F(1, 2, 3);
                int w = CAT(fo, o);
                int text = STR(a  b);
                """;
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c(), "main.c", source, Map.of(), diagnostics);

        assertAll(
                () -> assertTrue(MiniCTesting.spellings(parsed.expanded()).contains(
                        "int v = f ( 1 ) + f ( 1 , 2 , 3 ) ;")),
                () -> assertTrue(MiniCTesting.spellings(parsed.expanded()).contains("int w = foo ;")),
                () -> assertTrue(MiniCTesting.spellings(parsed.expanded()).contains("\"a b\"")),
                () -> assertEquals(List.of(), diagnostics.snapshot().all()));
    }

    @Test
    @DisplayName("keyword tokens remain valid macro names and replacement results")
    void keywordsAreMacroNames() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c(), "main.c", "#define KW int\nKW x = 1;\n", Map.of(), diagnostics);

        assertAll(
                () -> assertEquals("int x = 1 ;", MiniCTesting.spellings(parsed.expanded())),
                () -> assertEquals(MiniCKind.KINDS.kind(MiniCKind.VARIABLE),
                        parsed.tree().root().children().getFirst().kind()),
                () -> assertEquals(List.of(), diagnostics.snapshot().all()));
    }

    @Test
    @DisplayName("reduced provenance keeps spellings but reports and drops hygiene")
    void detailLevelsKeepSpellingsButDropHygiene() {
        final String source = """
                #define SWAP(a, b) { int tmp = a; a = b; b = tmp; }
                int main(int x, int y) {
                  SWAP(x, y)
                  swap!(x, y)
                  return sum!(x);
                }
                """;
        final Diagnostics fullDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed full = MiniCTesting.parse(
                MiniCFrontEnd.hygienic().withMacros(PatternMacros.table()),
                "full.c", source, Map.of(), fullDiagnostics);
        final Diagnostics flattenedDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed flattened = MiniCTesting.parse(
                MiniCFrontEnd.hygienic()
                        .withMacros(PatternMacros.table())
                        .withDetail(ProvenanceDetail.FLATTENED),
                "flattened.c", source, Map.of(), flattenedDiagnostics);
        final Diagnostics noneDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed none = MiniCTesting.parse(
                MiniCFrontEnd.hygienic()
                        .withMacros(PatternMacros.table())
                        .withDetail(ProvenanceDetail.NONE),
                "none.c", source, Map.of(), noneDiagnostics);
        final RenameFeasibility fullRename = renameLocalX(full, fullDiagnostics);
        final RenameFeasibility flattenedRename = renameLocalX(flattened, flattenedDiagnostics);
        final RenameFeasibility noneRename = renameLocalX(none, noneDiagnostics);
        final RenameFeasibility.Allowed fullAllowed = assertInstanceOf(
                RenameFeasibility.Allowed.class, fullRename);
        final RenameFeasibility.Allowed flattenedAllowed = assertInstanceOf(
                RenameFeasibility.Allowed.class, flattenedRename);
        final RenameFeasibility.Rejected noneRejected = assertInstanceOf(
                RenameFeasibility.Rejected.class, noneRename);

        assertAll(
                () -> assertEquals(MiniCTesting.spellings(full.expanded()),
                        MiniCTesting.spellings(flattened.expanded())),
                () -> assertEquals(MiniCTesting.spellings(full.expanded()),
                        MiniCTesting.spellings(none.expanded())),
                () -> assertEquals(List.of(), MiniCTesting.codes(fullDiagnostics.snapshot())),
                () -> assertHygieneWarnings(flattenedDiagnostics.snapshot(), "FLATTENED"),
                () -> assertHygieneWarnings(noneDiagnostics.snapshot(), "NONE"),
                () -> assertAllContextsRoot(flattened),
                () -> assertAllContextsRoot(none),
                () -> assertEquals(4, fullAllowed.edits().size()),
                () -> assertEquals(4, flattenedAllowed.edits().size()),
                () -> assertEquals(RejectReason.SYNTHESIZED, noneRejected.reason()),
                () -> assertNull(noneRejected.macroName()));
    }

    @Test
    @DisplayName("empty and directive-only files produce the same empty lossless tree")
    void emptyAndDirectiveOnlyFiles() {
        final Diagnostics emptyDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed empty = MiniCTesting.parse(
                MiniCFrontEnd.c(), "empty.c", "", Map.of(), emptyDiagnostics);
        final Diagnostics directiveDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed directive = MiniCTesting.parse(
                MiniCFrontEnd.c(), "directive.c", "#define X\n", Map.of(), directiveDiagnostics);
        final String expected = "FILE@0..0\n  EOF@0..0 \"\"\n";

        assertAll(
                () -> assertEquals(expected, Dumps.tree(empty.tree())),
                () -> assertEquals(expected, Dumps.tree(directive.tree())),
                () -> assertEquals(List.of(), emptyDiagnostics.snapshot().all()),
                () -> assertEquals(List.of(), directiveDiagnostics.snapshot().all()));
    }

    @Test
    @Timeout(60)
    @DisplayName("deep blocks and parentheses report the nesting limit once without stack overflow")
    void deeplyNestedBlocksAndParenthesesReportOnce() {
        final Diagnostics blocksDiagnostics = Diagnostics.create();
        MiniCTesting.parse(
                MiniCFrontEnd.c(),
                "blocks.c",
                "int main(){" + "{".repeat(10_000) + "}".repeat(10_000) + "}\n",
                Map.of(),
                blocksDiagnostics);
        final Diagnostics parenthesesDiagnostics = Diagnostics.create();
        MiniCTesting.parse(
                MiniCFrontEnd.c(),
                "parentheses.c",
                "int v = " + "(".repeat(10_000) + "1" + ")".repeat(10_000) + ";\n",
                Map.of(),
                parenthesesDiagnostics);

        assertAll(
                () -> assertEquals(1L, MiniCTesting.codes(blocksDiagnostics.snapshot()).stream()
                        .filter("AN0202"::equals).count()),
                () -> assertEquals(1L, MiniCTesting.codes(parenthesesDiagnostics.snapshot()).stream()
                        .filter("AN0202"::equals).count()));
    }

    @Test
    @DisplayName("public factories and copy operations reject nulls by parameter name")
    void rejectsNulls() {
        final MiniCFrontEnd frontEnd = MiniCFrontEnd.c();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                frontEnd, "main.c", "", Map.of(), Diagnostics.create());
        assertAll(
                () -> assertEquals("defineHygiene", assertThrows(
                        NullPointerException.class, () -> MiniCFrontEnd.of(null)).getMessage()),
                () -> assertEquals("predefined", assertThrows(
                        NullPointerException.class, () -> frontEnd.withMacros(null)).getMessage()),
                () -> assertEquals("limits", assertThrows(
                        NullPointerException.class, () -> frontEnd.withLimits(null)).getMessage()),
                () -> assertEquals("detail", assertThrows(
                        NullPointerException.class, () -> frontEnd.withDetail(null)).getMessage()),
                () -> assertEquals("request", assertThrows(
                        NullPointerException.class, () -> frontEnd.parse(null)).getMessage()),
                () -> assertEquals("table", assertThrows(
                        NullPointerException.class, () -> MiniCFrontEnd.hygiene(null)).getMessage()),
                () -> assertEquals("expanded", assertThrows(
                        NullPointerException.class,
                        () -> new MiniCFrontEnd.Parsed(null, parsed.tree())).getMessage()),
                () -> assertEquals("tree", assertThrows(
                        NullPointerException.class,
                        () -> new MiniCFrontEnd.Parsed(parsed.expanded(), null)).getMessage()));
    }

    @Test
    @DisplayName("copy operations preserve other settings and summaries stay bounded")
    void copiesSettingsAndRendersBoundedSummary() {
        final PreprocessLimits limits = PreprocessLimits.defaults().withMaxSteps(123);
        final MiniCFrontEnd frontEnd = MiniCFrontEnd.of(HygieneMode.CALL_SITE)
                .withLimits(limits)
                .withDetail(ProvenanceDetail.FLATTENED)
                .withMacros(PatternMacros.table());

        assertAll(
                () -> assertEquals(HygieneMode.CALL_SITE, frontEnd.defineHygiene()),
                () -> assertEquals(limits, frontEnd.limits()),
                () -> assertEquals(ProvenanceDetail.FLATTENED, frontEnd.detail()),
                () -> assertEquals(PatternMacros.table(), frontEnd.macros()),
                () -> assertTrue(frontEnd.toString().length() < 160),
                () -> assertNotSame(frontEnd, frontEnd.withDetail(ProvenanceDetail.FULL)),
                () -> assertInstanceOf(MiniCFrontEnd.class, frontEnd));
    }

    /**
     * Resolves and asks rename feasibility for the parameter named {@code x}.
     *
     * @param parsed completed parse
     * @param diagnostics open collector receiving analysis diagnostics
     * @return expansion-aware rename result
     */
    @NotNull
    private static RenameFeasibility renameLocalX(@NotNull final MiniCFrontEnd.Parsed parsed,
            @NotNull final Diagnostics diagnostics) {
        final HygieneTable table = HygieneTable.create(parsed.sources());
        final MiniScopeGraph graph = MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", parsed.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE);
        final MiniScopeGraph.VarDecl parameter = graph.declarations().stream()
                .filter(MiniScopeGraph.VarDecl.class::isInstance)
                .map(MiniScopeGraph.VarDecl.class::cast)
                .filter(declaration -> declaration.namespace() == MiniScopeGraph.Ns.LOCAL)
                .filter(declaration -> declaration.name().text().equals("x"))
                .findFirst()
                .orElseThrow();
        return graph.renameFeasibility(parameter);
    }

    /**
     * Asserts the three deterministic hygiene-degradation warnings.
     *
     * @param diagnostics immutable diagnostics after analysis
     * @param detail expected detail name in every warning
     */
    private static void assertHygieneWarnings(@NotNull final DiagnosticList diagnostics,
            @NotNull final String detail) {
        assertEquals(List.of("AN0471", "AN0471", "AN0471"), MiniCTesting.codes(diagnostics));
        final List<String> names = List.of("SWAP", "swap", "sum");
        for (int index = 0; index < names.size(); index++) {
            final String message = diagnostics.all().get(index).message().toPlainString();
            assertTrue(message.contains('`' + names.get(index) + '`'));
            assertTrue(message.contains(detail));
        }
    }

    /**
     * Asserts that every significant expanded row has the root syntax context.
     *
     * @param parsed reduced-detail parse
     */
    private static void assertAllContextsRoot(@NotNull final MiniCFrontEnd.Parsed parsed) {
        final HygieneTable table = HygieneTable.create(parsed.sources());
        for (int index = 0; index < parsed.expanded().size() - 1; index++) {
            assertEquals(SyntaxContext.ROOT, table.contextOf(parsed.expanded(), index),
                    "context at expanded row " + index);
        }
    }

    /**
     * Asserts the target of the first copied {@code tmp} argument under one hygiene mode.
     *
     * @param frontEnd configured front end
     * @param expectedTargetStart expected declaration start in the assembly
     */
    private static void assertSwapBinding(@NotNull final MiniCFrontEnd frontEnd,
            final int expectedTargetStart) {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                frontEnd,
                "main.c",
                SWAP_PROGRAM,
                Map.of("/swap.h", SWAP_HEADER),
                diagnostics);
        final HygieneTable table = HygieneTable.create(parsed.sources());
        final MiniScopeGraph scopes = MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", parsed.tree())),
                table,
                MiniCFrontEnd.hygiene(table),
                diagnostics,
                Cancellation.NONE);
        final MiniScopeGraph.Binding argument = scopes.bindings().stream()
                .filter(binding -> binding.name().text().equals("tmp"))
                .filter(binding -> binding.reference().start() == 43)
                .findFirst()
                .orElseThrow();
        final Span target = Objects.requireNonNull(argument.target(), "target").span();

        assertAll(
                () -> assertEquals(expectedTargetStart, target.start()),
                () -> assertEquals(expectedTargetStart + 3, target.end()),
                () -> assertEquals(parsed.tree().text(), parsed.tokens().unit().text().asString()),
                () -> assertEquals("int tmp = 1 ; int main ( int x ) { { int tmp = tmp ; "
                                + "tmp = x ; x = tmp ; } return tmp ; }",
                        MiniCTesting.spellings(parsed.expanded())));
    }

    /**
     * Creates one root-only preprocessing request with denied external resources.
     *
     * @param name root display name
     * @param text root source text
     * @param diagnostics open diagnostic collector
     * @return request over a fresh source map
     */
    @NotNull
    private static PreprocessRequest request(@NotNull final String name,
            @NotNull final String text,
            @NotNull final Diagnostics diagnostics) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of(name, text), ResourceId.parse("mem:/" + name));
        return PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.denyAll());
    }
}
