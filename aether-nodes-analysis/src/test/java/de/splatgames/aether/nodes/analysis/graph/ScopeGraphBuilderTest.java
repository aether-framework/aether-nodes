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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies builder validation, declaration semantics, lifecycle and edge ordering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeGraphBuilderTest {

    @Test
    @DisplayName("scope creation and declarations preserve creation and per-scope ordinal order")
    void createsScopesAndDeclarationsInOrder() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId first = builder.newScope("first");
        final ScopeId second = builder.newScope(null);
        final GraphFixtures.Decl x = GraphFixtures.value("x");
        final Declared<GraphFixtures.Decl> accepted = builder.declare(first, x);
        final Declared<GraphFixtures.Decl> duplicate = builder.declare(first, GraphFixtures.value("x"));
        final Declared<GraphFixtures.Decl> next = builder.declare(first, GraphFixtures.value("y"));
        final Declared<GraphFixtures.Decl> otherScope = builder.declare(second, GraphFixtures.value("x"));
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertAll(
                () -> assertThat(first).isEqualTo(new ScopeId(0)),
                () -> assertThat(second).isEqualTo(new ScopeId(1)),
                () -> assertThat(accepted).isEqualTo(new Declared.Ok<>(x, 0)),
                () -> assertThat(duplicate).isInstanceOf(Declared.Duplicate.class),
                () -> assertThat(next).isEqualTo(new Declared.Ok<>(GraphFixtures.value("y"), 1)),
                () -> assertThat(otherScope).isEqualTo(new Declared.Ok<>(GraphFixtures.value("x"), 0)),
                () -> assertThat(graph.debugName(first)).isEqualTo("first"),
                () -> assertThat(graph.debugName(second)).isNull(),
                () -> assertThat(graph.declarations(first)).extracting(symbol -> symbol.name().text())
                        .containsExactly("x", "y"));
    }

    @Test
    @DisplayName("overload namespaces accept repeated exact declaration keys")
    void acceptsOverloads() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");
        final Declared<GraphFixtures.Decl> first = builder.declare(
                scope, GraphFixtures.declaration("f", GraphFixtures.Ns.FUNCTION, 0, null));
        final Declared<GraphFixtures.Decl> second = builder.declare(
                scope, GraphFixtures.declaration("f", GraphFixtures.Ns.FUNCTION, 0, null));

        assertAll(
                () -> assertThat(first).isInstanceOf(Declared.Ok.class),
                () -> assertThat(second).isEqualTo(new Declared.Ok<>(
                        GraphFixtures.declaration("f", GraphFixtures.Ns.FUNCTION, 0, null), 1)));
    }

    @Test
    @DisplayName("static edges precede deferred edges and duplicate targets are retained")
    void ordersEdges() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId source = builder.newScope("source");
        final ScopeId first = builder.newScope("first");
        final ScopeId second = builder.newScope("second");
        builder.edge(source, GraphFixtures.Label.STAR_IMPORT, first);
        builder.edge(source, GraphFixtures.Label.STAR_IMPORT, first);
        final DeferredEdgeId deferred = builder.deferredEdge(
                source, GraphFixtures.Label.STAR_IMPORT, view -> second);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertAll(
                () -> assertThat(deferred).isEqualTo(new DeferredEdgeId(0)),
                () -> assertThat(graph.targets(source, GraphFixtures.Label.STAR_IMPORT))
                        .containsExactly(first, first, second));
    }

    @Test
    @DisplayName("a successful build consumes every builder method except scopeCount")
    void consumesBuilderAfterSuccess() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");
        final BuildResult<GraphFixtures.Decl, GraphFixtures.Label> result = builder.build();

        assertAll(
                () -> assertThat(result.graph().scopeCount()).isEqualTo(1),
                () -> assertThat(builder.scopeCount()).isEqualTo(1),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.newScope("later"))
                        .withMessage("scope graph builder was already built"),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.edge(
                                scope, GraphFixtures.Label.PARENT, scope))
                        .withMessage("scope graph builder was already built"),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.declare(
                                scope, GraphFixtures.value("x")))
                        .withMessage("scope graph builder was already built"),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.deferredEdge(
                                scope, GraphFixtures.Label.PARENT, view -> scope))
                        .withMessage("scope graph builder was already built"),
                () -> assertThatIllegalStateException().isThrownBy(builder::build)
                        .withMessage("scope graph builder was already built"));
    }

    @Test
    @DisplayName("a deferred callback cannot mutate or recursively build its builder")
    void rejectsBuilderCallsDuringBuild() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");
        final DeferredEdgeId deferred = builder.deferredEdge(
                scope, GraphFixtures.Label.PARENT, view -> {
            assertAll(
                    () -> assertThatIllegalStateException().isThrownBy(() -> builder.newScope("nested"))
                            .withMessage("scope graph builder is running build()"),
                    () -> assertThatIllegalStateException().isThrownBy(() -> builder.edge(
                                    scope, GraphFixtures.Label.PARENT, scope))
                            .withMessage("scope graph builder is running build()"),
                    () -> assertThatIllegalStateException().isThrownBy(() -> builder.declare(
                                    scope, GraphFixtures.value("x")))
                            .withMessage("scope graph builder is running build()"),
                    () -> assertThatIllegalStateException().isThrownBy(() -> builder.deferredEdge(
                                    scope, GraphFixtures.Label.PARENT, ignored -> scope))
                            .withMessage("scope graph builder is running build()"),
                    () -> assertThatIllegalStateException().isThrownBy(builder::build)
                            .withMessage("scope graph builder is running build()"));
            return null;
        });

        assertThat(builder.build().unresolved()).containsExactly(deferred);
        assertThatIllegalStateException().isThrownBy(builder::build)
                .withMessage("scope graph builder was already built");
    }

    @Test
    @DisplayName("views expire at every pass boundary and after the build")
    void expiresRetainedViews() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");
        final List<ScopeGraphView<GraphFixtures.Decl, GraphFixtures.Label>> views = new ArrayList<>();
        final DeferredEdgeId deferred = builder.deferredEdge(
                scope, GraphFixtures.Label.PARENT, view -> {
            views.add(view);
            return null;
        });

        final BuildResult<GraphFixtures.Decl, GraphFixtures.Label> result = builder.build();

        assertThat(result.unresolved()).containsExactly(deferred);
        assertThat(views).hasSize(1);
        assertThatIllegalStateException().isThrownBy(views.getFirst()::scopeCount)
                .withMessage("scope graph view is no longer valid");
    }

    @Test
    @DisplayName("an unknown deferred target fails literally and consumes the builder")
    void rejectsUnknownDeferredTarget() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");
        final DeferredEdgeId deferred = builder.deferredEdge(
                scope, GraphFixtures.Label.PARENT, view -> new ScopeId(99));

        assertAll(
                () -> assertThat(deferred.index()).isZero(),
                () -> assertThatIllegalStateException().isThrownBy(builder::build)
                        .withMessage("deferred edge 0 resolved to unknown scope 99; the graph has 1 scopes"),
                () -> assertThatIllegalStateException().isThrownBy(builder::build)
                        .withMessage("scope graph builder was already built"));
    }

    @Test
    @DisplayName("a deferred target exception propagates by identity and consumes the builder")
    void propagatesTargetFailure() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");
        final IllegalArgumentException failure = new IllegalArgumentException("target failed");
        final DeferredEdgeId deferred = builder.deferredEdge(
                scope, GraphFixtures.Label.PARENT, view -> {
            throw failure;
        });

        assertAll(
                () -> assertThat(deferred.index()).isZero(),
                () -> assertThatThrownBy(builder::build).isSameAs(failure),
                () -> assertThatIllegalStateException().isThrownBy(builder::build)
                        .withMessage("scope graph builder was already built"));
    }

    @Test
    @DisplayName("bad fixpoint limits leave the builder open and endpoint limits are accepted")
    void validatesFixpointLimitBeforeConsuming() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");

        assertAll(
                () -> assertThat(scope.index()).isZero(),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.build(0, () -> false))
                        .withMessage("maxFixpointIterations must be in 1..1000000: 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.build(1_000_001, () -> false))
                        .withMessage("maxFixpointIterations must be in 1..1000000: 1000001"),
                () -> assertThat(builder.build(1, () -> false).iterations()).isZero());
    }

    @Test
    @DisplayName("builder factories and edge operations reject nulls and foreign raw labels")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void validatesFactoryAndEdgeArguments() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ScopeGraph.builder(null))
                        .withMessage("labels"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ScopeGraph.builder((Class) String.class))
                        .withMessage("label class is not an enum: java.lang.String"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ScopeGraph.builder(
                                (Class) java.lang.classfile.Opcode.class))
                        .withMessage("at most 64 labels, java.lang.classfile.Opcode has 213"),
                () -> assertThat(ScopeGraph.builder((Class) Thread.State.class)).isNotNull());

        final ScopeGraph.Builder raw = ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = raw.newScope("scope");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> raw.edge(scope, GraphFixtures.OtherLabel.OTHER, scope))
                .withMessageContaining("belongs to");
        final ScopeGraph graph = raw.build().graph();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> graph.targets(scope, GraphFixtures.OtherLabel.OTHER))
                .withMessageContaining("belongs to");
    }

    @Test
    @DisplayName("scope and resolution limits reject unknown ids and non-positive values")
    void validatesLimitsAndScopeIds() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");

        assertAll(
                () -> assertThat(scope.index()).isZero(),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.declare(
                                new ScopeId(5), GraphFixtures.value("x")))
                        .withMessage("unknown scope 5; the graph has 1 scopes"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.maxResolutionSteps(0))
                        .withMessage("maxResolutionSteps must be positive: 0"),
                () -> assertThat(builder.maxResolutionSteps(1)).isSameAs(builder));
    }

    @Test
    @DisplayName("capacity growth widens arithmetic and rejects one element beyond the supported maximum")
    void growsCapacityWithoutOverflow() {
        assertAll(
                () -> assertThat(ScopeGraph.Builder.grownCapacity(0, 1, "scopes")).isEqualTo(8),
                () -> assertThat(ScopeGraph.Builder.grownCapacity(16, 17, "scopes")).isEqualTo(32),
                () -> assertThatIllegalStateException().isThrownBy(() -> ScopeGraph.Builder.grownCapacity(
                                Integer.MAX_VALUE - 8, Integer.MAX_VALUE - 7, "scopes"))
                        .withMessage("too many scopes: 2147483640"));
    }
}
