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
 * Verifies parameter type and name validation plus deterministic value operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParameterTest {

    @Test
    @DisplayName("void parameters and forbidden name characters are rejected")
    void invalidParametersAreRejected() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Parameter(PrimitiveType.VOID, "x"))
                        .withMessage("void cannot be a parameter type"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Parameter(PrimitiveType.INT, "a;b"))
                        .withMessage("parameter name must not contain ';': a;b"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Parameter(null, "x"))
                        .withMessage("type"));
    }

    @Test
    @DisplayName("non-BMP names and absent names are accepted")
    void validNamesAreAccepted() {
        final Parameter named = new Parameter(PrimitiveType.INT, "𝔸");
        final Parameter unnamed = new Parameter(PrimitiveType.INT, null);

        assertAll(
                () -> assertThat(named.name()).isEqualTo("𝔸"),
                () -> assertThat(unnamed.name()).isNull(),
                () -> assertThat(unnamed.toString()).isEqualTo("Parameter[I]"));
    }

    @Test
    @DisplayName("parameter rendering and hashing use type signatures rather than enum identity")
    void renderingAndHashingUseTypeSignature() {
        final Parameter named = new Parameter(ClassType.of(ConstantDescs.CD_String), "s");
        final Parameter unnamedInt = new Parameter(PrimitiveType.INT, null);

        assertAll(
                () -> assertThat(named.toString()).isEqualTo("Parameter[Ljava/lang/String; s]"),
                () -> assertThat(unnamedInt.hashCode()).isEqualTo(2_263));
    }

    @Test
    @DisplayName("long parameter names are bounded in renderings")
    void longNamesAreBoundedInRenderings() {
        final Parameter parameter = new Parameter(PrimitiveType.INT, "a".repeat(1_000_000));

        assertThat(parameter.toString()).hasSizeLessThanOrEqualTo(272).contains("...");
    }

    @Test
    @DisplayName("parameter names participate in structural equality")
    void namesParticipateInEquality() {
        final Parameter first = new Parameter(ClassType.of(ConstantDescs.CD_String), "a");
        final Parameter same = new Parameter(ClassType.of(ConstantDescs.CD_String), "a");
        final Parameter different = new Parameter(ClassType.of(ConstantDescs.CD_String), "b");

        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo(different);
    }
}
