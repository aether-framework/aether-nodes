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

package de.splatgames.aether.nodes.lex.literal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the closed floating-point result model and component invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FloatResultTest {

    @Test
    @DisplayName("the permitted result set is frozen in exhaustive-switch order")
    void pinsPermittedSubclasses() {
        assertThat(FloatResult.class.getPermittedSubclasses()).containsExactly(
                FloatResult.Value.class,
                FloatResult.OutOfRange.class,
                FloatResult.Malformed.class);
    }

    @Test
    @DisplayName("floating problem constants are frozen in declaration order")
    void pinsProblems() {
        assertThat(FloatResult.Problem.values()).containsExactly(
                FloatResult.Problem.EMPTY,
                FloatResult.Problem.INVALID_DIGIT,
                FloatResult.Problem.MISPLACED_SEPARATOR,
                FloatResult.Problem.MISSING_EXPONENT_DIGITS,
                FloatResult.Problem.HEX_NOT_ALLOWED);
    }

    @Test
    @DisplayName("value accepts positive zero and rejects non-finite or signed values")
    void validatesValues() {
        assertAll(
                () -> assertThat(new FloatResult.Value(0.0).value()).isZero(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new FloatResult.Value(Double.NaN))
                        .withMessage("value must be finite and not negative: NaN"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new FloatResult.Value(Double.POSITIVE_INFINITY))
                        .withMessage("value must be finite and not negative: Infinity"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new FloatResult.Value(-1.0))
                        .withMessage("value must be finite and not negative: -1.0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new FloatResult.Value(-0.0))
                        .withMessage("value must be finite and not negative: -0.0"));
    }

    @Test
    @DisplayName("negative offsets and null problems are rejected in component order")
    void validatesFailureComponents() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new FloatResult.OutOfRange(true, -1))
                        .withMessage("offset must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new FloatResult.Malformed(-1, FloatResult.Problem.EMPTY))
                        .withMessage("offset must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new FloatResult.Malformed(-1, null))
                        .withMessage("offset must not be negative: -1"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new FloatResult.Malformed(0, null))
                        .withMessage("problem"));
    }

    @Test
    @DisplayName("records retain structural equality and the standard text form")
    void hasRecordValueSemantics() {
        final FloatResult.Value value = new FloatResult.Value(1.5);

        assertAll(
                () -> assertThat(value).isEqualTo(new FloatResult.Value(1.5)),
                () -> assertThat(value.hashCode()).isEqualTo(new FloatResult.Value(1.5).hashCode()),
                () -> assertThat(value.toString()).isEqualTo("Value[value=1.5]"));
    }
}
