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

import de.splatgames.aether.nodes.analysis.Declared;
import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.ResolutionDiagnostics;
import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.analysis.graph.BuildResult;
import de.splatgames.aether.nodes.analysis.graph.DeferredEdgeId;
import de.splatgames.aether.nodes.analysis.graph.LabelOrder;
import de.splatgames.aether.nodes.analysis.graph.PathPattern;
import de.splatgames.aether.nodes.analysis.graph.ResolutionPolicy;
import de.splatgames.aether.nodes.analysis.graph.ScopeGraph;
import de.splatgames.aether.nodes.analysis.graph.ScopeGraphDiagnostics;
import de.splatgames.aether.nodes.analysis.graph.ScopeId;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.hygiene.HygieneTable;
import de.splatgames.aether.nodes.preprocess.ide.ExpansionNavigator;
import de.splatgames.aether.nodes.preprocess.ide.RenameFeasibility;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves MiniC declarations and references across modules, imports, functions and blocks.
 *
 * <p>Items are visible throughout their module and through one direct star-import hop. Parameters and block locals are
 * visible throughout their function or block; MiniC deliberately hoists declarations rather than implementing C's
 * point-of-declaration rule. Lookup checks the local namespace before the item namespace. Local declarations shadow
 * imports, and imports shadow declarations reached through a parent edge. Equal-precedence declarations report
 * {@code AN0522} and leave the reference unresolved.
 *
 * <h2>Hygiene</h2>
 * A mixed-site policy normalizes local names semi-opaquely and item names opaquely. A macro-introduced local therefore
 * does not capture a caller argument, while item names resolve at the call site. Every input tree must belong to the
 * source map used by the supplied {@link HygieneTable}; syntax-context ids are map-local.
 *
 * <h2>Rename</h2>
 * Rename feasibility uses resolved-symbol occurrences rather than equal text. The declaration and all bound references
 * are mapped from parser-input spans through {@link ExpansionNavigator}, so macro-definition text and synthesized paste
 * results reject editing while repeated argument copies collapse to one source edit.
 *
 * <h2>Complexity and thread safety</h2>
 * Tree walking is iterative and linear in tree size. Deferred imports use the scope graph's bounded fixpoint, and each
 * lookup is bounded by {@link ScopeGraph#DEFAULT_MAX_RESOLUTION_STEPS}. A built instance is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MiniCFrontEnd#hygiene(HygieneTable)
 */
public final class MiniScopeGraph {

    /**
     * Lexical path and shadowing policy with at most one final import hop.
     */
    @NotNull
    public static final ResolutionPolicy<Label> LEXICAL = ResolutionPolicy.of(
            Label.class,
            PathPattern.label(Label.PARENT).star()
                    .then(PathPattern.label(Label.STAR_IMPORT).optional()),
            LabelOrder.builder(Label.class)
                    .declarationsWith()
                    .tier(Label.STAR_IMPORT)
                    .tier(Label.PARENT)
                    .build());

    /**
     * Frozen scope graph used by all lookups.
     */
    @NotNull
    private final ScopeGraph<Decl, Label> graph;

    /**
     * Bindings in module order and source order.
     */
    @NotNull
    private final List<Binding> bindings;

    /**
     * Accepted module declarations followed by accepted variable declarations.
     */
    @NotNull
    private final List<Decl> declarations;

    /**
     * Source map retained for expansion-aware rename navigation.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Number of input modules represented by the graph.
     */
    private final int moduleCount;

    /**
     * Creates an immutable analysis result.
     *
     * @param graph frozen scope graph
     * @param bindings source-ordered bindings
     * @param declarations accepted declarations
     * @param sources source map owning every occurrence
     * @param moduleCount positive input module count
     * @throws NullPointerException if a reference argument is {@code null}
     */
    private MiniScopeGraph(@NotNull final ScopeGraph<Decl, Label> graph,
            @NotNull final List<Binding> bindings,
            @NotNull final List<Decl> declarations,
            @NotNull final SourceMap sources,
            final int moduleCount) {
        this.graph = Objects.requireNonNull(graph, "graph");
        this.bindings = List.copyOf(Objects.requireNonNull(bindings, "bindings"));
        this.declarations = List.copyOf(Objects.requireNonNull(declarations, "declarations"));
        this.sources = Objects.requireNonNull(sources, "sources");
        this.moduleCount = moduleCount;
    }

    /**
     * Builds scopes, declarations, deferred imports and source-ordered bindings for one program.
     *
     * <p>All trees must be attached to units in {@code table.sources()}. The guard rejects detached and unknown
     * attachment ids, but {@link SyntaxTree} does not retain its owning map, so callers must ensure that a foreign
     * lineage has not allocated the same dense id. Module order determines declaration and binding order. Duplicate
     * declarations report {@code AN0520}; missing and ambiguous references report {@code AN0521} and {@code AN0522};
     * unresolved, unstable or non-converging imports report {@code AN0524}, {@code AN0525} or {@code AN0526}. The
     * diagnostic collector remains open.
     *
     * @param modules non-empty modules in deterministic program order
     * @param table hygiene contexts derived from their common source map
     * @param hygiene graph-wide context-normalization policy
     * @param diagnostics open collector receiving analysis diagnostics
     * @param cancellation cancellation token checked during walking, graph building and lookup
     * @return immutable completed MiniC analysis
     * @throws NullPointerException if an argument or module element is {@code null}
     * @throws IllegalArgumentException if {@code modules} is empty or a tree is detached or unknown to the source map
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws de.splatgames.aether.nodes.control.BudgetExceededException if a scope-graph lookup exceeds its finite
     *         step limit
     * @throws IllegalStateException if {@code diagnostics} is finished or a framework SPI contract is broken
     */
    @NotNull
    public static MiniScopeGraph build(@NotNull final List<Module> modules,
            @NotNull final HygieneTable table,
            @NotNull final Hygiene hygiene,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(modules, "modules");
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(hygiene, "hygiene");
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (diagnostics.isFinished()) {
            throw new IllegalStateException("diagnostics is already finished");
        }
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        final ArrayList<MiniScopeGraph.Module> inputs = new ArrayList<>(modules);
        if (inputs.isEmpty()) {
            throw new IllegalArgumentException("modules must not be empty");
        }
        final SourceMap sources = table.sources();
        for (final MiniScopeGraph.Module input : inputs) {
            final SourceId unit = input.tree().unit();
            if (unit == null) {
                throw new IllegalArgumentException("module tree is detached from its source unit: " + input.name());
            }
            if (sources.findUnit(unit) == null) {
                throw new IllegalArgumentException(
                        "module tree attachment id is unknown to the hygiene table source map: " + input.name());
            }
        }

        final ScopeGraph.Builder<Decl, Label> builder = ScopeGraph.builder(Label.class, hygiene);
        final ScopeId root;
        root = builder.newScope("root");
        final ArrayList<ScopeId> moduleScopes = new ArrayList<>(inputs.size());
        final ArrayList<Decl> declarations = new ArrayList<>();
        for (final MiniScopeGraph.Module input : inputs) {
            cancellation.checkCancelled();
            final ScopeId scope = builder.newScope(input.name());
            moduleScopes.add(scope);
            final ModuleDecl declaration = new ModuleDecl(
                    Name.of(input.name()), scope, input.tree().root().span());
            declare(builder, root, declaration, diagnostics, declarations);
            builder.edge(scope, Label.PARENT, root);
        }

        final ArrayList<Reference> references = new ArrayList<>();
        final Map<DeferredEdgeId, Span> importSites = new LinkedHashMap<>();
        Span firstImport = null;
        long visited = 0L;
        for (int moduleIndex = 0; moduleIndex < inputs.size(); moduleIndex++) {
            cancellation.checkCancelled();
            final MiniScopeGraph.Module input = inputs.get(moduleIndex);
            final ScopeId moduleScope = moduleScopes.get(moduleIndex);
            final ArrayDeque<NodeScope> pending = new ArrayDeque<>();
            pending.push(new NodeScope(input.tree().root(), moduleScope));
            while (!pending.isEmpty()) {
                if ((visited++ & 1_023L) == 0L) {
                    cancellation.checkCancelled();
                }
                final NodeScope current = pending.pop();
                final SyntaxNode node = current.node();
                final MiniCKind kind = MiniCKind.KINDS.constant(node.kind());
                if (kind == MiniCKind.IMPORT) {
                    final SyntaxToken identifier = node.token(MiniCKind.KINDS.kind(MiniCKind.IDENT));
                    if (identifier != null) {
                        final Span span = identifier.span();
                        final Name name = Name.of(identifier.text());
                        // @formatter:off
                        // @start region="miniDeferredImport"
                        final DeferredEdgeId id = builder.deferredEdge(
                                current.scope(), Label.STAR_IMPORT, view -> {
                                    final Resolution<Decl> resolution = view.resolve(
                                            root, name, Ns.MODULE, SyntaxContext.ROOT, LEXICAL);
                                    if (resolution instanceof final Resolution.Found<Decl> found
                                            && found.symbol() instanceof final ModuleDecl target) {
                                        return target.scope();
                                    }
                                    return null;
                                });
                        importSites.put(id, span);
                        // @end
                        // @formatter:on
                        if (firstImport == null) {
                            firstImport = span;
                        }
                    }
                    continue;
                }
                if (kind == MiniCKind.VARIABLE || kind == MiniCKind.FUNCTION) {
                    declareVariable(node, Ns.ITEM, current.scope(), table, builder, diagnostics, declarations);
                }
                if (kind == MiniCKind.FUNCTION) {
                    final ScopeId function = builder.newScope("function");
                    builder.edge(function, Label.PARENT, current.scope());
                    pushChildren(node, function, pending);
                    continue;
                }
                if (kind == MiniCKind.PARAM) {
                    declareVariable(node, Ns.LOCAL, current.scope(), table, builder, diagnostics, declarations);
                    continue;
                }
                if (kind == MiniCKind.BLOCK) {
                    final ScopeId block = builder.newScope("block");
                    builder.edge(block, Label.PARENT, current.scope());
                    pushChildren(node, block, pending);
                    continue;
                }
                if (kind == MiniCKind.LOCAL) {
                    declareVariable(node, Ns.LOCAL, current.scope(), table, builder, diagnostics, declarations);
                }
                if (kind == MiniCKind.NAME_REF) {
                    final SyntaxToken identifier = node.token(MiniCKind.KINDS.kind(MiniCKind.IDENT));
                    if (identifier != null) {
                        references.add(new Reference(
                                current.scope(), identifier.span(), Name.of(identifier.text())));
                    }
                    continue;
                }
                pushChildren(node, current.scope(), pending);
            }
        }

        final BuildResult<Decl, Label> built = builder.build(
                ScopeGraph.DEFAULT_MAX_FIXPOINT_ITERATIONS, cancellation);
        for (final DeferredEdgeId id : built.unresolved()) {
            ScopeGraphDiagnostics.unresolved(
                    diagnostics, Objects.requireNonNull(importSites.get(id), "unresolved import site"), "import");
        }
        for (final DeferredEdgeId id : built.unstable()) {
            ScopeGraphDiagnostics.unstable(
                    diagnostics, Objects.requireNonNull(importSites.get(id), "unstable import site"), "import");
        }
        if (built.iterationLimitReached() && firstImport != null) {
            ScopeGraphDiagnostics.limitReached(
                    diagnostics, firstImport, ScopeGraph.DEFAULT_MAX_FIXPOINT_ITERATIONS);
        }

        final ScopeGraph<Decl, Label> graph = built.graph();
        final ArrayList<Binding> bindings = new ArrayList<>(references.size());
        for (final Reference reference : references) {
            // @formatter:off
            // @start region="miniLookup"
            final int context = table.contextOf(reference.span());
            final Resolution<Decl> local = graph.resolve(
                    reference.scope(), reference.name(), Ns.LOCAL, context,
                    LEXICAL, null, cancellation);
            if (local instanceof final Resolution.Found<Decl> found) {
                bindings.add(new Binding(reference.span(), reference.name(), found.symbol()));
                continue;
            }
            if (local instanceof final Resolution.Ambiguous<Decl> ambiguous) {
                ResolutionDiagnostics.ambiguous(diagnostics, reference.span(), ambiguous, Decl::span);
                bindings.add(new Binding(reference.span(), reference.name(), null));
                continue;
            }
            if (!(local instanceof Resolution.NotFound<Decl> localNotFound)) {
                bindings.add(new Binding(reference.span(), reference.name(), null));
                continue;
            }
            // @end
            // @formatter:on
            final Resolution<Decl> item = graph.resolve(
                    reference.scope(), reference.name(), Ns.ITEM, context,
                    LEXICAL, null, cancellation);
            if (item instanceof final Resolution.Found<Decl> found) {
                bindings.add(new Binding(reference.span(), reference.name(), found.symbol()));
            } else {
                if (item instanceof final Resolution.Ambiguous<Decl> ambiguous) {
                    ResolutionDiagnostics.ambiguous(diagnostics, reference.span(), ambiguous, Decl::span);
                } else if (item instanceof Resolution.NotFound<Decl>) {
                    ResolutionDiagnostics.notFound(
                            diagnostics, reference.span(), Ns.LOCAL, localNotFound, Decl::span);
                }
                bindings.add(new Binding(reference.span(), reference.name(), null));
            }
        }
        return new MiniScopeGraph(graph, bindings, declarations, sources, inputs.size());
    }

    /**
     * Returns the frozen labelled scope graph.
     *
     * @return immutable graph used by the bindings
     */
    @NotNull
    @Contract(pure = true)
    public ScopeGraph<Decl, Label> graph() {
        return this.graph;
    }

    /**
     * Returns one binding for every name-reference node.
     *
     * @return unmodifiable list in module order and source order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Binding> bindings() {
        return this.bindings;
    }

    /**
     * Returns accepted declarations in deterministic construction order.
     *
     * <p>Module declarations precede item, parameter and local declarations. Rejected duplicates are not included.
     *
     * @return unmodifiable accepted declaration list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Decl> declarations() {
        return this.declarations;
    }

    /**
     * Returns the declaration and bound references that name one accepted symbol.
     *
     * <p>A variable declaration's own identifier is first, followed by bindings in {@link #bindings()} order. Module
     * declarations are rejected because MiniC receives their names externally and has no module-declaration spelling to
     * edit.
     *
     * @param declaration variable declaration returned by {@link #declarations()}
     * @return unmodifiable source-ordered occurrence spans
     * @throws NullPointerException if {@code declaration} is {@code null}
     * @throws IllegalArgumentException if the exact declaration was not produced by this graph or names a module
     */
    @NotNull
    public @Unmodifiable List<Span> occurrences(@NotNull final Decl declaration) {
        Objects.requireNonNull(declaration, "declaration");
        boolean owned = false;
        for (final Decl candidate : this.declarations) {
            if (candidate == declaration) {
                owned = true;
                break;
            }
        }
        if (!owned) {
            throw new IllegalArgumentException("declaration was not produced by this MiniScopeGraph");
        }
        if (!(declaration instanceof final VarDecl variable)) {
            throw new IllegalArgumentException("module declarations have no editable source occurrence");
        }
        final ArrayList<Span> result = new ArrayList<>();
        result.add(variable.span());
        for (final Binding binding : this.bindings) {
            if (declaration.equals(binding.target())) {
                result.add(binding.reference());
            }
        }
        return List.copyOf(result);
    }

    // @formatter:off
    // @start region="miniCRename"
    /**
     * Determines whether every resolved variable occurrence can be renamed in editable source.
     *
     * <p>Module declarations are rejected because their names are external inputs rather than MiniC source text.
     *
     * @param declaration variable declaration returned by {@link #declarations()}
     * @return allowed deduplicated edits or the first provenance blocker
     * @throws NullPointerException if {@code declaration} is {@code null}
     * @throws IllegalArgumentException if the exact declaration was not produced by this graph or names a module
     */
    @NotNull
    public RenameFeasibility renameFeasibility(@NotNull final Decl declaration) {
        return ExpansionNavigator.of(this.sources).renameFeasibility(this.occurrences(declaration));
    }
    // @end
    // @formatter:on

    /**
     * Returns a bounded graph summary.
     *
     * @return module and binding counts
     */
    @NotNull
    @Override
    public String toString() {
        return "MiniScopeGraph[modules=" + this.moduleCount + ", bindings=" + this.bindings.size() + ']';
    }

    /**
     * Declares one identifier-bearing node when recovery retained its name.
     *
     * @param node declaration node
     * @param namespace local or item namespace
     * @param scope declaring scope
     * @param table syntax-context derivation table
     * @param builder open graph builder
     * @param diagnostics open diagnostic collector
     * @param declarations accepted declaration destination
     */
    private static void declareVariable(@NotNull final SyntaxNode node,
            @NotNull final Ns namespace,
            @NotNull final ScopeId scope,
            @NotNull final HygieneTable table,
            @NotNull final ScopeGraph.Builder<Decl, Label> builder,
            @NotNull final Diagnostics diagnostics,
            @NotNull final List<Decl> declarations) {
        final SyntaxToken identifier = node.token(MiniCKind.KINDS.kind(MiniCKind.IDENT));
        if (identifier == null) {
            return;
        }
        final Span span = identifier.span();
        declare(
                builder,
                scope,
                new VarDecl(Name.of(identifier.text()), namespace, table.contextOf(span), span),
                diagnostics,
                declarations);
    }

    /**
     * Declares one symbol, retaining accepted values and diagnosing duplicates.
     *
     * @param builder open graph builder
     * @param scope declaring scope
     * @param declaration candidate declaration
     * @param diagnostics open diagnostic collector
     * @param declarations accepted declaration destination
     */
    private static void declare(@NotNull final ScopeGraph.Builder<Decl, Label> builder,
            @NotNull final ScopeId scope,
            @NotNull final Decl declaration,
            @NotNull final Diagnostics diagnostics,
            @NotNull final List<Decl> declarations) {
        final Declared<Decl> result = builder.declare(scope, declaration);
        if (result instanceof final Declared.Ok<Decl> accepted) {
            declarations.add(accepted.symbol());
        } else if (result instanceof final Declared.Duplicate<Decl> duplicate) {
            ResolutionDiagnostics.duplicate(
                    diagnostics,
                    duplicate.rejected().span(),
                    duplicate.existing().span(),
                    duplicate.rejected().name());
        }
    }

    /**
     * Pushes direct children in reverse so the explicit stack visits source order.
     *
     * @param node parent node
     * @param scope scope assigned to each direct child
     * @param pending traversal stack
     */
    private static void pushChildren(@NotNull final SyntaxNode node,
            @NotNull final ScopeId scope,
            @NotNull final ArrayDeque<NodeScope> pending) {
        final List<SyntaxNode> children = node.children();
        for (int index = children.size() - 1; index >= 0; index--) {
            pending.push(new NodeScope(children.get(index), scope));
        }
    }

    /**
     * Labels lexical and import edges.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Label {
        /**
         * Edge from a nested scope to its lexical parent.
         */
        PARENT,
        /**
         * Edge from a module to one directly imported module.
         */
        STAR_IMPORT
    }

    /**
     * Separates local, item and module names during resolution.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Ns implements Namespace {
        /**
         * Parameters and block locals.
         */
        LOCAL,
        /**
         * File-scope variables and functions.
         */
        ITEM,
        /**
         * Module declarations used as deferred import targets.
         */
        MODULE
    }

    /**
     * Represents a declaration known to the MiniC resolver.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Decl extends Symbol permits VarDecl, ModuleDecl {

        /**
         * Returns the declaration location used by diagnostics and navigation.
         *
         * @return identifier span for a variable or complete tree span for a module
         */
        @NotNull
        Span span();
    }

    /**
     * Represents a file, function, parameter or local variable declaration.
     *
     * @param name exact declared name
     * @param namespace local or item namespace
     * @param syntaxContext declaration hygiene context
     * @param span declaring identifier span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record VarDecl(@NotNull Name name,
            @NotNull Ns namespace,
            int syntaxContext,
            @NotNull Span span) implements Decl {

        /**
         * Validates the declaration components and excludes the module namespace.
         *
         * @throws NullPointerException if a reference component is {@code null}
         * @throws IllegalArgumentException if {@code namespace} is {@link Ns#MODULE}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public VarDecl {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(namespace, "namespace");
            Objects.requireNonNull(span, "span");
            if (namespace == Ns.MODULE) {
                throw new IllegalArgumentException("VarDecl cannot use the module namespace");
            }
        }
    }

    /**
     * Represents one module and the scope reached by imports of its name.
     *
     * @param name exact module name
     * @param scope module scope
     * @param span complete module tree span used by diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ModuleDecl(@NotNull Name name, @NotNull ScopeId scope, @NotNull Span span) implements Decl {

        /**
         * Validates immutable module declaration components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ModuleDecl {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns the module namespace.
         *
         * @return {@link Ns#MODULE}
         */
        @NotNull
        @Override
        public Ns namespace() {
            return Ns.MODULE;
        }
    }

    /**
     * Supplies one parsed module to {@link #build(List, HygieneTable, Hygiene, Diagnostics, Cancellation)}.
     *
     * @param name exact non-empty module name
     * @param tree parsed lossless tree
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Module(@NotNull String name, @NotNull SyntaxTree tree) {

        /**
         * Validates the input module.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if {@code name} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Module {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(tree, "tree");
            if (name.isEmpty()) {
                throw new IllegalArgumentException("module name must not be empty");
            }
        }
    }

    /**
     * Records one source reference and its resolved declaration when present.
     *
     * @param reference identifier span of one {@link MiniCKind#NAME_REF}
     * @param name exact referenced name
     * @param target resolved declaration, or {@code null} when unresolved
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Binding(@NotNull Span reference, @NotNull Name name, @Nullable Decl target) {

        /**
         * Validates required binding components while permitting an unresolved target.
         *
         * @throws NullPointerException if {@code reference} or {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Binding {
            Objects.requireNonNull(reference, "reference");
            Objects.requireNonNull(name, "name");
        }
    }

    /**
     * Couples one pending syntax node with its lexical scope.
     *
     * @param node syntax node to visit
     * @param scope lexical scope assigned by its parent
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NodeScope(@NotNull SyntaxNode node, @NotNull ScopeId scope) {

        /**
         * Validates traversal state.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private NodeScope {
            Objects.requireNonNull(node, "node");
            Objects.requireNonNull(scope, "scope");
        }
    }

    /**
     * Retains one unresolved source reference until the frozen graph is available.
     *
     * @param scope lookup start scope
     * @param span reference identifier span
     * @param name exact referenced name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Reference(@NotNull ScopeId scope, @NotNull Span span, @NotNull Name name) {

        /**
         * Validates retained reference state.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Reference {
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(name, "name");
        }
    }
}
