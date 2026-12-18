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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies signed 64-bit value construction and comparison.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IntegerValueTest {

    @Test
    @DisplayName("factory retains the complete signed long range")
    void retainsLongRange() {
        final IntegerValue minimum = IntegerValue.of(Long.MIN_VALUE);
        final IntegerValue maximum = IntegerValue.of(Long.MAX_VALUE);

        assertAll(
                () -> assertThat(minimum.value()).isEqualTo(Long.MIN_VALUE),
                () -> assertThat(maximum.value()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(minimum.sameAs(IntegerValue.of(Long.MIN_VALUE))).isTrue(),
                () -> assertThat(minimum.sameAs(maximum)).isFalse());
    }
}
