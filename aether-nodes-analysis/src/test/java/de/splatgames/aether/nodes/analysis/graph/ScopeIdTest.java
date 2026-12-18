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
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies dense scope identifiers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeIdTest {

    @Test
    @DisplayName("scope ids retain non-negative indices and generated value semantics")
    void retainsIndexAndValueSemantics() {
        final ScopeId id = new ScopeId(3);

        assertAll(
                () -> assertThat(id.index()).isEqualTo(3),
                () -> assertThat(id).isEqualTo(new ScopeId(3)).isNotEqualTo(new ScopeId(4)),
                () -> assertThat(id.hashCode()).isEqualTo(3),
                () -> assertThat(id).hasToString("ScopeId[index=3]"));
    }

    @Test
    @DisplayName("scope ids reject negative indices with the literal value")
    void rejectsNegativeIndex() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ScopeId(-1))
                .withMessage("scope index must not be negative: -1");
    }
}
