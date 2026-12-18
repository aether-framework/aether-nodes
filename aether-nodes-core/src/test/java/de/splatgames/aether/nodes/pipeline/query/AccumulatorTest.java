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

package de.splatgames.aether.nodes.pipeline.query;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies accumulator identity, names and dense indices.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AccumulatorTest {

    @Test
    @DisplayName("accumulators are identity families with distinct indices")
    void identityFamilies() {
        final Accumulator<String> first = Accumulator.of("notes");
        final Accumulator<String> second = Accumulator.of("notes");

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first.name()).isEqualTo("notes"),
                () -> assertThat(second.index()).isGreaterThan(first.index()),
                () -> assertThat(first.toString()).isEqualTo("Accumulator[notes]"),
                () -> assertThat(Accumulator.DIAGNOSTICS.name()).isEqualTo("diagnostics"));
    }

    @Test
    @DisplayName("accumulator names reject null and blank text")
    void rejectsInvalidNames() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Accumulator.of(null)).withMessage("name"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Accumulator.of(" "))
                        .withMessage("an accumulator name must not be blank"));
    }
}
