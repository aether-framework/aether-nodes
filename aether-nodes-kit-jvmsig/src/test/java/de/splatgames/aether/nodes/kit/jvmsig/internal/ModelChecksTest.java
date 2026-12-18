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

package de.splatgames.aether.nodes.kit.jvmsig.internal;

import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeArgument;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeVariable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic duplicate-name and type-variable erasure checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModelChecksTest {

    @Test
    @DisplayName("the first duplicate formal name in declaration order is reported")
    void reportsFirstDuplicateName() {
        final List<TypeParameter> parameters = List.of(
                TypeParameter.unbounded("T"),
                TypeParameter.unbounded("U"),
                TypeParameter.unbounded("T"),
                TypeParameter.unbounded("U"));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> ModelChecks.requireDistinctTypeParameters(parameters))
                .withMessage("duplicate type parameter T");
    }

    @Test
    @DisplayName("bounds are checked before roots and in declaration order")
    void consistencyUsesDocumentedWalkOrder() {
        final TypeVariable wrongT = new TypeVariable("T", ConstantDescs.CD_Number);
        final TypeVariable wrongU = new TypeVariable("U", ConstantDescs.CD_Exception);
        final ClassDesc comparable = ClassDesc.of("java.lang.Comparable");
        final TypeParameter t = new TypeParameter(
                "T",
                ClassType.of(ConstantDescs.CD_Object),
                List.of(ClassType.parameterized(comparable, TypeArgument.exact(wrongT))));
        final TypeParameter u = TypeParameter.unbounded("U");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> ModelChecks.requireConsistentTypeVariables(
                        List.of(t, u), List.of(wrongU)))
                .withMessage("type variable T has erasure Ljava/lang/Number; "
                        + "but its type parameter erases to Ljava/lang/Object;");
    }

    @Test
    @DisplayName("roots are checked in declaration order")
    void consistencyChecksRootsInDeclarationOrder() {
        final TypeVariable wrongT = new TypeVariable("T", ConstantDescs.CD_Number);
        final TypeVariable wrongU = new TypeVariable("U", ConstantDescs.CD_Exception);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> ModelChecks.requireConsistentTypeVariables(
                        List.of(TypeParameter.unbounded("T"), TypeParameter.unbounded("U")),
                        List.of(wrongU, wrongT)))
                .withMessage("type variable U has erasure Ljava/lang/Exception; "
                        + "but its type parameter erases to Ljava/lang/Object;");
    }

    @Test
    @DisplayName("outer types are checked before their type arguments")
    void consistencyChecksOuterBeforeArguments() {
        final TypeVariable wrongT = new TypeVariable("T", ConstantDescs.CD_Number);
        final TypeVariable wrongU = new TypeVariable("U", ConstantDescs.CD_Exception);
        final ClassType outer = ClassType.parameterized(
                ClassDesc.of("E"), TypeArgument.exact(wrongT));
        final ClassType member = ClassType.member(outer, "Inner", TypeArgument.exact(wrongU));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> ModelChecks.requireConsistentTypeVariables(
                        List.of(TypeParameter.unbounded("T"), TypeParameter.unbounded("U")), List.of(member)))
                .withMessage("type variable T has erasure Ljava/lang/Number; "
                        + "but its type parameter erases to Ljava/lang/Object;");
    }

    @Test
    @DisplayName("all declaration names are registered before a forward bound is checked")
    void forwardDeclarationReferenceUsesKnownErasure() {
        final TypeParameter t = new TypeParameter(
                "T", new TypeVariable("U", ConstantDescs.CD_Object), List.of());
        final TypeParameter u = TypeParameter.unbounded("U");

        assertThatCode(() -> ModelChecks.requireConsistentTypeVariables(
                List.of(t, u), List.<JvmType>of())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("variables from enclosing declarations are ignored")
    void enclosingVariablesAreIgnored() {
        final TypeVariable classVariable = new TypeVariable("K", ConstantDescs.CD_Number);

        assertAll(
                () -> assertThatCode(() -> ModelChecks.requireConsistentTypeVariables(
                        List.of(), List.of(classVariable))).doesNotThrowAnyException(),
                () -> assertThatCode(() -> ModelChecks.requireDistinctTypeParameters(List.of()))
                        .doesNotThrowAnyException());
    }
}
