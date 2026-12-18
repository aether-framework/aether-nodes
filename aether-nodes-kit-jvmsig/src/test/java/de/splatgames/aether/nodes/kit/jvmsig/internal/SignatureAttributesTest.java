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

import de.splatgames.aether.nodes.kit.jvmsig.ConstructorShape;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.Parameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeArgument;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeVariable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ConstantDescs;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies every independent javac Signature-attribute necessity trigger.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureAttributesTest {

    @Test
    @DisplayName("each method trigger independently requires a Signature attribute")
    void methodTriggersAreIndependent() {
        final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
        final ClassType genericList = ClassType.parameterized(
                ConstantDescs.CD_List, TypeArgument.exact(t));

        assertAll(
                () -> assertThat(SignatureAttributes.method(
                        List.of(), PrimitiveType.VOID, List.of(), List.of(), null)).isFalse(),
                () -> assertThat(SignatureAttributes.method(
                        List.of(TypeParameter.unbounded("T")),
                        PrimitiveType.VOID,
                        List.of(),
                        List.of(),
                        null)).isTrue(),
                () -> assertThat(SignatureAttributes.method(
                        List.of(), t, List.of(), List.of(), null)).isTrue(),
                () -> assertThat(SignatureAttributes.method(
                        List.of(),
                        PrimitiveType.VOID,
                        List.of(new Parameter(genericList, null)),
                        List.of(),
                        null)).isTrue(),
                () -> assertThat(SignatureAttributes.method(
                        List.of(), PrimitiveType.VOID, List.of(), List.of(t), null)).isTrue(),
                () -> assertThat(SignatureAttributes.method(
                        List.of(), PrimitiveType.VOID, List.of(), List.of(), ConstructorShape.ENUM)).isTrue());
    }

    @Test
    @DisplayName("class triggers are formal parameters, generic superclass, or generic interface")
    void classTriggersAreIndependent() {
        final ClassType object = ClassType.of(ConstantDescs.CD_Object);
        final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
        final ClassType genericList = ClassType.parameterized(
                ConstantDescs.CD_List, TypeArgument.exact(t));

        assertAll(
                () -> assertThat(SignatureAttributes.classHeader(List.of(), object, List.of())).isFalse(),
                () -> assertThat(SignatureAttributes.classHeader(
                        List.of(TypeParameter.unbounded("T")), object, List.of())).isTrue(),
                () -> assertThat(SignatureAttributes.classHeader(
                        List.of(), genericList, List.of())).isTrue(),
                () -> assertThat(SignatureAttributes.classHeader(
                        List.of(), object, List.of(genericList))).isTrue());
    }

    @Test
    @DisplayName("field rule exactly follows generic type containment")
    void fieldRuleFollowsGenericContainment() {
        assertAll(
                () -> assertThat(SignatureAttributes.field(PrimitiveType.INT)).isFalse(),
                () -> assertThat(SignatureAttributes.field(
                        new TypeVariable("T", ConstantDescs.CD_Object))).isTrue());
    }
}
