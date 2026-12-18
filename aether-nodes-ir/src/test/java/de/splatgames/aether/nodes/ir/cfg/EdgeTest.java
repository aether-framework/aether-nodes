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

package de.splatgames.aether.nodes.ir.cfg;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies predecessor-edge value contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EdgeTest {

    @Test
    @DisplayName("null endpoints and negative successor positions are rejected")
    void rejectsInvalidComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Edge(null, 0, new BlockId(1)))
                        .withMessage("from"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Edge(new BlockId(0), 0, null))
                        .withMessage("to"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Edge(new BlockId(0), -1, new BlockId(1)))
                        .withMessage("successor index must not be negative: -1"));
    }

    @Test
    @DisplayName("successor positions distinguish parallel edges in equality and hashing")
    void distinguishesParallelEdges() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 256; index++) {
            hashes.add(new Edge(new BlockId(1), index, new BlockId(2)).hashCode());
        }

        assertAll(
                () -> assertThat(new Edge(new BlockId(1), 0, new BlockId(2)))
                        .isNotEqualTo(new Edge(new BlockId(1), 1, new BlockId(2))),
                () -> assertThat(hashes).hasSize(256));
    }
}
