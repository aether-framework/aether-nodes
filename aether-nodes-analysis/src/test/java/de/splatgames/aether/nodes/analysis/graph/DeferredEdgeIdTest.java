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
 * Verifies deferred-edge identifiers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DeferredEdgeIdTest {

    @Test
    @DisplayName("deferred edge ids retain non-negative indices and generated value semantics")
    void retainsIndexAndValueSemantics() {
        final DeferredEdgeId id = new DeferredEdgeId(2);

        assertAll(
                () -> assertThat(id.index()).isEqualTo(2),
                () -> assertThat(id).isEqualTo(new DeferredEdgeId(2)).isNotEqualTo(new DeferredEdgeId(3)),
                () -> assertThat(id.hashCode()).isEqualTo(2),
                () -> assertThat(id).hasToString("DeferredEdgeId[index=2]"));
    }

    @Test
    @DisplayName("deferred edge ids reject negative indices with the literal value")
    void rejectsNegativeIndex() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DeferredEdgeId(-4))
                .withMessage("deferred edge index must not be negative: -4");
    }
}
