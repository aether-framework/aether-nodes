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

package de.splatgames.aether.nodes.preprocess.include;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.IncludeEdge;
import de.splatgames.aether.nodes.preprocess.IncludeEdgeKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.testkit.diagnostic.DiagnosticSnapshots;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies structural include resolution, malformed-input recovery, limits, cancellation, and callback contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludeGraphTest {

    @Test
    @DisplayName("a diamond parses its shared leaf once and emits a cached edge in depth-first order")
    void resolvesDiamondWithCache() {
        final Map<String, String> files = Map.of(
                "/a", "include b\ninclude c\n",
                "/b", "include d\n",
                "/c", "include d\n",
                "/d", "");
        final LineIncludeLoader loader = new LineIncludeLoader();
        final Diagnostics diagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> graph = resolve(files, "/a", loader, diagnostics);

        assertAll(
                () -> assertThat(resources(graph.nodes())).containsExactly("mem:/d", "mem:/b", "mem:/c", "mem:/a"),
                () -> assertThat(kinds(graph.edges())).containsExactly(
                        IncludeEdgeKind.ENTERED,
                        IncludeEdgeKind.ENTERED,
                        IncludeEdgeKind.ENTERED,
                        IncludeEdgeKind.CACHED),
                () -> assertThat(loader.calls("mem:/d")).isEqualTo(1),
                () -> assertThat(diagnostics.errorCount()).isZero(),
                () -> assertThat(graph.root()).isSameAs(graph.nodes().getLast()),
                () -> assertThat(graph.toString())
                        .isEqualTo("IncludeGraph[root=mem:/a, nodes=4, edges=4, budgetExhausted=false]"),
                () -> assertThatThrownBy(() -> graph.nodes().clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> graph.edges().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("a two-resource cycle reports the repeated directive and the full entering chain")
    void reportsCycleWithChain() {
        final Map<String, String> files = Map.of(
                "/a", "include b\n",
                "/b", "include a\n");
        final Diagnostics diagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> graph = resolve(files, "/a", new LineIncludeLoader(), diagnostics);
        final IncludeNode<List<String>> b = graph.node(ResourceId.parse("mem:/b"));
        final IncludeRequest repeated = new IncludeRequest(b.unit().span(8, 9), "a");
        final IncludeEdge failed = graph.edges().getLast();
        final Diagnostic diagnostic = diagnostics.finish().get(0);

        assertAll(
                () -> assertThat(diagnostic.code().id()).isEqualTo("AN0402"),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(repeated.directive()),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("include cycle: mem:/a is already being included"),
                () -> assertThat(noteMessages(diagnostic)).containsExactly("mem:/b is included from here"),
                () -> assertThat(diagnostic.notes().getFirst().labels().getFirst().span())
                        .isEqualTo(graph.root().unit().span(8, 9)),
                () -> assertThat(graph.failure(repeated)).isSameAs(IncludeFailure.CYCLE),
                () -> assertThat(failed.kind()).isSameAs(IncludeEdgeKind.FAILED),
                () -> assertThat(failed.target()).isEqualTo(ResourceId.parse("mem:/a")),
                () -> assertThat(failed.unit()).isNull(),
                () -> assertThat(resources(graph.nodes())).containsExactly("mem:/b", "mem:/a"),
                () -> assertThat(graph.root()).isSameAs(graph.nodes().getLast()));
    }

    @Test
    @DisplayName("a nested cycle reports only the links from the repeated resource through the active leaf")
    void reportsNestedCycleWithRepeatedResourceChain() {
        final Map<String, String> files = Map.of(
                "/a", "include b\n",
                "/b", "include c\n",
                "/c", "include b\n");
        final Diagnostics diagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> graph = resolve(files, "/a", new LineIncludeLoader(), diagnostics);
        final IncludeNode<List<String>> b = graph.node(ResourceId.parse("mem:/b"));
        final IncludeNode<List<String>> c = graph.node(ResourceId.parse("mem:/c"));
        final IncludeRequest repeated = new IncludeRequest(c.unit().span(8, 9), "b");
        final Diagnostic diagnostic = diagnostics.finish().get(0);

        assertAll(
                () -> assertThat(diagnostic.code().id()).isEqualTo("AN0402"),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(repeated.directive()),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("include cycle: mem:/b is already being included"),
                () -> assertThat(noteMessages(diagnostic)).containsExactly(
                        "mem:/b is included from here",
                        "mem:/c is included from here"),
                () -> assertThat(diagnostic.notes().get(0).labels().getFirst().span())
                        .isEqualTo(graph.root().unit().span(8, 9)),
                () -> assertThat(diagnostic.notes().get(1).labels().getFirst().span())
                        .isEqualTo(b.unit().span(8, 9)),
                () -> assertThat(graph.failure(repeated)).isSameAs(IncludeFailure.CYCLE));
    }

    @Test
    @DisplayName("a cycle renders its primary site, chain note, and source provenance literally")
    void rendersCycleSnapshot() {
        final Map<String, String> files = Map.of(
                "/a", "include b\n",
                "/b", "include a\n");
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = root(sources, files, "/a");
        final Diagnostics diagnostics = Diagnostics.create();
        IncludeGraph.builder(ResourceResolvers.inMemory(files), new LineIncludeLoader())
                .resolve(root, diagnostics);

        assertThat(DiagnosticSnapshots.human(diagnostics.finish(), sources)).isEqualTo("""
                error[AN0402]: include cycle: mem:/a is already being included
                 --> mem:/b:1:9
                  |
                1 | include a
                  |         ^
                  |
                  | = note: mem:/b is included from here
                 ::: a:1:9
                  |
                1 | include b
                  |         -
                  | = note: in file included from a:1:9

                error: aborting due to 1 previous error
                """);
    }

    @Test
    @DisplayName("a canonical root self-include reports a cycle without reloading the root")
    void reportsRootSelfCycleWithoutNotes() {
        final Diagnostics diagnostics = Diagnostics.create();
        final LineIncludeLoader loader = new LineIncludeLoader();
        final IncludeGraph<List<String>> graph = resolve(Map.of("/a", "include a\n"), "/a", loader, diagnostics);
        final IncludeRequest request = new IncludeRequest(graph.root().unit().span(8, 9), "a");
        final Diagnostic diagnostic = diagnostics.finish().get(0);

        assertAll(
                () -> assertThat(diagnostic.code().id()).isEqualTo("AN0402"),
                () -> assertThat(diagnostic.notes()).isEmpty(),
                () -> assertThat(graph.nodes()).containsExactly(graph.root()),
                () -> assertThat(loader.calls("mem:/a")).isEqualTo(1),
                () -> assertThat(graph.failure(request)).isSameAs(IncludeFailure.CYCLE));
    }

    @Test
    @DisplayName("canonicalized spellings detect an active cycle and reuse a completed resource")
    void canonicalizesRequestSpellings() {
        final Diagnostics cycleDiagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> cycle = resolve(
                Map.of(
                        "/main", "include ./a\n",
                        "/a", "include sub/../a\n"),
                "/main",
                new LineIncludeLoader(),
                cycleDiagnostics);

        final Diagnostics cachedDiagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> cached = resolve(
                Map.of(
                        "/main", "include ./a\ninclude sub/../a\n",
                        "/a", ""),
                "/main",
                new LineIncludeLoader(),
                cachedDiagnostics);

        assertAll(
                () -> assertThat(cycleDiagnostics.finish().all())
                        .extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0402"),
                () -> assertThat(kinds(cycle.edges())).containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.FAILED),
                () -> assertThat(cachedDiagnostics.errorCount()).isZero(),
                () -> assertThat(kinds(cached.edges()))
                        .containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.CACHED),
                () -> assertThat(cached.nodes()).hasSize(2));
    }

    @Test
    @DisplayName("relative requests inside included units resolve against the included resource")
    void resolvesRelativeToIncludingResource() {
        final Diagnostics diagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> graph = resolve(
                Map.of(
                        "/main", "include sub/x\n",
                        "/sub/x", "include y\n",
                        "/sub/y", "",
                        "/y", ""),
                "/main",
                new LineIncludeLoader(),
                diagnostics);

        assertAll(
                () -> assertThat(resources(graph.nodes()))
                        .containsExactly("mem:/sub/y", "mem:/sub/x", "mem:/main"),
                () -> assertThat(graph.node(ResourceId.parse("mem:/y"))).isNull(),
                () -> assertThat(diagnostics.errorCount()).isZero());
    }

    @Test
    @DisplayName("a relative request from an unresourced root becomes an invalid-request diagnostic")
    void reportsRelativeRequestWithoutBase() {
        final Map<String, String> files = Map.of("/y", "");
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main", "include y\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> graph = IncludeGraph
                .builder(ResourceResolvers.inMemory(files), new LineIncludeLoader())
                .resolve(root, diagnostics);
        final IncludeRequest request = new IncludeRequest(root.span(8, 9), "y");
        final Diagnostic diagnostic = diagnostics.finish().get(0);

        assertAll(
                () -> assertThat(diagnostic.code().id()).isEqualTo("AN0404"),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "invalid include request y: relative request without an including resource"),
                () -> assertThat(graph.failure(request)).isSameAs(IncludeFailure.INVALID_REQUEST),
                () -> assertThat(graph.root().resource().canonical()).isEqualTo("virtual:main"));
    }

    @Test
    @DisplayName("a completed resource is reused before an otherwise failing depth check")
    void reusesCacheBeforeDepthCheck() {
        final Diagnostics diagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> graph = resolve(
                Map.of(
                        "/root", "include x\ninclude branch\n",
                        "/branch", "include x\n",
                        "/x", ""),
                "/root",
                new LineIncludeLoader(),
                diagnostics,
                1,
                null,
                Cancellation.NONE,
                SourceMap.create());

        assertAll(
                () -> assertThat(kinds(graph.edges())).containsExactly(
                        IncludeEdgeKind.ENTERED, IncludeEdgeKind.ENTERED, IncludeEdgeKind.CACHED),
                () -> assertThat(resources(graph.nodes()))
                        .containsExactly("mem:/x", "mem:/branch", "mem:/root"),
                () -> assertThat(diagnostics.errorCount()).isZero());
    }

    @Test
    @DisplayName("the configured graph depth accepts the boundary and reports one request beyond it")
    void enforcesConfiguredDepth() {
        final Diagnostics diagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> graph = resolve(
                chainFiles(4), "/r0", new LineIncludeLoader(), diagnostics, 3, null, Cancellation.NONE,
                SourceMap.create());
        final Diagnostic diagnostic = diagnostics.finish().get(0);

        assertAll(
                () -> assertThat(resources(graph.nodes()))
                        .containsExactly("mem:/r3", "mem:/r2", "mem:/r1", "mem:/r0"),
                () -> assertThat(graph.node(ResourceId.parse("mem:/r4"))).isNull(),
                () -> assertThat(diagnostic.code().id()).isEqualTo("AN0403"),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("include depth limit of 3 reached"),
                () -> assertThat(diagnostic.notes()).hasSize(3));
    }

    @Test
    @DisplayName("long depth diagnostics retain the first and last three chain links")
    void elidesLongDepthChain() {
        final Diagnostics diagnostics = Diagnostics.create();
        resolve(
                chainFiles(10), "/r0", new LineIncludeLoader(), diagnostics, 9, null, Cancellation.NONE,
                SourceMap.create());
        final Diagnostic diagnostic = diagnostics.finish().get(0);

        assertThat(noteMessages(diagnostic)).containsExactly(
                "mem:/r1 is included from here",
                "mem:/r2 is included from here",
                "mem:/r3 is included from here",
                "3 intermediate includes are not shown",
                "mem:/r7 is included from here",
                "mem:/r8 is included from here",
                "mem:/r9 is included from here");
    }

    @Test
    @DisplayName("the default graph depth accepts 200 entered resources and rejects the 201st")
    void enforcesDefaultDepth() {
        final Diagnostics diagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> graph = resolve(
                chainFiles(201),
                "/r0",
                new LineIncludeLoader(),
                diagnostics,
                IncludeGraph.DEFAULT_MAX_DEPTH,
                null,
                Cancellation.NONE,
                SourceMap.create(SourceLimits.defaults().withMaxIncludeDepth(4_096)));

        assertAll(
                () -> assertThat(graph.nodes()).hasSize(201),
                () -> assertThat(graph.node(ResourceId.parse("mem:/r200"))).isNotNull(),
                () -> assertThat(graph.node(ResourceId.parse("mem:/r201"))).isNull(),
                () -> assertThat(diagnostics.finish().all())
                        .extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0403"));
    }

    @Test
    @DisplayName("the source map include limit reports before a larger graph limit")
    void reportsSourceMapDepthLimit() {
        final SourceMap sources = SourceMap.create(SourceLimits.defaults().withMaxIncludeDepth(2));
        final Diagnostics diagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> graph = resolve(
                chainFiles(3),
                "/r0",
                new LineIncludeLoader(),
                diagnostics,
                IncludeGraph.DEFAULT_MAX_DEPTH,
                null,
                Cancellation.NONE,
                sources);
        final IncludeNode<List<String>> r2 = graph.node(ResourceId.parse("mem:/r2"));
        final IncludeRequest request = new IncludeRequest(r2.unit().span(8, 10), "r3");

        assertAll(
                () -> assertThat(diagnostics.finish().all())
                        .extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0013"),
                () -> assertThat(graph.failure(request)).isSameAs(IncludeFailure.SOURCE_LIMIT),
                () -> assertThat(graph.edges().getLast().target()).isEqualTo(ResourceId.parse("mem:/r3")));
    }

    @Test
    @DisplayName("a depth failure is not cached and the resource can enter later at a shallower site")
    void retriesResourceAfterDepthFailure() {
        final Map<String, String> files = Map.of(
                "/root", "include branch\ninclude x\n",
                "/branch", "include x\n",
                "/x", "");
        final LineIncludeLoader loader = new LineIncludeLoader();
        final Diagnostics diagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> graph = resolve(
                files, "/root", loader, diagnostics, 1, null, Cancellation.NONE, SourceMap.create());

        assertAll(
                () -> assertThat(kinds(graph.edges())).containsExactly(
                        IncludeEdgeKind.ENTERED, IncludeEdgeKind.FAILED, IncludeEdgeKind.ENTERED),
                () -> assertThat(graph.node(ResourceId.parse("mem:/x"))).isNotNull(),
                () -> assertThat(loader.calls("mem:/x")).isEqualTo(1),
                () -> assertThat(diagnostics.finish().all())
                        .extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0403"));
    }

    @Test
    @DisplayName("a snapshotted load failure is reported at every requesting directive")
    void reportsLoadFailureAtEverySite() {
        final LoadProblem problem = new LoadProblem("x", LoadProblem.Kind.IO, -1L, "broken");
        final FixedResolver resolver = new FixedResolver(
                new ResourceLookup.Found(ResourceId.parse("mem:/x")),
                new LoadResult.Failed(problem, null));
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("root", "include x\ninclude x\n"), ResourceId.parse("mem:/root"));
        final Diagnostics diagnostics = Diagnostics.create();
        final LineIncludeLoader loader = new LineIncludeLoader();
        final IncludeGraph<List<String>> graph = IncludeGraph.builder(resolver, loader).resolve(root, diagnostics);
        final List<Diagnostic> reported = diagnostics.finish().all();

        assertAll(
                () -> assertThat(reported)
                        .extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0001", "AN0001"),
                () -> assertThat(kinds(graph.edges()))
                        .containsExactly(IncludeEdgeKind.FAILED, IncludeEdgeKind.FAILED),
                () -> assertThat(resolver.loadCalls()).isEqualTo(1),
                () -> assertThat(loader.calls("mem:/x")).isZero(),
                () -> assertThat(graph.root().value()).containsExactly("x", "x"));
    }

    @Test
    @DisplayName("a replacement-decoded include enters and reports AN0005 at its directive")
    void reportsReplacementDecodedIncludeAtDirective() {
        final LoadResult.Loaded loaded = new LoadResult.Loaded(
                SourceText.of("child", "content"), StandardCharsets.UTF_8, true);
        final FixedResolver resolver = new FixedResolver(
                new ResourceLookup.Found(ResourceId.parse("mem:/child")), loaded);
        final Diagnostics diagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> graph = resolveWithResolver(resolver, "include child\n", diagnostics);
        final IncludeRequest request = new IncludeRequest(graph.root().unit().span(8, 13), "child");
        final Diagnostic diagnostic = diagnostics.finish().get(0);

        assertAll(
                () -> assertThat(kinds(graph.edges())).containsExactly(IncludeEdgeKind.ENTERED),
                () -> assertThat(diagnostic.code().id()).isEqualTo("AN0005"),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.WARNING),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(request.directive()),
                () -> assertThat(graph.errorProof()).isNull());
    }

    @Test
    @DisplayName("a replacement-decoded include contributes its promoted AN0005 proof")
    void recordsProofForPromotedReplacementDecodedInclude() {
        final LoadResult.Loaded loaded = new LoadResult.Loaded(
                SourceText.of("child", "content"), StandardCharsets.UTF_8, true);
        final FixedResolver resolver = new FixedResolver(
                new ResourceLookup.Found(ResourceId.parse("mem:/child")), loaded);
        final Diagnostics diagnostics = Diagnostics.create(
                DiagnosticPolicy.builder().warningsAsErrors(true).build());
        final IncludeGraph<List<String>> graph = resolveWithResolver(resolver, "include child\n", diagnostics);

        assertAll(
                () -> assertThat(diagnostics.finish().get(0).code().id()).isEqualTo("AN0005"),
                () -> assertThat(diagnostics.snapshot().get(0).severity()).isSameAs(Severity.ERROR),
                () -> assertThat(graph.errorProof()).isNotNull());
    }

    @Test
    @DisplayName("denied and not-found lookups become failed edges with include-specific codes")
    void reportsFailedLookups() {
        final Diagnostics deniedDiagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> denied = resolveWithResolver(
                new FixedResolver(new ResourceLookup.Denied("outside roots"), null),
                "include x\n",
                deniedDiagnostics);

        final Diagnostics missingDiagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> missing = resolveWithResolver(
                new FixedResolver(
                        new ResourceLookup.NotFound(List.of("mem:/x", "mem:/lib/x")), null),
                "include x\n",
                missingDiagnostics);

        assertAll(
                () -> assertThat(deniedDiagnostics.finish().get(0).message().toPlainString())
                        .isEqualTo("include of x is denied: outside roots"),
                () -> assertThat(denied.failure(new IncludeRequest(denied.root().unit().span(8, 9), "x")))
                        .isSameAs(IncludeFailure.DENIED),
                () -> assertThat(missingDiagnostics.finish().get(0).code().id()).isEqualTo("AN0400"),
                () -> assertThat(noteMessages(missingDiagnostics.snapshot().get(0)))
                        .containsExactly("tried: mem:/x, mem:/lib/x"),
                () -> assertThat(missing.edges().getFirst().target()).isNull());
    }

    @Test
    @DisplayName("budget steps process requests up to the limit and leave the next request without an edge")
    void convertsBudgetExhaustion() {
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(2L));
        final Diagnostics diagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> graph = resolve(
                Map.of(
                        "/root", "include a\ninclude b\ninclude c\n",
                        "/a", "",
                        "/b", "",
                        "/c", ""),
                "/root",
                new LineIncludeLoader(),
                diagnostics,
                IncludeGraph.DEFAULT_MAX_DEPTH,
                budget,
                Cancellation.NONE,
                SourceMap.create());
        final IncludeRequest third = new IncludeRequest(graph.root().unit().span(28, 29), "c");
        final Diagnostic diagnostic = diagnostics.finish().get(0);

        assertAll(
                () -> assertThat(kinds(graph.edges()))
                        .containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.ENTERED),
                () -> assertThat(graph.nodes()).hasSize(3),
                () -> assertThat(diagnostic.code().id()).isEqualTo("AN0600"),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(third.directive()),
                () -> assertThat(graph.budgetExhausted()).isTrue(),
                () -> assertThat(graph.errorProof()).isNotNull(),
                () -> assertThat(graph.target(third)).isNull(),
                () -> assertThat(graph.failure(third)).isNull());
    }

    @Test
    @DisplayName("budget exhaustion inside a child finalizes every active frame and omits unprocessed siblings")
    void finalizesActiveFramesAfterBudgetExhaustion() {
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(2L));
        final Diagnostics diagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> graph = resolve(
                Map.of(
                        "/root", "include child\ninclude sibling\n",
                        "/child", "include x\ninclude y\n",
                        "/sibling", "",
                        "/x", "",
                        "/y", ""),
                "/root",
                new LineIncludeLoader(),
                diagnostics,
                IncludeGraph.DEFAULT_MAX_DEPTH,
                budget,
                Cancellation.NONE,
                SourceMap.create());

        assertAll(
                () -> assertThat(resources(graph.nodes()))
                        .containsExactly("mem:/x", "mem:/child", "mem:/root"),
                () -> assertThat(kinds(graph.edges()))
                        .containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.ENTERED),
                () -> assertThat(graph.node(ResourceId.parse("mem:/sibling"))).isNull(),
                () -> assertThat(graph.node(ResourceId.parse("mem:/y"))).isNull(),
                () -> assertThat(diagnostics.finish().all())
                        .extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0600"));
    }

    @Test
    @DisplayName("an already exhausted budget parses the root and converts the first request dimension")
    void convertsPreexistingBudgetExhaustion() {
        final Budget budget = Budget.defaults();
        budget.exhaust(BudgetDimension.DEPTH);
        final LineIncludeLoader loader = new LineIncludeLoader();
        final Diagnostics diagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> graph = resolve(
                Map.of("/root", "include x\n", "/x", ""),
                "/root",
                loader,
                diagnostics,
                IncludeGraph.DEFAULT_MAX_DEPTH,
                budget,
                Cancellation.NONE,
                SourceMap.create());

        assertAll(
                () -> assertThat(loader.calls("mem:/root")).isEqualTo(1),
                () -> assertThat(graph.edges()).isEmpty(),
                () -> assertThat(graph.nodes()).containsExactly(graph.root()),
                () -> assertThat(graph.budgetExhausted()).isTrue(),
                () -> assertThat(diagnostics.finish().all())
                        .extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0601"));
    }

    @Test
    @DisplayName("budget labels are retained in converted exhaustion messages")
    void retainsBudgetLabel() {
        final Budget budget = Budget.builder()
                .limits(BudgetLimits.defaults().withMaxSteps(1L))
                .label("includes")
                .build();
        final Diagnostics diagnostics = Diagnostics.create();
        resolve(
                Map.of("/root", "include a\ninclude b\n", "/a", "", "/b", ""),
                "/root",
                new LineIncludeLoader(),
                diagnostics,
                IncludeGraph.DEFAULT_MAX_DEPTH,
                budget,
                Cancellation.NONE,
                SourceMap.create());

        assertThat(diagnostics.finish().get(0).message().toPlainString())
                .isEqualTo("step limit of 1 exceeded in includes");
    }

    @Test
    @DisplayName("caller and budget cancellation propagate before a root loader call")
    void propagatesCancellationBeforeRoot() {
        final CancellationSource callerSource = CancellationSource.create();
        callerSource.cancel();
        final LineIncludeLoader callerLoader = new LineIncludeLoader();
        final SourceUnit callerRoot = root(SourceMap.create(), Map.of("/root", ""), "/root");

        final CancellationSource budgetSource = CancellationSource.create();
        budgetSource.cancel();
        final Budget budget = Budget.create(BudgetLimits.defaults(), budgetSource.token());
        final LineIncludeLoader budgetLoader = new LineIncludeLoader();
        final SourceUnit budgetRoot = root(SourceMap.create(), Map.of("/root", ""), "/root");

        assertAll(
                () -> assertThatThrownBy(() -> IncludeGraph
                        .builder(ResourceResolvers.inMemory(Map.of("/root", "")), callerLoader)
                        .cancellation(callerSource.token())
                        .resolve(callerRoot, Diagnostics.create()))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(callerLoader.calls("mem:/root")).isZero(),
                () -> assertThatThrownBy(() -> IncludeGraph
                        .builder(ResourceResolvers.inMemory(Map.of("/root", "")), budgetLoader)
                        .budget(budget)
                        .resolve(budgetRoot, Diagnostics.create()))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(budgetLoader.calls("mem:/root")).isZero());
    }

    @Test
    @DisplayName("cancellation requested inside a child loader propagates without returning a graph")
    void propagatesCancellationFromChildLoader() {
        final CancellationSource source = CancellationSource.create();
        final LineIncludeLoader loader = new LineIncludeLoader().cancelOn("mem:/child", source);
        final SourceMap sources = SourceMap.create();
        final Map<String, String> files = Map.of("/root", "include child\n", "/child", "");
        final SourceUnit root = root(sources, files, "/root");

        assertThatThrownBy(() -> IncludeGraph
                .builder(ResourceResolvers.inMemory(files), loader)
                .cancellation(source.token())
                .resolve(root, Diagnostics.create()))
                .isInstanceOf(CancelledException.class);
        assertThat(loader.calls("mem:/child")).isEqualTo(1);
    }

    @Test
    @DisplayName("cancellation after the root parser returns stops before its first request")
    void checksCancellationBeforeEachRequest() {
        final CancellationSource source = CancellationSource.create();
        final LineIncludeLoader loader = new LineIncludeLoader()
                .cancelBeforeReturningWithoutPolling("mem:/root", source);
        final Map<String, String> files = Map.of(
                "/root", "include child\ninclude next\n",
                "/child", "",
                "/next", "");
        final SourceUnit root = root(SourceMap.create(), files, "/root");

        assertThatThrownBy(() -> IncludeGraph
                .builder(ResourceResolvers.inMemory(files), loader)
                .cancellation(source.token())
                .resolve(root, Diagnostics.create()))
                .isInstanceOf(CancelledException.class);
        assertAll(
                () -> assertThat(loader.calls("mem:/root")).isEqualTo(1),
                () -> assertThat(loader.calls("mem:/child")).isZero(),
                () -> assertThat(loader.calls("mem:/next")).isZero());
    }

    @Test
    @DisplayName("cancellation after a load returns stops before parsing the loaded child")
    void checksCancellationBeforeEachChildLoaderCall() {
        final CancellationSource source = CancellationSource.create();
        final LineIncludeLoader loader = new LineIncludeLoader();
        final FixedResolver resolver = new FixedResolver(
                new ResourceLookup.Found(ResourceId.parse("mem:/child")),
                new LoadResult.Loaded(SourceText.of("child", ""), StandardCharsets.UTF_8, false))
                .cancelAfterLoad(source);
        final SourceUnit root = root(
                SourceMap.create(), Map.of("/root", "include child\ninclude next\n"), "/root");

        assertThatThrownBy(() -> IncludeGraph
                .builder(resolver, loader)
                .cancellation(source.token())
                .resolve(root, Diagnostics.create()))
                .isInstanceOf(CancelledException.class);
        assertAll(
                () -> assertThat(loader.calls("mem:/root")).isEqualTo(1),
                () -> assertThat(loader.calls("mem:/child")).isZero());
    }

    @Test
    @DisplayName("loader exceptions including the configured budget exhaustion propagate by identity")
    void propagatesLoaderExceptions() {
        final IllegalStateException failure = new IllegalStateException("boom");
        final SourceUnit firstRoot = root(SourceMap.create(), Map.of("/root", ""), "/root");
        final LineIncludeLoader throwingLoader = new LineIncludeLoader().throwOn("mem:/root", failure);

        final Budget budget = Budget.defaults();
        final BudgetExceededException exhaustion = budget.exhaust(BudgetDimension.STEPS);
        final SourceUnit secondRoot = root(SourceMap.create(), Map.of("/root", ""), "/root");
        final LineIncludeLoader budgetLoader = new LineIncludeLoader().throwOn("mem:/root", exhaustion);

        assertAll(
                () -> assertThatThrownBy(() -> IncludeGraph
                        .builder(ResourceResolvers.inMemory(Map.of("/root", "")), throwingLoader)
                        .resolve(firstRoot, Diagnostics.create()))
                        .isSameAs(failure),
                () -> assertThatThrownBy(() -> IncludeGraph
                        .builder(ResourceResolvers.inMemory(Map.of("/root", "")), budgetLoader)
                        .budget(budget)
                        .resolve(secondRoot, Diagnostics.create()))
                        .isSameAs(exhaustion));
    }

    @Test
    @DisplayName("budget exhaustion thrown by resolver code propagates instead of being converted")
    void propagatesResolverBudgetExhaustion() {
        final Budget budget = Budget.defaults();
        final BudgetThrowingResolver resolver = new BudgetThrowingResolver(budget);
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("root", "include x\n"), ResourceId.parse("mem:/root"));

        assertThatThrownBy(() -> IncludeGraph
                .builder(resolver, new LineIncludeLoader())
                .budget(budget)
                .resolve(root, Diagnostics.create()))
                .isInstanceOf(BudgetExceededException.class)
                .isSameAs(budget.exhaustion());
    }

    @Test
    @DisplayName("null loader results and unknown or out-of-bounds directive spans are rejected")
    @SuppressWarnings("NullAway")
    void rejectsBrokenLoaderContracts() {
        final SourceUnit nullRoot = root(SourceMap.create(), Map.of("/root", ""), "/root");
        final IncludeLoader<String> nullLoader = (unit, diagnostics, cancellation) -> null;

        final SourceUnit unknownRoot = root(SourceMap.create(), Map.of("/root", "x"), "/root");
        final IncludeLoader<String> unknownLoader = (unit, diagnostics, cancellation) -> new IncludeParse<>(
                "value", List.of(new IncludeRequest(Span.of(99, 0, 1), "x")));

        final SourceUnit longRoot = root(SourceMap.create(), Map.of("/root", "x"), "/root");
        final IncludeLoader<String> longLoader = (unit, diagnostics, cancellation) -> new IncludeParse<>(
                "value", List.of(new IncludeRequest(Span.of(unit.id(), 0, unit.length() + 1), "x")));

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> IncludeGraph
                                .builder(ResourceResolvers.inMemory(Map.of("/root", "")), nullLoader)
                                .resolve(nullRoot, Diagnostics.create()))
                        .withMessageContaining("include loader returned null for"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> IncludeGraph
                                .builder(ResourceResolvers.inMemory(Map.of("/root", "x")), unknownLoader)
                                .resolve(unknownRoot, Diagnostics.create()))
                        .withMessageContaining("request x: #99:0..1"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> IncludeGraph
                                .builder(ResourceResolvers.inMemory(Map.of("/root", "x")), longLoader)
                                .resolve(longRoot, Diagnostics.create()))
                        .withMessageContaining("request x: #0:0..2"));
    }

    @Test
    @DisplayName("a finished collector and a swept root are rejected before the loader runs")
    void rejectsInvalidResolveState() {
        final Map<String, String> files = Map.of("/root", "");
        final LineIncludeLoader finishedLoader = new LineIncludeLoader();
        final SourceUnit finishedRoot = root(SourceMap.create(), files, "/root");
        final Diagnostics finished = Diagnostics.create();
        finished.finish();

        final LineIncludeLoader sweptLoader = new LineIncludeLoader();
        final SourceMap sweptSources = SourceMap.create();
        final SourceUnit sweptRoot = root(sweptSources, files, "/root");
        sweptSources.sweep(unit -> false);

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> IncludeGraph
                                .builder(ResourceResolvers.inMemory(files), finishedLoader)
                                .resolve(finishedRoot, finished))
                        .withMessage("diagnostics is already finished"),
                () -> assertThat(finishedLoader.calls("mem:/root")).isZero(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IncludeGraph
                                .builder(ResourceResolvers.inMemory(files), sweptLoader)
                                .resolve(sweptRoot, Diagnostics.create()))
                        .withMessageContaining("root is not a live unit"),
                () -> assertThat(sweptLoader.calls("mem:/root")).isZero());
    }

    @Test
    @DisplayName("plain resolvers receive a fresh snapshot per call while supplied snapshots are reused")
    void snapshotsPerResolveCall() {
        final ChangingResolver plainResolver = new ChangingResolver();
        final LineIncludeLoader plainLoader = new LineIncludeLoader();
        final SourceMap plainSources = SourceMap.create();
        final SourceUnit plainRoot = plainSources.addRoot(
                SourceText.of("root", "include x\n"), ResourceId.parse("mem:/root"));
        final IncludeGraph.Builder<List<String>> plainBuilder = IncludeGraph.builder(plainResolver, plainLoader);
        final IncludeGraph<List<String>> first = plainBuilder.resolve(plainRoot, Diagnostics.create());
        final IncludeGraph<List<String>> second = plainBuilder.resolve(plainRoot, Diagnostics.create());

        final ChangingResolver sharedDelegate = new ChangingResolver();
        final ResourceSnapshot sharedSnapshot = ResourceResolvers.snapshot(sharedDelegate);
        final SourceMap sharedSources = SourceMap.create();
        final SourceUnit sharedRoot = sharedSources.addRoot(
                SourceText.of("root", "include x\n"), ResourceId.parse("mem:/root"));
        final IncludeGraph.Builder<List<String>> sharedBuilder = IncludeGraph.builder(
                sharedSnapshot, new LineIncludeLoader());
        final IncludeGraph<List<String>> sharedFirst = sharedBuilder.resolve(sharedRoot, Diagnostics.create());
        final IncludeGraph<List<String>> sharedSecond = sharedBuilder.resolve(sharedRoot, Diagnostics.create());

        assertAll(
                () -> assertThat(first.node(ResourceId.parse("mem:/x")).unit().text().asString())
                        .isEqualTo("version-1"),
                () -> assertThat(second.node(ResourceId.parse("mem:/x")).unit().text().asString())
                        .isEqualTo("version-2"),
                () -> assertThat(first.node(ResourceId.parse("mem:/x")).unit())
                        .isNotSameAs(second.node(ResourceId.parse("mem:/x")).unit()),
                () -> assertThat(sharedFirst.node(ResourceId.parse("mem:/x")).unit().text().asString())
                        .isEqualTo("version-1"),
                () -> assertThat(sharedSecond.node(ResourceId.parse("mem:/x")).unit())
                        .isSameAs(sharedFirst.node(ResourceId.parse("mem:/x")).unit()),
                () -> assertThat(sharedDelegate.loadCalls()).isEqualTo(1));
    }

    @Test
    @DisplayName("equal included content is interned to the identical unit across independent calls")
    void reusesInternedUnitsAcrossCalls() {
        final Map<String, String> files = Map.of("/root", "include x\n", "/x", "same");
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = root(sources, files, "/root");
        final IncludeGraph.Builder<List<String>> builder = IncludeGraph.builder(
                ResourceResolvers.inMemory(files), new LineIncludeLoader());
        final IncludeGraph<List<String>> first = builder.resolve(root, Diagnostics.create());
        final IncludeGraph<List<String>> second = builder.resolve(root, Diagnostics.create());

        assertThat(first.node(ResourceId.parse("mem:/x")).unit())
                .isSameAs(second.node(ResourceId.parse("mem:/x")).unit());
    }

    @Test
    @DisplayName("direct graph and accepted loader errors emitted during the call contribute the error proof")
    void scopesErrorProofToResolveCall() {
        final Map<String, String> files = Map.of("/root", "");
        final SourceUnit cleanRoot = root(SourceMap.create(), files, "/root");
        final Diagnostics prefailed = Diagnostics.create();
        prefailed.error("prior error");
        final IncludeGraph<List<String>> clean = IncludeGraph
                .builder(ResourceResolvers.inMemory(files), new LineIncludeLoader())
                .resolve(cleanRoot, prefailed);

        final SourceUnit reportingRoot = root(SourceMap.create(), files, "/root");
        final IncludeLoader<String> reportingLoader = (unit, diagnostics, cancellation) -> {
            diagnostics.error("loader error");
            return new IncludeParse<>("value", List.of());
        };
        final IncludeGraph.Builder<String> reportingBuilder = IncludeGraph
                .builder(ResourceResolvers.inMemory(files), reportingLoader);
        final Diagnostics reportingDiagnostics = Diagnostics.create();
        final IncludeGraph<String> reporting = reportingBuilder.resolve(reportingRoot, reportingDiagnostics);
        final IncludeGraph<String> deduplicated = reportingBuilder.resolve(reportingRoot, reportingDiagnostics);

        final Map<String, String> cycleFiles = Map.of("/root", "include root\n");
        final SourceUnit cycleRoot = root(SourceMap.create(), cycleFiles, "/root");
        final IncludeGraph.Builder<List<String>> cycleBuilder = IncludeGraph.builder(
                ResourceResolvers.inMemory(cycleFiles), new LineIncludeLoader());
        final Diagnostics cycleDiagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> cycle = cycleBuilder.resolve(cycleRoot, cycleDiagnostics);
        final IncludeGraph<List<String>> deduplicatedCycle = cycleBuilder.resolve(cycleRoot, cycleDiagnostics);

        assertAll(
                () -> assertThat(clean.errorProof()).isNull(),
                () -> assertThat(reporting.errorProof()).isNotNull(),
                () -> assertThat(deduplicated.errorProof()).isNull(),
                () -> assertThat(reportingDiagnostics.errorCount()).isEqualTo(1),
                () -> assertThat(cycle.errorProof()).isNotNull(),
                () -> assertThat(deduplicatedCycle.errorProof()).isNotNull(),
                () -> assertThat(cycleDiagnostics.errorCount()).isEqualTo(1));
    }

    @Test
    @DisplayName("duplicate equal requests retain the first entered target while emitting a cached second edge")
    void keepsFirstOutcomeForDuplicateEqualRequests() {
        final Map<String, String> files = Map.of("/root", "x", "/x", "");
        final SourceUnit root = root(SourceMap.create(), files, "/root");
        final IncludeRequest request = new IncludeRequest(root.span(0, 1), "x");
        final IncludeLoader<String> loader = (unit, diagnostics, cancellation) -> unit == root
                ? new IncludeParse<>("root", List.of(request, request))
                : new IncludeParse<>("child", List.of());
        final IncludeGraph<String> graph = IncludeGraph
                .builder(ResourceResolvers.inMemory(files), loader)
                .resolve(root, Diagnostics.create());

        assertAll(
                () -> assertThat(kinds(graph.edges()))
                        .containsExactly(IncludeEdgeKind.ENTERED, IncludeEdgeKind.CACHED),
                () -> assertThat(graph.target(request)).isSameAs(graph.node(ResourceId.parse("mem:/x"))),
                () -> assertThat(graph.failure(request)).isNull());
    }

    @Test
    @DisplayName("builder and query methods reject invalid ranges and null references")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesPublicArguments() {
        final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of("/root", ""));
        final LineIncludeLoader loader = new LineIncludeLoader();
        final IncludeGraph.Builder<List<String>> builder = IncludeGraph.builder(resolver, loader);
        final SourceUnit root = root(SourceMap.create(), Map.of("/root", ""), "/root");
        final IncludeGraph<List<String>> graph = builder.resolve(root, Diagnostics.create());

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.maxDepth(0))
                        .withMessage("maxDepth must be between 1 and 4096, got 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.maxDepth(4_097))
                        .withMessage("maxDepth must be between 1 and 4096, got 4097"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IncludeGraph.builder(null, loader))
                        .withMessage("resolver"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IncludeGraph.builder(resolver, null))
                        .withMessage("loader"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.cancellation(null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.resolve(null, Diagnostics.create()))
                        .withMessage("root"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.resolve(root, null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> graph.node(null))
                        .withMessage("resource"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> graph.target(null))
                        .withMessage("request"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> graph.failure(null))
                        .withMessage("request"));
    }

    /**
     * Resolves an in-memory graph with default builder settings.
     *
     * @param files absolute in-memory resource paths and text
     * @param rootPath the absolute root path
     * @param loader the counting line loader
     * @param diagnostics the open collector
     * @return the resolved graph
     */
    @NotNull
    private static IncludeGraph<List<String>> resolve(@NotNull final Map<String, String> files,
            @NotNull final String rootPath,
            @NotNull final LineIncludeLoader loader,
            @NotNull final Diagnostics diagnostics) {
        return resolve(
                files,
                rootPath,
                loader,
                diagnostics,
                IncludeGraph.DEFAULT_MAX_DEPTH,
                null,
                Cancellation.NONE,
                SourceMap.create());
    }

    /**
     * Resolves an in-memory graph with explicit limits and run controls.
     *
     * @param files absolute in-memory resource paths and text
     * @param rootPath the absolute root path
     * @param loader the counting line loader
     * @param diagnostics the open collector
     * @param maxDepth the graph depth limit
     * @param budget the optional external budget
     * @param cancellation the caller cancellation signal
     * @param sources the source map receiving the root and included units
     * @return the resolved graph
     */
    @NotNull
    private static IncludeGraph<List<String>> resolve(@NotNull final Map<String, String> files,
            @NotNull final String rootPath,
            @NotNull final LineIncludeLoader loader,
            @NotNull final Diagnostics diagnostics,
            final int maxDepth,
            @Nullable final Budget budget,
            @NotNull final Cancellation cancellation,
            @NotNull final SourceMap sources) {
        final SourceUnit root = root(sources, files, rootPath);
        return IncludeGraph.builder(ResourceResolvers.inMemory(files), loader)
                .maxDepth(maxDepth)
                .budget(budget)
                .cancellation(cancellation)
                .resolve(root, diagnostics);
    }

    /**
     * Creates one live root from an in-memory file map.
     *
     * @param sources the target source map
     * @param files absolute in-memory paths and text
     * @param rootPath the root path present in {@code files}
     * @return the live root source unit
     */
    @NotNull
    private static SourceUnit root(@NotNull final SourceMap sources,
            @NotNull final Map<String, String> files,
            @NotNull final String rootPath) {
        final String text = files.get(rootPath);
        if (text == null) {
            throw new IllegalArgumentException("missing root fixture " + rootPath);
        }
        final String name = rootPath.substring(rootPath.lastIndexOf('/') + 1);
        return sources.addRoot(SourceText.of(name, text), ResourceId.parse("mem:" + rootPath));
    }

    /**
     * Resolves a single request against a custom resolver.
     *
     * @param resolver the custom lookup/load behavior
     * @param rootText the root text
     * @param diagnostics the open collector
     * @return the resolved graph
     */
    @NotNull
    private static IncludeGraph<List<String>> resolveWithResolver(@NotNull final ResourceResolver resolver,
            @NotNull final String rootText,
            @NotNull final Diagnostics diagnostics) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("root", rootText), ResourceId.parse("mem:/root"));
        return IncludeGraph.builder(resolver, new LineIncludeLoader()).resolve(root, diagnostics);
    }

    /**
     * Creates a linear resource chain with the requested number of include edges.
     *
     * @param includes the number of include requests from root to leaf
     * @return absolute in-memory paths for {@code r0} through {@code rN}
     */
    @NotNull
    private static Map<String, String> chainFiles(final int includes) {
        final Map<String, String> files = new LinkedHashMap<>();
        for (int index = 0; index < includes; index++) {
            files.put("/r" + index, "include r" + (index + 1) + "\n");
        }
        files.put("/r" + includes, "");
        return Map.copyOf(files);
    }

    /**
     * Extracts canonical resource identities from nodes.
     *
     * @param nodes nodes in graph order
     * @return canonical identities in the same order
     */
    @NotNull
    private static List<String> resources(@NotNull final List<? extends IncludeNode<?>> nodes) {
        return nodes.stream().map(node -> node.resource().canonical()).toList();
    }

    /**
     * Extracts edge kinds in processing order.
     *
     * @param edges graph edges
     * @return edge kinds in the same order
     */
    @NotNull
    private static List<IncludeEdgeKind> kinds(@NotNull final List<IncludeEdge> edges) {
        return edges.stream().map(IncludeEdge::kind).toList();
    }

    /**
     * Extracts note text in emission order.
     *
     * @param diagnostic the finished diagnostic
     * @return plain note messages
     */
    @NotNull
    private static List<String> noteMessages(@NotNull final Diagnostic diagnostic) {
        return diagnostic.notes().stream().map(Note::message).map(message -> message.toPlainString()).toList();
    }

    /**
     * Supplies one immutable lookup result and load result while counting delegated loads.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FixedResolver implements ResourceResolver {

        /**
         * Stores the immutable lookup result.
         */
        @NotNull
        private final ResourceLookup lookup;

        /**
         * Stores the optional load result for found lookups.
         */
        @Nullable
        private final LoadResult load;

        /**
         * Counts delegated loads across snapshots.
         */
        @NotNull
        private final AtomicInteger loadCalls = new AtomicInteger();

        /**
         * Stores an optional source cancelled after load returns its configured result.
         */
        @Nullable
        private CancellationSource cancellationAfterLoad;

        /**
         * Creates a fixed resolver.
         *
         * @param lookup the value returned from every lookup
         * @param load the load value, or null when loading must not occur
         */
        private FixedResolver(@NotNull final ResourceLookup lookup, @Nullable final LoadResult load) {
            this.lookup = lookup;
            this.load = load;
        }

        /**
         * Configures a source to cancel during a load after its input cancellation check and before it returns.
         *
         * @param source the cancellation source to trigger
         * @return this resolver
         * @throws NullPointerException if {@code source} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        FixedResolver cancelAfterLoad(@NotNull final CancellationSource source) {
            this.cancellationAfterLoad = Objects.requireNonNull(source, "source");
            return this;
        }

        /**
         * Returns the configured lookup value.
         *
         * @param request the ignored request text
         * @param base the ignored base resource
         * @return the configured immutable value
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            return this.lookup;
        }

        /**
         * Returns the configured load result and increments the thread-safe count.
         *
         * @param resource the ignored canonical resource
         * @param cancellation the cancellation signal checked before returning
         * @return the configured load result
         * @throws IllegalStateException if loading was not configured
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource,
                @NotNull final Cancellation cancellation) {
            cancellation.checkCancelled();
            this.loadCalls.incrementAndGet();
            if (this.load == null) {
                throw new IllegalStateException("fixed resolver was not configured for loading");
            }
            final CancellationSource source = this.cancellationAfterLoad;
            if (source != null) {
                source.cancel();
            }
            return this.load;
        }

        /**
         * Returns the number of delegated load calls.
         *
         * @return the current thread-safe count
         */
        private int loadCalls() {
            return this.loadCalls.get();
        }
    }

    /**
     * Exhausts one budget from resolver code to verify user-code exceptions are not converted.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BudgetThrowingResolver implements ResourceResolver {

        /**
         * Stores the budget exhausted from the resolver callback.
         */
        @NotNull
        private final Budget budget;

        /**
         * Creates a resolver that exhausts the supplied budget during lookup.
         *
         * @param budget the externally managed budget
         */
        private BudgetThrowingResolver(@NotNull final Budget budget) {
            this.budget = budget;
        }

        /**
         * Exhausts size and throws the sticky exception.
         *
         * @param request the ignored request
         * @param base the ignored base
         * @return never returns
         * @throws BudgetExceededException on every call
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            throw this.budget.exhaust(BudgetDimension.SIZE);
        }

        /**
         * Rejects an unreachable load call.
         *
         * @param resource the unreachable target
         * @param cancellation the unreachable cancellation signal
         * @return never returns
         * @throws IllegalStateException on every call
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource,
                @NotNull final Cancellation cancellation) {
            throw new IllegalStateException("load is unreachable after resolver exhaustion");
        }
    }

    /**
     * Returns changing text on each delegated load to expose per-call snapshot boundaries.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ChangingResolver implements ResourceResolver {

        /**
         * Counts delegated loads and supplies the content suffix.
         */
        @NotNull
        private final AtomicInteger loads = new AtomicInteger();

        /**
         * Resolves every request to one canonical resource.
         *
         * @param request the ignored request text
         * @param base the ignored base resource
         * @return {@code mem:/x}
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            return new ResourceLookup.Found(ResourceId.parse("mem:/x"));
        }

        /**
         * Returns content carrying the delegated load count.
         *
         * @param resource the canonical resource
         * @param cancellation the cancellation signal checked before returning
         * @return UTF-8 text named after the resource
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource,
                @NotNull final Cancellation cancellation) {
            cancellation.checkCancelled();
            final int version = this.loads.incrementAndGet();
            return new LoadResult.Loaded(
                    SourceText.of(resource.displayName(), "version-" + version),
                    StandardCharsets.UTF_8,
                    false);
        }

        /**
         * Returns the delegated load count.
         *
         * @return the current thread-safe count
         */
        private int loadCalls() {
            return this.loads.get();
        }
    }
}
