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

package de.splatgames.aether.nodes.kit.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies priority validation, total ordering, equality, and rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PriorityTest {

    @Test
    @DisplayName("default and force levels reject nonzero values")
    void validatesLevelValues() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Priority(Priority.Level.FORCE, 1))
                        .withMessage("priority value must be 0 for level FORCE, got 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Priority(Priority.Level.DEFAULT, -1))
                        .withMessage("priority value must be 0 for level DEFAULT, got -1"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Priority(null, 0))
                        .withMessage("level"));
    }

    @Test
    @DisplayName("natural order compares frozen level order before signed normal value")
    void comparesByLevelThenValue() {
        assertThat(Priority.LOWEST)
                .isLessThan(Priority.of(Integer.MIN_VALUE));
        assertThat(Priority.of(Integer.MIN_VALUE))
                .isLessThan(Priority.NORMAL);
        assertThat(Priority.NORMAL)
                .isLessThan(Priority.of(1));
        assertThat(Priority.of(1))
                .isLessThan(Priority.of(Integer.MAX_VALUE));
        assertThat(Priority.of(Integer.MAX_VALUE))
                .isLessThan(Priority.FORCE);
        assertThatNullPointerException()
                .isThrownBy(() -> Priority.NORMAL.compareTo(null))
                .withMessage("other");
    }

    @Test
    @DisplayName("normal constant equals a normal zero record")
    void normalConstantUsesRecordEquality() {
        final Priority normal = new Priority(Priority.Level.NORMAL, 0);

        assertAll(
                () -> assertThat(Priority.NORMAL).isEqualTo(normal),
                () -> assertThat(Priority.NORMAL.hashCode()).isEqualTo(normal.hashCode()),
                () -> assertThat(Priority.NORMAL).isNotSameAs(normal));
    }

    @Test
    @DisplayName("hashing uses stable level ordinals rather than enum identities")
    void hashesFromLevelOrdinals() {
        assertAll(
                () -> assertThat(Priority.LOWEST.hashCode()).isZero(),
                () -> assertThat(Priority.NORMAL.hashCode()).isEqualTo(31),
                () -> assertThat(Priority.of(-9).hashCode()).isEqualTo(22),
                () -> assertThat(Priority.FORCE.hashCode()).isEqualTo(62));
    }

    @Test
    @DisplayName("text rendering distinguishes levels and includes normal values")
    void rendersPriorities() {
        assertAll(
                () -> assertThat(Priority.LOWEST).hasToString("DEFAULT"),
                () -> assertThat(Priority.NORMAL).hasToString("NORMAL(0)"),
                () -> assertThat(Priority.of(-5)).hasToString("NORMAL(-5)"),
                () -> assertThat(Priority.FORCE).hasToString("FORCE"));
    }
}
