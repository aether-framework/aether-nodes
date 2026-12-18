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

package de.splatgames.aether.nodes.ir.structure;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies dense structured label identifiers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LabelIdTest {

    @Test
    @DisplayName("negative label indices are rejected")
    void rejectsNegativeIndex() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new LabelId(-1))
                .withMessage("label index must not be negative: -1");
    }

    @Test
    @DisplayName("natural ordering follows the numeric index")
    void comparesByIndex() {
        assertThat(new LabelId(2).compareTo(new LabelId(7))).isNegative();
        assertThat(new LabelId(7).compareTo(new LabelId(2))).isPositive();
        assertThat(new LabelId(7).compareTo(new LabelId(7))).isZero();
    }

    @Test
    @DisplayName("comparison rejects a null identifier")
    void compareRejectsNull() {
        assertThatNullPointerException()
                .isThrownBy(() -> new LabelId(0).compareTo(null))
                .withMessage("other");
    }

    @Test
    @DisplayName("equality hashing and text use the dense index")
    void valueOperationsUseIndex() {
        assertThat(new LabelId(7))
                .isEqualTo(new LabelId(7))
                .isNotEqualTo(new LabelId(8))
                .hasSameHashCodeAs(new LabelId(7))
                .hasToString("L7");
    }

    @Test
    @DisplayName("one thousand dense labels have distinct hashes")
    void denseLabelsHashApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(new LabelId(index).hashCode());
        }
        assertThat(hashes).hasSize(1_000);
    }
}
