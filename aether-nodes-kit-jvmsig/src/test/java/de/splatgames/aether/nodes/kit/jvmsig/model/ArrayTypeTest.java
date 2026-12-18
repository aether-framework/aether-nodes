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

package de.splatgames.aether.nodes.kit.jvmsig.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies array flattening, dimension limits, erasure, and structural value operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ArrayTypeTest {

    @Test
    @DisplayName("array dimensions accept 255 and reject both neighboring invalid values")
    void dimensionsEnforceJvmLimit() {
        final ArrayType maximal = new ArrayType(PrimitiveType.INT, 255);

        assertAll(
                () -> assertThat(maximal.descriptorString()).isEqualTo("[".repeat(255) + "I"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ArrayType(PrimitiveType.INT, 0))
                        .withMessage("array dimensions must be within [1, 255]: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ArrayType(PrimitiveType.INT, 256))
                        .withMessage("array dimensions must be within [1, 255]: 256"));
    }

    @Test
    @DisplayName("array factory flattens dimensions and detects long totals without overflow")
    void factoryFlattensWithoutOverflow() {
        final ArrayType twoHundred = ArrayType.of(PrimitiveType.INT, 200);
        final ArrayType maximal = ArrayType.of(twoHundred, 55);

        assertAll(
                () -> assertThat(maximal.dimensions()).isEqualTo(255),
                () -> assertThat(maximal.component()).isSameAs(PrimitiveType.INT),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ArrayType.of(twoHundred, 56))
                        .withMessage("array dimensions must be within [1, 255]: 256"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ArrayType.of(twoHundred, Integer.MAX_VALUE))
                        .withMessage("array dimensions must be within [1, 255]: 2147483847"));
    }

    @Test
    @DisplayName("canonical constructor rejects nested arrays and factory reports how to flatten them")
    void canonicalConstructorRejectsNestedArray() {
        final ArrayType one = ArrayType.of(PrimitiveType.INT, 1);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ArrayType(one, 1))
                .withMessage("array component must not be an array type: [I");
    }

    @Test
    @DisplayName("void and null are never array components")
    void invalidComponentsAreRejected() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ArrayType.of(PrimitiveType.VOID, 1))
                        .withMessage("void cannot be an array component"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ArrayType.of(null, 1))
                        .withMessage("component"));
    }

    @Test
    @DisplayName("type-variable arrays separate erased descriptors from generic signatures")
    void typeVariableArraySeparatesErasureAndSignature() {
        final ArrayType array = ArrayType.of(
                new TypeVariable("T", ClassDesc.of("java.lang.Comparable")), 2);

        assertAll(
                () -> assertThat(array.descriptorString()).isEqualTo("[[Ljava/lang/Comparable;"),
                () -> assertThat(array.erasure().descriptorString()).isEqualTo("[[Ljava/lang/Comparable;"),
                () -> assertThat(array.signatureString()).isEqualTo("[[TT;"),
                () -> assertThat(array.isGeneric()).isTrue());
    }

    @Test
    @DisplayName("array equality, hash, and rendering use complete signatures")
    void arrayValueOperationsUseSignature() {
        final ArrayType first = ArrayType.of(PrimitiveType.INT, 2);
        final ArrayType same = ArrayType.of(PrimitiveType.INT, 2);
        final ArrayType different = ArrayType.of(PrimitiveType.INT, 1);

        assertAll(
                () -> assertThat(first).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo(different),
                () -> assertThat(first.hashCode()).isEqualTo("[[I".hashCode()),
                () -> assertThat(first.toString()).isEqualTo("ArrayType[[[I]"));
    }
}
