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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Resolution;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes bounded graph decoding, deferred-edge convergence and final resolution against the reference resolver.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeGraphFuzzTest {

    /**
     * Names available to declarations and lookups.
     */
    @NotNull
    private static final List<Name> NAMES = List.of(Name.of("a"), Name.of("b"), Name.of("c"));

    /**
     * Namespaces available to declarations.
     */
    @NotNull
    private static final List<GraphFixtures.Ns> NAMESPACES = List.of(
            GraphFixtures.Ns.VALUE, GraphFixtures.Ns.MODULE, GraphFixtures.Ns.FUNCTION);

    /**
     * Committed seed names.
     */
    @NotNull
    private static final List<String> SEEDS = List.of(
            "empty", "lexicalImports", "importCycle", "orderDependent", "limitChain");

    @FuzzTest
    @DisplayName("decoded graphs build consistently and resolve like the recursive specification")
    void fuzzGraphs(@NotNull final byte[] data) {
        verify(Decoder.decode(data));
    }

    @Test
    @DisplayName("committed graph seeds decode to their intended bounded shapes")
    void seedsDecodeToTheirShapes() throws IOException {
        final Decoded empty = decodeSeed("empty");
        final Decoded lexical = decodeSeed("lexicalImports");
        final Decoded cycle = decodeSeed("importCycle");
        final Decoded orderDependent = decodeSeed("orderDependent");
        final Decoded limitChain = decodeSeed("limitChain");
        final Built emptyBuilt = build(empty);
        final Built lexicalBuilt = build(lexical);
        final Built cycleBuilt = build(cycle);
        final Built orderDependentBuilt = build(orderDependent);
        final Built limitChainBuilt = build(limitChain);

        assertAll(
                () -> assertThat(empty.shape()).isEqualTo(new Shape(1, 0, 0, 0, 1)),
                () -> assertThat(emptyBuilt.result().iterations()).isZero(),
                () -> assertThat(lexical.shape()).isEqualTo(new Shape(2, 1, 1, 1, 16)),
                () -> assertThat(lexicalBuilt.result().unresolved()).isEmpty(),
                () -> assertThat(lexicalBuilt.result().target(lexicalBuilt.deferredIds().getFirst())).isNotNull(),
                () -> assertThat(cycle.shape()).isEqualTo(new Shape(2, 2, 0, 2, 16)),
                () -> assertThat(cycleBuilt.result().unresolved()).isEmpty(),
                () -> assertThat(cycleBuilt.result().graph().targets(new ScopeId(0), GraphFixtures.Label.NAMED_IMPORT))
                        .containsExactly(new ScopeId(1)),
                () -> assertThat(cycleBuilt.result().graph().targets(new ScopeId(1), GraphFixtures.Label.NAMED_IMPORT))
                        .containsExactly(new ScopeId(0)),
                () -> assertThat(orderDependent.shape()).isEqualTo(new Shape(3, 3, 1, 2, 16)),
                () -> assertThat(orderDependentBuilt.result().unstable()).isNotEmpty(),
                () -> assertThat(limitChain.shape()).isEqualTo(new Shape(2, 2, 0, 2, 1)),
                () -> assertThat(limitChainBuilt.result().iterationLimitReached()).isTrue(),
                () -> assertThat(limitChainBuilt.result().unresolved()).isNotEmpty(),
                () -> assertThat(SEEDS).hasSize(5));
    }

    /**
     * Builds one decoded graph and retains its deferred-edge identifiers for assertions.
     *
     * @param decoded the bounded decoded graph
     * @return the completed build and its declared deferred-edge identifiers
     */
    @NotNull
    private static Built build(@NotNull final Decoded decoded) {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        for (int scope = 0; scope < decoded.scopeCount(); scope++) {
            final ScopeId unused = builder.newScope("s" + scope);
        }
        for (final DeclarationDefinition declaration : decoded.declarations()) {
            builder.declare(
                    new ScopeId(declaration.scope()),
                    new GraphFixtures.Decl(
                            declaration.name(), declaration.namespace(), 0,
                            new ScopeId(declaration.body())));
        }
        for (final EdgeDefinition edge : decoded.edges()) {
            builder.edge(new ScopeId(edge.from()), edge.label(), new ScopeId(edge.target()));
        }
        final List<DeferredEdgeId> deferredIds = new ArrayList<>(decoded.deferred().size());
        for (final DeferredDefinition deferred : decoded.deferred()) {
            final DeferredEdgeId id = builder.deferredEdge(
                    new ScopeId(deferred.from()),
                    deferred.label(),
                    view -> moduleBody(view, deferred, decoded.policy()));
            deferredIds.add(id);
        }
        return new Built(
                builder.build(decoded.maxFixpointIterations(), () -> false),
                List.copyOf(deferredIds));
    }

    /**
     * Builds and checks every invariant for one decoded fuzz input.
     *
     * @param decoded the bounded decoded graph
     */
    private static void verify(@NotNull final Decoded decoded) {
        final Built built = build(decoded);
        final BuildResult<GraphFixtures.Decl, GraphFixtures.Label> result = built.result();
        final Set<DeferredEdgeId> unresolved = new HashSet<>(result.unresolved());
        final Set<DeferredEdgeId> unstable = new HashSet<>(result.unstable());
        assertAll(
                () -> assertThat(result.deferredEdgeCount()).isEqualTo(built.deferredIds().size()),
                () -> assertThat(result.iterations()).isLessThanOrEqualTo(built.deferredIds().size() + 1),
                () -> assertThat(result.unresolved()).doesNotHaveDuplicates(),
                () -> assertThat(result.unstable()).doesNotHaveDuplicates(),
                () -> assertThat(java.util.Collections.disjoint(unstable, unresolved)).isTrue());
        for (final DeferredEdgeId id : built.deferredIds()) {
            assertThat(result.target(id) == null).isEqualTo(unresolved.contains(id));
            if (unstable.contains(id)) {
                assertThat(result.target(id)).isNotNull();
            }
        }
        verifyResolution(result.graph(), decoded.policy());
    }

    /**
     * Compares every bounded final-graph lookup with the differential reference implementation.
     *
     * @param graph the final frozen graph
     * @param policy the decoded policy
     */
    private static void verifyResolution(@NotNull final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph,
            @NotNull final ResolutionPolicy<GraphFixtures.Label> policy) {
        for (int scope = 0; scope < graph.scopeCount(); scope++) {
            final ScopeId from = new ScopeId(scope);
            for (final Namespace namespace : NAMESPACES) {
                for (final Name name : NAMES) {
                    final Resolution<GraphFixtures.Decl> expected =
                            ScopeGraphDifferentialTest.referenceResolution(
                                    graph, from, name, namespace, policy);
                    final Resolution<GraphFixtures.Decl> actual = graph.resolve(
                            from, name, namespace, policy);
                    assertSameResolution(actual, expected);
                }
            }
        }
    }

    /**
     * Compares resolutions without observing lazy suggestions on missing results.
     *
     * @param actual the implementation result
     * @param expected the eager reference result
     */
    private static void assertSameResolution(@NotNull final Resolution<GraphFixtures.Decl> actual,
            @NotNull final Resolution<GraphFixtures.Decl> expected) {
        switch (expected) {
            case Resolution.Found<GraphFixtures.Decl> found -> assertThat(actual).isEqualTo(found);
            case Resolution.Overloaded<GraphFixtures.Decl> overloaded -> assertThat(actual).isEqualTo(overloaded);
            case Resolution.Ambiguous<GraphFixtures.Decl> ambiguous -> assertThat(actual).isEqualTo(ambiguous);
            case Resolution.Inaccessible<GraphFixtures.Decl> inaccessible ->
                    assertThat(actual).isEqualTo(inaccessible);
            case Resolution.NotFound<GraphFixtures.Decl> missing -> assertThat(actual)
                    .isInstanceOfSatisfying(
                            Resolution.NotFound.class,
                            actualMissing -> assertThat(actualMissing.name()).isEqualTo(missing.name()));
        }
    }

    /**
     * Resolves the module selected by one deferred-edge definition in a pass view.
     *
     * @param view the pass-local graph view
     * @param deferred the deferred-edge definition
     * @param policy the decoded resolution policy
     * @return the selected module body, or {@code null}
     */
    @Nullable
    private static ScopeId moduleBody(@NotNull final ScopeGraphView<GraphFixtures.Decl, GraphFixtures.Label> view,
            @NotNull final DeferredDefinition deferred,
            @NotNull final ResolutionPolicy<GraphFixtures.Label> policy) {
        final Resolution<GraphFixtures.Decl> result = view.resolve(
                new ScopeId(deferred.from()), deferred.name(), GraphFixtures.Ns.MODULE, 0, policy);
        return result instanceof Resolution.Found<GraphFixtures.Decl>(final GraphFixtures.Decl symbol)
                ? symbol.body()
                : null;
    }

    /**
     * Loads and decodes one committed raw byte seed without Jazzer's input provider.
     *
     * @param name the seed file name
     * @return the decoded seed
     * @throws IOException if the seed cannot be read
     */
    @NotNull
    private static Decoded decodeSeed(@NotNull final String name) throws IOException {
        final String resource = ScopeGraphFuzzTest.class.getName().replace('.', '/')
                + "Inputs/fuzzGraphs/" + name;
        try (InputStream input = Objects.requireNonNull(
                ScopeGraphFuzzTest.class.getClassLoader().getResourceAsStream(resource), resource)) {
            return Decoder.decode(input.readAllBytes());
        }
    }

    /**
     * Decodes arbitrary bytes into small valid graph definitions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Decoder {

        /**
         * Input bytes.
         */
        @NotNull
        private final byte[] data;

        /**
         * Next unread index.
         */
        private int index;

        /**
         * Captures one raw fuzz input.
         *
         * @param data the input bytes
         */
        private Decoder(@NotNull final byte[] data) {
            this.data = data;
        }

        /**
         * Decodes one complete bounded graph.
         *
         * @param data arbitrary input bytes
         * @return the decoded graph definition
         */
        @NotNull
        private static Decoded decode(@NotNull final byte[] data) {
            final Decoder decoder = new Decoder(data);
            final int scopeCount = decoder.bounded(7) + 1;
            final ResolutionPolicy<GraphFixtures.Label> policy =
                    ScopeGraphDifferentialTest.randomPolicy(new Random(decoder.bounded(256)));
            final List<DeclarationDefinition> declarations = new ArrayList<>();
            for (int scope = 0; scope < scopeCount; scope++) {
                final int count = decoder.bounded(3);
                for (int declaration = 0; declaration < count; declaration++) {
                    declarations.add(new DeclarationDefinition(
                            scope,
                            NAMES.get(decoder.bounded(NAMES.size())),
                            NAMESPACES.get(decoder.bounded(NAMESPACES.size())),
                            decoder.bounded(scopeCount)));
                }
            }
            final List<EdgeDefinition> edges = new ArrayList<>();
            final int edgeCount = decoder.bounded(15);
            for (int edge = 0; edge < edgeCount; edge++) {
                edges.add(new EdgeDefinition(
                        decoder.bounded(scopeCount),
                        GraphFixtures.Label.values()[decoder.bounded(3)],
                        decoder.bounded(scopeCount)));
            }
            final List<DeferredDefinition> deferred = new ArrayList<>();
            final int deferredCount = decoder.bounded(5);
            for (int edge = 0; edge < deferredCount; edge++) {
                deferred.add(new DeferredDefinition(
                        decoder.bounded(scopeCount),
                        GraphFixtures.Label.values()[decoder.bounded(3)],
                        NAMES.get(decoder.bounded(NAMES.size()))));
            }
            return new Decoded(
                    scopeCount,
                    policy,
                    declarations,
                    edges,
                    deferred,
                    decoder.bounded(16) + 1);
        }

        /**
         * Consumes one unsigned byte modulo a positive bound, returning zero past end of input.
         *
         * @param bound the positive exclusive bound
         * @return the bounded value
         */
        private int bounded(final int bound) {
            if (this.index >= this.data.length) {
                return 0;
            }
            return Byte.toUnsignedInt(this.data[this.index++]) % bound;
        }

    }

    /**
     * Completed fuzz build with the deferred identifiers used to create it.
     *
     * @param result the completed graph-build result
     * @param deferredIds identifiers in declaration order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Built(@NotNull BuildResult<GraphFixtures.Decl, GraphFixtures.Label> result,
            @NotNull List<DeferredEdgeId> deferredIds) {
    }

    /**
     * Decoded graph definition.
     *
     * @param scopeCount scope count
     * @param policy resolution policy
     * @param declarations declaration definitions
     * @param edges static edge definitions
     * @param deferred deferred edge definitions
     * @param maxFixpointIterations bounded deferred-edge fixpoint pass limit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Decoded(int scopeCount,
            @NotNull ResolutionPolicy<GraphFixtures.Label> policy,
            @NotNull List<DeclarationDefinition> declarations,
            @NotNull List<EdgeDefinition> edges,
            @NotNull List<DeferredDefinition> deferred,
            int maxFixpointIterations) {

        /**
         * Returns the decoded element counts.
         *
         * @return the shape summary
         */
        @NotNull
        private Shape shape() {
            return new Shape(
                    this.scopeCount,
                    this.declarations.size(),
                    this.edges.size(),
                    this.deferred.size(),
                    this.maxFixpointIterations);
        }
    }

    /**
     * Decoded declaration definition.
     *
     * @param scope declaring scope
     * @param name symbol name
     * @param namespace symbol namespace
     * @param body module body or harmless body for another namespace
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DeclarationDefinition(int scope,
            @NotNull Name name,
            @NotNull GraphFixtures.Ns namespace,
            int body) {
    }

    /**
     * Decoded static edge definition.
     *
     * @param from source scope
     * @param label edge label
     * @param target target scope
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record EdgeDefinition(int from, @NotNull GraphFixtures.Label label, int target) {
    }

    /**
     * Decoded deferred edge definition.
     *
     * @param from source scope
     * @param label edge label
     * @param name module name to resolve
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DeferredDefinition(int from,
            @NotNull GraphFixtures.Label label,
            @NotNull Name name) {
    }

    /**
     * Decoded seed shape.
     *
     * @param scopes scope count
     * @param declarations declaration count
     * @param edges static edge count
     * @param deferred deferred edge count
     * @param maxFixpointIterations configured deferred-edge pass limit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Shape(int scopes, int declarations, int edges, int deferred, int maxFixpointIterations) {
    }
}
