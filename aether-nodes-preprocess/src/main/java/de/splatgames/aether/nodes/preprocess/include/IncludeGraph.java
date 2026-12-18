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
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.preprocess.IncludeEdge;
import de.splatgames.aether.nodes.preprocess.IncludeEdgeKind;
import de.splatgames.aether.nodes.preprocess.internal.PreprocessReporting;
import de.splatgames.aether.nodes.preprocess.internal.PreprocessReporting.IncludeLink;
import de.splatgames.aether.nodes.preprocess.internal.RunSupport;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.resource.SourceReports;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Resolves a structural include graph by canonical resource identity.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=includeGraph :
 * final Map<String, String> files = Map.of(
 *         "/main.conf", "include common.conf\ninclude local.conf\n",
 *         "/common.conf", "",
 *         "/local.conf", "include common.conf\n");
 * final ResourceResolver resolver = ResourceResolvers.inMemory(files);
 * final IncludeLoader<Integer> loader = (unit, diagnostics, cancellation) -> {
 *     final String text = unit.text().asString();
 *     final List<IncludeRequest> requests = new ArrayList<>();
 *     int lineStart = 0;
 *     while (lineStart < text.length()) {
 *         cancellation.checkCancelled();
 *         int lineEnd = text.indexOf('\n', lineStart);
 *         if (lineEnd < 0) {
 *             lineEnd = text.length();
 *         }
 *         if (text.startsWith("include ", lineStart)) {
 *             final int requestStart = lineStart + 8;
 *             requests.add(new IncludeRequest(
 *                     unit.span(requestStart, lineEnd),
 *                     text.substring(requestStart, lineEnd)));
 *         }
 *         lineStart = lineEnd + 1;
 *     }
 *     return new IncludeParse<>(requests.size(), requests);
 * };
 * final SourceUnit root = SourceMap.create().addRoot(
 *         SourceText.of("main.conf", files.get("/main.conf")),
 *         ResourceId.parse("mem:/main.conf"));
 * final IncludeGraph<Integer> graph = IncludeGraph
 *         .builder(resolver, loader)
 *         .resolve(root, Diagnostics.create());
 * return graph.nodes().stream().map(IncludeNode::resource).toList()
 *         + " " + graph.edges().stream().map(IncludeEdge::kind).toList();
 * }
 * <!-- @formatter:on -->
 *
 * <p>A caller supplies a resource resolver and a loader that extracts a value and ordered include requests from each
 * unit.
 * Resolution parses the root first, performs an iterative depth-first traversal in request order, caches completed
 * canonical resources, and returns nodes in post-order with the root last.
 *
 * <h2>Contract</h2>
 * Cycles are diagnosed and remain available as graph failures:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=includeCycle :
 * final Map<String, String> files = Map.of(
 *         "/a.conf", "include b.conf\n",
 *         "/b.conf", "include a.conf\n");
 * final ResourceResolver resolver = ResourceResolvers.inMemory(files);
 * final IncludeLoader<Integer> loader = (unit, diagnostics, cancellation) -> {
 *     final String text = unit.text().asString();
 *     final List<IncludeRequest> requests = new ArrayList<>();
 *     int lineStart = 0;
 *     while (lineStart < text.length()) {
 *         cancellation.checkCancelled();
 *         int lineEnd = text.indexOf('\n', lineStart);
 *         if (lineEnd < 0) {
 *             lineEnd = text.length();
 *         }
 *         if (text.startsWith("include ", lineStart)) {
 *             final int requestStart = lineStart + 8;
 *             requests.add(new IncludeRequest(
 *                     unit.span(requestStart, lineEnd),
 *                     text.substring(requestStart, lineEnd)));
 *         }
 *         lineStart = lineEnd + 1;
 *     }
 *     return new IncludeParse<>(requests.size(), requests);
 * };
 * final SourceUnit root = SourceMap.create().addRoot(
 *         SourceText.of("a.conf", files.get("/a.conf")),
 *         ResourceId.parse("mem:/a.conf"));
 * final Diagnostics diagnostics = Diagnostics.create();
 * final IncludeGraph<Integer> graph = IncludeGraph
 *         .builder(resolver, loader)
 *         .resolve(root, diagnostics);
 * final IncludeNode<Integer> b = Objects.requireNonNull(
 *         graph.node(ResourceId.parse("mem:/b.conf")));
 * final IncludeRequest cycle = new IncludeRequest(b.unit().span(8, 14), "a.conf");
 * final Diagnostic diagnostic = diagnostics.finish().get(0);
 * return diagnostic.message().toPlainString()
 *         + " | " + diagnostic.notes().get(0).message().toPlainString()
 *         + " | " + graph.failure(cycle);
 * }
 * <!-- @formatter:on -->
 *
 * <p>Each plain resolver is wrapped in a fresh {@link ResourceSnapshot} for every call; an already-snapshotted
 * resolver is reused. Relative requests resolve against the including unit's resource, never a working directory. A
 * canonical id on the active stack reports {@code AN0402}; a completed id produces a cached edge. Cache lookup precedes
 * the graph depth check because reuse enters no frame. Exactly {@link #DEFAULT_MAX_DEPTH} nested includes are accepted
 * by default.
 *
 * <p>Missing, denied, invalid, cyclic, over-deep, unloadable, and source-limit failures become diagnostics plus failed
 * edges and do not abort resolution. The source map enforces its own lineage include limit independently; that limit
 * can report {@code AN0013} before the graph limit. The graph charges exactly one external-budget step per processed
 * include request and converts only exhaustion thrown by that charge to {@code AN0600}-{@code AN0603}. Cancellation
 * and every exception from a resolver or loader propagate unchanged.
 *
 * <p>A loader is called at most once per canonical resource in one resolution. A resourced root must carry the
 * canonical identity that the configured resolver uses for that resource; resolution trusts that supplied identity and
 * does not resolve or reload the root. Null loader output and invalid request spans are broken callback contracts and
 * throw {@link IllegalStateException}. A root removed from its map or belonging to a foreign map position is rejected
 * with {@link IllegalArgumentException}; a finished collector is rejected before the loader runs.
 *
 * <h2>Ordering and performance</h2>
 * Edges, diagnostics, and new source-unit ids follow depth-first request order. Nodes are post-order. Resolution costs
 * {@code O(requests + resources)} plus {@code O(depth)} for each cycle or depth diagnostic, and uses an explicit frame
 * stack rather than Java recursion.
 *
 * <h2>Thread safety</h2>
 * Results are immutable and thread-safe when their {@code U} values are. A builder and an active resolution are
 * confined to the calling thread. Sharing a resolver independently follows that resolver's own contract.
 *
 * @param <U> the caller-defined parsed value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IncludeLoader
 */
public final class IncludeGraph<U> {

    /**
     * The default maximum number of entered include frames below the root.
     */
    public static final int DEFAULT_MAX_DEPTH = 200;

    /**
     * The largest structural include depth accepted by a builder.
     */
    public static final int MAX_DEPTH = 4_096;

    /**
     * Stores the root node, which is also the last post-order node.
     */
    @NotNull
    private final IncludeNode<U> root;

    /**
     * Stores all graph nodes in deterministic post-order.
     */
    @NotNull
    private final List<IncludeNode<U>> nodes;

    /**
     * Indexes completed nodes by canonical resource identity.
     */
    @NotNull
    private final Map<ResourceId, IncludeNode<U>> nodesByResource;

    /**
     * Stores include outcomes in deterministic processing order.
     */
    @NotNull
    private final List<IncludeEdge> edges;

    /**
     * Maps each first-observed request value to the canonical target it entered or reused.
     */
    @NotNull
    private final Map<IncludeRequest, ResourceId> targetResources;

    /**
     * Maps each first-observed failed request value to its failure classification.
     */
    @NotNull
    private final Map<IncludeRequest, IncludeFailure> failures;

    /**
     * Stores the graph conversion proof or an accepted loader error observed during this call.
     */
    @Nullable
    private final ErrorReported errorProof;

    /**
     * Records whether the graph's own budget charge exhausted the external budget.
     */
    private final boolean budgetExhausted;

    /**
     * Creates one immutable graph from completed resolution state.
     *
     * @param root the root node
     * @param nodes nodes in post-order
     * @param nodesByResource completed nodes by canonical identity
     * @param edges edges in processing order
     * @param targetResources first successful targets by request value
     * @param failures first failures by request value
     * @param errorProof the optional effective-error proof
     * @param budgetExhausted whether the graph's own charge exhausted its budget
     */
    private IncludeGraph(@NotNull final IncludeNode<U> root,
            @NotNull final List<IncludeNode<U>> nodes,
            @NotNull final Map<ResourceId, IncludeNode<U>> nodesByResource,
            @NotNull final List<IncludeEdge> edges,
            @NotNull final Map<IncludeRequest, ResourceId> targetResources,
            @NotNull final Map<IncludeRequest, IncludeFailure> failures,
            @Nullable final ErrorReported errorProof,
            final boolean budgetExhausted) {
        this.root = root;
        this.nodes = nodes;
        this.nodesByResource = nodesByResource;
        this.edges = edges;
        this.targetResources = targetResources;
        this.failures = failures;
        this.errorProof = errorProof;
        this.budgetExhausted = budgetExhausted;
    }

    /**
     * Creates a reusable structural graph builder.
     *
     * @param <U> the caller-defined parsed value type
     * @param resolver the resolver snapshotted for each resolution call
     * @param loader the callback that parses units and discovers requests
     * @return a new builder using depth 200, no external budget, and no cancellation
     * @throws NullPointerException if {@code resolver} or {@code loader} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static <U> Builder<U> builder(@NotNull final ResourceResolver resolver,
            @NotNull final IncludeLoader<U> loader) {
        return new Builder<>(
                Objects.requireNonNull(resolver, "resolver"),
                Objects.requireNonNull(loader, "loader"));
    }

    /**
     * Returns the root node.
     *
     * @return the root, also present as the final element of {@link #nodes()}
     */
    @NotNull
    public IncludeNode<U> root() {
        return this.root;
    }

    /**
     * Returns nodes in deterministic post-order.
     *
     * @return an immutable list with every child before its parent and the root last
     */
    @NotNull
    public @Unmodifiable List<IncludeNode<U>> nodes() {
        return this.nodes;
    }

    /**
     * Finds a node by canonical resource identity.
     *
     * @param resource the canonical identity to find
     * @return the completed node, or {@code null} when the resource was never completed
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Nullable
    public IncludeNode<U> node(@NotNull final ResourceId resource) {
        return this.nodesByResource.get(Objects.requireNonNull(resource, "resource"));
    }

    /**
     * Returns include outcomes in deterministic processing order.
     *
     * @return an immutable insertion-ordered list
     */
    @NotNull
    public @Unmodifiable List<IncludeEdge> edges() {
        return this.edges;
    }

    /**
     * Returns the entered or cached node associated with the first equal request value.
     *
     * <p>A failed request, an unprocessed request after budget exhaustion, or an unknown request returns {@code null}.
     * When equal request values occur more than once, the first processed outcome wins.
     *
     * @param request the request value to query
     * @return its completed target node, or {@code null}
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @Nullable
    public IncludeNode<U> target(@NotNull final IncludeRequest request) {
        Objects.requireNonNull(request, "request");
        final ResourceId resource = this.targetResources.get(request);
        return resource == null ? null : this.nodesByResource.get(resource);
    }

    /**
     * Returns the failure associated with the first equal request value.
     *
     * <p>A successful, unprocessed, or unknown request returns {@code null}. When equal request values occur more than
     * once, the first processed outcome wins.
     *
     * @param request the request value to query
     * @return its failure classification, or {@code null}
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @Nullable
    public IncludeFailure failure(@NotNull final IncludeRequest request) {
        return this.failures.get(Objects.requireNonNull(request, "request"));
    }

    /**
     * Returns proof that this call reported an effective error.
     *
     * <p>Graph-owned conversions retain their returned proof, including when root deduplication drops the matching
     * diagnostic. A loader reports directly to the supplied collector, so its errors are observable only when the
     * collector's accepted error count increases during this call; a root-deduplicated loader error therefore returns
     * {@code null}.
     *
     * @return the first graph conversion proof, a proof for an accepted loader error, or {@code null}
     */
    @Nullable
    public ErrorReported errorProof() {
        return this.errorProof;
    }

    /**
     * Reports whether the graph's own per-request charge exhausted the external budget.
     *
     * @return {@code true} only when a graph-owned charge was converted to a diagnostic
     */
    public boolean budgetExhausted() {
        return this.budgetExhausted;
    }

    /**
     * Returns a bounded graph summary without printing parsed values or all nodes.
     *
     * @return the root resource, node and edge counts, and budget state
     */
    @NotNull
    @Override
    public String toString() {
        return "IncludeGraph[root=" + this.root.resource().canonical()
                + ", nodes=" + this.nodes.size()
                + ", edges=" + this.edges.size()
                + ", budgetExhausted=" + this.budgetExhausted + ']';
    }

    /**
     * Configures independent structural include resolutions.
     *
     * <p>The builder is mutable, reusable, and confined to one thread. Every call to {@link #resolve(SourceUnit,
     * Diagnostics)} creates independent traversal state and a fresh snapshot for a plain resolver.
     *
     * @param <U> the caller-defined parsed value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder<U> {

        /**
         * Stores the resolver to snapshot for each call.
         */
        @NotNull
        private final ResourceResolver resolver;

        /**
         * Stores the caller callback used to parse each entered unit.
         */
        @NotNull
        private final IncludeLoader<U> loader;

        /**
         * Stores the maximum entered depth below the root.
         */
        private int maxDepth = DEFAULT_MAX_DEPTH;

        /**
         * Stores the optional externally managed budget.
         */
        @Nullable
        private Budget budget;

        /**
         * Stores the caller cancellation signal.
         */
        @NotNull
        private Cancellation cancellation = Cancellation.NONE;

        /**
         * Creates a builder with structural defaults.
         *
         * @param resolver the resolver configured by the caller
         * @param loader the caller's parsing callback
         */
        private Builder(@NotNull final ResourceResolver resolver, @NotNull final IncludeLoader<U> loader) {
            this.resolver = resolver;
            this.loader = loader;
        }

        /**
         * Sets the structural include depth below the root.
         *
         * @param maximum the inclusive limit from one through {@link #MAX_DEPTH}
         * @return this builder
         * @throws IllegalArgumentException if {@code maximum} is outside the documented range
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder<U> maxDepth(@Range(from = 1, to = MAX_DEPTH) final int maximum) {
            if (maximum < 1 || maximum > MAX_DEPTH) {
                throw new IllegalArgumentException(
                        "maxDepth must be between 1 and " + MAX_DEPTH + ", got " + maximum);
            }
            this.maxDepth = maximum;
            return this;
        }

        /**
         * Sets the optional external budget charged once per processed include request.
         *
         * @param value the budget, or {@code null} to disable charging
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder<U> budget(@Nullable final Budget value) {
            this.budget = value;
            return this;
        }

        /**
         * Sets the caller cancellation signal.
         *
         * @param value the signal checked before work and before each loader call
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder<U> cancellation(@NotNull final Cancellation value) {
            this.cancellation = Objects.requireNonNull(value, "cancellation");
            return this;
        }

        /**
         * Resolves one structural graph against the root's source map.
         *
         * @param root the live root unit, whose resource is canonical for the configured resolver when present
         * @param diagnostics the open collector receiving graph and loader diagnostics
         * @return an immutable partial or complete graph
         * @throws NullPointerException if {@code root} or {@code diagnostics} is {@code null}
         * @throws IllegalArgumentException if {@code root} is no longer the live unit at its id
         * @throws IllegalStateException if {@code diagnostics} is finished or the loader violates its contract
         */
        @NotNull
        @Blocking
        public IncludeGraph<U> resolve(@NotNull final SourceUnit root,
                @NotNull final Diagnostics diagnostics) {
            Objects.requireNonNull(root, "root");
            Objects.requireNonNull(diagnostics, "diagnostics");
            if (root.map().findUnit(root.id()) != root) {
                throw new IllegalArgumentException("root is not a live unit in its source map: " + root);
            }
            if (diagnostics.isFinished()) {
                throw new IllegalStateException("diagnostics is already finished");
            }
            return new Resolution<>(
                    RunSupport.snapshotFor(this.resolver),
                    this.loader,
                    this.maxDepth,
                    this.budget,
                    RunSupport.cancellationFor(this.cancellation, this.budget),
                    root,
                    diagnostics).run();
        }
    }

    /**
     * Owns mutable state for one iterative resolution so a reusable builder stays unchanged.
     *
     * @param <U> the caller-defined parsed value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Resolution<U> {

        /**
         * Stores the one-content-per-resource snapshot for the call.
         */
        @NotNull
        private final ResourceSnapshot snapshot;

        /**
         * Stores the caller callback.
         */
        @NotNull
        private final IncludeLoader<U> loader;

        /**
         * Stores the inclusive graph depth limit.
         */
        private final int maxDepth;

        /**
         * Stores the optional budget charged only at the graph-owned step site.
         */
        @Nullable
        private final Budget budget;

        /**
         * Stores the effective caller and budget cancellation signal.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Stores the live root unit.
         */
        @NotNull
        private final SourceUnit rootUnit;

        /**
         * Stores the root source map used to validate loader spans and add units.
         */
        @NotNull
        private final SourceMap sources;

        /**
         * Stores the open run collector.
         */
        @NotNull
        private final Diagnostics diagnostics;

        /**
         * Stores the error count observed before this call.
         */
        private final int errorsBefore;

        /**
         * Stores explicit DFS frames from root to current resource.
         */
        @NotNull
        private final List<Frame<U>> stack = new ArrayList<>();

        /**
         * Maps active canonical ids to their frame indices.
         */
        @NotNull
        private final Map<ResourceId, Integer> active = new HashMap<>();

        /**
         * Stores completed nodes by canonical id for cache hits.
         */
        @NotNull
        private final Map<ResourceId, IncludeNode<U>> done = new HashMap<>();

        /**
         * Stores completed nodes in post-order.
         */
        @NotNull
        private final List<IncludeNode<U>> nodes = new ArrayList<>();

        /**
         * Stores edges in request processing order.
         */
        @NotNull
        private final List<IncludeEdge> edges = new ArrayList<>();

        /**
         * Tracks request values whose first processed outcome has been recorded.
         */
        @NotNull
        private final Set<IncludeRequest> observedRequests = new HashSet<>();

        /**
         * Stores the first successful canonical target for each equal request value.
         */
        @NotNull
        private final Map<IncludeRequest, ResourceId> targetResources = new HashMap<>();

        /**
         * Stores the first failure for each equal request value.
         */
        @NotNull
        private final Map<IncludeRequest, IncludeFailure> failures = new HashMap<>();

        /**
         * Stores the first proof returned directly by a graph conversion.
         */
        @Nullable
        private ErrorReported firstProof;

        /**
         * Records whether the graph-owned step charge exhausted the external budget.
         */
        private boolean budgetExhausted;

        /**
         * Stores the root's supplied canonical or synthesized virtual cache key.
         */
        @Nullable
        private ResourceId rootKey;

        /**
         * Creates empty per-call traversal state.
         *
         * @param snapshot the resolver snapshot for this call
         * @param loader the caller callback
         * @param maxDepth the inclusive graph depth limit
         * @param budget the optional external budget
         * @param cancellation the effective cancellation signal
         * @param rootUnit the live root
         * @param diagnostics the open run collector
         */
        private Resolution(@NotNull final ResourceSnapshot snapshot,
                @NotNull final IncludeLoader<U> loader,
                final int maxDepth,
                @Nullable final Budget budget,
                @NotNull final Cancellation cancellation,
                @NotNull final SourceUnit rootUnit,
                @NotNull final Diagnostics diagnostics) {
            this.snapshot = snapshot;
            this.loader = loader;
            this.maxDepth = maxDepth;
            this.budget = budget;
            this.cancellation = cancellation;
            this.rootUnit = rootUnit;
            this.sources = rootUnit.map();
            this.diagnostics = diagnostics;
            this.errorsBefore = diagnostics.errorCount();
        }

        /**
         * Executes iterative depth-first resolution and builds the immutable result.
         *
         * @return the complete or budget-truncated graph
         * @throws IllegalStateException if internal traversal state fails to complete the root
         */
        @NotNull
        private IncludeGraph<U> run() {
            this.cancellation.checkCancelled();
            this.rootKey = this.rootUnit.resource() == null
                    ? ResourceId.virtual(this.rootUnit.name()) : this.rootUnit.resource();
            final IncludeParse<U> rootParse = this.checked(
                    this.loader.parse(this.rootUnit, this.diagnostics, this.cancellation), this.rootUnit);
            this.push(new Frame<>(this.rootKey, this.rootUnit.resource(), this.rootUnit, rootParse, 0, null));

            while (!this.stack.isEmpty() && !this.budgetExhausted) {
                final Frame<U> frame = this.stack.getLast();
                if (frame.isComplete()) {
                    this.finishTop();
                    continue;
                }
                final IncludeRequest request = frame.nextRequest();
                this.process(frame, request);
            }
            while (!this.stack.isEmpty()) {
                this.finishTop();
            }

            final ErrorReported proof = this.firstProof != null
                    ? this.firstProof
                    : this.diagnostics.errorCount() > this.errorsBefore ? this.diagnostics.findErrorProof() : null;
            final IncludeNode<U> rootNode = this.done.get(this.rootKey);
            if (rootNode == null) {
                throw new IllegalStateException("structural include resolution did not complete its root");
            }
            return new IncludeGraph<>(
                    rootNode,
                    List.copyOf(this.nodes),
                    Map.copyOf(this.done),
                    List.copyOf(this.edges),
                    Map.copyOf(this.targetResources),
                    Map.copyOf(this.failures),
                    proof,
                    this.budgetExhausted);
        }

        /**
         * Processes one request from the current frame.
         *
         * @param frame the including frame
         * @param request the next request in loader order
         */
        private void process(@NotNull final Frame<U> frame, @NotNull final IncludeRequest request) {
            this.cancellation.checkCancelled();
            if (this.budget != null) {
                try {
                    this.budget.step();
                } catch (final BudgetExceededException failure) {
                    this.recordProof(PreprocessReporting.budgetExhausted(
                            this.diagnostics, failure, request.directive()));
                    this.budgetExhausted = true;
                    return;
                }
            }

            final ResourceLookup lookup = this.snapshot.resolve(request.request(), frame.base());
            switch (lookup) {
                case ResourceLookup.Found found -> this.processFound(frame, request, found.resource());
                case ResourceLookup.NotFound notFound -> this.failLookup(
                        request, notFound, IncludeFailure.NOT_FOUND);
                case ResourceLookup.Denied denied -> this.failLookup(
                        request, denied, IncludeFailure.DENIED);
                case ResourceLookup.Invalid invalid -> this.failLookup(
                        request, invalid, IncludeFailure.INVALID_REQUEST);
            }
        }

        /**
         * Applies cycle, cache, depth, loading, source insertion, and parsing in contract order.
         *
         * @param parent the including frame
         * @param request the processed request
         * @param resource the canonical lookup result
         */
        private void processFound(@NotNull final Frame<U> parent,
                @NotNull final IncludeRequest request,
                @NotNull final ResourceId resource) {
            final Integer activeIndex = this.active.get(resource);
            if (activeIndex != null) {
                this.recordProof(PreprocessReporting.cycle(
                        this.diagnostics,
                        request.directive(),
                        resource,
                        this.cycleChain(activeIndex)));
                this.fail(request, resource, IncludeFailure.CYCLE);
                return;
            }

            final IncludeNode<U> cached = this.done.get(resource);
            if (cached != null) {
                this.edges.add(new IncludeEdge(
                        request.directive(), request.request(), resource, cached.unit().id(), IncludeEdgeKind.CACHED));
                this.succeed(request, resource);
                return;
            }

            if (parent.depth() + 1 > this.maxDepth) {
                this.recordProof(PreprocessReporting.depthExceeded(
                        this.diagnostics,
                        request.directive(),
                        this.maxDepth,
                        this.depthChain()));
                this.fail(request, resource, IncludeFailure.DEPTH_EXCEEDED);
                return;
            }

            final LoadResult load = this.snapshot.load(resource, this.cancellation);
            switch (load) {
                case LoadResult.Failed failed -> {
                    this.recordProof(SourceReports.loadFailed(
                            this.diagnostics, failed.problem(), request.directive()));
                    this.fail(request, resource, IncludeFailure.LOAD_FAILED);
                }
                case LoadResult.Loaded loaded -> this.enter(parent, request, resource, loaded);
            }
        }

        /**
         * Creates the included unit and pushes its parsed frame after successful loading.
         *
         * @param parent the including frame
         * @param request the processed request
         * @param resource the canonical target identity
         * @param loaded the loaded resource text
         */
        private void enter(@NotNull final Frame<U> parent,
                @NotNull final IncludeRequest request,
                @NotNull final ResourceId resource,
                @NotNull final LoadResult.Loaded loaded) {
            this.recordProof(SourceReports.loaded(this.diagnostics, loaded, request.directive()));
            final SourceUnit unit;
            try {
                unit = this.sources.addIncluded(request.directive(), loaded.text(), resource);
            } catch (final SourceLimitException failure) {
                this.recordProof(SourceReports.limitExceeded(this.diagnostics, failure));
                this.fail(request, resource, IncludeFailure.SOURCE_LIMIT);
                return;
            }

            this.edges.add(new IncludeEdge(
                    request.directive(), request.request(), resource, unit.id(), IncludeEdgeKind.ENTERED));
            this.succeed(request, resource);
            this.cancellation.checkCancelled();
            final IncludeParse<U> parse = this.checked(
                    this.loader.parse(unit, this.diagnostics, this.cancellation), unit);
            this.push(new Frame<>(
                    resource,
                    resource,
                    unit,
                    parse,
                    parent.depth() + 1,
                    request.directive()));
        }

        /**
         * Converts a failed lookup and records its failed edge and first outcome.
         *
         * @param request the processed request
         * @param lookup the failed lookup value
         * @param failure the matching classification
         */
        private void failLookup(@NotNull final IncludeRequest request,
                @NotNull final ResourceLookup lookup,
                @NotNull final IncludeFailure failure) {
            this.recordProof(PreprocessReporting.lookupFailed(
                    this.diagnostics, lookup, request.request(), request.directive()));
            this.fail(request, null, failure);
        }

        /**
         * Records one failed edge and the first outcome for equal request values.
         *
         * @param request the processed request
         * @param target the canonical target when lookup succeeded
         * @param failure the failure classification
         */
        private void fail(@NotNull final IncludeRequest request,
                @Nullable final ResourceId target,
                @NotNull final IncludeFailure failure) {
            this.edges.add(new IncludeEdge(
                    request.directive(), request.request(), target, null, IncludeEdgeKind.FAILED));
            if (this.observedRequests.add(request)) {
                this.failures.put(request, failure);
            }
        }

        /**
         * Records the first successful target for equal request values.
         *
         * @param request the processed request
         * @param target the canonical target
         */
        private void succeed(@NotNull final IncludeRequest request, @NotNull final ResourceId target) {
            if (this.observedRequests.add(request)) {
                this.targetResources.put(request, target);
            }
        }

        /**
         * Pushes one active frame and indexes its canonical key.
         *
         * @param frame the frame to activate
         */
        private void push(@NotNull final Frame<U> frame) {
            this.active.put(frame.key(), this.stack.size());
            this.stack.add(frame);
        }

        /**
         * Completes the innermost frame into a post-order node.
         */
        private void finishTop() {
            final Frame<U> frame = this.stack.removeLast();
            final IncludeNode<U> node = new IncludeNode<>(frame.key(), frame.unit(), frame.parse().value());
            this.nodes.add(node);
            this.done.put(frame.key(), node);
            this.active.remove(frame.key());
        }

        /**
         * Creates cycle links from the repeated frame through the current top.
         *
         * @param firstIndex the repeated resource's active frame index
         * @return links in outermost-first order
         */
        @NotNull
        private List<IncludeLink> cycleChain(final int firstIndex) {
            final List<IncludeLink> links = new ArrayList<>();
            for (int index = firstIndex; index < this.stack.size(); index++) {
                final Frame<U> frame = this.stack.get(index);
                if (frame.enteredBy() != null) {
                    links.add(new IncludeLink(frame.enteredBy(), frame.key()));
                }
            }
            return List.copyOf(links);
        }

        /**
         * Creates all entered links below the root through the current frame.
         *
         * @return links in outermost-first order
         * @throws IllegalStateException if a non-root frame has no entering directive
         */
        @NotNull
        private List<IncludeLink> depthChain() {
            final List<IncludeLink> links = new ArrayList<>();
            for (int index = 1; index < this.stack.size(); index++) {
                final Frame<U> frame = this.stack.get(index);
                final Span enteredBy = frame.enteredBy();
                if (enteredBy == null) {
                    throw new IllegalStateException("non-root include frame has no entering directive");
                }
                links.add(new IncludeLink(enteredBy, frame.key()));
            }
            return List.copyOf(links);
        }

        /**
         * Validates one loader result against the resolving source map.
         *
         * @param parse the possibly broken callback result
         * @param unit the unit passed to the callback
         * @return the validated non-null result
         * @throws IllegalStateException if the result is null or any directive span is not live and in bounds
         */
        @NotNull
        private IncludeParse<U> checked(@Nullable final IncludeParse<U> parse, @NotNull final SourceUnit unit) {
            if (parse == null) {
                throw new IllegalStateException("include loader returned null for " + unit);
            }
            final String resource = unit.resource() == null
                    ? ResourceId.virtual(unit.name()).canonical() : unit.resource().canonical();
            for (final IncludeRequest request : parse.requests()) {
                final Span directive = request.directive();
                final SourceUnit directiveUnit = this.sources.findUnit(directive.unit());
                if (directiveUnit == null || directive.end() > directiveUnit.length()) {
                    throw new IllegalStateException(
                            "include loader returned invalid directive for " + resource
                                    + " request " + request.request() + ": " + directive);
                }
            }
            return parse;
        }

        /**
         * Retains the first non-null proof returned directly by a conversion.
         *
         * @param proof a conversion result, or {@code null} when a warning remained non-error
         */
        private void recordProof(@Nullable final ErrorReported proof) {
            if (this.firstProof == null && proof != null) {
                this.firstProof = proof;
            }
        }
    }

    /**
     * Holds one active resource and the next loader request to process.
     *
     * @param <U> the caller-defined parsed value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame<U> {

        /**
         * Stores the canonical cache and active-stack key.
         */
        @NotNull
        private final ResourceId key;

        /**
         * Stores the resolver base, null only for an unresourced root.
         */
        @Nullable
        private final ResourceId base;

        /**
         * Stores the live source unit.
         */
        @NotNull
        private final SourceUnit unit;

        /**
         * Stores the callback value and ordered requests.
         */
        @NotNull
        private final IncludeParse<U> parse;

        /**
         * Stores entered graph depth below the root.
         */
        private final int depth;

        /**
         * Stores the parent directive that entered the frame, null for the root.
         */
        @Nullable
        private final Span enteredBy;

        /**
         * Stores the index of the next request to process.
         */
        private int next;

        /**
         * Creates one active traversal frame.
         *
         * @param key the canonical active key
         * @param base the resolver base, or null for an unresourced root
         * @param unit the live source unit
         * @param parse the validated loader result
         * @param depth the entered depth below the root
         * @param enteredBy the entering directive, or null for the root
         */
        private Frame(@NotNull final ResourceId key,
                @Nullable final ResourceId base,
                @NotNull final SourceUnit unit,
                @NotNull final IncludeParse<U> parse,
                final int depth,
                @Nullable final Span enteredBy) {
            this.key = key;
            this.base = base;
            this.unit = unit;
            this.parse = parse;
            this.depth = depth;
            this.enteredBy = enteredBy;
        }

        /**
         * Returns the canonical active key.
         *
         * @return the non-null resource identity
         */
        @NotNull
        private ResourceId key() {
            return this.key;
        }

        /**
         * Returns the resolver base.
         *
         * @return the canonical resource, or null for an unresourced root
         */
        @Nullable
        private ResourceId base() {
            return this.base;
        }

        /**
         * Returns the live source unit.
         *
         * @return the frame's unit
         */
        @NotNull
        private SourceUnit unit() {
            return this.unit;
        }

        /**
         * Returns the validated loader result.
         *
         * @return the frame's value and requests
         */
        @NotNull
        private IncludeParse<U> parse() {
            return this.parse;
        }

        /**
         * Returns entered graph depth below the root.
         *
         * @return zero for root, otherwise one plus the parent depth
         */
        private int depth() {
            return this.depth;
        }

        /**
         * Returns the directive that entered the frame.
         *
         * @return the parent directive, or null for root
         */
        @Nullable
        private Span enteredBy() {
            return this.enteredBy;
        }

        /**
         * Reports whether every request has been processed or deliberately left after budget exhaustion.
         *
         * @return {@code true} when no request remains
         */
        private boolean isComplete() {
            return this.next == this.parse.requests().size();
        }

        /**
         * Advances and returns the next request.
         *
         * @return the request at the prior cursor position
         * @throws IllegalStateException if no request remains
         */
        @NotNull
        private IncludeRequest nextRequest() {
            if (this.isComplete()) {
                throw new IllegalStateException("include frame has no remaining request");
            }
            final IncludeRequest request = this.parse.requests().get(this.next);
            this.next++;
            return request;
        }
    }
}
