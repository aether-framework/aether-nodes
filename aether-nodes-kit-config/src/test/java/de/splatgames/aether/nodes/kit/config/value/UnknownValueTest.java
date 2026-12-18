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

package de.splatgames.aether.nodes.kit.config.value;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies unavailable and poisoned unknown values and proof-independent comparison.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnknownValueTest {

    @Test
    @DisplayName("unpoisoned factory retains its reason")
    void createsUnpoisonedValue() {
        final UnknownValue value = UnknownValue.of("environment unavailable");

        assertAll(
                () -> assertThat(value.reason()).isEqualTo("environment unavailable"),
                () -> assertThat(value.poison()).isNull(),
                () -> assertThat(value.isPoisoned()).isFalse(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> UnknownValue.of(null))
                        .withMessage("reason"));
    }

    @Test
    @DisplayName("poisoned factory uses the standard reason and accepts only real proofs")
    void createsPoisonedValue() {
        final ErrorReported proof = Diagnostics.create().error("x");
        final UnknownValue value = UnknownValue.poisoned(proof);

        assertAll(
                () -> assertThat(value.reason()).isEqualTo("poisoned by an earlier error"),
                () -> assertThat(value.poison()).isSameAs(proof),
                () -> assertThat(value.isPoisoned()).isTrue(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> UnknownValue.poisoned(null))
                        .withMessage("proof"));
    }

    @Test
    @DisplayName("proofs from different collectors compare equal by proof type")
    void comparesProofsStructurally() {
        final UnknownValue first = UnknownValue.poisoned(Diagnostics.create().error("first"));
        final UnknownValue second = UnknownValue.poisoned(Diagnostics.create().error("second"));

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first.sameAs(second)).isTrue(),
                () -> assertThat(first.sameAs(UnknownValue.of(first.reason()))).isFalse());
    }
}
