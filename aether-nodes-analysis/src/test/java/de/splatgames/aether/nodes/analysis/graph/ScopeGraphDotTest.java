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
import de.splatgames.aether.nodes.analysis.Namespace;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic scope-graph DOT output and escaping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeGraphDotTest {

    @Test
    @DisplayName("DOT output follows scope, declaration, label and edge insertion order")
    void writesGoldenGraph() throws IOException {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId root = builder.newScope("root");
        final ScopeId util = builder.newScope("util");
        final ScopeId main = builder.newScope("main");
        builder.declare(root, GraphFixtures.declaration("util", GraphFixtures.Ns.MODULE, 0, util));
        builder.declare(util, GraphFixtures.value("max"));
        builder.edge(util, GraphFixtures.Label.PARENT, root);
        builder.edge(main, GraphFixtures.Label.PARENT, root);
        builder.edge(main, GraphFixtures.Label.STAR_IMPORT, util);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();
        final StringBuilder out = new StringBuilder();

        graph.writeDot(out);

        assertThat(out).hasToString("""
                digraph scopes {
                  s0 [label="0 root\\nMODULE util"];
                  s1 [label="1 util\\nVALUE max"];
                  s2 [label="2 main"];
                  s1 -> s0 [label="PARENT"];
                  s2 -> s0 [label="PARENT"];
                  s2 -> s1 [label="STAR_IMPORT"];
                }
                """);
    }

    @Test
    @DisplayName("DOT output escapes text, marks contexts and contains namespace callback failures")
    void escapesLabelsAndContainsNamespaceFailures() throws IOException {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class, GraphFixtures.HYGIENE);
        final ScopeId scope = builder.newScope("quote\" slash\\\r\n\u0001");
        builder.declare(scope, GraphFixtures.declaration("x", new ThrowingNamespace(), 7, null));
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();
        final StringBuilder out = new StringBuilder();

        graph.writeDot(out);

        assertThat(out).hasToString("""
                digraph scopes {
                  s0 [label="0 quote\\" slash\\\\\\n?\\n? x #7"];
                }
                """);
    }

    @Test
    @DisplayName("an empty graph has only the DOT header and footer")
    void writesEmptyGraph() throws IOException {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();
        final StringBuilder out = new StringBuilder();

        graph.writeDot(out);

        assertAll(
                () -> assertThat(out).hasToString("digraph scopes {\n}\n"),
                () -> assertThat(graph).hasToString(
                        "ScopeGraph[labels=Label, scopes=0, edges=0, declarations=0]"));
    }

    @Test
    @DisplayName("DOT output rejects a null appendable by parameter name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullOutput() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeGraph<GraphFixtures.Decl, GraphFixtures.Label> graph = builder.build().graph();

        assertThatNullPointerException().isThrownBy(() -> graph.writeDot(null))
                .withMessage("out");
    }

    /**
     * Namespace whose display name callback fails.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingNamespace implements Namespace {

        /**
         * Creates the stateless namespace.
         */
        private ThrowingNamespace() {
        }

        /**
         * Throws to test callback containment.
         *
         * @return no name
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public String name() {
            throw new IllegalStateException("namespace name failed");
        }

        /**
         * Returns a stable fixture identity string.
         *
         * @return the fixture name
         */
        @NotNull
        @Override
        public String toString() {
            return Name.of("throwing").text();
        }
    }
}
