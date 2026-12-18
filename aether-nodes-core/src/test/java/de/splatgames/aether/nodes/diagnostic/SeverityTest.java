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

package de.splatgames.aether.nodes.diagnostic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies severity ordering, failure classification and stable labels.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SeverityTest {

    @Test
    @DisplayName("declaration order defines all severity comparisons")
    void comparesEverySeverityPair() {
        final Severity[] values = Severity.values();
        for (int left = 0; left < values.length; left++) {
            for (int right = 0; right < values.length; right++) {
                assertThat(values[left].isAtLeast(values[right])).isEqualTo(left >= right);
            }
        }
        assertThatNullPointerException().isThrownBy(() -> Severity.ERROR.isAtLeast(null)).withMessage("other");
    }

    @Test
    @DisplayName("only error and bug severities fail a result")
    void classifiesErrors() {
        assertAll(
                () -> assertThat(Severity.HINT.isError()).isFalse(),
                () -> assertThat(Severity.INFO.isError()).isFalse(),
                () -> assertThat(Severity.WARNING.isError()).isFalse(),
                () -> assertThat(Severity.ERROR.isError()).isTrue(),
                () -> assertThat(Severity.BUG.isError()).isTrue());
    }

    @Test
    @DisplayName("labels are stable renderer header words")
    void exposesStableLabels() {
        assertThat(Severity.values()).extracting(Severity::label)
                .containsExactly("hint", "info", "warning", "error", "internal error");
    }
}
