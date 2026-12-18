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
 * Verifies exact and wildcard type-argument factories, validation, signatures, and values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeArgumentTest {

    @Test
    @DisplayName("factories produce each JVMS argument signature")
    void factoriesProduceArgumentSignatures() {
        final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
        final TypeArgument unbounded = TypeArgument.unbounded();
        final TypeArgument upper = TypeArgument.extendsBound(ClassType.of(ConstantDescs.CD_Number));
        final TypeArgument lower = TypeArgument.superBound(t);
        final TypeArgument array = TypeArgument.exact(ArrayType.of(PrimitiveType.INT, 1));

        assertAll(
                () -> assertThat(unbounded.signatureString()).isEqualTo("*"),
                () -> assertThat(upper.signatureString()).isEqualTo("+Ljava/lang/Number;"),
                () -> assertThat(lower.signatureString()).isEqualTo("-TT;"),
                () -> assertThat(array.signatureString()).isEqualTo("[I"),
                () -> assertThat(unbounded.toString()).isEqualTo("Wildcard[*]"),
                () -> assertThat(TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)).toString())
                        .isEqualTo("Exact[Ljava/lang/String;]"));
    }

    @Test
    @DisplayName("primitive exact arguments and wildcard bounds are rejected")
    void primitiveArgumentsAreRejected() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TypeArgument.exact(PrimitiveType.INT))
                        .withMessage("type argument must be a reference type: int"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TypeArgument.Wildcard(WildcardKind.SUPER, PrimitiveType.INT))
                        .withMessage("wildcard bound must be a reference type: int"));
    }

    @Test
    @DisplayName("wildcard kind and bound presence must agree")
    void wildcardKindAndBoundMustAgree() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TypeArgument.Wildcard(
                                WildcardKind.UNBOUNDED, ClassType.of(ConstantDescs.CD_String)))
                        .withMessage("unbounded wildcard must not have a bound"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TypeArgument.Wildcard(WildcardKind.EXTENDS, null))
                        .withMessage("bounded wildcard needs a bound"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TypeArgument.Wildcard(null, null))
                        .withMessage("kind"));
    }

    @Test
    @DisplayName("factories reject null reference arguments")
    void factoriesRejectNull() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TypeArgument.exact(null))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TypeArgument.extendsBound(null))
                        .withMessage("bound"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TypeArgument.superBound(null))
                        .withMessage("bound"));
    }

    @Test
    @DisplayName("unbounded factory returns distinct but equal values")
    void unboundedFactoryReturnsFreshValues() {
        final TypeArgument first = TypeArgument.unbounded();
        final TypeArgument second = TypeArgument.unbounded();

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first).isEqualTo(second).hasSameHashCodeAs(second));
    }
}
