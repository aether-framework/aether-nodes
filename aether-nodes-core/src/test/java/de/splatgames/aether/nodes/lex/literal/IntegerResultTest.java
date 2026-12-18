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
 * Verifies the closed bounded-integer result model and component invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IntegerResultTest {

    @Test
    @DisplayName("the permitted result set is frozen in exhaustive-switch order")
    void pinsPermittedSubclasses() {
        assertThat(IntegerResult.class.getPermittedSubclasses()).containsExactly(
                IntegerResult.Value.class,
                IntegerResult.Overflow.class,
                IntegerResult.Malformed.class);
    }

    @Test
    @DisplayName("integer problem constants are frozen in declaration order")
    void pinsProblems() {
        assertThat(IntegerResult.Problem.values()).containsExactly(
                IntegerResult.Problem.EMPTY,
                IntegerResult.Problem.INVALID_DIGIT,
                IntegerResult.Problem.MISPLACED_SEPARATOR);
    }

    @Test
    @DisplayName("negative offsets and null problems are rejected in component order")
    void validatesMalformedComponents() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new IntegerResult.Overflow(-1))
                        .withMessage("offset must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new IntegerResult.Malformed(-1, IntegerResult.Problem.EMPTY))
                        .withMessage("offset must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new IntegerResult.Malformed(-1, null))
                        .withMessage("offset must not be negative: -1"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IntegerResult.Malformed(0, null))
                        .withMessage("problem"));
    }

    @Test
    @DisplayName("records retain structural equality and their bounded text form")
    void hasRecordValueSemantics() {
        final IntegerResult.Malformed malformed =
                new IntegerResult.Malformed(3, IntegerResult.Problem.EMPTY);

        assertAll(
                () -> assertThat(malformed)
                        .isEqualTo(new IntegerResult.Malformed(3, IntegerResult.Problem.EMPTY)),
                () -> assertThat(malformed.hashCode())
                        .isEqualTo(new IntegerResult.Malformed(3, IntegerResult.Problem.EMPTY).hashCode()),
                () -> assertThat(malformed.toString()).isEqualTo("Malformed[offset=3, problem=EMPTY]"),
                () -> assertThat(new IntegerResult.Value(-1L).toString()).isEqualTo("Value[bits=-1]"));
    }
}
