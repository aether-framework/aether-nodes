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

package de.splatgames.aether.nodes.preprocess.include;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies include-option defaults, validation, and deterministic hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludeOptionsTest {

    @Test
    @DisplayName("textual and structural factories return shared documented defaults")
    void returnsSharedDefaults() {
        final IncludeOptions textual = IncludeOptions.textual();
        final IncludeOptions structural = IncludeOptions.structural();

        assertAll(
                () -> assertThat(textual).isSameAs(IncludeOptions.textual()),
                () -> assertThat(textual.mode()).isSameAs(IncludeMode.TEXTUAL),
                () -> assertThat(textual.cyclePolicy()).isSameAs(TextualCyclePolicy.ERROR_ON_ACTIVE_STACK),
                () -> assertThat(textual.detectGuards()).isTrue(),
                () -> assertThat(textual.onceByDefault()).isFalse(),
                () -> assertThat(structural).isSameAs(IncludeOptions.structural()),
                () -> assertThat(structural.mode()).isSameAs(IncludeMode.STRUCTURAL),
                () -> assertThat(structural.cyclePolicy()).isSameAs(TextualCyclePolicy.ERROR_ON_ACTIVE_STACK),
                () -> assertThat(structural.detectGuards()).isFalse(),
                () -> assertThat(structural.onceByDefault()).isFalse());
    }

    @Test
    @DisplayName("every non-null component combination is accepted")
    void acceptsEveryCombination() {
        final IncludeOptions options = new IncludeOptions(
                IncludeMode.STRUCTURAL, TextualCyclePolicy.DEPTH_LIMITED, true, true);

        assertThat(options).isEqualTo(new IncludeOptions(
                IncludeMode.STRUCTURAL, TextualCyclePolicy.DEPTH_LIMITED, true, true));
    }

    @Test
    @DisplayName("enum components reject null by component name")
    void rejectsNullEnums() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IncludeOptions(
                                null, TextualCyclePolicy.ERROR_ON_ACTIVE_STACK, true, false))
                        .withMessage("mode"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IncludeOptions(IncludeMode.TEXTUAL, null, true, false))
                        .withMessage("cyclePolicy"));
    }

    @Test
    @DisplayName("hashes derive from enum ordinals rather than enum identities")
    void hashesDeterministically() {
        assertAll(
                () -> assertThat(IncludeOptions.textual().hashCode()).isEqualTo(69_189),
                () -> assertThat(IncludeOptions.structural().hashCode()).isEqualTo(39_584),
                () -> assertThat(IncludeOptions.textual().hashCode())
                        .isNotEqualTo(IncludeOptions.structural().hashCode()));
    }
}
