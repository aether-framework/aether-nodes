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

package de.splatgames.aether.nodes.preprocess;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies include-edge invariants, equality, and deterministic hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludeEdgeTest {

    /**
     * Shared directive anchor for compact edge fixtures.
     */
    private static final Span DIRECTIVE = Span.of(0, 1, 3);

    /**
     * Shared canonical target for compact edge fixtures.
     */
    private static final ResourceId TARGET = ResourceId.parse("mem:/x");

    /**
     * Shared entered source id for compact edge fixtures.
     */
    private static final SourceId UNIT = SourceId.of(1);

    @Test
    @DisplayName("every edge kind accepts exactly its documented target and unit shape")
    void acceptsValidShapes() {
        final List<IncludeEdge> edges = List.of(
                new IncludeEdge(DIRECTIVE, "x", TARGET, UNIT, IncludeEdgeKind.ENTERED),
                new IncludeEdge(DIRECTIVE, "x", TARGET, UNIT, IncludeEdgeKind.CACHED),
                new IncludeEdge(DIRECTIVE, "x", TARGET, null, IncludeEdgeKind.SKIPPED_GUARDED),
                new IncludeEdge(DIRECTIVE, "x", TARGET, null, IncludeEdgeKind.SKIPPED_ONCE),
                new IncludeEdge(DIRECTIVE, "x", null, null, IncludeEdgeKind.FAILED),
                new IncludeEdge(DIRECTIVE, "x", TARGET, null, IncludeEdgeKind.FAILED));

        assertAll(
                () -> assertThat(edges).hasSize(6),
                () -> assertThat(edges.stream().map(IncludeEdge::hashCode).distinct()).hasSize(6));
    }

    @Test
    @DisplayName("edge kinds reject contradictory target or unit components")
    void rejectsInvalidShapes() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new IncludeEdge(
                                DIRECTIVE, "x", TARGET, null, IncludeEdgeKind.ENTERED))
                        .withMessage("ENTERED requires non-null unit, got null"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new IncludeEdge(
                                DIRECTIVE, "x", null, UNIT, IncludeEdgeKind.CACHED))
                        .withMessage("CACHED requires non-null target, got null"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new IncludeEdge(
                                DIRECTIVE, "x", TARGET, UNIT, IncludeEdgeKind.SKIPPED_GUARDED))
                        .withMessage("SKIPPED_GUARDED requires null unit, got #1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new IncludeEdge(
                                DIRECTIVE, "x", TARGET, UNIT, IncludeEdgeKind.SKIPPED_ONCE))
                        .withMessage("SKIPPED_ONCE requires null unit, got #1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new IncludeEdge(
                                DIRECTIVE, "x", TARGET, UNIT, IncludeEdgeKind.FAILED))
                        .withMessage("FAILED requires null unit, got #1"));
    }

    @Test
    @DisplayName("required reference components reject null")
    void rejectsRequiredNullComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IncludeEdge(null, "x", TARGET, UNIT, IncludeEdgeKind.ENTERED))
                        .withMessage("directive"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IncludeEdge(DIRECTIVE, null, TARGET, UNIT, IncludeEdgeKind.ENTERED))
                        .withMessage("request"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IncludeEdge(DIRECTIVE, "x", TARGET, UNIT, null))
                        .withMessage("kind"));
    }

    @Test
    @DisplayName("hashing uses the frozen kind ordinal and stable source values")
    void hashesDeterministically() {
        final IncludeEdge edge = new IncludeEdge(DIRECTIVE, "x", TARGET, UNIT, IncludeEdgeKind.ENTERED);
        final IncludeEdge equal = new IncludeEdge(DIRECTIVE, "x", TARGET, UNIT, IncludeEdgeKind.ENTERED);
        final IncludeEdge cached = new IncludeEdge(DIRECTIVE, "x", TARGET, UNIT, IncludeEdgeKind.CACHED);

        assertAll(
                () -> assertThat(edge.hashCode()).isEqualTo(-624_382_250),
                () -> assertThat(edge).isEqualTo(equal),
                () -> assertThat(edge.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(edge.hashCode()).isNotEqualTo(cached.hashCode()));
    }
}
