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

/**
 * Verifies the frozen model sums and cross-form equality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmTypeTest {

    @Test
    @DisplayName("JVM type permits exactly the four published forms")
    void jvmTypePermitsExactlyFourForms() {
        assertThat(JvmType.class.getPermittedSubclasses()).containsExactlyInAnyOrder(
                PrimitiveType.class,
                ClassType.class,
                ArrayType.class,
                TypeVariable.class);
    }

    @Test
    @DisplayName("type argument permits exactly exact and wildcard forms")
    void typeArgumentPermitsExactlyTwoForms() {
        assertThat(TypeArgument.class.getPermittedSubclasses()).containsExactlyInAnyOrder(
                TypeArgument.Exact.class,
                TypeArgument.Wildcard.class);
    }

    @Test
    @DisplayName("different type forms remain unequal despite equal descriptors")
    void differentTypeFormsRemainUnequal() {
        final JvmType variable = new TypeVariable("T", ConstantDescs.CD_Object);
        final JvmType object = ClassType.of(ConstantDescs.CD_Object);

        assertThat(variable).isNotEqualTo(object);
    }
}
