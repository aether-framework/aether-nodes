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
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies formal type-parameter bounds, erasures, signatures, and defensive copies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeParameterTest {

    @Test
    @DisplayName("unbounded parameter writes an explicit Object class bound")
    void unboundedParameterUsesObjectBound() {
        final TypeParameter parameter = TypeParameter.unbounded("T");

        assertAll(
                () -> assertThat(parameter.signatureString()).isEqualTo("T:Ljava/lang/Object;"),
                () -> assertThat(parameter.erasure()).isEqualTo(ConstantDescs.CD_Object),
                () -> assertThat(parameter.toString())
                        .isEqualTo("TypeParameter[T:Ljava/lang/Object;]"));
    }

    @Test
    @DisplayName("class and interface bounds retain declaration order")
    void classAndInterfaceBoundsRetainOrder() {
        final TypeParameter parameter = new TypeParameter(
                "X",
                ClassType.of(ConstantDescs.CD_Number),
                List.of(ClassType.of(ClassDesc.of("java.lang.Runnable"))));

        assertAll(
                () -> assertThat(parameter.signatureString())
                        .isEqualTo("X:Ljava/lang/Number;:Ljava/lang/Runnable;"),
                () -> assertThat(parameter.erasure()).isEqualTo(ConstantDescs.CD_Number));
    }

    @Test
    @DisplayName("interface-first bounds write the double-colon form and erase to the first interface")
    void interfaceFirstBoundsUseDoubleColon() {
        final ClassDesc comparable = ClassDesc.of("java.lang.Comparable");
        final TypeVariable t = new TypeVariable("T", comparable);
        final TypeParameter parameter = new TypeParameter(
                "T",
                null,
                List.of(
                        ClassType.parameterized(comparable, TypeArgument.exact(t)),
                        ClassType.of(ClassDesc.of("java.io.Serializable"))));

        assertAll(
                () -> assertThat(parameter.signatureString())
                        .isEqualTo("T::Ljava/lang/Comparable<TT;>;:Ljava/io/Serializable;"),
                () -> assertThat(parameter.erasure()).isEqualTo(comparable));
    }

    @Test
    @DisplayName("a type-variable class bound writes one colon and uses that variable's erasure")
    void typeVariableClassBoundUsesVariableErasure() {
        final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
        final TypeParameter parameter = new TypeParameter("U", t, List.of());

        assertAll(
                () -> assertThat(parameter.signatureString()).isEqualTo("U:TT;"),
                () -> assertThat(parameter.erasure()).isEqualTo(ConstantDescs.CD_Object));
    }

    @Test
    @DisplayName("missing and structurally impossible bound combinations are rejected")
    void invalidBoundsAreRejected() {
        final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
        final ClassType runnable = ClassType.of(ClassDesc.of("java.lang.Runnable"));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TypeParameter("T", null, List.of()))
                        .withMessage("type parameter T needs a class bound or at least one interface bound"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TypeParameter("U", t, List.of(runnable)))
                        .withMessage("type parameter U bounded by a type variable cannot have further bounds"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TypeParameter("T", PrimitiveType.INT, List.of()))
                        .withMessage("class bound must be a class type or a type variable: int"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TypeParameter(
                                "T", ArrayType.of(PrimitiveType.INT, 1), List.of()))
                        .withMessage("class bound must be a class type or a type variable: [I"));
    }

    @Test
    @DisplayName("interface bounds are copied, unmodifiable, and null-checked by index")
    void interfaceBoundsAreDefensive() {
        final List<ClassType> source = new ArrayList<>();
        source.add(ClassType.of(ClassDesc.of("java.lang.Runnable")));
        final TypeParameter parameter = new TypeParameter("T", null, source);
        source.clear();
        final List<ClassType> withNull = new ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertThat(parameter.interfaceBounds()).hasSize(1),
                () -> assertThatExceptionOfType(UnsupportedOperationException.class)
                        .isThrownBy(() -> parameter.interfaceBounds().clear()),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TypeParameter("T", null, withNull))
                        .withMessage("interfaceBounds[0]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TypeParameter("T", null, null))
                        .withMessage("interfaceBounds"));
    }

    @Test
    @DisplayName("formal parameter equality and hashes include the complete signature")
    void valueOperationsUseCompleteSignature() {
        final TypeParameter first = TypeParameter.unbounded("T");
        final TypeParameter same = TypeParameter.unbounded("T");
        final TypeParameter different = TypeParameter.unbounded("U");

        assertAll(
                () -> assertThat(first).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo(different),
                () -> assertThat(first.hashCode()).isEqualTo("T:Ljava/lang/Object;".hashCode()));
    }
}
