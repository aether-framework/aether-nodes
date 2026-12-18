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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic completion over reachable scope and automaton states.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeGraphVisibleTest {

    @Test
    @DisplayName("completion discovers keys in DFS pre-order and resolves every key separately")
    void listsVisibleDeclarationsInDiscoveryOrder() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId start = builder.newScope("start");
        final ScopeId first = builder.newScope("first");
        final ScopeId second = builder.newScope("second");
        final GraphFixtures.Decl b = GraphFixtures.value("b");
        final GraphFixtures.Decl a = GraphFixtures.value("a");
        final GraphFixtures.Decl c = GraphFixtures.value("c");
        final GraphFixtures.Decl d = GraphFixtures.value("d");
        builder.declare(start, b);
        builder.declare(start, a);
        builder.declare(first, c);
        builder.declare(second, d);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, first);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, second);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertThat(graph.visible(start, GraphFixtures.Ns.VALUE, GraphFixtures.I_STAR))
                .containsExactly(b, a, c, d);
    }

    @Test
    @DisplayName("shadowed declarations do not reappear when their key is encountered downstream")
    void omitsShadowedDeclarations() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId start = builder.newScope("start");
        final ScopeId imported = builder.newScope("imported");
        final GraphFixtures.Decl localX = GraphFixtures.value("x");
        final GraphFixtures.Decl importedX = GraphFixtures.value("x");
        final GraphFixtures.Decl importedY = GraphFixtures.value("y");
        builder.declare(start, localX);
        builder.declare(imported, importedX);
        builder.declare(imported, importedY);
        builder.edge(start, GraphFixtures.Label.STAR_IMPORT, imported);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertThat(graph.visible(start, GraphFixtures.Ns.VALUE, GraphFixtures.I_STAR))
                .containsExactly(localX, importedY);
    }

    @Test
    @DisplayName("all-context completion distinguishes normalized hygiene contexts")
    void distinguishesSyntaxContexts() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class, GraphFixtures.HYGIENE);
        final ScopeId scope = builder.newScope("scope");
        final GraphFixtures.Decl first = GraphFixtures.declaration(
                "x", GraphFixtures.Ns.VALUE, 1, null);
        final GraphFixtures.Decl second = GraphFixtures.declaration(
                "x", GraphFixtures.Ns.VALUE, 2, null);
        builder.declare(scope, first);
        builder.declare(scope, second);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertAll(
                () -> assertThat(graph.visible(scope, GraphFixtures.Ns.VALUE, GraphFixtures.LEXICAL))
                        .containsExactly(first, second),
                () -> assertThat(graph.visible(
                        scope, GraphFixtures.Ns.VALUE, 1, GraphFixtures.LEXICAL, Cancellation.NONE))
                        .containsExactly(first),
                () -> assertThat(graph.visible(
                        scope, GraphFixtures.Ns.VALUE, 2, GraphFixtures.LEXICAL, Cancellation.NONE))
                        .containsExactly(second));
    }

    @Test
    @DisplayName("reachable product-state cycles terminate and do not duplicate completion entries")
    void terminatesOnCycles() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId first = builder.newScope("first");
        final ScopeId second = builder.newScope("second");
        final GraphFixtures.Decl x = GraphFixtures.value("x");
        builder.declare(second, x);
        builder.edge(first, GraphFixtures.Label.STAR_IMPORT, second);
        builder.edge(second, GraphFixtures.Label.STAR_IMPORT, first);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertThat(graph.visible(first, GraphFixtures.Ns.VALUE, GraphFixtures.I_STAR))
                .containsExactly(x);
    }

    @Test
    @DisplayName("completion results are immutable and cancellation is checked at entry")
    void returnsImmutableResultsAndHonoursCancellation() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");
        builder.declare(scope, GraphFixtures.value("x"));
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();
        final List<GraphFixtures.Decl> visible = graph.visible(
                scope, GraphFixtures.Ns.VALUE, GraphFixtures.LEXICAL);

        assertAll(
                () -> assertThatThrownBy(visible::clear)
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> graph.visible(
                                scope, GraphFixtures.Ns.VALUE, GraphFixtures.LEXICAL, () -> true))
                        .isInstanceOf(CancelledException.class));
    }
}
