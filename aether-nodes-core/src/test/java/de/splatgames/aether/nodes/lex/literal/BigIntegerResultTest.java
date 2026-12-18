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

import java.math.BigInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the closed arbitrary-precision result model and component invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BigIntegerResultTest {

    @Test
    @DisplayName("the permitted result set is frozen in exhaustive-switch order")
    void pinsPermittedSubclasses() {
        assertThat(BigIntegerResult.class.getPermittedSubclasses()).containsExactly(
                BigIntegerResult.Value.class,
                BigIntegerResult.Overflow.class,
                BigIntegerResult.Malformed.class);
    }

    @Test
    @DisplayName("values are non-null and non-negative")
    void validatesValues() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new BigIntegerResult.Value(null))
                        .withMessage("value"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new BigIntegerResult.Value(BigInteger.valueOf(-1L)))
                        .withMessage("value must not be negative: -1"),
                () -> assertThat(new BigIntegerResult.Value(BigInteger.ZERO).value()).isEqualTo(BigInteger.ZERO));
    }

    @Test
    @DisplayName("negative offsets and null problems are rejected in component order")
    void validatesFailureComponents() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new BigIntegerResult.Overflow(-1))
                        .withMessage("offset must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new BigIntegerResult.Malformed(-1, IntegerResult.Problem.EMPTY))
                        .withMessage("offset must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new BigIntegerResult.Malformed(-1, null))
                        .withMessage("offset must not be negative: -1"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new BigIntegerResult.Malformed(0, null))
                        .withMessage("problem"));
    }

    @Test
    @DisplayName("records retain structural equality and text")
    void hasRecordValueSemantics() {
        final BigIntegerResult.Value value = new BigIntegerResult.Value(new BigInteger("12345678901234567890"));

        assertAll(
                () -> assertThat(value)
                        .isEqualTo(new BigIntegerResult.Value(new BigInteger("12345678901234567890"))),
                () -> assertThat(value.hashCode())
                        .isEqualTo(new BigIntegerResult.Value(new BigInteger("12345678901234567890")).hashCode()),
                () -> assertThat(new BigIntegerResult.Malformed(3, IntegerResult.Problem.EMPTY).toString())
                        .isEqualTo("Malformed[offset=3, problem=EMPTY]"));
    }
}
