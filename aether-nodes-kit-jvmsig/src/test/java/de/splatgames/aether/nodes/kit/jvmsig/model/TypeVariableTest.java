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

import java.lang.constant.ConstantDescs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies type-variable validation, erasure semantics, and deterministic value operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeVariableTest {

    @Test
    @DisplayName("type variables expose their supplied erasure and generic signature")
    void typeVariablesExposeErasureAndSignature() {
        final TypeVariable variable = new TypeVariable("T", ConstantDescs.CD_Object);

        assertAll(
                () -> assertThat(variable.descriptorString()).isEqualTo("Ljava/lang/Object;"),
                () -> assertThat(variable.signatureString()).isEqualTo("TT;"),
                () -> assertThat(variable.erasure()).isEqualTo(ConstantDescs.CD_Object),
                () -> assertThat(variable.isGeneric()).isTrue(),
                () -> assertThat(variable.toString())
                        .isEqualTo("TypeVariable[TT; erasure=Ljava/lang/Object;]"));
    }

    @Test
    @DisplayName("type-variable names and erasures use shared validation")
    void invalidNameAndErasureAreRejected() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TypeVariable("", ConstantDescs.CD_Object))
                        .withMessage("type variable name must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TypeVariable("T;X", ConstantDescs.CD_Object))
                        .withMessage("type variable name must not contain ';': T;X"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TypeVariable("T", ConstantDescs.CD_int))
                        .withMessage("type variable erasure must be a class or interface type: I"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TypeVariable(null, ConstantDescs.CD_Object))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TypeVariable("T", null))
                        .withMessage("erasure"));
    }

    @Test
    @DisplayName("equality includes erasure while signature hashes intentionally collide")
    void equalityIncludesErasureButHashUsesSignature() {
        final TypeVariable object = new TypeVariable("T", ConstantDescs.CD_Object);
        final TypeVariable number = new TypeVariable("T", ConstantDescs.CD_Number);
        final TypeVariable same = new TypeVariable("T", ConstantDescs.CD_Object);

        assertAll(
                () -> assertThat(object).isEqualTo(same).isNotEqualTo(number),
                () -> assertThat(object.hashCode()).isEqualTo("TT;".hashCode()),
                () -> assertThat(object.hashCode()).isEqualTo(number.hashCode()));
    }
}
