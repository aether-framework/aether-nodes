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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deferred-edge build-result accessors, validation and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuildResultTest {

    @Test
    @DisplayName("result accessors retain resolved and unresolved edges in registration order")
    void exposesBuildOutcome() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId first = builder.newScope("first");
        final ScopeId second = builder.newScope("second");
        final DeferredEdgeId resolved = builder.deferredEdge(
                first, GraphFixtures.Label.PARENT, view -> second);
        final DeferredEdgeId unresolved = builder.deferredEdge(
                first, GraphFixtures.Label.STAR_IMPORT, view -> null);

        final BuildResult<GraphFixtures.Decl, GraphFixtures.Label> result = builder.build();

        assertAll(
                () -> assertThat(result.graph().scopeCount()).isEqualTo(2),
                () -> assertThat(result.deferredEdgeCount()).isEqualTo(2),
                () -> assertThat(result.target(resolved)).isEqualTo(second),
                () -> assertThat(result.target(unresolved)).isNull(),
                () -> assertThat(result.unresolved()).containsExactly(unresolved),
                () -> assertThat(result.unstable()).isEmpty(),
                () -> assertThat(result.iterations()).isEqualTo(2),
                () -> assertThat(result.iterationLimitReached()).isFalse(),
                () -> assertThat(result).hasToString(
                        "BuildResult[scopes=2, deferred=2, unresolved=1, unstable=0, "
                                + "iterations=2, limitReached=false]"));
    }

    @Test
    @DisplayName("target checks null and unknown identifiers with literal diagnostics")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesTargetIdentifier() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");
        final DeferredEdgeId edge = builder.deferredEdge(
                scope, GraphFixtures.Label.PARENT, view -> null);
        final BuildResult<GraphFixtures.Decl, GraphFixtures.Label> result = builder.build();

        assertAll(
                () -> assertThat(edge.index()).isZero(),
                () -> assertThatNullPointerException().isThrownBy(() -> result.target(null))
                        .withMessage("edge"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> result.target(new DeferredEdgeId(1)))
                        .withMessage("unknown deferred edge 1; the builder created 1"));
    }

    @Test
    @DisplayName("deferred outcome lists are immutable")
    void returnsImmutableLists() {
        final ScopeGraph.Builder<GraphFixtures.Decl, GraphFixtures.Label> builder =
                ScopeGraph.builder(GraphFixtures.Label.class);
        final ScopeId scope = builder.newScope("scope");
        final DeferredEdgeId edge = builder.deferredEdge(
                scope, GraphFixtures.Label.PARENT, view -> null);
        final BuildResult<GraphFixtures.Decl, GraphFixtures.Label> result = builder.build();

        assertAll(
                () -> assertThat(edge.index()).isZero(),
                () -> assertThatThrownBy(result.unresolved()::clear)
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(result.unstable()::clear)
                        .isInstanceOf(UnsupportedOperationException.class));
    }
}
