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
 * Verifies binary64 equality, sameness, NaN, infinities, and signed zero.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FloatValueTest {

    @Test
    @DisplayName("NaN values compare equal and the two signed zeros remain distinct")
    void followsDoubleCompareSemantics() {
        final FloatValue nan = FloatValue.of(Double.NaN);
        final FloatValue anotherNan = FloatValue.of(Double.longBitsToDouble(0x7FF8000000000001L));
        final FloatValue positiveZero = FloatValue.of(0.0);
        final FloatValue negativeZero = FloatValue.of(-0.0);

        assertAll(
                () -> assertThat(nan).isEqualTo(anotherNan),
                () -> assertThat(nan.sameAs(anotherNan)).isTrue(),
                () -> assertThat(nan.hashCode()).isEqualTo(anotherNan.hashCode()),
                () -> assertThat(positiveZero).isNotEqualTo(negativeZero),
                () -> assertThat(positiveZero.sameAs(negativeZero)).isFalse(),
                () -> assertThat(FloatValue.of(Double.POSITIVE_INFINITY).value()).isPositive(),
                () -> assertThat(FloatValue.of(Double.NEGATIVE_INFINITY).value()).isNegative());
    }
}
