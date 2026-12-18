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

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies path-step value semantics and deterministic hash distribution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResolutionStepTest {

    @Test
    @DisplayName("resolution steps compare scope values and enum labels")
    void comparesComponents() {
        final ResolutionStep<GraphFixtures.Label> step = new ResolutionStep<>(
                new ScopeId(3), GraphFixtures.Label.STAR_IMPORT, new ScopeId(7));

        assertAll(
                () -> assertThat(step).isEqualTo(new ResolutionStep<>(
                        new ScopeId(3), GraphFixtures.Label.STAR_IMPORT, new ScopeId(7))),
                () -> assertThat(step).isNotEqualTo(new ResolutionStep<>(
                        new ScopeId(4), GraphFixtures.Label.STAR_IMPORT, new ScopeId(7))),
                () -> assertThat(step).isNotEqualTo(new ResolutionStep<>(
                        new ScopeId(3), GraphFixtures.Label.PARENT, new ScopeId(7))),
                () -> assertThat(step).isNotEqualTo(new ResolutionStep<>(
                        new ScopeId(3), GraphFixtures.Label.STAR_IMPORT, new ScopeId(8))),
                () -> assertThat(step).isNotEqualTo("step"),
                () -> assertThat(step.hashCode()).isEqualTo(-1_238_277_445),
                () -> assertThat(step).hasToString(
                        "ResolutionStep[from=ScopeId[index=3], label=STAR_IMPORT, to=ScopeId[index=7]]"));
    }

    @Test
    @DisplayName("resolution steps reject every null component by its component name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ResolutionStep<GraphFixtures.Label>(
                                null, GraphFixtures.Label.PARENT, new ScopeId(0)))
                        .withMessage("from"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ResolutionStep<GraphFixtures.Label>(
                                new ScopeId(0), null, new ScopeId(1)))
                        .withMessage("label"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ResolutionStep<GraphFixtures.Label>(
                                new ScopeId(0), GraphFixtures.Label.PARENT, null))
                        .withMessage("to"));
    }

    @Test
    @DisplayName("mixed hashes distinguish nearly every small scope grid and label")
    void distributesAcrossScopeGrid() {
        final Set<Integer> hashes = new HashSet<>();
        for (int from = 0; from < 100; from++) {
            for (int to = 0; to < 100; to++) {
                for (final GraphFixtures.Label label : GraphFixtures.Label.values()) {
                    hashes.add(new ResolutionStep<>(new ScopeId(from), label, new ScopeId(to)).hashCode());
                }
            }
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(29_900);
    }
}
