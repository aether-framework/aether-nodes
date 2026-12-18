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
 * Verifies the frozen value-definition hierarchy and record contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ValueDefTest {

    @Test
    @DisplayName("the permitted definition set is permanently parameter and result")
    void pinsPermittedSubclasses() {
        assertThat(ValueDef.class.getPermittedSubclasses())
                .containsExactlyInAnyOrder(ValueDef.Parameter.class, ValueDef.Result.class);
    }

    @Test
    @DisplayName("definition records reject null owners and negative positions")
    void rejectsInvalidComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ValueDef.Parameter(null, 0))
                        .withMessage("block"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ValueDef.Parameter(new BlockId(0), -1))
                        .withMessage("parameter index must not be negative: -1"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ValueDef.Result(null, 0))
                        .withMessage("instruction"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ValueDef.Result(new InstId(0), -1))
                        .withMessage("result index must not be negative: -1"));
    }

    @Test
    @DisplayName("definition positions contribute to hash distribution")
    void hashesPositionsApart() {
        final Set<Integer> parameterHashes = new HashSet<>();
        final Set<Integer> resultHashes = new HashSet<>();
        for (int index = 0; index < 256; index++) {
            parameterHashes.add(new ValueDef.Parameter(new BlockId(1), index).hashCode());
            resultHashes.add(new ValueDef.Result(new InstId(1), index).hashCode());
        }

        assertAll(
                () -> assertThat(parameterHashes).hasSize(256),
                () -> assertThat(resultHashes).hasSize(256));
    }
}
