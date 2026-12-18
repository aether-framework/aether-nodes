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
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTimeout;

/**
 * Compares the iterative resolver with a small recursive specification over seeded random graphs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeGraphDifferentialTest {

    /**
     * Fixed seeds spanning independent generated graph streams.
     */
    private static final long[] SEEDS = {
            0x4A6F_7921L,
            0x51A7_E5EEL,
            0x6D2B_79F5L,
            0x7C15_9E37L,
            0x85EB_CA6BL
    };

    /**
     * Names offered to generated declarations and lookups.
     */
    @NotNull
    private static final List<Name> NAMES = List.of(Name.of("a"), Name.of("b"), Name.of("c"));

    /**
     * Namespaces offered to generated declarations and lookups.
     */
    @NotNull
    private static final List<GraphFixtures.Ns> NAMESPACES =
            List.of(GraphFixtures.Ns.VALUE, GraphFixtures.Ns.FUNCTION);

    @Test
    @DisplayName("five thousand seeded random graphs agree with the recursive specification")
    void agreesWithRecursiveSpecification() {
        assertTimeout(Duration.ofSeconds(System.getenv("CI") == null ? 10 : 60), () -> {
            int caseNumber = 0;
            for (final long seed : SEEDS) {
                final Random random = new Random(seed);
                for (int generated = 0; generated < 1_000; generated++) {
                    this.verifyCase(random, caseNumber++, 1, 8, 0, 15);
                }
            }
        });
    }

    @Test
    @DisplayName("dense multi-state graphs agree with the recursive specification")
    void agreesOnDenseMultiStateGraphs() {
        assertTimeout(Duration.ofSeconds(System.getenv("CI") == null ? 10 : 60), () -> {
            int caseNumber = 0;
            for (final long seed : SEEDS) {
                final Random random = new Random(seed);
                for (int generated = 0; generated < 100; generated++) {
                    this.verifyCase(random, caseNumber++, 5, 9, 12, 21);
                }
            }
        });
    }

    @Test
    @DisplayName("generated policies combine nested automata with declaration labels in one tier")
    void generatesNestedPoliciesWithDeclarationLabels() {
        final List<ResolutionPolicy<GraphFixtures.Label>> policies = new ArrayList<>();
        for (int seed = 0; seed < 32; seed++) {
            policies.add(randomPolicy(new Random(seed)));
        }

        assertAll(
                () -> assertThat(policies.stream()
                        .allMatch(policy -> policy.tierSize(policy.declarationsTier()) > 0)).isTrue(),
                () -> assertThat(policies.stream()
                        .mapToInt(ResolutionPolicy::stateCount).max().orElseThrow()).isGreaterThan(3));
    }

    /**
     * Generates and verifies one complete graph case.
     *
     * @param random the deterministic random stream
     * @param caseNumber the global case number used in assertion descriptions
     * @param minimumScopes the inclusive minimum scope count
     * @param exclusiveMaximumScopes the exclusive maximum scope count
     * @param minimumEdges the inclusive minimum edge count
     * @param exclusiveMaximumEdges the exclusive maximum edge count
     */
    private void verifyCase(@NotNull final Random random,
            final int caseNumber,
            final int minimumScopes,
            final int exclusiveMaximumScopes,
            final int minimumEdges,
            final int exclusiveMaximumEdges) {
        final ResolutionPolicy<GraphFixtures.Label> policy = randomPolicy(random);
        final int scopeCount = random.nextInt(minimumScopes, exclusiveMaximumScopes);
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final Model model = new Model(scopeCount);
        for (int scope = 0; scope < scopeCount; scope++) {
            final ScopeId id = builder.newScope("s" + scope);
            assertThat(id.index()).isEqualTo(scope);
        }
        int declarationId = 0;
        for (int scope = 0; scope < scopeCount; scope++) {
            final int declarationCount = random.nextInt(3);
            for (int index = 0; index < declarationCount; index++) {
                final GraphFixtures.Decl symbol = new GraphFixtures.Decl(
                        NAMES.get(random.nextInt(NAMES.size())),
                        NAMESPACES.get(random.nextInt(NAMESPACES.size())),
                        0,
                        null);
                final Declared<GraphFixtures.Decl> result = builder.declare(new ScopeId(scope), symbol);
                if (result instanceof Declared.Ok<GraphFixtures.Decl>) {
                    model.declarations().get(scope).add(new ModelDeclaration(declarationId++, symbol));
                }
            }
        }
        final int edgeCount = random.nextInt(minimumEdges, exclusiveMaximumEdges);
        for (int edge = 0; edge < edgeCount; edge++) {
            final int from = random.nextInt(scopeCount);
            final int target = random.nextInt(scopeCount);
            final GraphFixtures.Label label = GraphFixtures.Label.values()[
                    random.nextInt(GraphFixtures.Label.values().length)];
            builder.edge(new ScopeId(from), label, new ScopeId(target));
            model.edges().get(from).add(new ModelEdge(label, target));
        }
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();
        final boolean pathVisibility = random.nextBoolean();
        final PathVisibility<GraphFixtures.Decl, GraphFixtures.Label> visibility = pathVisibility
                ? ScopeGraphDifferentialTest::denial
                : null;

        for (int from = 0; from < scopeCount; from++) {
            final ScopeId start = new ScopeId(from);
            for (final Namespace namespace : NAMESPACES) {
                for (final Name name : NAMES) {
                    final SearchResult expected = search(
                            model, from, ResolutionPolicy.START_STATE, name, namespace,
                            policy, visibility, new HashSet<>(), List.of());
                    final Resolution<GraphFixtures.Decl> actual = graph.resolve(
                            start, name, namespace, 0, policy, visibility, Cancellation.NONE);
                    assertResolution(actual, expected, namespace, name, caseNumber, from);
                    final List<Candidate<GraphFixtures.Decl, GraphFixtures.Label>> actualCandidates =
                            graph.candidates(start, name, namespace, 0, policy, visibility, Cancellation.NONE);
                    assertThat(actualCandidates)
                            .as("candidates case %s from %s name %s", caseNumber, from, name)
                            .isEqualTo(expected.hits().stream()
                                    .map(hit -> new Candidate<>(hit.declaration().symbol(), hit.path()))
                                    .toList());
                    for (final Candidate<GraphFixtures.Decl, GraphFixtures.Label> candidate : actualCandidates) {
                        assertThat(policy.accepts(candidate.path().stream().map(ResolutionStep::label).toList()))
                                .as("accepted candidate path in case %s", caseNumber)
                                .isTrue();
                        assertPathExists(model, candidate.path(), caseNumber);
                    }
                }
                assertThat(graph.visible(start, namespace, policy))
                        .as("visible case %s from %s namespace %s", caseNumber, from, namespace)
                        .isEqualTo(visible(model, from, namespace, policy));
            }
        }
    }

    /**
     * Resolves one frozen graph through the recursive specification for fuzz-test reuse.
     *
     * @param graph the frozen graph
     * @param from the start scope
     * @param name the exact name
     * @param namespace the namespace
     * @param policy the resolution policy
     * @return the eager reference resolution
     */
    @NotNull
    static Resolution<GraphFixtures.Decl> referenceResolution(
            @NotNull final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph,
            @NotNull final ScopeId from,
            @NotNull final Name name,
            @NotNull final Namespace namespace,
            @NotNull final ResolutionPolicy<GraphFixtures.Label> policy) {
        final Model model = modelOf(graph);
        final SearchResult result = search(
                model, from.index(), ResolutionPolicy.START_STATE, name, namespace,
                policy, null, new HashSet<>(), List.of());
        final List<GraphFixtures.Decl> symbols = result.hits().stream()
                .map(hit -> hit.declaration().symbol())
                .toList();
        if (symbols.isEmpty()) {
            return result.denied() == null
                    ? new Resolution.NotFound<>(name, List.of())
                    : new Resolution.Inaccessible<>(result.denied().symbol(), result.denied().reason());
        }
        if (symbols.size() == 1) {
            return new Resolution.Found<>(symbols.getFirst());
        }
        return namespace.allowsOverloads()
                ? new Resolution.Overloaded<>(symbols)
                : new Resolution.Ambiguous<>(symbols);
    }

    /**
     * Copies public graph observations into the recursive model.
     *
     * @param graph the frozen graph
     * @return the copied model with declaration-position identities
     */
    @NotNull
    private static Model modelOf(@NotNull final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph) {
        final Model model = new Model(graph.scopeCount());
        int declarationId = 0;
        for (int scope = 0; scope < graph.scopeCount(); scope++) {
            final ScopeId id = new ScopeId(scope);
            for (final GraphFixtures.Decl symbol : graph.declarations(id)) {
                model.declarations().get(scope).add(new ModelDeclaration(declarationId++, symbol));
            }
            for (final GraphFixtures.Label label : GraphFixtures.Label.values()) {
                for (final ScopeId target : graph.targets(id, label)) {
                    model.edges().get(scope).add(new ModelEdge(label, target.index()));
                }
            }
        }
        return model;
    }

    /**
     * Resolves one exact key through the recursive path-local cycle specification.
     *
     * @param model the generated graph model
     * @param scope the current scope
     * @param state the current automaton state
     * @param name the exact lookup name
     * @param namespace the lookup namespace
     * @param policy the generated policy
     * @param visibility the optional path visibility callback
     * @param active active scope-state pairs on this path
     * @param path the path from the lookup start
     * @return accessible hits and the first denial
     */
    @NotNull
    private static SearchResult search(@NotNull final Model model,
            final int scope,
            final int state,
            @NotNull final Name name,
            @NotNull final Namespace namespace,
            @NotNull final ResolutionPolicy<GraphFixtures.Label> policy,
            @Nullable final PathVisibility<GraphFixtures.Decl, GraphFixtures.Label> visibility,
            @NotNull final Set<Long> active,
            @NotNull final List<ResolutionStep<GraphFixtures.Label>> path) {
        final long pair = pair(scope, state, policy);
        if (!active.add(pair)) {
            return SearchResult.EMPTY;
        }
        try {
            Denied firstDenied = null;
            for (int tier = 0; tier < policy.tierCount(); tier++) {
                final List<ReferenceHit> tierHits = new ArrayList<>();
                Denied tierDenied = null;
                if (tier == policy.declarationsTier() && policy.accepting(state)) {
                    for (final ModelDeclaration declaration : model.declarations().get(scope)) {
                        final GraphFixtures.Decl symbol = declaration.symbol();
                        if (!symbol.name().equals(name) || !sameNamespace(symbol.namespace(), namespace)) {
                            continue;
                        }
                        final String reason = visibility == null ? null : visibility.denial(symbol, path);
                        if (reason == null) {
                            tierHits.add(new ReferenceHit(declaration, path));
                        } else if (tierDenied == null) {
                            tierDenied = new Denied(symbol, reason);
                        }
                    }
                }
                for (int labelIndex = 0; labelIndex < policy.tierSize(tier); labelIndex++) {
                    final int ordinal = policy.tierLabelOrdinal(tier, labelIndex);
                    final int nextState = policy.step(state, ordinal);
                    if (nextState == ResolutionPolicy.DEAD_STATE) {
                        continue;
                    }
                    final GraphFixtures.Label label = GraphFixtures.Label.values()[ordinal];
                    for (final ModelEdge edge : model.edges().get(scope)) {
                        if (edge.label() != label) {
                            continue;
                        }
                        final ResolutionStep<GraphFixtures.Label> step = new ResolutionStep<>(
                                new ScopeId(scope), label, new ScopeId(edge.target()));
                        final List<ResolutionStep<GraphFixtures.Label>> childPath = append(path, step);
                        final SearchResult child = search(
                                model, edge.target(), nextState, name, namespace,
                                policy, visibility, active, childPath);
                        tierHits.addAll(child.hits());
                        if (tierDenied == null) {
                            tierDenied = child.denied();
                        }
                    }
                }
                final List<ReferenceHit> distinct = distinct(tierHits);
                if (!distinct.isEmpty()) {
                    return new SearchResult(distinct, firstDenied == null ? tierDenied : firstDenied);
                }
                if (firstDenied == null) {
                    firstDenied = tierDenied;
                }
            }
            return new SearchResult(List.of(), firstDenied);
        } finally {
            active.remove(pair);
        }
    }

    /**
     * Computes completion by DFS key discovery followed by exact lookup per key.
     *
     * @param model the graph model
     * @param from the start scope
     * @param namespace the completion namespace
     * @param policy the resolution policy
     * @return reference winners in completion order
     */
    @NotNull
    private static List<GraphFixtures.Decl> visible(@NotNull final Model model,
            final int from,
            @NotNull final Namespace namespace,
            @NotNull final ResolutionPolicy<GraphFixtures.Label> policy) {
        final LinkedHashSet<Name> keys = new LinkedHashSet<>();
        discoverKeys(model, from, ResolutionPolicy.START_STATE, namespace, policy, new HashSet<>(), keys);
        final List<GraphFixtures.Decl> result = new ArrayList<>();
        for (final Name name : keys) {
            final SearchResult search = search(
                    model, from, ResolutionPolicy.START_STATE, name, namespace,
                    policy, null, new HashSet<>(), List.of());
            for (final ReferenceHit hit : search.hits()) {
                result.add(hit.declaration().symbol());
            }
        }
        return List.copyOf(result);
    }

    /**
     * Discovers completion keys in policy-tier DFS pre-order.
     *
     * @param model the graph model
     * @param scope the current scope
     * @param state the current automaton state
     * @param namespace the requested namespace
     * @param policy the policy
     * @param visited globally visited product-state pairs
     * @param keys ordered unique names
     */
    private static void discoverKeys(@NotNull final Model model,
            final int scope,
            final int state,
            @NotNull final Namespace namespace,
            @NotNull final ResolutionPolicy<GraphFixtures.Label> policy,
            @NotNull final Set<Long> visited,
            @NotNull final Set<Name> keys) {
        if (!visited.add(pair(scope, state, policy))) {
            return;
        }
        for (int tier = 0; tier < policy.tierCount(); tier++) {
            if (tier == policy.declarationsTier() && policy.accepting(state)) {
                for (final ModelDeclaration declaration : model.declarations().get(scope)) {
                    if (sameNamespace(declaration.symbol().namespace(), namespace)) {
                        keys.add(declaration.symbol().name());
                    }
                }
            }
            for (int labelIndex = 0; labelIndex < policy.tierSize(tier); labelIndex++) {
                final int ordinal = policy.tierLabelOrdinal(tier, labelIndex);
                final int nextState = policy.step(state, ordinal);
                if (nextState == ResolutionPolicy.DEAD_STATE) {
                    continue;
                }
                final GraphFixtures.Label label = GraphFixtures.Label.values()[ordinal];
                for (final ModelEdge edge : model.edges().get(scope)) {
                    if (edge.label() == label) {
                        discoverKeys(model, edge.target(), nextState, namespace, policy, visited, keys);
                    }
                }
            }
        }
    }

    /**
     * Creates a random nested path expression and random grouped tier order for differential and fuzz-test reuse.
     *
     * @param random the deterministic random stream
     * @return the compiled policy
     */
    @NotNull
    static ResolutionPolicy<GraphFixtures.Label> randomPolicy(@NotNull final Random random) {
        return ResolutionPolicy.of(
                GraphFixtures.Label.class,
                randomPattern(random, 3),
                randomOrder(random));
    }

    /**
     * Creates a bounded random path-expression tree with unary and binary composition.
     *
     * @param random the deterministic random stream
     * @param depth the remaining tree depth
     * @return the generated path expression
     */
    @NotNull
    private static PathPattern<GraphFixtures.Label> randomPattern(@NotNull final Random random,
            final int depth) {
        if (depth == 0 || random.nextInt(5) == 0) {
            return PathPattern.label(GraphFixtures.Label.values()[random.nextInt(3)]);
        }
        return switch (random.nextInt(5)) {
            case 0 -> randomPattern(random, depth - 1).star();
            case 1 -> randomPattern(random, depth - 1).plus();
            case 2 -> randomPattern(random, depth - 1).optional();
            case 3 -> randomPattern(random, depth - 1).then(randomPattern(random, depth - 1));
            default -> randomPattern(random, depth - 1).or(randomPattern(random, depth - 1));
        };
    }

    /**
     * Creates a random tier order whose declarations tier contains one or more labels.
     *
     * @param random the deterministic random stream
     * @return the generated label order
     */
    @NotNull
    private static LabelOrder<GraphFixtures.Label> randomOrder(@NotNull final Random random) {
        final List<GraphFixtures.Label> labels = new ArrayList<>(List.of(GraphFixtures.Label.values()));
        java.util.Collections.shuffle(labels, random);
        final int declarationStart = random.nextInt(labels.size());
        final int declarationEnd = random.nextInt(declarationStart + 1, labels.size() + 1);
        final LabelOrder.Builder<GraphFixtures.Label> order = LabelOrder.builder(GraphFixtures.Label.class);
        addTiers(order, labels, 0, declarationStart, random);
        order.declarationsWith(labels.subList(declarationStart, declarationEnd)
                .toArray(GraphFixtures.Label[]::new));
        addTiers(order, labels, declarationEnd, labels.size(), random);
        return order.build();
    }

    /**
     * Appends randomly sized ordinary label tiers from one contiguous shuffled-label range.
     *
     * @param order the builder receiving ordinary tiers
     * @param labels the shuffled labels
     * @param start the inclusive label index
     * @param end the exclusive label index
     * @param random the deterministic random stream
     */
    private static void addTiers(@NotNull final LabelOrder.Builder<GraphFixtures.Label> order,
            @NotNull final List<GraphFixtures.Label> labels,
            final int start,
            final int end,
            @NotNull final Random random) {
        for (int index = start; index < end;) {
            final int tierSize = random.nextInt(1, end - index + 1);
            order.tier(labels.subList(index, index + tierSize).toArray(GraphFixtures.Label[]::new));
            index += tierSize;
        }
    }

    /**
     * Compares a public resolution with reference hits without forcing missing-name suggestions.
     *
     * @param actual the implementation result
     * @param expected the reference search result
     * @param namespace the lookup namespace
     * @param name the lookup name
     * @param caseNumber the generated case number
     * @param from the start scope
     */
    private static void assertResolution(@NotNull final Resolution<GraphFixtures.Decl> actual,
            @NotNull final SearchResult expected,
            @NotNull final Namespace namespace,
            @NotNull final Name name,
            final int caseNumber,
            final int from) {
        final String description = "resolution case " + caseNumber + " from " + from + " name " + name;
        final List<GraphFixtures.Decl> symbols = expected.hits().stream()
                .map(hit -> hit.declaration().symbol())
                .toList();
        if (symbols.isEmpty()) {
            if (expected.denied() == null) {
                assertThat(actual).as(description).isInstanceOfSatisfying(
                        Resolution.NotFound.class,
                        missing -> assertThat(missing.name()).isEqualTo(name));
            } else {
                assertThat(actual).as(description).isEqualTo(new Resolution.Inaccessible<>(
                        expected.denied().symbol(), expected.denied().reason()));
            }
        } else if (symbols.size() == 1) {
            assertThat(actual).as(description).isEqualTo(new Resolution.Found<>(symbols.getFirst()));
        } else if (namespace.allowsOverloads()) {
            assertThat(actual).as(description).isEqualTo(new Resolution.Overloaded<>(symbols));
        } else {
            assertThat(actual).as(description).isEqualTo(new Resolution.Ambiguous<>(symbols));
        }
    }

    /**
     * Verifies that every reported path step is a stored model edge.
     *
     * @param model the graph model
     * @param path the candidate path
     * @param caseNumber the generated case number
     */
    private static void assertPathExists(@NotNull final Model model,
            @NotNull final List<ResolutionStep<GraphFixtures.Label>> path,
            final int caseNumber) {
        for (final ResolutionStep<GraphFixtures.Label> step : path) {
            assertThat(model.edges().get(step.from().index()))
                    .as("path edge in case %s", caseNumber)
                    .contains(new ModelEdge(step.label(), step.to().index()));
        }
    }

    /**
     * Applies deterministic path-based visibility to generated candidates.
     *
     * @param symbol the declaration
     * @param path the path to the declaration
     * @return a denial for one stable subset, otherwise {@code null}
     */
    @Nullable
    private static String denial(@NotNull final GraphFixtures.Decl symbol,
            @NotNull final List<ResolutionStep<GraphFixtures.Label>> path) {
        if (path.isEmpty()) {
            return null;
        }
        final int selector = symbol.name().text().charAt(0) + path.getFirst().to().index();
        return selector % 3 == 0 ? "hidden on this path" : null;
    }

    /**
     * Returns declaration-distinct hits while retaining first traversal occurrence and path.
     *
     * @param hits potentially repeated declaration hits
     * @return ordered distinct hits
     */
    @NotNull
    private static List<ReferenceHit> distinct(@NotNull final List<ReferenceHit> hits) {
        final Map<Integer, ReferenceHit> result = new LinkedHashMap<>();
        for (final ReferenceHit hit : hits) {
            result.putIfAbsent(hit.declaration().id(), hit);
        }
        return List.copyOf(result.values());
    }

    /**
     * Appends one immutable path step.
     *
     * @param path the existing path
     * @param step the next step
     * @return a fresh immutable path
     */
    @NotNull
    private static List<ResolutionStep<GraphFixtures.Label>> append(
            @NotNull final List<ResolutionStep<GraphFixtures.Label>> path,
            @NotNull final ResolutionStep<GraphFixtures.Label> step) {
        final List<ResolutionStep<GraphFixtures.Label>> result = new ArrayList<>(path.size() + 1);
        result.addAll(path);
        result.add(step);
        return List.copyOf(result);
    }

    /**
     * Compares namespaces without invoking user equality for identical values.
     *
     * @param left the declaration namespace
     * @param right the requested namespace
     * @return whether they are semantically equal
     */
    private static boolean sameNamespace(@NotNull final Namespace left, @NotNull final Namespace right) {
        return left == right || left.equals(right);
    }

    /**
     * Encodes one scope-state product pair.
     *
     * @param scope the scope index
     * @param state the automaton state
     * @param policy the policy supplying the state count
     * @return the unique pair
     */
    private static long pair(final int scope,
            final int state,
            @NotNull final ResolutionPolicy<GraphFixtures.Label> policy) {
        return (long) scope * policy.stateCount() + state;
    }

    /**
     * Mutable generated graph model held only within one test case.
     *
     * @param declarations per-scope accepted declarations
     * @param edges per-scope edges in insertion order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Model(@NotNull List<List<ModelDeclaration>> declarations,
            @NotNull List<List<ModelEdge>> edges) {

        /**
         * Creates empty per-scope lists.
         *
         * @param scopeCount the positive scope count
         */
        private Model(final int scopeCount) {
            this(emptyLists(scopeCount), emptyLists(scopeCount));
        }

        /**
         * Creates independent mutable lists for every scope.
         *
         * @param <T> the list element type
         * @param count the scope count
         * @return the outer and inner mutable lists
         */
        @NotNull
        private static <T> List<List<T>> emptyLists(final int count) {
            final List<List<T>> result = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                result.add(new ArrayList<>());
            }
            return result;
        }
    }

    /**
     * One accepted declaration with identity distinct from symbol equality.
     *
     * @param id unique declaration identity
     * @param symbol declaration symbol
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ModelDeclaration(int id, @NotNull GraphFixtures.Decl symbol) {
    }

    /**
     * One model edge.
     *
     * @param label edge label
     * @param target target scope index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ModelEdge(@NotNull GraphFixtures.Label label, int target) {
    }

    /**
     * One reference candidate retaining declaration identity and first path.
     *
     * @param declaration declaration identity and symbol
     * @param path first traversal path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ReferenceHit(@NotNull ModelDeclaration declaration,
            @NotNull List<ResolutionStep<GraphFixtures.Label>> path) {
    }

    /**
     * First inaccessible candidate.
     *
     * @param symbol inaccessible symbol
     * @param reason denial phrase
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Denied(@NotNull GraphFixtures.Decl symbol, @NotNull String reason) {
    }

    /**
     * Reference search result.
     *
     * @param hits accessible declaration-distinct hits
     * @param denied first inaccessible candidate, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SearchResult(@NotNull List<ReferenceHit> hits,
            @Nullable Denied denied) {

        /**
         * Shared empty cycle-cut result.
         */
        @NotNull
        private static final SearchResult EMPTY = new SearchResult(List.of(), null);
    }
}
