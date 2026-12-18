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
import de.splatgames.aether.nodes.analysis.graph.BuildResult;
import de.splatgames.aether.nodes.analysis.graph.Candidate;
import de.splatgames.aether.nodes.analysis.graph.DeferredEdgeId;
import de.splatgames.aether.nodes.analysis.graph.LabelOrder;
import de.splatgames.aether.nodes.analysis.graph.PathPattern;
import de.splatgames.aether.nodes.analysis.graph.ResolutionPolicy;
import de.splatgames.aether.nodes.analysis.graph.ScopeGraph;
import de.splatgames.aether.nodes.analysis.graph.ScopeGraphDiagnostics;
import de.splatgames.aether.nodes.analysis.graph.ScopeId;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Supplies complete path-policy and label-order examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AnalysisGraphSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private AnalysisGraphSnippets() {
    }

    /**
     * Compiles and exercises a lexical parent-and-import path policy.
     *
     * @return {@code 3 true false}
     */
    @NotNull
    public static String analysisPathPolicy() {
        // @formatter:off
        // @start region="analysisPathPolicy"
        /**
         * Defines lexical-parent and import edge labels.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        enum Label {
            /**
             * Lexical parent edge.
             */
            PARENT,
            /**
             * Named-import edge.
             */
            NAMED_IMPORT,
            /**
             * Star-import edge.
             */
            STAR_IMPORT
        }
        final ResolutionPolicy<Label> lexical = ResolutionPolicy.of(Label.class,
                PathPattern.label(Label.PARENT).star()
                        .then(PathPattern.anyOf(Label.NAMED_IMPORT, Label.STAR_IMPORT).optional()),
                LabelOrder.builder(Label.class)
                        .declarationsWith()
                        .tier(Label.NAMED_IMPORT)
                        .tier(Label.STAR_IMPORT)
                        .tier(Label.PARENT)
                        .build());
        return lexical.stateCount() + " "
                + lexical.accepts(List.of(Label.PARENT, Label.PARENT, Label.NAMED_IMPORT)) + " "
                + lexical.accepts(List.of(Label.NAMED_IMPORT, Label.PARENT));
        // @end
        // @formatter:on
    }

    /**
     * Places declarations between named and star imports while leaving parent edges as the fallback tier.
     *
     * @return {@code 4 1 3}
     */
    @NotNull
    public static String analysisLabelOrder() {
        // @formatter:off
        // @start region="analysisLabelOrder"
        /**
         * Defines lexical-parent and import edge labels.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        enum Label {
            /**
             * Lexical parent edge.
             */
            PARENT,
            /**
             * Named-import edge.
             */
            NAMED_IMPORT,
            /**
             * Star-import edge.
             */
            STAR_IMPORT
        }
        final LabelOrder<Label> order = LabelOrder.builder(Label.class)
                .tier(Label.NAMED_IMPORT)
                .declarationsWith()
                .tier(Label.STAR_IMPORT)
                .build();
        return order.tierCount() + " " + order.declarationsTier() + " " + order.tierOf(Label.PARENT);
        // @end
        // @formatter:on
    }

    /**
     * Builds a scope graph and inspects resolution paths.
     *
     * @return {@code max PARENT}
     */
    @NotNull
    public static String analysisScopeGraph() {
        // @formatter:off
        // @start region="analysisScopeGraph"
        /**
         * Defines lexical-parent and import edge labels.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        enum Label {
            /**
             * Lexical parent edge.
             */
            PARENT,
            /**
             * Named-import edge.
             */
            NAMED_IMPORT,
            /**
             * Star-import edge.
             */
            STAR_IMPORT
        }
        final ResolutionPolicy<Label> lexical = ResolutionPolicy.of(Label.class,
                PathPattern.label(Label.PARENT).star()
                        .then(PathPattern.anyOf(Label.NAMED_IMPORT, Label.STAR_IMPORT).optional()),
                LabelOrder.builder(Label.class)
                        .declarationsWith()
                        .tier(Label.NAMED_IMPORT)
                        .tier(Label.STAR_IMPORT)
                        .tier(Label.PARENT)
                        .build());
        final ScopeGraph.Builder<Item, Label> builder = ScopeGraph.builder(Label.class);
        final ScopeId root = builder.newScope("root");
        final ScopeId util = builder.newScope("util");
        final ScopeId main = builder.newScope("main");
        builder.declare(root, new Item(Name.of("print"), Ns.VALUE, null));
        builder.declare(util, new Item(Name.of("max"), Ns.VALUE, null));
        builder.edge(main, Label.PARENT, root);
        builder.edge(main, Label.STAR_IMPORT, util);
        final ScopeGraph<Item, Label> graph = builder.build().graph();
        final Resolution<Item> found = graph.resolve(main, Name.of("max"), Ns.VALUE, lexical);
        final List<Candidate<Item, Label>> printed =
                graph.candidates(main, Name.of("print"), Ns.VALUE, SyntaxContext.ROOT, lexical);
        return (found instanceof Resolution.Found<Item>(final Item symbol) ? symbol.name().text() : "missing")
                + " " + printed.getFirst().path().getFirst().label();
        // @end
        // @formatter:on
    }

    /**
     * Resolves a declaration through one module import edge.
     *
     * @return {@code parseConfig}
     */
    @NotNull
    public static String scopeGraphImport() {
        // @formatter:off
        // @start region="scopeGraphImport"
        /**
         * Import edge label for this example.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        enum Label {
            /**
             * Module import.
             */
            IMPORT
        }
        final ResolutionPolicy<Label> imports = ResolutionPolicy.of(
                Label.class,
                PathPattern.label(Label.IMPORT),
                LabelOrder.builder(Label.class).declarationsWith().tier(Label.IMPORT).build());
        final ScopeGraph.Builder<Item, Label> builder = ScopeGraph.builder(Label.class);
        final ScopeId library = builder.newScope("library");
        final ScopeId application = builder.newScope("application");
        builder.declare(library, new Item(Name.of("parseConfig"), Ns.VALUE, null));
        builder.edge(application, Label.IMPORT, library);
        final ScopeGraph<Item, Label> graph = builder.build().graph();
        final Resolution<Item> result = graph.resolve(
                application, Name.of("parseConfig"), Ns.VALUE, imports);
        return result instanceof Resolution.Found<Item>(final Item found)
                ? found.name().text() : "missing";
        // @end
        // @formatter:on
    }

    /**
     * Resolves deferred import edges through stable graph snapshots.
     *
     * @return {@code 2 true ScopeId[index=1] found}
     */
    @NotNull
    public static String analysisDeferredEdges() {
        // @formatter:off
        // @start region="analysisDeferredEdges"
        /**
         * Defines lexical-parent and import edge labels.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        enum Label {
            /**
             * Lexical parent edge.
             */
            PARENT,
            /**
             * Named-import edge.
             */
            NAMED_IMPORT,
            /**
             * Star-import edge.
             */
            STAR_IMPORT
        }
        final ResolutionPolicy<Label> lexical = ResolutionPolicy.of(Label.class,
                PathPattern.label(Label.PARENT).star()
                        .then(PathPattern.anyOf(Label.NAMED_IMPORT, Label.STAR_IMPORT).optional()),
                LabelOrder.builder(Label.class)
                        .declarationsWith()
                        .tier(Label.NAMED_IMPORT)
                        .tier(Label.STAR_IMPORT)
                        .tier(Label.PARENT)
                        .build());
        final ScopeGraph.Builder<Item, Label> builder = ScopeGraph.builder(Label.class);
        final ScopeId root = builder.newScope("root");
        final ScopeId util = builder.newScope("util");
        final ScopeId main = builder.newScope("main");
        builder.declare(root, new Item(Name.of("util"), Ns.MODULE, util));
        builder.declare(util, new Item(Name.of("max"), Ns.VALUE, null));
        builder.edge(util, Label.PARENT, root);
        builder.edge(main, Label.PARENT, root);
        final DeferredEdgeId importUtil = builder.deferredEdge(main, Label.STAR_IMPORT, view ->
                view.resolve(main, Name.of("util"), Ns.MODULE, SyntaxContext.ROOT, lexical)
                        instanceof Resolution.Found<Item>(final Item target) ? target.body() : null);
        final DeferredEdgeId importMissing = builder.deferredEdge(main, Label.STAR_IMPORT, view ->
                view.resolve(main, Name.of("missing"), Ns.MODULE, SyntaxContext.ROOT, lexical)
                        instanceof Resolution.Found<Item>(final Item target) ? target.body() : null);
        final BuildResult<Item, Label> result = builder.build();
        final Resolution<Item> found = result.graph().resolve(main, Name.of("max"), Ns.VALUE, lexical);
        return result.iterations() + " " + result.unresolved().equals(List.of(importMissing)) + " "
                + result.target(importUtil) + " "
                + (found instanceof Resolution.Found<Item> ? "found" : "missing");
        // @end
        // @formatter:on
    }

    /**
     * Emits diagnostics for unresolved deferred edge targets.
     *
     * @return {@code AN0524 1}
     */
    @NotNull
    public static String analysisScopeGraphDiagnostics() {
        // @formatter:off
        // @start region="analysisScopeGraphDiagnostics"
        /**
         * Defines lexical-parent and import edge labels.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        enum Label {
            /**
             * Lexical parent edge.
             */
            PARENT,
            /**
             * Named-import edge.
             */
            NAMED_IMPORT,
            /**
             * Star-import edge.
             */
            STAR_IMPORT
        }
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.mod", "import missing.*"));
        final ScopeGraph.Builder<Item, Label> builder = ScopeGraph.builder(Label.class);
        final ScopeId main = builder.newScope("main");
        final Map<DeferredEdgeId, Span> sites = new HashMap<>();
        sites.put(builder.deferredEdge(main, Label.STAR_IMPORT, view -> null), unit.span(7, 14));
        final BuildResult<Item, Label> result = builder.build();
        final Diagnostics diagnostics = Diagnostics.create();
        final List<ErrorReported> proofs = new ArrayList<>();
        for (final DeferredEdgeId edge : result.unresolved()) {
            proofs.add(ScopeGraphDiagnostics.unresolved(
                    diagnostics, Objects.requireNonNull(sites.get(edge), "site"), "import"));
        }
        return diagnostics.finish().all().getFirst().code() + " " + proofs.size();
        // @end
        // @formatter:on
    }

    /**
     * Namespaces used by complete scope-graph examples.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Ns implements Namespace {
        /**
         * Ordinary value namespace.
         */
        VALUE,
        /**
         * Module namespace.
         */
        MODULE
    }

    /**
     * Symbol used by complete scope-graph examples.
     *
     * @param name declaration name
     * @param namespace declaration namespace
     * @param body module body scope, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Item(@NotNull Name name,
            @NotNull Namespace namespace,
            @Nullable ScopeId body) implements Symbol {
    }
}
