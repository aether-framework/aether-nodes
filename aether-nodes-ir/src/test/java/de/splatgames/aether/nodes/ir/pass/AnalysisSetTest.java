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

package de.splatgames.aether.nodes.ir.pass;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies structural analysis-set values and their predefined CFG name.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AnalysisSetTest {

    @Test
    @DisplayName("the CFG set and an independently named set compare structurally")
    void comparesCfgSetByName() {
        final AnalysisSet named = AnalysisSet.named("cfg-shape");

        assertAll(
                () -> assertThat(AnalysisSet.CFG_SHAPE.name()).isEqualTo("cfg-shape"),
                () -> assertThat(named).isEqualTo(AnalysisSet.CFG_SHAPE),
                () -> assertThat(named.hashCode()).isEqualTo(AnalysisSet.CFG_SHAPE.hashCode()),
                () -> assertThat(named.toString()).isEqualTo("cfg-shape"),
                () -> assertThat(named).isNotSameAs(AnalysisSet.CFG_SHAPE));
    }

    @Test
    @DisplayName("named rejects null and blank names")
    void rejectsInvalidNames() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AnalysisSet.named(null))
                        .withMessage("name"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> AnalysisSet.named(""))
                        .withMessage("analysis set name must not be blank"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> AnalysisSet.named("  "))
                        .withMessage("analysis set name must not be blank"));
    }

    @Test
    @DisplayName("shared-prefix names distribute across distinct hashes")
    void hashesSharedPrefixesApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 64; index++) {
            hashes.add(AnalysisSet.named("set-" + index).hashCode());
        }

        assertThat(hashes).hasSize(64);
    }
}
