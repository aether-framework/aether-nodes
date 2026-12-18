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

package de.splatgames.aether.nodes.diagnostic.code;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies inclusive numeric range validation and containment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeRangeTest {

    @Test
    @DisplayName("contains includes both endpoints and excludes neighboring values")
    void containsInclusiveEndpoints() {
        final CodeRange range = new CodeRange(10, 20, "test");

        assertAll(
                () -> assertThat(range.contains(9)).isFalse(),
                () -> assertThat(range.contains(10)).isTrue(),
                () -> assertThat(range.contains(20)).isTrue(),
                () -> assertThat(range.contains(21)).isFalse());
    }

    @Test
    @DisplayName("construction rejects invalid endpoints and categories")
    void validatesConstruction() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new CodeRange(0, 1, "x")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new CodeRange(1, 10_000, "x")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new CodeRange(2, 1, "x")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new CodeRange(1, 1, " ")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CodeRange(1, 1, "x".repeat(121))),
                () -> assertThatNullPointerException().isThrownBy(() -> new CodeRange(1, 1, null))
                        .withMessage("category"));
    }
}
