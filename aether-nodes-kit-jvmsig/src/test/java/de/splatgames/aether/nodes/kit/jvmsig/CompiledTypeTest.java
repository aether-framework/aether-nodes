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

package de.splatgames.aether.nodes.kit.jvmsig;

import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeArgument;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ConstantDescs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable field and standalone type descriptor views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CompiledTypeTest {

    @Test
    @DisplayName("raw and generic types expose descriptor and Signature attribute views")
    void exposesDescriptorViews() {
        final CompiledType raw = new CompiledType(PrimitiveType.INT, null);
        final ClassType genericType = ClassType.parameterized(
                ConstantDescs.CD_List, TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));
        final CompiledType generic = new CompiledType(genericType, "names");

        assertAll(
                () -> assertThat(raw.name()).isNull(),
                () -> assertThat(raw.descriptor()).isEqualTo("I"),
                () -> assertThat(raw.signatureAttribute()).isNull(),
                () -> assertThat(generic.type()).isSameAs(genericType),
                () -> assertThat(generic.name()).isEqualTo("names"),
                () -> assertThat(generic.descriptor()).isEqualTo("Ljava/util/List;"),
                () -> assertThat(generic.classDesc().descriptorString()).isEqualTo(generic.descriptor()),
                () -> assertThat(generic.genericSignature()).isEqualTo("Ljava/util/List<Ljava/lang/String;>;"),
                () -> assertThat(generic.signatureAttribute()).isEqualTo(generic.genericSignature()),
                () -> assertThat(generic.toString()).isEqualTo("CompiledType[names Ljava/util/List;]"));
    }

    @Test
    @DisplayName("equality and hash code include type and optional field name")
    void providesStructuralValueSemantics() {
        final CompiledType first = new CompiledType(PrimitiveType.INT, "value");
        final CompiledType equal = new CompiledType(PrimitiveType.INT, "value");
        final CompiledType differentName = new CompiledType(PrimitiveType.INT, "other");
        final CompiledType differentType = new CompiledType(PrimitiveType.LONG, "value");

        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(differentName),
                () -> assertThat(first).isNotEqualTo(differentType),
                () -> assertThat(first.hashCode()).isNotEqualTo(differentType.hashCode()));
    }

    @Test
    @DisplayName("constructor rejects null and void types")
    void rejectsInvalidTypes() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new CompiledType(null, null))
                        .withMessage("type"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new CompiledType(
                        PrimitiveType.VOID, null)));
    }
}
