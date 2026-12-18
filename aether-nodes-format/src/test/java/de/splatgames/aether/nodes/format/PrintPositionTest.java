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

package de.splatgames.aether.nodes.format;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable print coordinates and non-negative bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PrintPositionTest {

    @Test
    @DisplayName("coordinates reject a negative component with its exact name")
    void coordinatesRejectNegativeValues() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PrintPosition(-1, 0, 0))
                        .withMessage("offset must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PrintPosition(0, -1, 0))
                        .withMessage("line must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PrintPosition(0, 0, -1))
                        .withMessage("column must not be negative: -1"));
    }

    @Test
    @DisplayName("coordinates retain record value semantics")
    void coordinatesAreRecordValues() {
        final PrintPosition first = new PrintPosition(4, 1, 2);
        final PrintPosition equal = new PrintPosition(4, 1, 2);
        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).hasToString("PrintPosition[offset=4, line=1, column=2]"));
    }
}
