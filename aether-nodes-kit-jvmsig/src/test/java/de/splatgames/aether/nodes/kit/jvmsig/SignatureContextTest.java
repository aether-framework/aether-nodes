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

import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies declaring-class context levels, validation, and immutable snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureContextTest {

    @Test
    @DisplayName("the shared empty context has no declaring or enclosing state")
    void exposesEmptyContext() {
        final SignatureContext context = SignatureContext.none();

        assertAll(
                () -> assertThat(context.declaringClass()).isNull(),
                () -> assertThat(context.classTypeParameterTexts()).isEmpty(),
                () -> assertThat(context.resolvedClassTypeParameters()).isEmpty(),
                () -> assertThat(context.staticMember()).isFalse(),
                () -> assertThat(context.constructorShape()).isNull(),
                () -> assertThat(context.outerClass()).isNull(),
                () -> assertThat(SignatureContext.none()).isSameAs(context),
                () -> assertThat(SignatureContext.builder().build()).isNotSameAs(context));
    }

    @Test
    @DisplayName("text and resolved levels remain aligned in declaring-to-enclosing order")
    void alignsTextAndResolvedLevels() {
        final TypeParameter resolved = TypeParameter.unbounded("R");
        final SignatureContext context = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lp/Outer$Inner;"))
                .classTypeParameters("<I>", "")
                .classTypeParameters(List.of(resolved))
                .staticMember(true)
                .constructorShape(ConstructorShape.INNER)
                .outerClass(ClassDesc.ofDescriptor("Lp/Outer;"))
                .build();

        assertAll(
                () -> assertThat(context.classTypeParameterTexts()).containsExactly("<I>", "", ""),
                () -> assertThat(context.resolvedClassTypeParameters()).containsExactly(
                        List.of(), List.of(), List.of(resolved)),
                () -> assertThat(context.staticMember()).isTrue(),
                () -> assertThat(context.constructorShape()).isSameAs(ConstructorShape.INNER),
                () -> assertThat(context.toString()).hasSizeLessThanOrEqualTo(256));
    }

    @Test
    @DisplayName("build validates textual levels as pure non-empty formal parameter lists")
    void validatesTextualLevels() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SignatureContext.builder()
                        .classTypeParameters("<T").build()).withMessageContaining("level 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SignatureContext.builder()
                        .classTypeParameters("T").build()).withMessageContaining("level 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SignatureContext.builder()
                        .classTypeParameters("class X<T>").build()).withMessageContaining("level 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SignatureContext.builder()
                        .classTypeParameters("<T, T>").build()).withMessageContaining("repeats T"),
                () -> assertThat(SignatureContext.builder().classTypeParameters("").build()
                        .classTypeParameterTexts()).containsExactly(""));
    }

    @Test
    @DisplayName("build validates resolved levels and class descriptors")
    void validatesResolvedLevelsAndDescriptors() {
        final TypeParameter duplicate = TypeParameter.unbounded("T");

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SignatureContext.builder()
                        .classTypeParameters(List.of(duplicate, duplicate)).build()).withMessageContaining("repeats T"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SignatureContext.builder()
                        .declaringClass(ConstantDescs.CD_int).build()),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SignatureContext.builder()
                        .outerClass(ConstantDescs.CD_int).build()),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SignatureContext.builder()
                        .constructorShape(ConstructorShape.PLAIN)
                        .outerClass(ClassDesc.ofDescriptor("Lp/Outer;")).build()));
    }

    @Test
    @DisplayName("builder reference arguments reject null")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> SignatureContext.builder()
                        .declaringClass(null)).withMessage("declaringClass"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignatureContext.builder()
                        .classTypeParameters((String[]) null)).withMessage("typeParameterLists"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignatureContext.builder()
                        .classTypeParameters("<T>", null)).withMessage("typeParameterLists[1]"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignatureContext.builder()
                        .classTypeParameters((List<TypeParameter>) null)).withMessage("resolved"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignatureContext.builder()
                        .constructorShape(null)).withMessage("shape"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignatureContext.builder()
                        .outerClass(null)).withMessage("outer"));
    }
}
