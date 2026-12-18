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

package de.splatgames.aether.nodes.analysis.graph;

import de.splatgames.aether.nodes.analysis.Declared;
import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.NameSuggestions;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.analysis.internal.SymbolContracts;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Represents a frozen labelled scope graph with path-policy name resolution.
 *
 * <h2>Usage</h2>
 * A builder assigns dense scope identifiers, accepts declarations and edges, and freezes the complete graph before any
 * public resolution begins. Path well-formedness and per-step shadowing come from a reusable {@link ResolutionPolicy}.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisScopeGraph :
 * enum Label {
 *     PARENT,
 *     NAMED_IMPORT,
 *     STAR_IMPORT
 * }
 * final ResolutionPolicy<Label> lexical = ResolutionPolicy.of(Label.class,
 *         PathPattern.label(Label.PARENT).star()
 *                 .then(PathPattern.anyOf(Label.NAMED_IMPORT, Label.STAR_IMPORT).optional()),
 *         LabelOrder.builder(Label.class)
 *                 .declarationsWith()
 *                 .tier(Label.NAMED_IMPORT)
 *                 .tier(Label.STAR_IMPORT)
 *                 .tier(Label.PARENT)
 *                 .build());
 * final ScopeGraph.Builder<Item, Label> builder = ScopeGraph.builder(Label.class);
 * final ScopeId root = builder.newScope("root");
 * final ScopeId util = builder.newScope("util");
 * final ScopeId main = builder.newScope("main");
 * builder.declare(root, new Item(Name.of("print"), Ns.VALUE, null));
 * builder.declare(util, new Item(Name.of("max"), Ns.VALUE, null));
 * builder.edge(main, Label.PARENT, root);
 * builder.edge(main, Label.STAR_IMPORT, util);
 * final ScopeGraph<Item, Label> graph = builder.build().graph();
 * final Resolution<Item> found = graph.resolve(main, Name.of("max"), Ns.VALUE, lexical);
 * final List<Candidate<Item, Label>> printed =
 *         graph.candidates(main, Name.of("print"), Ns.VALUE, SyntaxContext.ROOT, lexical);
 * return (found instanceof Resolution.Found<Item>(final Item symbol) ? symbol.name().text() : "missing")
 *         + " " + printed.getFirst().path().getFirst().label();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Resolution</h2>
 * Resolution traverses tiers, labels, targets and declarations in deterministic order. Shadowing is applied at each
 * product-graph step. Inaccessible declarations neither win nor shadow. Distinct accepted declaration calls remain
 * distinct candidates even when they contain the same symbol object. Missing suggestions are lazy and retain the graph,
 * lookup arguments and visibility policy until first observation.
 *
 * <p>Every machine run counts one start step and one step for each followed edge whose automaton transition is live.
 * Exceeding {@link #maxResolutionSteps()} throws {@link BudgetExceededException}. Cancellation is checked at entry and
 * every 4,096 machine steps. A caller that does not need cancellation may use the short overloads.
 *
 * <h2>Performance</h2>
 * On an acyclic reachable product graph, lookup without path visibility costs
 * {@code O((V' + E') * |Q|)} machine steps because results independent of an active ancestor are shared within the
 * call. Some cyclic product graphs can require exponentially many exact cycle-cut paths and are bounded by the
 * configured step limit; only frames that encounter no cycle cut share results. A {@link PathVisibility} disables
 * result sharing because it observes each complete path. Completion
 * performs one reachability pass and one lookup per distinct reachable declaration key.
 *
 * <h2>Thread safety</h2>
 * Scope graphs are immutable and thread-safe when their symbols, namespaces and hygiene policy are thread-safe. A
 * visibility policy used concurrently must also be thread-safe. Graph equality and hashing use object identity.
 *
 * @param <S> the declaration symbol type
 * @param <L> the edge-label enum
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Builder
 * @see ResolutionPolicy
 */
@Debug.Renderer(text = "toString()")
public final class ScopeGraph<S extends Symbol, L extends Enum<L>> {

    /**
     * Default maximum number of deferred-edge fixpoint passes.
     */
    public static final int DEFAULT_MAX_FIXPOINT_ITERATIONS = 8_192;

    /**
     * Hard maximum accepted deferred-edge fixpoint pass count.
     */
    public static final int MAX_FIXPOINT_ITERATIONS = 1_000_000;

    /**
     * Default maximum machine steps in one resolution or reachability run.
     */
    public static final long DEFAULT_MAX_RESOLUTION_STEPS = 10_000_000L;

    /**
     * Maximum element count retaining headroom for JDK collection arithmetic.
     */
    private static final int MAX_ELEMENTS = Integer.MAX_VALUE - 8;

    /**
     * Declaring edge-label enum class.
     */
    @NotNull
    private final Class<L> labels;

    /**
     * Graph-wide syntax-context normalization policy.
     */
    @NotNull
    private final Hygiene hygiene;

    /**
     * Per-machine-run resolution step limit.
     */
    private final long maxResolutionSteps;

    /**
     * Scope debug names in id order.
     */
    @NotNull
    private final String[] debugNames;

    /**
     * Frozen edges, declarations and cached identifiers.
     */
    @NotNull
    private final GraphStore<S, L> store;

    /**
     * Captures a complete frozen graph produced by the builder.
     *
     * @param labels the edge-label enum
     * @param hygiene the normalization policy
     * @param maxResolutionSteps the positive step limit
     * @param debugNames scope names in id order
     * @param store the frozen graph store
     */
    ScopeGraph(@NotNull final Class<L> labels,
            @NotNull final Hygiene hygiene,
            final long maxResolutionSteps,
            @NotNull final String[] debugNames,
            @NotNull final GraphStore<S, L> store) {
        this.labels = labels;
        this.hygiene = hygiene;
        this.maxResolutionSteps = maxResolutionSteps;
        this.debugNames = debugNames.clone();
        this.store = store;
    }

    /**
     * Starts a single-use builder without hygiene.
     *
     * @param <S> the declaration symbol type
     * @param <L> the edge-label enum
     * @param labels the declaring enum class
     * @return a new builder using {@link Hygiene#NONE}
     * @throws NullPointerException if {@code labels} is {@code null}
     * @throws IllegalArgumentException if {@code labels} is not an enum or has more than 64 constants
     */
    @NotNull
    @Contract("_ -> new")
    public static <S extends Symbol, L extends Enum<L>> Builder<S, L> builder(@NotNull final Class<L> labels) {
        return builder(labels, Hygiene.NONE);
    }

    /**
     * Starts a single-use builder with a graph-wide hygiene policy.
     *
     * @param <S> the declaration symbol type
     * @param <L> the edge-label enum
     * @param labels the declaring enum class
     * @param hygiene the syntax-context normalization policy
     * @return a new builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code labels} is not an enum or has more than 64 constants
     */
    @NotNull
    @Contract("_, _ -> new")
    public static <S extends Symbol, L extends Enum<L>> Builder<S, L> builder(@NotNull final Class<L> labels,
            @NotNull final Hygiene hygiene) {
        Objects.requireNonNull(labels, "labels");
        Objects.requireNonNull(hygiene, "hygiene");
        if (!labels.isEnum()) {
            throw new IllegalArgumentException("label class is not an enum: " + labels.getName());
        }
        final Class<?> raw = labels;
        final Object[] constants = raw.getEnumConstants();
        final int count = Objects.requireNonNull(constants, "constants").length;
        if (count > ResolutionPolicy.MAX_LABELS) {
            throw new IllegalArgumentException(
                    "at most " + ResolutionPolicy.MAX_LABELS + " labels, " + labels.getName() + " has " + count);
        }
        return new Builder<>(labels, hygiene, constants);
    }

    /**
     * Returns the declaring edge-label enum class.
     *
     * @return the exact class supplied to the builder
     */
    @NotNull
    @Contract(pure = true)
    public Class<L> labels() {
        return this.labels;
    }

    /**
     * Returns the graph-wide syntax-context normalization policy.
     *
     * @return the exact policy supplied to the builder
     */
    @NotNull
    @Contract(pure = true)
    public Hygiene hygiene() {
        return this.hygiene;
    }

    /**
     * Returns the maximum number of steps in one resolution-machine run.
     *
     * @return the positive configured limit
     */
    @Contract(pure = true)
    public @Range(from = 1, to = Long.MAX_VALUE) long maxResolutionSteps() {
        return this.maxResolutionSteps;
    }

    /**
     * Returns the number of scopes.
     *
     * @return the number created by the builder
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int scopeCount() {
        return this.store.scopeCount();
    }

    /**
     * Returns the number of static and resolved deferred edges.
     *
     * @return the frozen edge count, including duplicates
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int edgeCount() {
        return this.store.edgeCount();
    }

    /**
     * Returns the number of accepted declarations.
     *
     * @return the frozen declaration count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int declarationCount() {
        return this.store.declarations().size();
    }

    /**
     * Returns a scope's optional debug name.
     *
     * @param scope the scope identifier
     * @return the exact name supplied at creation, or {@code null}
     * @throws NullPointerException if {@code scope} is {@code null}
     * @throws IllegalArgumentException if the identifier is outside the graph
     */
    @Nullable
    @Contract(pure = true)
    public String debugName(@NotNull final ScopeId scope) {
        Objects.requireNonNull(scope, "scope");
        final int index = this.requireScope(scope);
        return this.debugNames[index];
    }

    /**
     * Returns targets of one labelled edge group in insertion order.
     *
     * @param from the source scope
     * @param label the edge label
     * @return an unmodifiable cached-id list; duplicate edges are retained
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the scope is unknown or the label belongs to another enum
     */
    @NotNull
    @Unmodifiable
    public List<ScopeId> targets(@NotNull final ScopeId from, @NotNull final L label) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(label, "label");
        final int scope = this.requireScope(from);
        this.requireLabel(label);
        return this.store.targets(scope, label.ordinal());
    }

    /**
     * Returns accepted declarations of one scope in ordinal order.
     *
     * @param scope the scope identifier
     * @return a fresh unmodifiable declaration list
     * @throws NullPointerException if {@code scope} is {@code null}
     * @throws IllegalArgumentException if the scope is unknown
     */
    @NotNull
    @Unmodifiable
    public List<S> declarations(@NotNull final ScopeId scope) {
        Objects.requireNonNull(scope, "scope");
        return this.store.declarations().declarations(this.requireScope(scope));
    }

    /**
     * Resolves a root-context name without visibility filtering or cancellation.
     *
     * @param from the lookup's start scope
     * @param name the exact name to find
     * @param namespace the namespace to search
     * @param policy the path and shadowing policy
     * @return the frozen resolution result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the scope is unknown or the policy uses another label enum
     * @throws IllegalStateException if hygiene maps the root context away from the root
     * @throws BudgetExceededException if the resolution-step limit is exceeded
     */
    @NotNull
    public Resolution<S> resolve(@NotNull final ScopeId from,
            @NotNull final Name name,
            @NotNull final Namespace namespace,
            @NotNull final ResolutionPolicy<L> policy) {
        return this.resolve(from, name, namespace, SyntaxContext.ROOT, policy, null, Cancellation.NONE);
    }

    /**
     * Resolves a name with optional path visibility and cooperative cancellation.
     *
     * @param from the lookup's start scope
     * @param name the exact name to find
     * @param namespace the namespace to search
     * @param syntaxContext the reference context; ignored when hygiene is disabled
     * @param policy the path and shadowing policy
     * @param visibility the path-sensitive visibility policy, or {@code null}
     * @param cancellation the cancellation token
     * @return the frozen resolution result
     * @throws NullPointerException if a non-nullable argument is {@code null}
     * @throws IllegalArgumentException if the scope is unknown or the policy uses another label enum
     * @throws IllegalStateException if hygiene maps the root away or visibility returns an empty denial
     * @throws BudgetExceededException if one machine run exceeds the resolution-step limit
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested at entry or a polling
     *         boundary
     */
    @NotNull
    public Resolution<S> resolve(@NotNull final ScopeId from,
            @NotNull final Name name,
            @NotNull final Namespace namespace,
            final int syntaxContext,
            @NotNull final ResolutionPolicy<L> policy,
            @Nullable final PathVisibility<? super S, L> visibility,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(cancellation, "cancellation");
        final int scope = this.requireScope(from);
        this.requirePolicy(policy);
        final int context = SymbolContracts.normalizeContext(this.hygiene, syntaxContext, namespace);
        final ResolutionMachine.SearchResult<S, L> result = ResolutionMachine.search(
                this.store, scope, name, namespace, context, policy, visibility,
                cancellation, this.maxResolutionSteps, false);
        return this.toResolution(scope, name, namespace, context, policy, visibility, result);
    }

    /**
     * Returns selected declarations and their first paths without visibility filtering or cancellation.
     *
     * @param from the lookup's start scope
     * @param name the exact name to find
     * @param namespace the namespace to search
     * @param syntaxContext the reference context; ignored when hygiene is disabled
     * @param policy the path and shadowing policy
     * @return an unmodifiable ordered candidate list, empty for a miss
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the scope is unknown or the policy uses another label enum
     * @throws IllegalStateException if hygiene maps the root context away from the root
     * @throws BudgetExceededException if the resolution-step limit is exceeded
     */
    @NotNull
    @Unmodifiable
    public List<Candidate<S, L>> candidates(@NotNull final ScopeId from,
            @NotNull final Name name,
            @NotNull final Namespace namespace,
            final int syntaxContext,
            @NotNull final ResolutionPolicy<L> policy) {
        return this.candidates(from, name, namespace, syntaxContext, policy, null, Cancellation.NONE);
    }

    /**
     * Returns selected declarations and their first paths with optional visibility and cancellation.
     *
     * @param from the lookup's start scope
     * @param name the exact name to find
     * @param namespace the namespace to search
     * @param syntaxContext the reference context; ignored when hygiene is disabled
     * @param policy the path and shadowing policy
     * @param visibility the path-sensitive visibility policy, or {@code null}
     * @param cancellation the cancellation token
     * @return an unmodifiable ordered candidate list, empty for missing or inaccessible lookup
     * @throws NullPointerException if a non-nullable argument is {@code null}
     * @throws IllegalArgumentException if the scope is unknown or the policy uses another label enum
     * @throws IllegalStateException if hygiene maps the root away or visibility returns an empty denial
     * @throws BudgetExceededException if the resolution-step limit is exceeded
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested at entry or a polling
     *         boundary
     */
    @NotNull
    @Unmodifiable
    public List<Candidate<S, L>> candidates(@NotNull final ScopeId from,
            @NotNull final Name name,
            @NotNull final Namespace namespace,
            final int syntaxContext,
            @NotNull final ResolutionPolicy<L> policy,
            @Nullable final PathVisibility<? super S, L> visibility,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(cancellation, "cancellation");
        final int scope = this.requireScope(from);
        this.requirePolicy(policy);
        final int context = SymbolContracts.normalizeContext(this.hygiene, syntaxContext, namespace);
        final ResolutionMachine.SearchResult<S, L> result = ResolutionMachine.search(
                this.store, scope, name, namespace, context, policy, visibility,
                cancellation, this.maxResolutionSteps, true);
        final List<Candidate<S, L>> candidates = new ArrayList<>(result.hits().size());
        for (final ResolutionMachine.Hit<L> hit : result.hits()) {
            candidates.add(new Candidate<>(
                    this.store.declarations().symbol(hit.declaration()), hit.materializePath()));
        }
        return List.copyOf(candidates);
    }

    /**
     * Lists visible declarations across all syntax contexts without cancellation.
     *
     * @param from the lookup's start scope
     * @param namespace the namespace to list
     * @param policy the path and shadowing policy
     * @return an unmodifiable deterministic completion list
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the scope is unknown or the policy uses another label enum
     * @throws BudgetExceededException if any machine run exceeds the resolution-step limit
     */
    @NotNull
    @Unmodifiable
    public List<S> visible(@NotNull final ScopeId from,
            @NotNull final Namespace namespace,
            @NotNull final ResolutionPolicy<L> policy) {
        return this.visible(from, namespace, policy, Cancellation.NONE);
    }

    /**
     * Lists visible declarations across all syntax contexts with cancellation.
     *
     * @param from the lookup's start scope
     * @param namespace the namespace to list
     * @param policy the path and shadowing policy
     * @param cancellation the cancellation token
     * @return an unmodifiable deterministic completion list
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the scope is unknown or the policy uses another label enum
     * @throws BudgetExceededException if any machine run exceeds the resolution-step limit
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested at entry or a polling
     *         boundary
     */
    @NotNull
    @Unmodifiable
    public List<S> visible(@NotNull final ScopeId from,
            @NotNull final Namespace namespace,
            @NotNull final ResolutionPolicy<L> policy,
            @NotNull final Cancellation cancellation) {
        return this.visibleInternal(from, namespace, null, policy, null, cancellation);
    }

    /**
     * Lists visible declarations in one normalized syntax context with cancellation.
     *
     * @param from the lookup's start scope
     * @param namespace the namespace to list
     * @param syntaxContext the reference context; ignored when hygiene is disabled
     * @param policy the path and shadowing policy
     * @param cancellation the cancellation token
     * @return an unmodifiable deterministic completion list
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the scope is unknown or the policy uses another label enum
     * @throws IllegalStateException if hygiene maps the root context away from the root
     * @throws BudgetExceededException if any machine run exceeds the resolution-step limit
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested at entry or a polling
     *         boundary
     */
    @NotNull
    @Unmodifiable
    public List<S> visible(@NotNull final ScopeId from,
            @NotNull final Namespace namespace,
            final int syntaxContext,
            @NotNull final ResolutionPolicy<L> policy,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(cancellation, "cancellation");
        this.requireScope(from);
        this.requirePolicy(policy);
        final int context = SymbolContracts.normalizeContext(this.hygiene, syntaxContext, namespace);
        return this.visibleInternal(from, namespace, context, policy, null, cancellation);
    }

    /**
     * Writes a deterministic Graphviz DOT representation.
     *
     * <p>The operation is linear in stored scopes, declarations and edges. It is not cancellable because it walks a
     * model already held by the caller. An I/O failure propagates and may leave partial output in the appendable.
     *
     * @param out the destination appendable
     * @throws NullPointerException if {@code out} is {@code null}
     * @throws IOException if the destination rejects output
     */
    @Blocking
    public void writeDot(@NotNull final Appendable out) throws IOException {
        Objects.requireNonNull(out, "out");
        GraphDot.write(this, out);
    }

    /**
     * Returns a bounded graph summary without rendering symbols or edges.
     *
     * @return label class and graph counts
     */
    @NotNull
    @Override
    public String toString() {
        return "ScopeGraph[labels=" + this.labels.getSimpleName()
                + ", scopes=" + this.scopeCount()
                + ", edges=" + this.edgeCount()
                + ", declarations=" + this.declarationCount() + ']';
    }

    /**
     * Returns the frozen store to package-local views and renderers.
     *
     * @return the internal immutable store
     */
    @NotNull
    GraphStore<S, L> store() {
        return this.store;
    }

    /**
     * Converts machine winners to a public resolution and installs lazy best-effort suggestions on a miss.
     *
     * @param scope the validated start scope
     * @param name the lookup name
     * @param namespace the lookup namespace
     * @param context the normalized context
     * @param policy the validated policy
     * @param visibility the optional visibility policy
     * @param result the machine result
     * @return the public resolution value
     */
    @NotNull
    private Resolution<S> toResolution(final int scope,
            @NotNull final Name name,
            @NotNull final Namespace namespace,
            final int context,
            @NotNull final ResolutionPolicy<L> policy,
            @Nullable final PathVisibility<? super S, L> visibility,
            @NotNull final ResolutionMachine.SearchResult<S, L> result) {
        if (result.hits().isEmpty()) {
            final ResolutionMachine.Denied<S> denied = result.denied();
            if (denied != null) {
                return new Resolution.Inaccessible<>(denied.symbol(), denied.reason());
            }
            return Resolution.NotFound.lazy(name,
                    () -> this.suggestions(scope, name, namespace, context, policy, visibility));
        }
        return toWinnerResolution(this.store, namespace, result.hits());
    }

    /**
     * Computes accessible visible winners for lazy typo ranking.
     *
     * @param scope the validated start scope
     * @param target the unresolved name
     * @param namespace the lookup namespace
     * @param context the normalized context
     * @param policy the policy
     * @param visibility the optional visibility callback
     * @return best-effort ranked suggestions, empty when the step budget is exceeded
     */
    @NotNull
    List<S> suggestions(final int scope,
            @NotNull final Name target,
            @NotNull final Namespace namespace,
            final int context,
            @NotNull final ResolutionPolicy<L> policy,
            @Nullable final PathVisibility<? super S, L> visibility) {
        try {
            final List<S> visible = this.visibleInternal(
                    this.store.scopeId(scope), namespace, context, policy, visibility, Cancellation.NONE);
            return NameSuggestions.rank(target, visible);
        } catch (final BudgetExceededException ignored) {
            return List.of();
        }
    }

    /**
     * Performs completion listing with an optional context filter and optional visibility.
     *
     * @param from the start scope
     * @param namespace the namespace
     * @param requiredContext the normalized context, or {@code null}
     * @param policy the policy
     * @param visibility the optional visibility policy used only by suggestions
     * @param cancellation the cancellation token
     * @return immutable selected declarations in deterministic order
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if {@code from} is unknown or {@code policy} uses another label enum
     * @throws IllegalStateException if the visibility callback returns an empty denial
     * @throws BudgetExceededException if a machine run exceeds the resolution-step limit
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    private List<S> visibleInternal(@NotNull final ScopeId from,
            @NotNull final Namespace namespace,
            @Nullable final Integer requiredContext,
            @NotNull final ResolutionPolicy<L> policy,
            @Nullable final PathVisibility<? super S, L> visibility,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(cancellation, "cancellation");
        final int scope = this.requireScope(from);
        this.requirePolicy(policy);
        final List<ResolutionMachine.Key> keys = ResolutionMachine.reachableKeys(
                this.store, scope, namespace, requiredContext, policy, cancellation, this.maxResolutionSteps);
        final List<S> result = new ArrayList<>();
        for (final ResolutionMachine.Key key : keys) {
            cancellation.checkCancelled();
            final ResolutionMachine.SearchResult<S, L> winners = ResolutionMachine.search(
                    this.store, scope, key.name(), namespace, key.context(), policy, visibility,
                    cancellation, this.maxResolutionSteps, false);
            for (final ResolutionMachine.Hit<L> hit : winners.hits()) {
                result.add(this.store.declarations().symbol(hit.declaration()));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Converts a non-empty hit list to the result kind selected by count and namespace overload policy.
     *
     * @param <S> the symbol type
     * @param <L> the label enum
     * @param store the graph store
     * @param namespace the lookup namespace
     * @param hits non-empty ordered hits
     * @return found, overloaded or ambiguous resolution
     */
    @NotNull
    static <S extends Symbol, L extends Enum<L>> Resolution<S> toWinnerResolution(@NotNull final GraphStore<S, L> store,
            @NotNull final Namespace namespace,
            @NotNull final List<ResolutionMachine.Hit<L>> hits) {
        final List<S> symbols = new ArrayList<>(hits.size());
        for (final ResolutionMachine.Hit<L> hit : hits) {
            symbols.add(store.declarations().symbol(hit.declaration()));
        }
        if (symbols.size() == 1) {
            return new Resolution.Found<>(symbols.getFirst());
        }
        return namespace.allowsOverloads()
                ? new Resolution.Overloaded<>(symbols)
                : new Resolution.Ambiguous<>(symbols);
    }

    /**
     * Validates a scope identifier and returns its index.
     *
     * @param scope the non-null scope id
     * @return the validated index
     * @throws IllegalArgumentException if the index is outside the graph
     */
    private int requireScope(@NotNull final ScopeId scope) {
        final int index = scope.index();
        if (index >= this.scopeCount()) {
            throw new IllegalArgumentException(
                    "unknown scope " + index + "; the graph has " + this.scopeCount() + " scopes");
        }
        return index;
    }

    /**
     * Validates that a policy uses the graph's exact label class.
     *
     * @param policy the non-null policy
     * @throws IllegalArgumentException if the policy belongs to another label enum
     */
    private void requirePolicy(@NotNull final ResolutionPolicy<L> policy) {
        if (policy.labels() != this.labels) {
            throw new IllegalArgumentException(
                    "policy uses " + policy.labels().getName() + ", expected " + this.labels.getName());
        }
    }

    /**
     * Validates that a label belongs to the graph's exact enum class.
     *
     * @param label the non-null label
     * @throws IllegalArgumentException if the label belongs to another enum
     */
    private void requireLabel(@NotNull final L label) {
        if (label.getDeclaringClass() != this.labels) {
            throw new IllegalArgumentException(
                    "label " + label.name() + " belongs to " + label.getDeclaringClass().getName()
                            + ", expected " + this.labels.getName());
        }
    }

    /**
     * Builds a graph once, including bounded deferred-edge fixpoint evaluation.
     *
     * <p>The lifecycle is open, building, then built. A successful or throwing build consumes the builder. A bad
     * fixpoint-limit argument is rejected before the lifecycle transition. During a build every builder method except
     * {@link #scopeCount()} fails, which prevents deferred callbacks from mutating their snapshot's source.
     *
     * <h2>Deferred edges</h2>
     * <!-- @formatter:off -->
     * {@snippet lang=java id=analysisDeferredEdges :
     * enum Label {
     *     PARENT,
     *     NAMED_IMPORT,
     *     STAR_IMPORT
     * }
     * final ResolutionPolicy<Label> lexical = ResolutionPolicy.of(Label.class,
     *         PathPattern.label(Label.PARENT).star()
     *                 .then(PathPattern.anyOf(Label.NAMED_IMPORT, Label.STAR_IMPORT).optional()),
     *         LabelOrder.builder(Label.class)
     *                 .declarationsWith()
     *                 .tier(Label.NAMED_IMPORT)
     *                 .tier(Label.STAR_IMPORT)
     *                 .tier(Label.PARENT)
     *                 .build());
     * final ScopeGraph.Builder<Item, Label> builder = ScopeGraph.builder(Label.class);
     * final ScopeId root = builder.newScope("root");
     * final ScopeId util = builder.newScope("util");
     * final ScopeId main = builder.newScope("main");
     * builder.declare(root, new Item(Name.of("util"), Ns.MODULE, util));
     * builder.declare(util, new Item(Name.of("max"), Ns.VALUE, null));
     * builder.edge(util, Label.PARENT, root);
     * builder.edge(main, Label.PARENT, root);
     * final DeferredEdgeId importUtil = builder.deferredEdge(main, Label.STAR_IMPORT, view ->
     *         view.resolve(main, Name.of("util"), Ns.MODULE, SyntaxContext.ROOT, lexical)
     *                 instanceof Resolution.Found<Item>(final Item target) ? target.body() : null);
     * final DeferredEdgeId importMissing = builder.deferredEdge(main, Label.STAR_IMPORT, view ->
     *         view.resolve(main, Name.of("missing"), Ns.MODULE, SyntaxContext.ROOT, lexical)
     *                 instanceof Resolution.Found<Item>(final Item target) ? target.body() : null);
     * final BuildResult<Item, Label> result = builder.build();
     * final Resolution<Item> found = result.graph().resolve(main, Name.of("max"), Ns.VALUE, lexical);
     * return result.iterations() + " " + result.unresolved().equals(List.of(importMissing)) + " "
     *         + result.target(importUtil) + " "
     *         + (found instanceof Resolution.Found<Item> ? "found" : "missing");
     * }
     * <!-- @formatter:on -->
     *
     * @param <S> the declaration symbol type
     * @param <L> the edge-label enum
     * @author Erik Pförtner
     * @since 0.1.0
     * @see DeferredTarget
     * @see BuildResult
     */
    public static final class Builder<S extends Symbol, L extends Enum<L>> {

        /**
         * Open lifecycle state.
         */
        private static final int OPEN = 0;

        /**
         * Build-callback lifecycle state.
         */
        private static final int BUILDING = 1;

        /**
         * Consumed lifecycle state.
         */
        private static final int BUILT = 2;

        /**
         * Declaring label enum.
         */
        @NotNull
        private final Class<L> labels;

        /**
         * Enum constants in ordinal order.
         */
        @NotNull
        private final Object[] constants;

        /**
         * Graph-wide hygiene policy.
         */
        @NotNull
        private final Hygiene hygiene;

        /**
         * Scope debug names in creation order.
         */
        @NotNull
        private final List<String> debugNames;

        /**
         * Incremental duplicate table and declaration accumulator.
         */
        @NotNull
        private final DeclarationIndex.Builder<S> declarations;

        /**
         * Static edges in call order.
         */
        @NotNull
        private final List<GraphStore.Edge> edges;

        /**
         * Deferred edges in registration order.
         */
        @NotNull
        private final List<DeferredEdge<S, L>> deferred;

        /**
         * Per-machine-run resolution step limit.
         */
        private long maxResolutionSteps;

        /**
         * Current lifecycle state.
         */
        private int state;

        /**
         * Creates an open builder after the factory validates enum metadata.
         *
         * @param labels the declaring enum class
         * @param hygiene the graph-wide normalization policy
         * @param constants enum constants in ordinal order
         */
        private Builder(@NotNull final Class<L> labels,
                @NotNull final Hygiene hygiene,
                @NotNull final Object[] constants) {
            this.labels = labels;
            this.constants = constants;
            this.hygiene = hygiene;
            this.debugNames = new ArrayList<>();
            this.declarations = new DeclarationIndex.Builder<>();
            this.edges = new ArrayList<>();
            this.deferred = new ArrayList<>();
            this.maxResolutionSteps = DEFAULT_MAX_RESOLUTION_STEPS;
            this.state = OPEN;
        }

        /**
         * Creates one scope and returns its dense id.
         *
         * @param debugName an optional diagnostic name retained exactly
         * @return the new creation-order scope id
         * @throws IllegalStateException if the builder is building, consumed or has reached its element limit
         */
        @NotNull
        @CheckReturnValue
        public ScopeId newScope(@Nullable final String debugName) {
            this.requireOpen();
            grownCapacity(this.debugNames.size(), this.debugNames.size() + 1, "scopes");
            final ScopeId id = new ScopeId(this.debugNames.size());
            this.debugNames.add(debugName);
            this.declarations.addScope();
            return id;
        }

        /**
         * Adds one static edge; self loops and duplicates are retained.
         *
         * @param from the source scope
         * @param label the edge label
         * @param to the target scope
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if a scope is unknown or the label belongs to another enum
         * @throws IllegalStateException if the builder is building, consumed or has reached its element limit
         */
        public void edge(@NotNull final ScopeId from, @NotNull final L label, @NotNull final ScopeId to) {
            this.requireOpen();
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(to, "to");
            final int fromIndex = this.requireScope(from);
            this.requireLabel(label);
            final int toIndex = this.requireScope(to);
            this.requireEdgeCapacity();
            this.edges.add(new GraphStore.Edge(fromIndex, label.ordinal(), toIndex));
        }

        /**
         * Declares a symbol in one scope.
         *
         * <p>Name and namespace are read once. A namespace without overloads rejects a prior declaration with the same
         * name, equal namespace and normalized context in that scope without consuming an ordinal.
         *
         * @param scope the declaring scope
         * @param symbol the symbol to declare
         * @return an accepted declaration or the first exact duplicate
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the scope is unknown
         * @throws IllegalStateException if the builder is unavailable, an accessor returns {@code null}, hygiene moves
         *         the root context, or the declaration limit is reached
         */
        @NotNull
        public Declared<S> declare(@NotNull final ScopeId scope, @NotNull final S symbol) {
            this.requireOpen();
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(symbol, "symbol");
            final int scopeIndex = this.requireScope(scope);
            final Name name = SymbolContracts.requireName(symbol);
            final Namespace namespace = SymbolContracts.requireNamespace(symbol);
            final int context = SymbolContracts.normalizedSymbolContext(this.hygiene, symbol, namespace);
            if (this.declarations.accepts(scopeIndex, name, namespace, context)) {
                grownCapacity(this.declarations.size(), this.declarations.size() + 1, "declarations");
            }
            return this.declarations.declare(scopeIndex, symbol, name, namespace, context);
        }

        /**
         * Registers an edge whose target is resolved during the build fixpoint.
         *
         * @param from the source scope
         * @param label the edge label
         * @param target the pass-local target resolver
         * @return the registration-order deferred-edge id
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the scope is unknown or the label belongs to another enum
         * @throws IllegalStateException if the builder is unavailable or an edge limit is reached
         */
        @NotNull
        @CheckReturnValue
        public DeferredEdgeId deferredEdge(@NotNull final ScopeId from,
                @NotNull final L label,
                @NotNull final DeferredTarget<S, L> target) {
            this.requireOpen();
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(target, "target");
            final int fromIndex = this.requireScope(from);
            this.requireLabel(label);
            this.requireEdgeCapacity();
            grownCapacity(this.deferred.size(), this.deferred.size() + 1, "deferred edges");
            final DeferredEdgeId id = new DeferredEdgeId(this.deferred.size());
            this.deferred.add(new DeferredEdge<>(fromIndex, label.ordinal(), target));
            return id;
        }

        /**
         * Sets the positive machine-step limit used by build views and the final graph.
         *
         * @param steps the maximum steps in one machine run
         * @return this builder
         * @throws IllegalArgumentException if {@code steps} is not positive
         * @throws IllegalStateException if the builder is building or consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<S, L> maxResolutionSteps(
                @Range(from = 1, to = Long.MAX_VALUE) final long steps) {
            this.requireOpen();
            if (steps < 1L) {
                throw new IllegalArgumentException("maxResolutionSteps must be positive: " + steps);
            }
            this.maxResolutionSteps = steps;
            return this;
        }

        /**
         * Returns the number of scopes created so far in every lifecycle state.
         *
         * @return the current scope count
         */
        @Contract(pure = true)
        public @Range(from = 0, to = Integer.MAX_VALUE) int scopeCount() {
            return this.debugNames.size();
        }

        /**
         * Builds with the default fixpoint limit and no cancellation.
         *
         * @return the frozen graph and deferred-edge outcome
         * @throws IllegalStateException if the builder is building, consumed or a target returns an unknown scope
         * @throws BudgetExceededException if a deferred target's view lookup exceeds the resolution-step limit
         * @throws de.splatgames.aether.nodes.control.CancelledException never for the default token, but a callback may
         *         throw one
         */
        @NotNull
        @CheckReturnValue
        public BuildResult<S, L> build() {
            return this.build(DEFAULT_MAX_FIXPOINT_ITERATIONS, Cancellation.NONE);
        }

        /**
         * Builds a frozen graph through bounded Jacobi-style deferred-edge passes.
         *
         * <p>Each pass observes a snapshot from its start. Edges resolved in that pass are appended together in id
         * order. Resolved targets are re-evaluated against the final graph to identify order dependence. Any escaping
         * callback, cancellation, budget or contract exception consumes the builder.
         *
         * @param maxFixpointIterations the maximum passes from one through one million
         * @param cancellation the cancellation token used by passes, CSR rebuilding and view lookups
         * @return the frozen graph and deferred-edge outcome
         * @throws NullPointerException if {@code cancellation} is {@code null}
         * @throws IllegalArgumentException if the pass limit is outside {@code 1..1000000}
         * @throws IllegalStateException if the builder is unavailable or a target returns an unknown scope
         * @throws BudgetExceededException if a view lookup exceeds the resolution-step limit
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
         */
        @NotNull
        @CheckReturnValue
        public BuildResult<S, L> build(
                @Range(from = 1, to = MAX_FIXPOINT_ITERATIONS) final int maxFixpointIterations,
                @NotNull final Cancellation cancellation) {
            Objects.requireNonNull(cancellation, "cancellation");
            if (maxFixpointIterations < 1 || maxFixpointIterations > MAX_FIXPOINT_ITERATIONS) {
                throw new IllegalArgumentException(
                        "maxFixpointIterations must be in 1..1000000: " + maxFixpointIterations);
            }
            this.requireOpen();
            this.state = BUILDING;
            try {
                return this.buildGraph(maxFixpointIterations, cancellation);
            } finally {
                this.state = BUILT;
            }
        }

        /**
         * Runs the fixpoint after lifecycle transition and argument validation.
         *
         * @param maxFixpointIterations the validated pass limit
         * @param cancellation the non-null build token
         * @return the completed build result
         */
        @NotNull
        private BuildResult<S, L> buildGraph(final int maxFixpointIterations,
                @NotNull final Cancellation cancellation) {
            cancellation.checkCancelled();
            final int scopeCount = this.debugNames.size();
            final ScopeId[] scopeIds = new ScopeId[scopeCount];
            for (int scope = 0; scope < scopeCount; scope++) {
                scopeIds[scope] = new ScopeId(scope);
            }
            final DeclarationIndex<S> frozenDeclarations = this.declarations.freeze(scopeCount);
            final List<GraphStore.Edge> resolvedEdges = new ArrayList<>(this.edges);
            final ScopeId[] targets = new ScopeId[this.deferred.size()];
            List<Integer> pending = new ArrayList<>(this.deferred.size());
            for (int edge = 0; edge < this.deferred.size(); edge++) {
                pending.add(edge);
            }

            int iterations = 0;
            boolean limitReached = false;
            while (!pending.isEmpty()) {
                if (iterations == maxFixpointIterations) {
                    limitReached = true;
                    break;
                }
                iterations++;
                cancellation.checkCancelled();
                final GraphStore<S, L> snapshot = GraphStore.create(
                        scopeIds, this.constants, resolvedEdges, frozenDeclarations, cancellation);
                final BuildView<S, L> view = new BuildView<>(
                        snapshot, this.labels, this.hygiene, this.maxResolutionSteps, cancellation);
                final List<Integer> resolvedIds = new ArrayList<>();
                final List<Integer> resolvedTargets = new ArrayList<>();
                try {
                    for (final int edge : pending) {
                        cancellation.checkCancelled();
                        final ScopeId target = this.deferred.get(edge).target.resolve(view);
                        if (target != null) {
                            final int targetIndex = this.requireDeferredTarget(edge, target);
                            resolvedIds.add(edge);
                            resolvedTargets.add(targetIndex);
                        }
                    }
                } finally {
                    view.invalidate();
                }
                if (resolvedIds.isEmpty()) {
                    break;
                }
                for (int index = 0; index < resolvedIds.size(); index++) {
                    final int edge = resolvedIds.get(index);
                    final int target = resolvedTargets.get(index);
                    final DeferredEdge<S, L> definition = this.deferred.get(edge);
                    resolvedEdges.add(new GraphStore.Edge(definition.from, definition.label, target));
                    targets[edge] = scopeIds[target];
                }
                final List<Integer> nextPending = new ArrayList<>(pending.size() - resolvedIds.size());
                int resolvedIndex = 0;
                for (final int edge : pending) {
                    if (resolvedIndex < resolvedIds.size() && edge == resolvedIds.get(resolvedIndex)) {
                        resolvedIndex++;
                    } else {
                        nextPending.add(edge);
                    }
                }
                pending = nextPending;
            }

            final GraphStore<S, L> finalStore = GraphStore.create(
                    scopeIds, this.constants, resolvedEdges, frozenDeclarations, cancellation);
            final ScopeGraph<S, L> graph = new ScopeGraph<>(
                    this.labels,
                    this.hygiene,
                    this.maxResolutionSteps,
                    this.debugNames.toArray(String[]::new),
                    finalStore);
            final List<DeferredEdgeId> unstable = new ArrayList<>();
            final BuildView<S, L> finalView = new BuildView<>(
                    finalStore, this.labels, this.hygiene, this.maxResolutionSteps, cancellation);
            try {
                for (int edge = 0; edge < this.deferred.size(); edge++) {
                    if (targets[edge] == null) {
                        continue;
                    }
                    cancellation.checkCancelled();
                    final ScopeId target = this.deferred.get(edge).target.resolve(finalView);
                    if (target != null) {
                        this.requireDeferredTarget(edge, target);
                    }
                    if (!Objects.equals(target, targets[edge])) {
                        unstable.add(new DeferredEdgeId(edge));
                    }
                }
            } finally {
                finalView.invalidate();
            }
            final List<DeferredEdgeId> unresolved = new ArrayList<>(pending.size());
            for (final int edge : pending) {
                unresolved.add(new DeferredEdgeId(edge));
            }
            return new BuildResult<>(
                    graph, targets, unresolved, unstable, iterations, limitReached);
        }

        /**
         * Validates a target returned by a deferred callback.
         *
         * @param edge the deferred-edge index
         * @param target the returned scope id
         * @return the validated target index
         * @throws IllegalStateException if the target is outside the graph
         */
        private int requireDeferredTarget(final int edge, @NotNull final ScopeId target) {
            final int index = target.index();
            if (index >= this.debugNames.size()) {
                throw new IllegalStateException(
                        "deferred edge " + edge + " resolved to unknown scope " + index
                                + "; the graph has " + this.debugNames.size() + " scopes");
            }
            return index;
        }

        /**
         * Validates a scope id against scopes already created by the builder.
         *
         * @param scope the non-null scope id
         * @return the validated index
         * @throws IllegalArgumentException if the scope is unknown
         */
        private int requireScope(@NotNull final ScopeId scope) {
            final int index = scope.index();
            if (index >= this.debugNames.size()) {
                throw new IllegalArgumentException(
                        "unknown scope " + index + "; the graph has " + this.debugNames.size() + " scopes");
            }
            return index;
        }

        /**
         * Validates one edge label against the builder's enum class.
         *
         * @param label the non-null edge label
         * @throws IllegalArgumentException if it belongs to another enum
         */
        private void requireLabel(@NotNull final L label) {
            if (label.getDeclaringClass() != this.labels) {
                throw new IllegalArgumentException(
                        "label " + label.name() + " belongs to " + label.getDeclaringClass().getName()
                                + ", expected " + this.labels.getName());
            }
        }

        /**
         * Enforces the shared static-plus-deferred edge count limit.
         *
         * @throws IllegalStateException if adding one edge would exceed the limit
         */
        private void requireEdgeCapacity() {
            final long required = (long) this.edges.size() + this.deferred.size() + 1L;
            if (required > MAX_ELEMENTS) {
                throw new IllegalStateException("too many edges: " + required);
            }
        }

        /**
         * Rejects mutating or terminal calls outside the open state.
         *
         * @throws IllegalStateException if a build is running or the builder was consumed
         */
        private void requireOpen() {
            if (this.state == BUILDING) {
                throw new IllegalStateException("scope graph builder is running build()");
            }
            if (this.state == BUILT) {
                throw new IllegalStateException("scope graph builder was already built");
            }
        }

        /**
         * Computes a safe grown capacity while retaining JDK array headroom.
         *
         * @param current the current capacity
         * @param required the required element count
         * @param what the element kind used in failure text
         * @return a capacity at least {@code required} and at most {@code Integer.MAX_VALUE - 8}
         * @throws NullPointerException if {@code what} is {@code null}
         * @throws IllegalArgumentException if either count is negative
         * @throws IllegalStateException if {@code required} exceeds the supported element count
         */
        static int grownCapacity(final int current, final int required, @NotNull final String what) {
            Objects.requireNonNull(what, "what");
            if (current < 0) {
                throw new IllegalArgumentException("current must not be negative: " + current);
            }
            if (required < 0) {
                throw new IllegalArgumentException("required must not be negative: " + required);
            }
            if (required > MAX_ELEMENTS) {
                throw new IllegalStateException("too many " + what + ": " + required);
            }
            if (current >= required) {
                return current;
            }
            final long doubled = Math.max(8L, Math.max((long) required, (long) current * 2L));
            return (int) Math.min(doubled, MAX_ELEMENTS);
        }
    }

    /**
     * Stores one deferred-edge registration.
     *
     * @param <S> the symbol type
     * @param <L> the label enum
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DeferredEdge<S extends Symbol, L extends Enum<L>> {

        /**
         * Source scope index.
         */
        private final int from;

        /**
         * Label ordinal.
         */
        private final int label;

        /**
         * User target callback.
         */
        @NotNull
        private final DeferredTarget<S, L> target;

        /**
         * Captures one validated registration.
         *
         * @param from the source scope
         * @param label the label ordinal
         * @param target the user callback
         */
        private DeferredEdge(final int from,
                final int label,
                @NotNull final DeferredTarget<S, L> target) {
            this.from = from;
            this.label = label;
            this.target = target;
        }
    }
}
