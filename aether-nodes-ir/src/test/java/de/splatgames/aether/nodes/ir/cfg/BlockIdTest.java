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
 * Verifies dense block identifier contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BlockIdTest {

    @Test
    @DisplayName("negative indices are rejected with an actionable message")
    void rejectsNegativeIndex() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new BlockId(-1))
                .withMessage("block index must not be negative: -1");
    }

    @Test
    @DisplayName("natural order, equality and null rejection follow the numeric index")
    void ordersByIndex() {
        final BlockId one = new BlockId(1);
        final BlockId seven = new BlockId(7);

        assertAll(
                () -> assertThat(one.compareTo(seven)).isNegative(),
                () -> assertThat(seven.compareTo(one)).isPositive(),
                () -> assertThat(one.compareTo(new BlockId(1))).isZero(),
                () -> assertThat(one).isEqualTo(new BlockId(1)),
                () -> assertThatNullPointerException().isThrownBy(() -> one.compareTo(null)));
    }

    @Test
    @DisplayName("text and hash codes are stable literals")
    void rendersAndHashesByIndex() {
        assertAll(
                () -> assertThat(new BlockId(0).toString()).isEqualTo("bb0"),
                () -> assertThat(new BlockId(7).toString()).isEqualTo("bb7"),
                () -> assertThat(new BlockId(0).hashCode()).isZero(),
                () -> assertThat(new BlockId(1).hashCode()).isOne(),
                () -> assertThat(new BlockId(7).hashCode()).isEqualTo(7),
                () -> assertThat(new BlockId(Integer.MAX_VALUE).hashCode())
                        .isEqualTo(Integer.MAX_VALUE));
    }

    @Test
    @DisplayName("dense identifiers have distinct hash codes")
    void hashesDenseRangeWithoutCollisions() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 4_096; index++) {
            hashes.add(new BlockId(index).hashCode());
        }
        assertThat(hashes).hasSize(4_096);
    }
}
