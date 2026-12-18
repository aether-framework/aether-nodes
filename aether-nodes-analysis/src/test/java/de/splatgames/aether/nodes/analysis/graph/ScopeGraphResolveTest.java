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
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact scope-graph resolution, path selection, shadowing and visibility semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeGraphResolveTest {

    @Test
    @DisplayName("a local declaration shadows every outgoing edge")
    void localDeclarationShadowsEdges() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId local = builder.newScope("local");
        final ScopeId parent = builder.newScope("parent");
        final GraphFixtures.Decl localX = GraphFixtures.value("x");
        builder.declare(local, localX);
        builder.declare(parent, GraphFixtures.value("x"));
        builder.edge(local, GraphFixtures.Label.PARENT, parent);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertAll(
                () -> assertThat(graph.resolve(
                        local, Name.of("x"), GraphFixtures.Ns.VALUE, GraphFixtures.LEXICAL))
                        .isEqualTo(new Resolution.Found<>(localX)),
                () -> assertThat(graph.candidates(
                        local, Name.of("x"), GraphFixtures.Ns.VALUE, 0, GraphFixtures.LEXICAL))
                        .containsExactly(new Candidate<>(localX, List.of())));
    }

    @Test
    @DisplayName("label tiers shadow lower-priority tiers independently of enum ordinal")
    void higherLabelTierShadowsLowerTier() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId start = builder.newScope("start");
        final ScopeId named = builder.newScope("named");
        final ScopeId star = builder.newScope("star");
        final ScopeId parent = builder.newScope("parent");
        final GraphFixtures.Decl namedX = GraphFixtures.value("x");
        builder.declare(named, namedX);
        builder.declare(star, GraphFixtures.value("x"));
        builder.declare(parent, GraphFixtures.value("x"));
        builder.edge(start, GraphFixtures.Label.PARENT, parent);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, star);
        builder.edge(start, GraphFixtures.Label.NAMED_IMPORT, named);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertThat(graph.resolve(start, Name.of("x"), GraphFixtures.Ns.VALUE, GraphFixtures.LEXICAL))
                .isEqualTo(new Resolution.Found<>(namedX));
    }

    @Test
    @DisplayName("same-tier targets and declarations retain insertion and declaration order")
    void preservesCandidateOrder() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId start = builder.newScope("start");
        final ScopeId first = builder.newScope("first");
        final ScopeId second = builder.newScope("second");
        final GraphFixtures.Decl firstX = GraphFixtures.value("x");
        final GraphFixtures.Decl secondX = GraphFixtures.value("x");
        builder.declare(first, firstX);
        builder.declare(second, secondX);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, first);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, second);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertAll(
                () -> assertThat(graph.resolve(
                        start, Name.of("x"), GraphFixtures.Ns.VALUE, GraphFixtures.I_STAR))
                        .isEqualTo(new Resolution.Ambiguous<>(List.of(firstX, secondX))),
                () -> assertThat(graph.candidates(
                        start, Name.of("x"), GraphFixtures.Ns.VALUE, 0, GraphFixtures.I_STAR))
                        .containsExactly(
                                new Candidate<>(firstX, List.of(new ResolutionStep<>(
                                        start, GraphFixtures.Label.STAR_IMPORT, first))),
                                new Candidate<>(secondX, List.of(new ResolutionStep<>(
                                        start, GraphFixtures.Label.STAR_IMPORT, second)))));
    }

    @Test
    @DisplayName("declaration identity, not symbol equality, determines ambiguity")
    void preservesRepeatedSymbolIdentity() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId start = builder.newScope("start");
        final ScopeId first = builder.newScope("first");
        final ScopeId second = builder.newScope("second");
        final GraphFixtures.Decl shared = GraphFixtures.value("x");
        builder.declare(first, shared);
        builder.declare(second, shared);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, first);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, second);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        final Resolution<GraphFixtures.Decl> result = graph.resolve(
                start, Name.of("x"), GraphFixtures.Ns.VALUE, GraphFixtures.I_STAR);
        assertThat(result).isEqualTo(new Resolution.Ambiguous<>(List.of(shared, shared)));
    }

    @Test
    @DisplayName("overload namespaces retain all winning declarations")
    void returnsOverloadSet() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId scope = builder.newScope("scope");
        final GraphFixtures.Decl first = GraphFixtures.declaration(
                "f", GraphFixtures.Ns.FUNCTION, 0, null);
        final GraphFixtures.Decl second = GraphFixtures.declaration(
                "f", GraphFixtures.Ns.FUNCTION, 0, null);
        builder.declare(scope, first);
        builder.declare(scope, second);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertThat(graph.resolve(scope, Name.of("f"), GraphFixtures.Ns.FUNCTION, GraphFixtures.LEXICAL))
                .isEqualTo(new Resolution.Overloaded<>(List.of(first, second)));
    }

    @Test
    @DisplayName("inaccessible declarations neither win nor shadow accessible declarations")
    void inaccessibleCandidatesDoNotShadow() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId start = builder.newScope("start");
        final ScopeId denied = builder.newScope("denied");
        final ScopeId allowed = builder.newScope("allowed");
        final GraphFixtures.Decl deniedX = GraphFixtures.value("x");
        final GraphFixtures.Decl allowedX = GraphFixtures.value("x");
        builder.declare(denied, deniedX);
        builder.declare(allowed, allowedX);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, denied);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, allowed);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();
        final PathVisibility<GraphFixtures.Decl, GraphFixtures.Label> visibility =
                (symbol, path) -> symbol == deniedX ? "private declaration" : null;

        assertAll(
                () -> assertThat(graph.resolve(
                        start, Name.of("x"), GraphFixtures.Ns.VALUE, 0,
                        GraphFixtures.I_STAR, visibility, Cancellation.NONE))
                        .isEqualTo(new Resolution.Found<>(allowedX)),
                () -> assertThat(graph.candidates(
                        start, Name.of("x"), GraphFixtures.Ns.VALUE, 0,
                        GraphFixtures.I_STAR, visibility, Cancellation.NONE))
                        .extracting(Candidate::symbol)
                        .containsExactly(allowedX));
    }

    @Test
    @DisplayName("an all-denied lookup returns the first denial in traversal order")
    void returnsFirstInaccessibleCandidate() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId start = builder.newScope("start");
        final ScopeId first = builder.newScope("first");
        final ScopeId second = builder.newScope("second");
        final GraphFixtures.Decl firstX = GraphFixtures.value("x");
        final GraphFixtures.Decl secondX = GraphFixtures.value("x");
        builder.declare(first, firstX);
        builder.declare(second, secondX);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, first);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, second);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();
        final PathVisibility<GraphFixtures.Decl, GraphFixtures.Label> visibility =
                (symbol, path) -> symbol == firstX ? "first denial" : "second denial";

        assertThat(graph.resolve(
                start, Name.of("x"), GraphFixtures.Ns.VALUE, 0,
                GraphFixtures.I_STAR, visibility, Cancellation.NONE))
                .isEqualTo(new Resolution.Inaccessible<>(firstX, "first denial"));
    }

    @Test
    @DisplayName("visibility observes the full persistent path and invalid denials fail")
    void passesFullPathToVisibility() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId start = builder.newScope("start");
        final ScopeId middle = builder.newScope("middle");
        final ScopeId target = builder.newScope("target");
        final GraphFixtures.Decl x = GraphFixtures.value("x");
        builder.declare(target, x);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, middle);
        builder.edge(middle, GraphFixtures.Label.STAR_IMPORT, target);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();
        final List<ResolutionStep<GraphFixtures.Label>> expectedPath = List.of(
                new ResolutionStep<>(start, GraphFixtures.Label.STAR_IMPORT, middle),
                new ResolutionStep<>(middle, GraphFixtures.Label.STAR_IMPORT, target));

        assertAll(
                () -> assertThat(graph.resolve(
                        start, Name.of("x"), GraphFixtures.Ns.VALUE, 0,
                        GraphFixtures.I_STAR,
                        (symbol, path) -> path.equals(expectedPath) ? null : "wrong path",
                        Cancellation.NONE))
                        .isEqualTo(new Resolution.Found<>(x)),
                () -> assertThatIllegalStateException().isThrownBy(() -> graph.resolve(
                                start, Name.of("x"), GraphFixtures.Ns.VALUE, 0,
                                GraphFixtures.I_STAR, (symbol, path) -> "", Cancellation.NONE))
                        .withMessage("visibility lambda returned an empty denial for x"));
    }

    @Test
    @DisplayName("path-sensitive visibility is recomputed across a diamond")
    void doesNotMemoisePathVisibility() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId start = builder.newScope("start");
        final ScopeId left = builder.newScope("left");
        final ScopeId right = builder.newScope("right");
        final ScopeId shared = builder.newScope("shared");
        final GraphFixtures.Decl x = GraphFixtures.value("x");
        builder.declare(shared, x);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, left);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, right);
        builder.edge(left, GraphFixtures.Label.STAR_IMPORT, shared);
        builder.edge(right, GraphFixtures.Label.STAR_IMPORT, shared);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();
        final PathVisibility<GraphFixtures.Decl, GraphFixtures.Label> visibility =
                (symbol, path) -> path.getFirst().to().equals(left) ? "hidden through left" : null;

        assertThat(graph.resolve(
                start, Name.of("x"), GraphFixtures.Ns.VALUE, 0,
                GraphFixtures.I_STAR, visibility, Cancellation.NONE))
                .isEqualTo(new Resolution.Found<>(x));
    }

    @Test
    @DisplayName("duplicate edges from one frame do not duplicate a declaration candidate")
    void deduplicatesDeclarationsPerFrame() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId start = builder.newScope("start");
        final ScopeId target = builder.newScope("target");
        final GraphFixtures.Decl x = GraphFixtures.value("x");
        builder.declare(target, x);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, target);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, target);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertThat(graph.resolve(start, Name.of("x"), GraphFixtures.Ns.VALUE, GraphFixtures.I_STAR))
                .isEqualTo(new Resolution.Found<>(x));
    }

    @Test
    @DisplayName("active product-state cycles are cut without hiding sibling results")
    void cutsCyclesPerScopeAndAutomatonState() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId start = builder.newScope("start");
        final ScopeId cycle = builder.newScope("cycle");
        final ScopeId target = builder.newScope("target");
        final GraphFixtures.Decl x = GraphFixtures.value("x");
        builder.declare(target, x);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, cycle);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, target);
        builder.edge(cycle, GraphFixtures.Label.STAR_IMPORT, start);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertThat(graph.resolve(start, Name.of("x"), GraphFixtures.Ns.VALUE, GraphFixtures.I_STAR))
                .isEqualTo(new Resolution.Found<>(x));
    }

    @Test
    @DisplayName("paths rejected by the policy automaton cannot contribute declarations")
    void rejectsIllFormedPaths() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId start = builder.newScope("start");
        final ScopeId imported = builder.newScope("imported");
        final ScopeId parent = builder.newScope("parent");
        builder.declare(parent, GraphFixtures.value("x"));
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, imported);
        builder.edge(imported, GraphFixtures.Label.PARENT, parent);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertThat(graph.resolve(start, Name.of("x"), GraphFixtures.Ns.VALUE, GraphFixtures.LEXICAL))
                .isInstanceOf(Resolution.NotFound.class);
    }

    @Test
    @DisplayName("cycle cuts are path-local and cut-free results remain memoised")
    void keepsCycleCutsPathLocal() {
        final ResolutionPolicy<GraphFixtures.Label> edgeFirst = ResolutionPolicy.of(
                GraphFixtures.Label.class,
                PathPattern.label(GraphFixtures.Label.STAR_IMPORT).star(),
                LabelOrder.builder(GraphFixtures.Label.class)
                        .tier(GraphFixtures.Label.STAR_IMPORT)
                        .declarationsWith()
                        .build());
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId root = builder.newScope("root");
        final ScopeId a = builder.newScope("a");
        final ScopeId target = builder.newScope("target");
        final GraphFixtures.Decl aX = GraphFixtures.value("x");
        final GraphFixtures.Decl targetX = GraphFixtures.value("x");
        builder.declare(a, aX);
        builder.declare(target, targetX);
        builder.edge(root, GraphFixtures.Label.STAR_IMPORT, a);
        builder.edge(root, GraphFixtures.Label.STAR_IMPORT, target);
        builder.edge(a, GraphFixtures.Label.STAR_IMPORT, target);
        builder.edge(target, GraphFixtures.Label.STAR_IMPORT, a);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertThat(graph.resolve(root, Name.of("x"), GraphFixtures.Ns.VALUE, edgeFirst))
                .isEqualTo(new Resolution.Ambiguous<>(List.of(targetX, aX)));
    }

    @Test
    @DisplayName("a non-accepting start state hides own and two-hop declarations")
    void honoursNonAcceptingAutomatonStates() {
        final ResolutionPolicy<GraphFixtures.Label> exactlyOneImport = ResolutionPolicy.of(
                GraphFixtures.Label.class,
                PathPattern.label(GraphFixtures.Label.STAR_IMPORT),
                LabelOrder.builder(GraphFixtures.Label.class)
                        .tier(GraphFixtures.Label.STAR_IMPORT)
                        .build());
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId start = builder.newScope("start");
        final ScopeId oneHop = builder.newScope("one-hop");
        final ScopeId twoHops = builder.newScope("two-hops");
        final GraphFixtures.Decl own = GraphFixtures.value("own");
        final GraphFixtures.Decl imported = GraphFixtures.value("imported");
        final GraphFixtures.Decl distant = GraphFixtures.value("distant");
        builder.declare(start, own);
        builder.declare(oneHop, imported);
        builder.declare(twoHops, distant);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, oneHop);
        builder.edge(oneHop, GraphFixtures.Label.STAR_IMPORT, twoHops);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertAll(
                () -> assertThat(graph.resolve(
                        start, Name.of("own"), GraphFixtures.Ns.VALUE, exactlyOneImport))
                        .isInstanceOf(Resolution.NotFound.class),
                () -> assertThat(graph.resolve(
                        start, Name.of("imported"), GraphFixtures.Ns.VALUE, exactlyOneImport))
                        .isEqualTo(new Resolution.Found<>(imported)),
                () -> assertThat(graph.resolve(
                        start, Name.of("distant"), GraphFixtures.Ns.VALUE, exactlyOneImport))
                        .isInstanceOf(Resolution.NotFound.class));
    }

    @Test
    @DisplayName("declarations can share one precedence tier with selected edge labels")
    void combinesDeclarationsAndEdgesInOneTier() {
        final ResolutionPolicy<GraphFixtures.Label> sameTier = ResolutionPolicy.of(
                GraphFixtures.Label.class,
                PathPattern.label(GraphFixtures.Label.STAR_IMPORT).star(),
                LabelOrder.builder(GraphFixtures.Label.class)
                        .declarationsWith(GraphFixtures.Label.STAR_IMPORT)
                        .build());
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId start = builder.newScope("start");
        final ScopeId imported = builder.newScope("imported");
        final GraphFixtures.Decl own = GraphFixtures.value("x");
        final GraphFixtures.Decl other = GraphFixtures.value("x");
        builder.declare(start, own);
        builder.declare(imported, other);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, imported);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertThat(graph.resolve(start, Name.of("x"), GraphFixtures.Ns.VALUE, sameTier))
                .isEqualTo(new Resolution.Ambiguous<>(List.of(own, other)));
    }

    @Test
    @DisplayName("active hygiene distinguishes value contexts and normalises transparent namespaces")
    void appliesHygieneToDeclarationsAndLookups() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class, GraphFixtures.HYGIENE);
        final ScopeId scope = builder.newScope("scope");
        final GraphFixtures.Decl user = GraphFixtures.declaration(
                "tmp", GraphFixtures.Ns.VALUE, 0, null);
        final GraphFixtures.Decl macro = GraphFixtures.declaration(
                "tmp", GraphFixtures.Ns.VALUE, 7, null);
        final GraphFixtures.Decl transparent = GraphFixtures.declaration(
                "item", GraphFixtures.Ns.ITEM, 7, null);
        builder.declare(scope, user);
        builder.declare(scope, macro);
        builder.declare(scope, transparent);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertAll(
                () -> assertThat(graph.resolve(
                        scope, Name.of("tmp"), GraphFixtures.Ns.VALUE, 0,
                        GraphFixtures.LEXICAL, null, Cancellation.NONE))
                        .isEqualTo(new Resolution.Found<>(user)),
                () -> assertThat(graph.resolve(
                        scope, Name.of("tmp"), GraphFixtures.Ns.VALUE, 7,
                        GraphFixtures.LEXICAL, null, Cancellation.NONE))
                        .isEqualTo(new Resolution.Found<>(macro)),
                () -> assertThat(graph.resolve(
                        scope, Name.of("item"), GraphFixtures.Ns.ITEM, 99,
                        GraphFixtures.LEXICAL, null, Cancellation.NONE))
                        .isEqualTo(new Resolution.Found<>(transparent)));
    }

    @Test
    @DisplayName("missing-name suggestions include visible declarations reached through imports")
    void suggestsVisibleImportedNames() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId start = builder.newScope("start");
        final ScopeId imported = builder.newScope("imported");
        final GraphFixtures.Decl length = GraphFixtures.value("length");
        builder.declare(imported, length);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, imported);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        final Resolution<GraphFixtures.Decl> result = graph.resolve(
                start, Name.of("lenght"), GraphFixtures.Ns.VALUE, GraphFixtures.I_STAR);
        assertThat(result).isInstanceOfSatisfying(
                Resolution.NotFound.class,
                missing -> assertThat(missing.suggestions()).containsExactly(length));
    }

    @Test
    @DisplayName("missing-name suggestions exclude declarations denied by path visibility")
    void suggestionsExcludeVisibilityDeniedDeclarations() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId start = builder.newScope("start");
        final ScopeId imported = builder.newScope("imported");
        final GraphFixtures.Decl length = GraphFixtures.value("length");
        builder.declare(imported, length);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, imported);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        final Resolution<GraphFixtures.Decl> result = graph.resolve(
                start, Name.of("lenght"), GraphFixtures.Ns.VALUE, 0, GraphFixtures.I_STAR,
                (symbol, path) -> "private declaration", Cancellation.NONE);

        assertThat(result).isInstanceOfSatisfying(
                Resolution.NotFound.class, missing -> assertThat(missing.suggestions()).isEmpty());
    }

    @Test
    @DisplayName("missing-name suggestions use the lookup syntax context")
    void suggestionsUseLookupContext() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class, GraphFixtures.HYGIENE);
        final ScopeId scope = builder.newScope("scope");
        final GraphFixtures.Decl user = GraphFixtures.declaration("length", GraphFixtures.Ns.VALUE, 0, null);
        final GraphFixtures.Decl macro = GraphFixtures.declaration("length", GraphFixtures.Ns.VALUE, 7, null);
        builder.declare(scope, user);
        builder.declare(scope, macro);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        final Resolution<GraphFixtures.Decl> result = graph.resolve(
                scope, Name.of("lenght"), GraphFixtures.Ns.VALUE, 7,
                GraphFixtures.LEXICAL, null, Cancellation.NONE);

        assertThat(result).isInstanceOfSatisfying(
                Resolution.NotFound.class, missing -> assertThat(missing.suggestions()).containsExactly(macro));
    }

    @Test
    @DisplayName("budget-exhausted suggestion discovery yields no candidates")
    void suppressesBudgetExceededDuringSuggestions() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.<GraphFixtures.Decl, GraphFixtures.Label>builder(GraphFixtures.Label.class)
                        .maxResolutionSteps(1L);
        final ScopeId start = builder.newScope("start");
        final ScopeId target = builder.newScope("target");
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, target);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertThat(graph.suggestions(
                start.index(), Name.of("missing"), GraphFixtures.Ns.VALUE, 0,
                GraphFixtures.I_STAR, null)).isEmpty();
    }

    @Test
    @DisplayName("no hygiene normalises all declaration contexts to root before duplicate detection")
    void noHygieneUsesRootContext() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId scope = builder.newScope("scope");
        final Declared<GraphFixtures.Decl> first = builder.declare(
                scope, GraphFixtures.declaration("x", GraphFixtures.Ns.VALUE, 0, null));
        final Declared<GraphFixtures.Decl> second = builder.declare(
                scope, GraphFixtures.declaration("x", GraphFixtures.Ns.VALUE, 7, null));

        assertAll(
                () -> assertThat(first).isInstanceOf(Declared.Ok.class),
                () -> assertThat(second).isInstanceOf(Declared.Duplicate.class));
    }

    @Test
    @DisplayName("hygiene cannot map root away during declaration or resolution")
    void rejectsRootMovingHygieneInGraphOperations() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> declarationBuilder =
                ScopeGraph.builder(GraphFixtures.Label.class, (context, namespace) -> 5);
        final ScopeId declarationScope = declarationBuilder.newScope("scope");
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> lookupBuilder =
                ScopeGraph.builder(GraphFixtures.Label.class, (context, namespace) -> 5);
        final ScopeId lookupScope = lookupBuilder.newScope("scope");
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = lookupBuilder.build().graph();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> declarationBuilder.declare(
                                declarationScope, GraphFixtures.value("x")))
                        .withMessage("hygiene lambda maps the root context to 5 in namespace VALUE"),
                () -> assertThatIllegalStateException().isThrownBy(() -> graph.resolve(
                                lookupScope, Name.of("x"), GraphFixtures.Ns.VALUE, GraphFixtures.LEXICAL))
                        .withMessage("hygiene lambda maps the root context to 5 in namespace VALUE"));
    }

    @Test
    @DisplayName("graph operations reject unknown scopes and policies from another label enum")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void validatesScopeAndPolicyIdentity() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId first = builder.newScope("first");
        final ScopeId second = builder.newScope("second");
        final ScopeId third = builder.newScope("third");
        final ScopeGraph graph = builder.build().graph();
        final ResolutionPolicy<GraphFixtures.OtherLabel> foreign = ResolutionPolicy.of(
                GraphFixtures.OtherLabel.class,
                PathPattern.label(GraphFixtures.OtherLabel.OTHER).star(),
                LabelOrder.builder(GraphFixtures.OtherLabel.class).build());

        assertAll(
                () -> assertThat(first.index()).isZero(),
                () -> assertThat(second.index()).isEqualTo(1),
                () -> assertThat(third.index()).isEqualTo(2),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> graph.resolve(
                                new ScopeId(5), Name.of("x"), GraphFixtures.Ns.VALUE, GraphFixtures.LEXICAL))
                        .withMessage("unknown scope 5; the graph has 3 scopes"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> graph.resolve(
                                first, Name.of("x"), GraphFixtures.Ns.VALUE, foreign))
                        .withMessageContaining("policy uses")
                        .withMessageContaining("OtherLabel")
                        .withMessageContaining("expected")
                        .withMessageContaining("Label"));
    }

    @Test
    @DisplayName("candidate lists and paths are immutable")
    void returnsImmutableCandidates() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder = builder();
        final ScopeId scope = builder.newScope("scope");
        builder.declare(scope, GraphFixtures.value("x"));
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();
        final List<Candidate<GraphFixtures.Decl, GraphFixtures.Label>> candidates = graph.candidates(
                scope, Name.of("x"), GraphFixtures.Ns.VALUE, 0, GraphFixtures.LEXICAL);

        assertAll(
                () -> assertThatThrownBy(candidates::clear)
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(candidates.getFirst().path()::clear)
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    /**
     * Creates a no-hygiene graph builder with the fixture label enum.
     *
     * @return the builder
     */
    @NotNull
    private static ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder() {
        return ScopeGraph.builder(GraphFixtures.Label.class);
    }
}
