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
import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTimeout;

/**
 * Verifies iterative depth handling and collision-resistant declaration lookup at scale.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("scale")
class ScopeGraphScaleTest {

    /**
     * Nested-scope depth above a 256 KiB recursive-call limit.
     */
    private static final int DEEP_SCOPES = 10_000;

    /**
     * Number of deliberately same-hash names.
     */
    private static final int COLLIDING_NAMES = 32_768;

    /**
     * Number of same-slot declarations used to detect quadratic frozen promotion.
     */
    private static final int SAME_SLOT_OVERLOADS = 100_000;

    @Test
    @DisplayName("ten thousand nested scopes resolve, complete and retain paths on a small stack")
    void handlesTenThousandScopesIteratively() throws InterruptedException {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        ScopeId previous = builder.newScope("scope-0");
        final GraphFixtures.Decl rootX = GraphFixtures.value("x");
        builder.declare(previous, rootX);
        for (int index = 1; index < DEEP_SCOPES; index++) {
            final ScopeId current = builder.newScope("scope-" + index);
            builder.edge(current, GraphFixtures.Label.PARENT, previous);
            previous = current;
        }
        final ScopeId deepest = previous;
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(
                null,
                () -> verifyDeepGraph(graph, deepest, rootX),
                "scope-graph-depth",
                256L * 1024L);
        thread.setDaemon(true);
        thread.setUncaughtExceptionHandler((final Thread ignored, final Throwable throwable) -> failure.set(throwable));

        thread.start();
        final boolean completed = thread.join(Duration.ofSeconds(60));

        assertAll(
                () -> assertThat(completed).as("deep graph operations completed within ten seconds").isTrue(),
                () -> assertThat(failure.get()).isNull());
    }

    @Test
    @DisplayName("thirty-two thousand same-hash names retain near-constant lookup")
    void resistsNameHashCollisions() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");
        final List<Name> names = new ArrayList<>(COLLIDING_NAMES);
        for (int value = 0; value < COLLIDING_NAMES; value++) {
            final Name name = Name.of(collidingName(value));
            names.add(name);
            builder.declare(scope, new GraphFixtures.Decl(name, GraphFixtures.Ns.VALUE, 0, null));
        }
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertTimeout(Duration.ofSeconds(System.getenv("CI") == null ? 2 : 60), () -> {
            for (final Name name : names) {
                assertThat(graph.resolve(scope, name, GraphFixtures.Ns.VALUE, GraphFixtures.LEXICAL))
                        .isInstanceOf(Resolution.Found.class);
            }
        });
    }

    @Test
    @DisplayName("ten thousand scopes with one equal name retain scope-sensitive lookup")
    void indexesSameNameAcrossScopes() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final List<ScopeId> scopes = new ArrayList<>(DEEP_SCOPES);
        for (int index = 0; index < DEEP_SCOPES; index++) {
            final ScopeId scope = builder.newScope("scope-" + index);
            scopes.add(scope);
            builder.declare(scope, GraphFixtures.value("x"));
        }
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertTimeout(Duration.ofSeconds(System.getenv("CI") == null ? 2 : 60), () -> {
            for (final ScopeId scope : scopes) {
                assertThat(graph.resolve(scope, Name.of("x"), GraphFixtures.Ns.VALUE, GraphFixtures.LEXICAL))
                        .isInstanceOf(Resolution.Found.class);
            }
        });
    }

    @Test
    @DisplayName("one hundred thousand same-slot overloads freeze without quadratic copying")
    void freezesSameSlotOverloadsLinearly() {
        assertTimeout(Duration.ofSeconds(System.getenv("CI") == null ? 2 : 60), () -> {
            final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                    ScopeGraph.builder(GraphFixtures.Label.class);
            final ScopeId scope = builder.newScope("scope");
            for (int index = 0; index < SAME_SLOT_OVERLOADS; index++) {
                builder.declare(scope, GraphFixtures.declaration(
                        "f", GraphFixtures.Ns.FUNCTION, 0, null));
            }
            final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();
            assertThat(graph.declarationCount()).isEqualTo(SAME_SLOT_OVERLOADS);
        });
    }

    @Test
    @DisplayName("four thousand contexts for one name retain context-sensitive lookup")
    void indexesManySyntaxContexts() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class, GraphFixtures.HYGIENE);
        final ScopeId scope = builder.newScope("scope");
        for (int context = 1; context <= 4_096; context++) {
            builder.declare(scope, GraphFixtures.declaration(
                    "x", GraphFixtures.Ns.VALUE, context, null));
        }
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertTimeout(Duration.ofSeconds(System.getenv("CI") == null ? 2 : 60), () -> {
            for (int context = 1; context <= 4_096; context++) {
                final int expectedContext = context;
                final Resolution<GraphFixtures.Decl> resolution = graph.resolve(
                        scope, Name.of("x"), GraphFixtures.Ns.VALUE, context,
                        GraphFixtures.LEXICAL, null, Cancellation.NONE);
                assertThat(resolution).isInstanceOfSatisfying(
                        Resolution.Found.class,
                        found -> assertThat(found.symbol().syntaxContext()).isEqualTo(expectedContext));
            }
        });
    }

    /**
     * Runs all depth-sensitive operations inside the small-stack thread.
     *
     * @param graph the frozen deep graph
     * @param deepest the deepest lookup scope
     * @param rootX the expected declaration
     */
    private static void verifyDeepGraph(@NotNull final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph,
            @NotNull final ScopeId deepest,
            @NotNull final GraphFixtures.Decl rootX) {
        assertThat(graph.resolve(deepest, Name.of("x"), GraphFixtures.Ns.VALUE, GraphFixtures.LEXICAL))
                .isEqualTo(new Resolution.Found<>(rootX));
        assertThat(graph.visible(deepest, GraphFixtures.Ns.VALUE, GraphFixtures.LEXICAL))
                .containsExactly(rootX);
        final List<Candidate<GraphFixtures.Decl, GraphFixtures.Label>> candidates = graph.candidates(
                deepest, Name.of("x"), GraphFixtures.Ns.VALUE, 0, GraphFixtures.LEXICAL);
        assertAll(
                () -> assertThat(candidates).hasSize(1),
                () -> assertThat(candidates.getFirst().path()).hasSize(DEEP_SCOPES - 1),
                () -> assertThat(candidates.getFirst().toString()).contains("... 9983 more]"));
    }

    /**
     * Produces one of 32,768 distinct strings sharing the same {@link String#hashCode()}.
     *
     * @param value the fifteen-bit selector
     * @return a thirty-character colliding string
     */
    @NotNull
    private static String collidingName(final int value) {
        final StringBuilder result = new StringBuilder(30);
        for (int bit = 0; bit < 15; bit++) {
            result.append((value & (1 << bit)) == 0 ? "Aa" : "BB");
        }
        return result.toString();
    }
}
