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
import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins exact resolution-step accounting, cut-free memoisation and cancellation polling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeGraphLimitTest {

    @Test
    @DisplayName("a complete directed graph of seven scopes has the specified exact cost")
    void countsCompleteSevenScopeGraphExactly() {
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> enough = completeGraph(70_459L);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> shortByOne = completeGraph(70_458L);

        assertAll(
                () -> assertThat(enough.resolve(
                        new ScopeId(0), Name.of("missing"), GraphFixtures.Ns.VALUE, GraphFixtures.I_STAR))
                        .isInstanceOf(Resolution.NotFound.class),
                () -> assertThatExceptionOfType(BudgetExceededException.class)
                        .isThrownBy(() -> shortByOne.resolve(
                                new ScopeId(0), Name.of("missing"),
                                GraphFixtures.Ns.VALUE, GraphFixtures.I_STAR))
                        .satisfies(failure -> assertAll(
                                () -> assertThat(failure.dimension()).isEqualTo(BudgetDimension.STEPS),
                                () -> assertThat(failure.limit()).isEqualTo(70_458L),
                                () -> assertThat(failure).hasMessage(
                                        "step limit of 70458 exceeded in scope graph resolution"))));
    }

    @Test
    @DisplayName("cut-free memoisation makes thirty diamonds cost exactly one hundred twenty-one steps")
    void memoisesThirtyDiamondChain() {
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> enough = diamonds(121L, true);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> shortByOne = diamonds(120L, false);

        assertAll(
                () -> assertThat(enough.resolve(
                        new ScopeId(0), Name.of("x"), GraphFixtures.Ns.VALUE, GraphFixtures.I_STAR))
                        .isInstanceOf(Resolution.Found.class),
                () -> assertThatExceptionOfType(BudgetExceededException.class)
                        .isThrownBy(() -> shortByOne.resolve(
                                new ScopeId(0), Name.of("missing"),
                                GraphFixtures.Ns.VALUE, GraphFixtures.I_STAR))
                        .satisfies(failure -> assertThat(failure.limit()).isEqualTo(120L)));
    }

    @Test
    @DisplayName("a frame with a descendant cycle cut is not memoised")
    void doesNotMemoiseFramesWithDescendantCycleCuts() {
        final ResolutionPolicy<GraphFixtures.Label> policy = ResolutionPolicy.of(
                GraphFixtures.Label.class,
                PathPattern.label(GraphFixtures.Label.PARENT).optional()
                        .or(PathPattern.label(GraphFixtures.Label.NAMED_IMPORT)
                                .then(PathPattern.label(GraphFixtures.Label.STAR_IMPORT)))
                        .star(),
                LabelOrder.builder(GraphFixtures.Label.class)
                        .tier(GraphFixtures.Label.NAMED_IMPORT)
                        .tier(GraphFixtures.Label.PARENT)
                        .declarationsWith(GraphFixtures.Label.STAR_IMPORT)
                        .build());
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId s0 = builder.newScope("s0");
        final ScopeId s1 = builder.newScope("s1");
        final ScopeId s2 = builder.newScope("s2");
        final ScopeId s3 = builder.newScope("s3");
        final ScopeId s4 = builder.newScope("s4");
        final GraphFixtures.Decl b1 = GraphFixtures.declaration("b", GraphFixtures.Ns.FUNCTION, 0, null);
        final GraphFixtures.Decl b3 = GraphFixtures.declaration("b", GraphFixtures.Ns.FUNCTION, 0, null);
        final GraphFixtures.Decl b4 = GraphFixtures.declaration("b", GraphFixtures.Ns.FUNCTION, 0, null);
        builder.declare(s1, b1);
        builder.declare(s3, b3);
        builder.declare(s4, b4);
        addMemoRegressionEdges(builder, s0, s1, s2, s3, s4);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertAll(
                () -> assertThat(graph.resolve(s3, Name.of("b"), GraphFixtures.Ns.FUNCTION, policy))
                        .isEqualTo(new Resolution.Overloaded<>(List.of(b4, b1, b3))),
                () -> assertThat(graph.candidates(s3, Name.of("b"), GraphFixtures.Ns.FUNCTION, 0, policy)
                        .stream().map(Candidate::symbol).toList())
                        .containsExactly(b4, b1, b3));
    }

    @Test
    @DisplayName("cancellation is checked before the start-frame step")
    void checksCancellationAtEntry() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertThatThrownBy(() -> graph.resolve(
                scope, Name.of("x"), GraphFixtures.Ns.VALUE, 0,
                GraphFixtures.LEXICAL, null, () -> true))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("visibility-triggered cancellation is observed at the next polling boundary")
    void pollsAfterVisibilityRequestsCancellation() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId start = builder.newScope("start");
        final ScopeId denied = builder.newScope("denied");
        builder.declare(denied, GraphFixtures.value("x"));
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, denied);
        for (int index = 0; index < 4_200; index++) {
            final ScopeId empty = builder.newScope("empty-" + index);
            builder.edge(start, GraphFixtures.Label.STAR_IMPORT, empty);
        }
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();
        final AtomicBoolean cancelled = new AtomicBoolean();
        final AtomicInteger visibilityCalls = new AtomicInteger();
        final AtomicInteger cancellationChecks = new AtomicInteger();
        final Cancellation cancellation = () -> {
            cancellationChecks.incrementAndGet();
            return cancelled.get();
        };

        assertThatThrownBy(() -> graph.resolve(
                start, Name.of("x"), GraphFixtures.Ns.VALUE, 0,
                GraphFixtures.I_STAR,
                (symbol, path) -> {
                    visibilityCalls.incrementAndGet();
                    cancelled.set(true);
                    return "hidden";
                }, cancellation))
                .isInstanceOf(CancelledException.class);
        assertAll(
                () -> assertThat(visibilityCalls).hasValue(1),
                () -> assertThat(cancellationChecks).hasValueBetween(2, 3));
    }

    /**
     * Builds a complete directed graph without self edges.
     *
     * @param limit the graph's step limit
     * @return the frozen graph
     */
    @NotNull
    private static ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> completeGraph(final long limit) {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.<GraphFixtures.Decl, GraphFixtures.Label>builder(GraphFixtures.Label.class)
                        .maxResolutionSteps(limit);
        for (int scope = 0; scope < 7; scope++) {
            final ScopeId unused = builder.newScope("s" + scope);
        }
        for (int from = 0; from < 7; from++) {
            for (int to = 0; to < 7; to++) {
                if (from != to) {
                    builder.edge(
                            new ScopeId(from), GraphFixtures.Label.STAR_IMPORT, new ScopeId(to));
                }
            }
        }
        return builder.build().graph();
    }

    /**
     * Adds the cyclic traversal shape that exposes sharing of a frame with a descendant cut.
     *
     * @param builder the graph builder receiving the edges
     * @param s0 the first scope
     * @param s1 the second scope
     * @param s2 the third scope
     * @param s3 the lookup scope
     * @param s4 the fifth scope
     */
    private static void addMemoRegressionEdges(
            @NotNull final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder,
            @NotNull final ScopeId s0,
            @NotNull final ScopeId s1,
            @NotNull final ScopeId s2,
            @NotNull final ScopeId s3,
            @NotNull final ScopeId s4) {
        builder.edge(s0, GraphFixtures.Label.PARENT, s3);
        builder.edge(s0, GraphFixtures.Label.NAMED_IMPORT, s4);
        builder.edge(s0, GraphFixtures.Label.NAMED_IMPORT, s2);
        builder.edge(s0, GraphFixtures.Label.STAR_IMPORT, s4);
        builder.edge(s1, GraphFixtures.Label.PARENT, s1);
        builder.edge(s1, GraphFixtures.Label.PARENT, s3);
        builder.edge(s1, GraphFixtures.Label.NAMED_IMPORT, s0);
        builder.edge(s1, GraphFixtures.Label.STAR_IMPORT, s2);
        builder.edge(s2, GraphFixtures.Label.NAMED_IMPORT, s2);
        builder.edge(s2, GraphFixtures.Label.STAR_IMPORT, s1);
        builder.edge(s2, GraphFixtures.Label.STAR_IMPORT, s4);
        builder.edge(s2, GraphFixtures.Label.STAR_IMPORT, s2);
        builder.edge(s3, GraphFixtures.Label.PARENT, s2);
        builder.edge(s3, GraphFixtures.Label.PARENT, s3);
        builder.edge(s3, GraphFixtures.Label.PARENT, s1);
        builder.edge(s3, GraphFixtures.Label.PARENT, s0);
        builder.edge(s3, GraphFixtures.Label.STAR_IMPORT, s1);
        builder.edge(s4, GraphFixtures.Label.NAMED_IMPORT, s4);
        builder.edge(s4, GraphFixtures.Label.NAMED_IMPORT, s0);
        builder.edge(s4, GraphFixtures.Label.STAR_IMPORT, s2);
    }

    /**
     * Builds a chain of thirty diamonds with an optional declaration at its bottom.
     *
     * @param limit the graph's step limit
     * @param declareBottom whether the bottom scope declares {@code x}
     * @return the frozen graph
     */
    @NotNull
    private static ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> diamonds(final long limit,
            final boolean declareBottom) {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.<GraphFixtures.Decl, GraphFixtures.Label>builder(GraphFixtures.Label.class)
                        .maxResolutionSteps(limit);
        ScopeId diamond = builder.newScope("d0");
        for (int index = 0; index < 30; index++) {
            final ScopeId left = builder.newScope("a" + index);
            final ScopeId right = builder.newScope("b" + index);
            final ScopeId next = builder.newScope("d" + (index + 1));
            builder.edge(diamond, GraphFixtures.Label.STAR_IMPORT, left);
            builder.edge(diamond, GraphFixtures.Label.STAR_IMPORT, right);
            builder.edge(left, GraphFixtures.Label.STAR_IMPORT, next);
            builder.edge(right, GraphFixtures.Label.STAR_IMPORT, next);
            diamond = next;
        }
        if (declareBottom) {
            builder.declare(diamond, GraphFixtures.value("x"));
        }
        return builder.build().graph();
    }
}
