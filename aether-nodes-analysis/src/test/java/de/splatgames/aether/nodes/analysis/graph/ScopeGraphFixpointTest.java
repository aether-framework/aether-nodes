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

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies Jacobi-style deferred-edge convergence, stability checks and bounded termination.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeGraphFixpointTest {

    @Test
    @DisplayName("reverse-registered dependent edges converge in two snapshot passes")
    void resolvesDependentEdgesInJacobiPasses() {
        final DependentFixture fixture = dependentFixture();

        final BuildResult<GraphFixtures.Decl, GraphFixtures.Label> result = fixture.builder().build();

        assertAll(
                () -> assertThat(result.iterations()).isEqualTo(2),
                () -> assertThat(result.iterationLimitReached()).isFalse(),
                () -> assertThat(result.unresolved()).isEmpty(),
                () -> assertThat(result.unstable()).isEmpty(),
                () -> assertThat(result.target(fixture.dependent())).isEqualTo(fixture.cScope()),
                () -> assertThat(result.target(fixture.prerequisite())).isEqualTo(fixture.aScope()),
                () -> assertThat(result.graph().targets(
                        fixture.start(), GraphFixtures.Label.STAR_IMPORT))
                        .containsExactly(fixture.aScope(), fixture.cScope()));
    }

    @Test
    @DisplayName("one allowed pass resolves the prerequisite and reports its dependent edge unresolved")
    void reportsFixpointLimit() {
        final DependentFixture fixture = dependentFixture();

        final BuildResult<GraphFixtures.Decl, GraphFixtures.Label> result =
                fixture.builder().build(1, () -> false);

        assertAll(
                () -> assertThat(result.iterations()).isEqualTo(1),
                () -> assertThat(result.iterationLimitReached()).isTrue(),
                () -> assertThat(result.unresolved()).containsExactly(fixture.dependent()),
                () -> assertThat(result.target(fixture.dependent())).isNull(),
                () -> assertThat(result.target(fixture.prerequisite())).isEqualTo(fixture.aScope()));
    }

    @Test
    @DisplayName("resolved targets are rechecked against the complete graph for instability")
    void detectsOrderDependentTargets() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId root = builder.newScope("root");
        final ScopeId start = builder.newScope("start");
        final ScopeId aScope = builder.newScope("a");
        final ScopeId rootB = builder.newScope("root-b");
        final ScopeId nestedB = builder.newScope("nested-b");
        builder.declare(root, GraphFixtures.declaration("a", GraphFixtures.Ns.MODULE, 0, aScope));
        builder.declare(root, GraphFixtures.declaration("b", GraphFixtures.Ns.MODULE, 0, rootB));
        builder.declare(aScope, GraphFixtures.declaration("b", GraphFixtures.Ns.MODULE, 0, nestedB));
        builder.edge(start, GraphFixtures.Label.PARENT, root);
        final DeferredEdgeId a = builder.deferredEdge(
                start, GraphFixtures.Label.STAR_IMPORT, view -> moduleBody(view, start, "a"));
        final DeferredEdgeId b = builder.deferredEdge(
                start, GraphFixtures.Label.STAR_IMPORT, view -> moduleBody(view, start, "b"));

        final BuildResult<GraphFixtures.Decl, GraphFixtures.Label> result = builder.build();

        assertAll(
                () -> assertThat(result.iterations()).isEqualTo(1),
                () -> assertThat(result.target(a)).isEqualTo(aScope),
                () -> assertThat(result.target(b)).isEqualTo(rootB),
                () -> assertThat(result.unstable()).containsExactly(b),
                () -> assertThat(result.unresolved()).isEmpty());
    }

    @Test
    @DisplayName("an edge that changes to null during the final check is unstable")
    void treatsNullFinalTargetAsUnstable() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");
        final AtomicInteger calls = new AtomicInteger();
        final DeferredEdgeId edge = builder.deferredEdge(
                scope, GraphFixtures.Label.STAR_IMPORT,
                view -> calls.getAndIncrement() == 0 ? scope : null);

        final BuildResult<GraphFixtures.Decl, GraphFixtures.Label> result = builder.build();

        assertAll(
                () -> assertThat(result.target(edge)).isEqualTo(scope),
                () -> assertThat(result.unstable()).containsExactly(edge),
                () -> assertThat(calls).hasValue(2));
    }

    @Test
    @DisplayName("empty and permanently unresolved fixpoints report distinct iteration counts")
    void reportsTrivialFixpoints() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> empty =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId emptyScope = empty.newScope("empty");
        final BuildResult<GraphFixtures.Decl, GraphFixtures.Label> noDeferred = empty.build();

        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> unresolved =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = unresolved.newScope("scope");
        final DeferredEdgeId edge = unresolved.deferredEdge(
                scope, GraphFixtures.Label.STAR_IMPORT, view -> null);
        final BuildResult<GraphFixtures.Decl, GraphFixtures.Label> missing = unresolved.build();

        assertAll(
                () -> assertThat(emptyScope.index()).isZero(),
                () -> assertThat(noDeferred.iterations()).isZero(),
                () -> assertThat(noDeferred.iterationLimitReached()).isFalse(),
                () -> assertThat(noDeferred.unresolved()).isEmpty(),
                () -> assertThat(noDeferred.unstable()).isEmpty(),
                () -> assertThat(missing.iterations()).isEqualTo(1),
                () -> assertThat(missing.iterationLimitReached()).isFalse(),
                () -> assertThat(missing.unresolved()).containsExactly(edge));
    }

    @Test
    @DisplayName("a deferred self-loop is accepted and appears in the frozen graph")
    void acceptsSelfLoop() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");
        final DeferredEdgeId edge = builder.deferredEdge(
                scope, GraphFixtures.Label.STAR_IMPORT, view -> scope);

        final BuildResult<GraphFixtures.Decl, GraphFixtures.Label> result = builder.build();

        assertAll(
                () -> assertThat(result.target(edge)).isEqualTo(scope),
                () -> assertThat(result.graph().targets(scope, GraphFixtures.Label.STAR_IMPORT))
                        .containsExactly(scope));
    }

    @Test
    @DisplayName("cancellation after one callback prevents the next callback and consumes the builder")
    void cancelsBetweenTargetCallbacks() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");
        final AtomicBoolean cancelled = new AtomicBoolean();
        final AtomicInteger secondCalls = new AtomicInteger();
        final DeferredEdgeId first = builder.deferredEdge(
                scope, GraphFixtures.Label.STAR_IMPORT, view -> {
                    cancelled.set(true);
                    return null;
                });
        final DeferredEdgeId second = builder.deferredEdge(
                scope, GraphFixtures.Label.STAR_IMPORT, view -> {
                    secondCalls.incrementAndGet();
                    return null;
                });

        assertAll(
                () -> assertThatThrownBy(() -> builder.build(10, cancelled::get))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(secondCalls).hasValue(0),
                () -> assertThat(first.index()).isZero(),
                () -> assertThat(second.index()).isEqualTo(1),
                () -> assertThatIllegalStateException().isThrownBy(builder::build)
                        .withMessage("scope graph builder was already built"));
    }

    @Test
    @DisplayName("the view from pass one has expired before pass two begins")
    void invalidatesViewsBetweenPasses() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId root = builder.newScope("root");
        final ScopeId start = builder.newScope("start");
        final ScopeId target = builder.newScope("target");
        builder.declare(root, GraphFixtures.declaration("a", GraphFixtures.Ns.MODULE, 0, target));
        builder.edge(start, GraphFixtures.Label.PARENT, root);
        final AtomicReference<ScopeGraphView<GraphFixtures.Decl, GraphFixtures.Label>> firstView =
                new AtomicReference<>();
        final DeferredEdgeId dependent = builder.deferredEdge(
                start, GraphFixtures.Label.STAR_IMPORT, view -> {
                    final ScopeGraphView<GraphFixtures.Decl, GraphFixtures.Label> previous =
                            firstView.getAndSet(view);
                    if (previous != null) {
                        assertThatIllegalStateException().isThrownBy(previous::scopeCount)
                                .withMessage("scope graph view is no longer valid");
                    }
                    return view.targets(start, GraphFixtures.Label.STAR_IMPORT).isEmpty() ? null : target;
                });
        final DeferredEdgeId prerequisite = builder.deferredEdge(
                start, GraphFixtures.Label.STAR_IMPORT, view -> target);

        final BuildResult<GraphFixtures.Decl, GraphFixtures.Label> result = builder.build();

        assertAll(
                () -> assertThat(result.target(dependent)).isEqualTo(target),
                () -> assertThat(result.target(prerequisite)).isEqualTo(target),
                () -> assertThat(result.iterations()).isEqualTo(2));
    }

    @Test
    @DisplayName("a missing build-view resolution has eager empty suggestions after the view expires")
    void buildViewMissHasEagerEmptySuggestions() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");
        final AtomicReference<Resolution<GraphFixtures.Decl>> captured = new AtomicReference<>();
        final DeferredEdgeId edge = builder.deferredEdge(scope, GraphFixtures.Label.STAR_IMPORT, view -> {
            captured.set(view.resolve(
                    scope, Name.of("missing"), GraphFixtures.Ns.VALUE, 0, GraphFixtures.LEXICAL));
            return null;
        });

        final BuildResult<GraphFixtures.Decl, GraphFixtures.Label> result = builder.build();

        assertAll(
                () -> assertThat(result.unresolved()).containsExactly(edge),
                () -> assertThat(captured.get()).isInstanceOfSatisfying(
                        Resolution.NotFound.class, missing -> assertThat(missing.suggestions()).isEmpty()));
    }

    /**
     * Builds the reverse-registered two-edge dependency fixture.
     *
     * @return the mutable fixture and its edge identifiers
     */
    @NotNull
    private static DependentFixture dependentFixture() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId root = builder.newScope("root");
        final ScopeId start = builder.newScope("start");
        final ScopeId aScope = builder.newScope("a");
        final ScopeId cScope = builder.newScope("c");
        builder.declare(root, GraphFixtures.declaration("a", GraphFixtures.Ns.MODULE, 0, aScope));
        builder.declare(aScope, GraphFixtures.declaration("c", GraphFixtures.Ns.MODULE, 0, cScope));
        builder.edge(start, GraphFixtures.Label.PARENT, root);
        final DeferredEdgeId dependent = builder.deferredEdge(
                start, GraphFixtures.Label.STAR_IMPORT, view -> moduleBody(view, start, "c"));
        final DeferredEdgeId prerequisite = builder.deferredEdge(
                start, GraphFixtures.Label.STAR_IMPORT, view -> moduleBody(view, start, "a"));
        return new DependentFixture(builder, start, aScope, cScope, dependent, prerequisite);
    }

    /**
     * Resolves one module and returns its body scope.
     *
     * @param view the current pass view
     * @param from the lookup scope
     * @param name the module name
     * @return the module body, or {@code null} for a miss
     */
    @Nullable
    private static ScopeId moduleBody(@NotNull final ScopeGraphView<GraphFixtures.Decl, GraphFixtures.Label> view,
            @NotNull final ScopeId from,
            @NotNull final String name) {
        final Resolution<GraphFixtures.Decl> resolution = view.resolve(
                from, Name.of(name), GraphFixtures.Ns.MODULE, 0, GraphFixtures.LEXICAL);
        return resolution instanceof Resolution.Found<GraphFixtures.Decl>(final GraphFixtures.Decl symbol)
                ? symbol.body()
                : null;
    }

    /**
     * Reverse-registered dependent deferred-edge fixture.
     *
     * @param builder the graph builder
     * @param start the lookup scope
     * @param aScope the first imported module scope
     * @param cScope the nested module scope
     * @param dependent the nested-module edge
     * @param prerequisite the outer-module edge
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DependentFixture(@NotNull ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder,
            @NotNull ScopeId start,
            @NotNull ScopeId aScope,
            @NotNull ScopeId cScope,
            @NotNull DeferredEdgeId dependent,
            @NotNull DeferredEdgeId prerequisite) {
    }
}
