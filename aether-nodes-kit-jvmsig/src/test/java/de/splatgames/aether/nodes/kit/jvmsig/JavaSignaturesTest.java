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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the level-one Java-like signature facade.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JavaSignaturesTest {

    @Test
    @DisplayName("facade returns constant and string descriptor views")
    void returnsDescriptorViews() {
        assertAll(
                () -> assertThat(JavaSignatures.methodType(
                        "void onPacket(String channel, byte[] payload)").descriptorString())
                        .isEqualTo("(Ljava/lang/String;[B)V"),
                () -> assertThat(JavaSignatures.methodDescriptor("long size(int[] values)"))
                        .isEqualTo("([I)J"),
                () -> assertThat(JavaSignatures.classDesc("int[]").descriptorString()).isEqualTo("[I"),
                () -> assertThat(JavaSignatures.fieldDescriptor("String")).isEqualTo("Ljava/lang/String;"));
    }

    @Test
    @DisplayName("facade exposes try results and ignores warnings in throwing forms")
    void exposesResultsAndIgnoresWarnings() {
        final SignatureResult<CompiledType> warning = JavaSignatures.tryType("com.acme.Foo");

        assertAll(
                () -> assertThat(warning.diagnostics().codeIds()).containsExactly("AN1076"),
                () -> assertThat(warning.value()).isNotNull(),
                () -> assertThat(JavaSignatures.fieldDescriptor("com.acme.Foo"))
                        .isEqualTo("Lcom/acme/Foo;"),
                () -> assertThat(JavaSignatures.tryMethod("void f() ").value()).isNotNull());
    }

    @Test
    @DisplayName("facade converts diagnostic errors to InvalidSignatureException")
    void throwsForInvalidText() {
        assertThatThrownBy(() -> JavaSignatures.method("void onPacket(Strin c)"))
                .isInstanceOf(InvalidSignatureException.class)
                .hasMessage("<signature>:1:15: error[AN1075]: cannot resolve type `Strin`");
    }

    @Test
    @DisplayName("facade renders constant descriptors as Java-like text")
    void rendersJavaLikeText() {
        assertAll(
                () -> assertThat(JavaSignatures.toJavaLike(
                        MethodTypeDesc.ofDescriptor("([[Ljava/lang/String;J)V")))
                        .isEqualTo("void (String[][], long)"),
                () -> assertThat(JavaSignatures.toJavaLike(
                        MethodTypeDesc.ofDescriptor("(Ljava/lang/String;[B)V")))
                        .isEqualTo("void (String, byte[])"),
                () -> assertThat(JavaSignatures.toJavaLike(
                        ClassDesc.ofDescriptor("Ljava/util/Map$Entry;")))
                        .isEqualTo("java.util.Map.Entry"),
                () -> assertThat(JavaSignatures.toJavaLike(
                        ClassDesc.ofDescriptor("LOuter$1Local;")))
                        .isEqualTo("Outer$1Local"));
    }

    @Test
    @DisplayName("facade reference arguments reject null")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> JavaSignatures.methodType(null))
                        .withMessage("signature"),
                () -> assertThatNullPointerException().isThrownBy(() -> JavaSignatures.methodDescriptor(null))
                        .withMessage("signature"),
                () -> assertThatNullPointerException().isThrownBy(() -> JavaSignatures.classDesc(null))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> JavaSignatures.fieldDescriptor(null))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> JavaSignatures.method(null))
                        .withMessage("signature"),
                () -> assertThatNullPointerException().isThrownBy(() -> JavaSignatures.tryMethod(null))
                        .withMessage("signature"),
                () -> assertThatNullPointerException().isThrownBy(() -> JavaSignatures.tryType(null))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        JavaSignatures.toJavaLike((MethodTypeDesc) null)).withMessage("descriptor"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        JavaSignatures.toJavaLike((ClassDesc) null)).withMessage("type"));
    }
}
