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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.hygiene.HygieneTable;
import de.splatgames.aether.nodes.preprocess.ide.RejectReason;
import de.splatgames.aether.nodes.preprocess.ide.RenameFeasibility;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies MiniC module imports, lexical shadowing, diagnostics and resolved-symbol rename mapping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MiniScopeGraphTest {

    @Test
    @DisplayName("resolves locals and items across two mutually importing modules")
    void resolvesAcrossMutualImports() {
        final SourceMap sources = SourceMap.create();
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd frontEnd = MiniCFrontEnd.hygienic();
        final MiniCFrontEnd.Parsed main = parse(sources, frontEnd, "main.c", """
                #define LOCAL_MAX(v) { int max = v; max = max + 1; }
                import util;
                int main(int x) {
                  LOCAL_MAX(x)
                  return max + nope;
                }
                """, diagnostics);
        final MiniCFrontEnd.Parsed util = parse(sources, frontEnd, "util.c", """
                import main;
                int max = 1;
                """, diagnostics);
        final HygieneTable table = HygieneTable.create(sources);
        final MiniScopeGraph graph = MiniScopeGraph.build(
                List.of(
                        new MiniScopeGraph.Module("main", main.tree()),
                        new MiniScopeGraph.Module("util", util.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE);
        final MiniScopeGraph.Binding importedMax = graph.bindings().stream()
                .filter(binding -> binding.name().text().equals("max"))
                .filter(binding -> binding.reference().start() > 70)
                .findFirst()
                .orElseThrow();
        final MiniScopeGraph.Decl importedTarget = Objects.requireNonNull(importedMax.target(), "target");

        assertAll(
                () -> assertEquals(6, graph.graph().scopeCount()),
                () -> assertEquals(2, graph.graph().edgeCount() - (graph.graph().scopeCount() - 1)),
                () -> assertEquals("max", importedTarget.name().text()),
                () -> assertEquals(util.tree().unit(), importedTarget.span().unit()),
                () -> assertEquals(17, importedTarget.span().start()),
                () -> assertTrue(MiniCTesting.codes(diagnostics.snapshot()).contains("AN0521")),
                () -> assertFalse(MiniCTesting.codes(diagnostics.snapshot()).contains("AN0524")));
    }

    @Test
    @DisplayName("imports expose items through one hop but do not become transitive")
    void importsAreOneHop() {
        final SourceMap sources = SourceMap.create();
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd frontEnd = MiniCFrontEnd.hygienic();
        final MiniCFrontEnd.Parsed a = parse(
                sources, frontEnd, "a.c", "import b; int main(){ return k; }\n", diagnostics);
        final MiniCFrontEnd.Parsed b = parse(
                sources, frontEnd, "b.c", "import c;\n", diagnostics);
        final MiniCFrontEnd.Parsed c = parse(
                sources, frontEnd, "c.c", "int k = 1;\n", diagnostics);
        final HygieneTable table = HygieneTable.create(sources);
        final MiniScopeGraph graph = MiniScopeGraph.build(
                List.of(
                        new MiniScopeGraph.Module("a", a.tree()),
                        new MiniScopeGraph.Module("b", b.tree()),
                        new MiniScopeGraph.Module("c", c.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE);

        assertAll(
                () -> assertNull(graph.bindings().getFirst().target()),
                () -> assertTrue(MiniCTesting.codes(diagnostics.snapshot()).contains("AN0521")),
                () -> assertFalse(MiniCTesting.codes(diagnostics.snapshot()).contains("AN0524")));
    }

    @Test
    @DisplayName("equal-precedence imported items report AN0522 and remain unresolved")
    void ambiguousImportsReportAn0522() {
        final SourceMap sources = SourceMap.create();
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd frontEnd = MiniCFrontEnd.hygienic();
        final MiniCFrontEnd.Parsed main = parse(
                sources, frontEnd, "main.c", "import a; import b; int main() { return dup; }\n", diagnostics);
        final MiniCFrontEnd.Parsed a = parse(sources, frontEnd, "a.c", "int dup = 1;\n", diagnostics);
        final MiniCFrontEnd.Parsed b = parse(sources, frontEnd, "b.c", "int dup = 2;\n", diagnostics);
        final HygieneTable table = HygieneTable.create(sources);
        final MiniScopeGraph graph = MiniScopeGraph.build(
                List.of(
                        new MiniScopeGraph.Module("main", main.tree()),
                        new MiniScopeGraph.Module("a", a.tree()),
                        new MiniScopeGraph.Module("b", b.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE);

        assertAll(
                () -> assertNull(graph.bindings().getFirst().target()),
                () -> assertEquals(List.of("AN0522"), MiniCTesting.codes(diagnostics.snapshot())));
    }

    @Test
    @DisplayName("locals shadow module items and module items shadow imported items")
    void shadowingOrder() {
        final SourceMap sources = SourceMap.create();
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd frontEnd = MiniCFrontEnd.hygienic();
        final MiniCFrontEnd.Parsed main = parse(sources, frontEnd, "main.c", """
                import util;
                int max = 2;
                int y = max;
                int f(int max) { return max; }
                int main() { int max = 3; { return max; } }
                """, diagnostics);
        final MiniCFrontEnd.Parsed util = parse(
                sources, frontEnd, "util.c", "int max = 1;\n", diagnostics);
        final HygieneTable table = HygieneTable.create(sources);
        final MiniScopeGraph graph = MiniScopeGraph.build(
                List.of(
                        new MiniScopeGraph.Module("main", main.tree()),
                        new MiniScopeGraph.Module("util", util.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE);

        final MiniScopeGraph.VarDecl moduleMax = declaration(graph, "max", MiniScopeGraph.Ns.ITEM);
        final List<MiniScopeGraph.VarDecl> localMax = graph.declarations().stream()
                .filter(MiniScopeGraph.VarDecl.class::isInstance)
                .map(MiniScopeGraph.VarDecl.class::cast)
                .filter(declaration -> declaration.namespace() == MiniScopeGraph.Ns.LOCAL)
                .filter(declaration -> declaration.name().text().equals("max"))
                .toList();
        final List<MiniScopeGraph.Decl> targets = graph.bindings().stream()
                .filter(binding -> binding.name().text().equals("max"))
                .map(binding -> Objects.requireNonNull(binding.target(), "target"))
                .toList();

        assertAll(
                () -> assertEquals(2, localMax.size()),
                () -> assertEquals(List.of(moduleMax, localMax.get(0), localMax.get(1)), targets),
                () -> assertEquals(List.of(), diagnostics.snapshot().all()));
    }

    @Test
    @DisplayName("an unknown import reports AN0524 at its identifier")
    void unknownImportReportsAn0524() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.hygienic(), "main.c", "import missing;\n", Map.of(), diagnostics);
        final HygieneTable table = HygieneTable.create(parsed.sources());
        MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", parsed.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE);

        assertAll(
                () -> assertEquals(List.of("AN0524"), MiniCTesting.codes(diagnostics.snapshot())),
                () -> assertEquals(7, diagnostics.snapshot().all().getFirst().labels().getFirst().span().start()));
    }

    @Test
    @DisplayName("a module can import its own items without unresolved-import diagnostics")
    void selfImportsResolveOwnItems() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.hygienic(), "main.c", "import main; int value = 1; int f() { return value; }\n",
                Map.of(), diagnostics);
        final HygieneTable table = HygieneTable.create(parsed.sources());
        final MiniScopeGraph graph = MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", parsed.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE);

        assertAll(
                () -> assertEquals(1, graph.bindings().size()),
                () -> assertEquals("value", Objects.requireNonNull(graph.bindings().getFirst().target(), "target")
                        .name().text()),
                () -> assertEquals(List.of(), diagnostics.snapshot().all()));
    }

    @Test
    @DisplayName("duplicate items report AN0520 while retaining the first declaration")
    void duplicateItemsReportAn0520() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.hygienic(), "main.c", "int x = 1; int x = 2;\n", Map.of(), diagnostics);
        final HygieneTable table = HygieneTable.create(parsed.sources());
        final MiniScopeGraph graph = MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", parsed.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE);

        assertAll(
                () -> assertTrue(MiniCTesting.codes(diagnostics.snapshot()).contains("AN0520")),
                () -> assertEquals(1L, graph.declarations().stream()
                        .filter(declaration -> declaration instanceof MiniScopeGraph.VarDecl)
                        .count()));
    }

    @Test
    @DisplayName("distinct mixed-site expansions declare equal local text in separate contexts")
    void hygienicDuplicatesAreDistinct() {
        final String source = "#define DECL int t = 0;\nint main(){ DECL DECL }\n";
        final Diagnostics hygienicDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed hygienic = MiniCTesting.parse(
                MiniCFrontEnd.hygienic(), "hygienic.c", source, Map.of(), hygienicDiagnostics);
        final HygieneTable hygienicTable = HygieneTable.create(hygienic.sources());
        MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", hygienic.tree())),
                hygienicTable, MiniCFrontEnd.hygiene(hygienicTable),
                hygienicDiagnostics, Cancellation.NONE);

        final Diagnostics cDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed c = MiniCTesting.parse(
                MiniCFrontEnd.c(), "c.c", source, Map.of(), cDiagnostics);
        final HygieneTable cTable = HygieneTable.create(c.sources());
        MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", c.tree())),
                cTable, MiniCFrontEnd.hygiene(cTable), cDiagnostics, Cancellation.NONE);

        assertAll(
                () -> assertFalse(MiniCTesting.codes(hygienicDiagnostics.snapshot()).contains("AN0520")),
                () -> assertTrue(MiniCTesting.codes(cDiagnostics.snapshot()).contains("AN0520")));
    }

    @Test
    @DisplayName("an unknown reference reports AN0521 and remains in the binding list")
    void unknownNameReportsAn0521() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.hygienic(), "main.c", "int main(){ return nope; }\n", Map.of(), diagnostics);
        final HygieneTable table = HygieneTable.create(parsed.sources());
        final MiniScopeGraph graph = MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", parsed.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE);

        assertAll(
                () -> assertEquals(1, graph.bindings().size()),
                () -> assertNull(graph.bindings().getFirst().target()),
                () -> assertEquals(List.of("AN0521"), MiniCTesting.codes(diagnostics.snapshot())),
                () -> assertEquals("cannot find local `nope` in this scope",
                        diagnostics.snapshot().all().getFirst().message().toPlainString()));
    }

    @Test
    @DisplayName("resolved global occurrences rename only their editable origins in each hygiene mode")
    void renamesThroughResolvedOccurrences() {
        final String source = """
                #define SWAP(a, b) { int tmp = a; a = b; b = tmp; }
                int tmp = 1;
                int main(int x) {
                  SWAP(tmp, x)
                  return tmp;
                }
                """;
        final MiniScopeGraph hygienic = buildOne(MiniCFrontEnd.hygienic(), source, Diagnostics.create());
        final MiniScopeGraph c = buildOne(MiniCFrontEnd.c(), source, Diagnostics.create());
        final MiniScopeGraph.VarDecl hygienicGlobal = declaration(
                hygienic, "tmp", MiniScopeGraph.Ns.ITEM);
        final MiniScopeGraph.VarDecl cGlobal = declaration(c, "tmp", MiniScopeGraph.Ns.ITEM);
        final RenameFeasibility.Allowed hygienicRename = assertInstanceOf(
                RenameFeasibility.Allowed.class, hygienic.renameFeasibility(hygienicGlobal));
        final RenameFeasibility.Allowed cRename = assertInstanceOf(
                RenameFeasibility.Allowed.class, c.renameFeasibility(cGlobal));

        assertAll(
                () -> assertEquals(List.of(56, 90, 107),
                        hygienicRename.edits().stream().map(Span::start).toList()),
                () -> assertEquals(List.of(56, 107),
                        cRename.edits().stream().map(Span::start).toList()));
    }

    @Test
    @DisplayName("renaming a macro-local temporary is rejected as definition-body text")
    void rejectsRenameOfMacroLocal() {
        final String source = """
                #define SWAP(a, b) { int tmp = a; a = b; b = tmp; }
                int tmp = 1;
                int main(int x) { SWAP(tmp, x) }
                """;
        final MiniScopeGraph graph = buildOne(MiniCFrontEnd.hygienic(), source, Diagnostics.create());
        final MiniScopeGraph.VarDecl local = declaration(graph, "tmp", MiniScopeGraph.Ns.LOCAL);
        final RenameFeasibility.Rejected rejected = assertInstanceOf(
                RenameFeasibility.Rejected.class, graph.renameFeasibility(local));

        assertAll(
                () -> assertEquals(RejectReason.IN_DEFINITION_BODY, rejected.reason()),
                () -> assertEquals("SWAP", rejected.macroName()));
    }

    @Test
    @DisplayName("renaming a pasted declaration is rejected as synthesized text")
    void rejectsRenameOfPastedName() {
        final String source = "#define CAT(a, b) a##b\nint CAT(fo, o) = 1;\nint w = foo;\n";
        final MiniScopeGraph graph = buildOne(MiniCFrontEnd.hygienic(), source, Diagnostics.create());
        final MiniScopeGraph.VarDecl pasted = declaration(graph, "foo", MiniScopeGraph.Ns.ITEM);
        final RenameFeasibility.Rejected rejected = assertInstanceOf(
                RenameFeasibility.Rejected.class, graph.renameFeasibility(pasted));

        assertEquals(RejectReason.SYNTHESIZED, rejected.reason());
    }

    @Test
    @DisplayName("module declarations cannot be renamed because MiniC has no source declaration for their names")
    void rejectsRenameOfModuleDeclarations() {
        final MiniScopeGraph graph = buildOne(MiniCFrontEnd.c(), "int x = 1;\n", Diagnostics.create());
        final MiniScopeGraph.ModuleDecl module = graph.declarations().stream()
                .filter(MiniScopeGraph.ModuleDecl.class::isInstance)
                .map(MiniScopeGraph.ModuleDecl.class::cast)
                .findFirst()
                .orElseThrow();

        assertAll(
                () -> assertThrows(IllegalArgumentException.class, () -> graph.occurrences(module)),
                () -> assertThrows(IllegalArgumentException.class, () -> graph.renameFeasibility(module)));
    }

    @Test
    @DisplayName("build rejects empty input and tree attachment ids absent from the source map")
    void rejectsEmptyAndUnknownUnitAttachments() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed first = MiniCTesting.parse(
                MiniCFrontEnd.c(), "first.c", "", Map.of(), diagnostics);
        final SourceMap foreignSources = SourceMap.create();
        parse(foreignSources, MiniCFrontEnd.c(), "padding.c", "", Diagnostics.create());
        final MiniCFrontEnd.Parsed second = parse(
                foreignSources, MiniCFrontEnd.c(), "second.c", "", Diagnostics.create());
        final HygieneTable table = HygieneTable.create(first.sources());

        assertAll(
                () -> assertThrows(IllegalArgumentException.class, () -> MiniScopeGraph.build(
                        List.of(), table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE)),
                () -> assertThrows(IllegalArgumentException.class, () -> MiniScopeGraph.build(
                        List.of(new MiniScopeGraph.Module("second", second.tree())),
                        table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE)));
    }

    @Test
    @DisplayName("build rejects a detached tree attachment as invalid input")
    void rejectsDetachedTreeAttachments() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c(), "main.c", "int value = 1;\n", Map.of(), diagnostics);
        final HygieneTable table = HygieneTable.create(parsed.sources());
        final MiniScopeGraph.Module detached = new MiniScopeGraph.Module("main", parsed.tree().withUnit(null));

        final IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> MiniScopeGraph.build(
                        List.of(detached), table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE));

        assertEquals("module tree is detached from its source unit: main", exception.getMessage());
    }

    @Test
    @DisplayName("build records and occurrence APIs reject invalid arguments")
    void rejectsNullsAndForeignDeclarations() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c(), "main.c", "int x = 1;\n", Map.of(), diagnostics);
        final HygieneTable table = HygieneTable.create(parsed.sources());
        final MiniScopeGraph graph = MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", parsed.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE);
        final MiniScopeGraph.VarDecl declaration = declaration(graph, "x", MiniScopeGraph.Ns.ITEM);
        final MiniScopeGraph.ModuleDecl moduleDeclaration = graph.declarations().stream()
                .filter(MiniScopeGraph.ModuleDecl.class::isInstance)
                .map(MiniScopeGraph.ModuleDecl.class::cast)
                .findFirst()
                .orElseThrow();
        final MiniScopeGraph.VarDecl equalCopy = new MiniScopeGraph.VarDecl(
                declaration.name(), declaration.namespace(), declaration.syntaxContext(), declaration.span());
        final Diagnostics finished = Diagnostics.create();
        finished.finish();

        assertAll(
                () -> assertThrows(NullPointerException.class, () -> MiniScopeGraph.build(
                        null, table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> MiniScopeGraph.build(
                        Collections.singletonList(null), table, MiniCFrontEnd.hygiene(table), diagnostics,
                        Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> MiniScopeGraph.build(
                        List.of(new MiniScopeGraph.Module("main", parsed.tree())), null,
                        MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> MiniScopeGraph.build(
                        List.of(new MiniScopeGraph.Module("main", parsed.tree())), table, null,
                        diagnostics, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> MiniScopeGraph.build(
                        List.of(new MiniScopeGraph.Module("main", parsed.tree())), table,
                        MiniCFrontEnd.hygiene(table), null, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> MiniScopeGraph.build(
                        List.of(new MiniScopeGraph.Module("main", parsed.tree())), table,
                        MiniCFrontEnd.hygiene(table), diagnostics, null)),
                () -> assertThrows(IllegalStateException.class, () -> MiniScopeGraph.build(
                        List.of(new MiniScopeGraph.Module("main", parsed.tree())), table,
                        MiniCFrontEnd.hygiene(table), finished, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> graph.occurrences(null)),
                () -> assertThrows(NullPointerException.class, () -> graph.renameFeasibility(null)),
                () -> assertThrows(IllegalArgumentException.class, () -> graph.occurrences(equalCopy)),
                () -> assertThrows(IllegalArgumentException.class, () -> new MiniScopeGraph.VarDecl(
                        declaration.name(), MiniScopeGraph.Ns.MODULE, 0, declaration.span())),
                () -> assertThrows(NullPointerException.class, () -> new MiniScopeGraph.VarDecl(
                        null, MiniScopeGraph.Ns.ITEM, 0, declaration.span())),
                () -> assertThrows(NullPointerException.class, () -> new MiniScopeGraph.VarDecl(
                        declaration.name(), null, 0, declaration.span())),
                () -> assertThrows(NullPointerException.class, () -> new MiniScopeGraph.VarDecl(
                        declaration.name(), MiniScopeGraph.Ns.ITEM, 0, null)),
                () -> assertThrows(NullPointerException.class, () -> new MiniScopeGraph.ModuleDecl(
                        null, moduleDeclaration.scope(), moduleDeclaration.span())),
                () -> assertThrows(NullPointerException.class, () -> new MiniScopeGraph.ModuleDecl(
                        moduleDeclaration.name(), null, moduleDeclaration.span())),
                () -> assertThrows(NullPointerException.class, () -> new MiniScopeGraph.ModuleDecl(
                        moduleDeclaration.name(), moduleDeclaration.scope(), null)),
                () -> assertThrows(NullPointerException.class, () -> new MiniScopeGraph.Module(null, parsed.tree())),
                () -> assertThrows(NullPointerException.class, () -> new MiniScopeGraph.Module("main", null)),
                () -> assertThrows(IllegalArgumentException.class, () -> new MiniScopeGraph.Module("", parsed.tree())),
                () -> assertThrows(NullPointerException.class, () -> new MiniScopeGraph.Binding(
                        null, declaration.name(), declaration)),
                () -> assertThrows(NullPointerException.class, () -> new MiniScopeGraph.Binding(
                        declaration.span(), null, declaration)));
    }

    @Test
    @DisplayName("a pre-cancelled graph build throws before walking")
    void cancelledBuildThrows() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c(), "main.c", "", Map.of(), diagnostics);
        final HygieneTable table = HygieneTable.create(parsed.sources());
        final CancellationSource source = CancellationSource.create();
        source.cancel();

        assertThrows(CancelledException.class, () -> MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", parsed.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, source.token()));
    }

    @Test
    @DisplayName("a cancellation raised during walking aborts at the bounded node interval")
    void cancellationDuringWalkThrows() {
        final StringBuilder source = new StringBuilder();
        for (int index = 0; index < 400; index++) {
            source.append("int value").append(index).append(" = 0;\n");
        }
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c(), "main.c", source.toString(), Map.of(), diagnostics);
        final HygieneTable table = HygieneTable.create(parsed.sources());
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() > 4;

        assertThrows(CancelledException.class, () -> MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", parsed.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, cancellation));
        assertEquals(5, polls.get());
    }

    @Test
    @DisplayName("an empty module has no bindings and a bounded summary")
    void emptyModuleHasNoBindingsAndBoundedSummary() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.c(), "main.c", "", Map.of(), diagnostics);
        final HygieneTable table = HygieneTable.create(parsed.sources());
        final MiniScopeGraph graph = MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", parsed.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE);

        assertAll(
                () -> assertEquals(List.of(), graph.bindings()),
                () -> assertTrue(graph.toString().length() < 100));
    }

    @Test
    @DisplayName("bindings preserve source order")
    void bindingsAreInSourceOrder() {
        final MiniScopeGraph graph = buildOne(
                MiniCFrontEnd.c(),
                "int a = 1; int b = a; int main(){ return b + a; }\n",
                Diagnostics.create());
        final List<Integer> starts = graph.bindings().stream()
                .map(binding -> binding.reference().start())
                .toList();
        final ArrayList<Integer> sorted = new ArrayList<>(starts);
        sorted.sort(Integer::compareTo);

        assertEquals(sorted, starts);
    }

    /**
     * Parses one root into an existing source map.
     *
     * @param sources shared source map
     * @param frontEnd configured front end
     * @param name source file name
     * @param text source text
     * @param diagnostics shared open collector
     * @return completed parse
     */
    @NotNull
    private static MiniCFrontEnd.Parsed parse(@NotNull final SourceMap sources,
            @NotNull final MiniCFrontEnd frontEnd,
            @NotNull final String name,
            @NotNull final String text,
            @NotNull final Diagnostics diagnostics) {
        final SourceUnit root = sources.addRoot(
                SourceText.of(name, text), ResourceId.parse("mem:/" + name));
        return frontEnd.parse(PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.denyAll()));
    }

    /**
     * Parses and builds a one-module graph.
     *
     * @param frontEnd configured front end
     * @param source source text
     * @param diagnostics open collector
     * @return completed graph
     */
    @NotNull
    private static MiniScopeGraph buildOne(@NotNull final MiniCFrontEnd frontEnd,
            @NotNull final String source,
            @NotNull final Diagnostics diagnostics) {
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                frontEnd, "main.c", source, Map.of(), diagnostics);
        final HygieneTable table = HygieneTable.create(parsed.sources());
        return MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", parsed.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE);
    }

    /**
     * Finds the first variable declaration with an exact name and namespace.
     *
     * @param graph completed graph
     * @param name exact declared text
     * @param namespace required namespace
     * @return matching declaration
     */
    @NotNull
    private static MiniScopeGraph.VarDecl declaration(@NotNull final MiniScopeGraph graph,
            @NotNull final String name,
            @NotNull final MiniScopeGraph.Ns namespace) {
        return graph.declarations().stream()
                .filter(MiniScopeGraph.VarDecl.class::isInstance)
                .map(MiniScopeGraph.VarDecl.class::cast)
                .filter(declaration -> declaration.name().text().equals(name))
                .filter(declaration -> declaration.namespace() == namespace)
                .findFirst()
                .orElseThrow();
    }
}
