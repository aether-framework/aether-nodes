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

import de.splatgames.aether.nodes.kit.jvmsig.model.MethodModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable descriptor, signature, exception, and parameter-name views of method models.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CompiledMethodTest {

    @Test
    @DisplayName("accessors preserve nullable names and derive validated descriptor views")
    void exposesDerivedViews() {
        final MethodModel model = MethodModel.builder(PrimitiveType.VOID)
                .name("f")
                .parameter(PrimitiveType.LONG, null)
                .parameter(de.splatgames.aether.nodes.kit.jvmsig.model.ClassType.of(ConstantDescs.CD_String), "text")
                .exception(de.splatgames.aether.nodes.kit.jvmsig.model.ClassType.of(
                        ClassDesc.of("java.io.IOException")))
                .build();
        final CompiledMethod compiled = new CompiledMethod(model);

        assertAll(
                () -> assertThat(compiled.model()).isSameAs(model),
                () -> assertThat(compiled.name()).isEqualTo("f"),
                () -> assertThat(compiled.isConstructor()).isFalse(),
                () -> assertThat(compiled.isVarargs()).isFalse(),
                () -> assertThat(compiled.descriptor()).isEqualTo("(JLjava/lang/String;)V"),
                () -> assertThat(compiled.methodTypeDesc().descriptorString()).isEqualTo(compiled.descriptor()),
                () -> assertThat(compiled.signatureAttribute()).isNull(),
                () -> assertThat(compiled.genericSignature()).isEqualTo("(JLjava/lang/String;)V"),
                () -> assertThat(compiled.methodSignature().signatureString()).isEqualTo(compiled.genericSignature()),
                () -> assertThat(compiled.methodSignature()).isNotSameAs(compiled.methodSignature()),
                () -> assertThat(compiled.exceptionTypes()).extracting(ClassDesc::descriptorString)
                        .containsExactly("Ljava/io/IOException;"),
                () -> assertThat(compiled.parameterNames()).containsExactly(null, "text"),
                () -> assertThat(compiled.parameterSlots()).isEqualTo(3),
                () -> assertThat(compiled.toString()).isEqualTo("CompiledMethod[f (JLjava/lang/String;)V]"));
    }

    @Test
    @DisplayName("equality and hash code delegate to the complete method model")
    void providesModelValueSemantics() {
        final CompiledMethod integer = new CompiledMethod(MethodModel.builder(PrimitiveType.VOID)
                .parameter(PrimitiveType.INT, "value").build());
        final CompiledMethod equal = new CompiledMethod(MethodModel.builder(PrimitiveType.VOID)
                .parameter(PrimitiveType.INT, "value").build());
        final CompiledMethod different = new CompiledMethod(MethodModel.builder(PrimitiveType.VOID)
                .parameter(PrimitiveType.LONG, "value").build());

        assertAll(
                () -> assertThat(integer).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(integer).isNotEqualTo(different),
                () -> assertThat(integer.hashCode()).isNotEqualTo(different.hashCode()));
    }

    @Test
    @DisplayName("constructor rejects a null model")
    void rejectsNullModel() {
        assertThatNullPointerException().isThrownBy(() -> new CompiledMethod(null)).withMessage("model");
    }
}
