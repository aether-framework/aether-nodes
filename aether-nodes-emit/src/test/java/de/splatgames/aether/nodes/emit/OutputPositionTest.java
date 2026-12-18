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

package de.splatgames.aether.nodes.emit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies generated output position values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OutputPositionTest {

    @Test
    @DisplayName("components retain independent zero-based coordinates")
    void retainsComponents() {
        final OutputPosition position = new OutputPosition(9, 2, 4);

        assertAll(
                () -> assertThat(position.offset()).isEqualTo(9),
                () -> assertThat(position.line()).isEqualTo(2),
                () -> assertThat(position.column()).isEqualTo(4),
                () -> assertThat(position).isEqualTo(new OutputPosition(9, 2, 4)));
    }

    @Test
    @DisplayName("every negative component is rejected independently")
    void rejectsNegativeComponents() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new OutputPosition(-1, 0, 0))
                        .withMessageContaining("offset"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new OutputPosition(0, -1, 0))
                        .withMessageContaining("line"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new OutputPosition(0, 0, -1))
                        .withMessageContaining("column"));
    }

    @Test
    @DisplayName("record equality and hashing include every output coordinate")
    void suppliesRecordValueSemantics() {
        final OutputPosition position = new OutputPosition(9, 2, 4);
        final OutputPosition equal = new OutputPosition(9, 2, 4);

        assertAll(
                () -> assertThat(position).isEqualTo(equal),
                () -> assertThat(position.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(position).isNotEqualTo(new OutputPosition(10, 2, 4)),
                () -> assertThat(position).isNotEqualTo(new OutputPosition(9, 3, 4)),
                () -> assertThat(position).isNotEqualTo(new OutputPosition(9, 2, 5)));
    }

    @Test
    @DisplayName("different offsets retain useful record hash dispersion")
    void hashesDifferentOffsetsApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int offset = 0; offset < 1_000; offset++) {
            hashes.add(new OutputPosition(offset, 0, 0).hashCode());
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }
}
