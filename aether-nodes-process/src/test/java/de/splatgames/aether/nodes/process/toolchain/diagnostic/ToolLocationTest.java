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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies tool-location invariants, value semantics and bounded text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ToolLocationTest {

    @Test
    @DisplayName("rejects absent and invalid components")
    void rejectsInvalidComponents() {
        assertThatNullPointerException()
                .isThrownBy(() -> new ToolLocation(null, 0, 0, 0, 0, ToolLocation.ColumnKind.UNKNOWN))
                .withMessageContaining("file");
        assertThatNullPointerException()
                .isThrownBy(() -> new ToolLocation("x", 0, 0, 0, 0, null))
                .withMessageContaining("columnKind");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ToolLocation.of("", 1, 1, ToolLocation.ColumnKind.BYTE));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ToolLocation("x", -1, 0, 0, 0, ToolLocation.ColumnKind.BYTE));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ToolLocation("x", 0, 1, 0, 0, ToolLocation.ColumnKind.BYTE));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ToolLocation("x", 0, 0, 1, 0, ToolLocation.ColumnKind.BYTE));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ToolLocation("x", 3, 1, 2, 2, ToolLocation.ColumnKind.BYTE));
    }

    @Test
    @DisplayName("creates point locations and renders only reported coordinates")
    void createsAndRendersPointLocations() {
        assertThat(ToolLocation.of("k1", 12, 7, ToolLocation.ColumnKind.BYTE))
                .isEqualTo(new ToolLocation("k1", 12, 7, 0, 0, ToolLocation.ColumnKind.BYTE))
                .hasToString("k1:12:7");
        assertThat(ToolLocation.of("k1", 12, 0, ToolLocation.ColumnKind.UNKNOWN)).hasToString("k1:12");
        assertThat(ToolLocation.of("k1", 0, 0, ToolLocation.ColumnKind.UNKNOWN)).hasToString("k1");
    }

    @Test
    @DisplayName("uses deterministic component equality and hash values")
    void usesDeterministicValueSemantics() {
        final ToolLocation first = ToolLocation.of("k1", 12, 7, ToolLocation.ColumnKind.BYTE);
        final ToolLocation second = ToolLocation.of("k1", 12, 7, ToolLocation.ColumnKind.BYTE);

        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(-458_925_239);
    }

    @Test
    @DisplayName("spreads a dense line-column grid across hash buckets")
    void spreadsDenseCoordinateGrid() {
        final Set<Integer> hashes = new HashSet<>();
        for (int line = 1; line <= 200; line++) {
            for (int column = 1; column <= 200; column++) {
                hashes.add(ToolLocation.of("same", line, column, ToolLocation.ColumnKind.BYTE).hashCode());
            }
        }

        assertThat(hashes).hasSizeGreaterThan(39_000);
    }
}
