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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.classfile.ClassSignature;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies class-header signatures, attribute necessity, validation, and builder snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassHeaderModelTest {

    @Test
    @DisplayName("class-header kinds stay closed and ordered")
    void kindsStayClosedAndOrdered() {
        assertThat(ClassHeaderModel.Kind.values()).containsExactly(
                ClassHeaderModel.Kind.CLASS,
                ClassHeaderModel.Kind.INTERFACE);
    }

    @Test
    @DisplayName("generic class and enum headers match javac signatures")
    void genericClassHeadersMatchJavac() {
        final ClassHeaderModel e = ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                .name("E")
                .typeParameter(TypeParameter.unbounded("K"))
                .build();
        final ClassHeaderModel color = ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                .name("Color")
                .superclass(ClassType.parameterized(
                        ConstantDescs.CD_Enum,
                        TypeArgument.exact(ClassType.of(ClassDesc.of("Color")))))
                .build();
        final ClassHeaderModel record = ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                .name("R")
                .typeParameter(TypeParameter.unbounded("T"))
                .superclass(ClassType.of(ClassDesc.of("java.lang.Record")))
                .build();

        assertAll(
                () -> verify(
                        e,
                        "<K:Ljava/lang/Object;>Ljava/lang/Object;",
                        "<K:Ljava/lang/Object;>Ljava/lang/Object;"),
                () -> verify(
                        color,
                        "Ljava/lang/Enum<LColor;>;",
                        "Ljava/lang/Enum<LColor;>;"),
                () -> verify(
                        record,
                        "<T:Ljava/lang/Object;>Ljava/lang/Record;",
                        "<T:Ljava/lang/Object;>Ljava/lang/Record;"));
    }

    @Test
    @DisplayName("class and interface supertype lists match javac signatures")
    void supertypeHeadersMatchJavac() {
        final ClassHeaderModel hdr = ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                .name("Hdr")
                .superinterface(ClassType.parameterized(
                        ClassDesc.of("java.lang.Comparable"),
                        TypeArgument.exact(ClassType.of(ClassDesc.of("Hdr")))))
                .build();
        final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
        final ClassHeaderModel interfaceHeader = ClassHeaderModel.builder(ClassHeaderModel.Kind.INTERFACE)
                .name("HI")
                .typeParameter(TypeParameter.unbounded("T"))
                .superinterface(ClassType.parameterized(
                        ClassDesc.of("java.lang.Comparable"), TypeArgument.exact(t)))
                .superinterface(ClassType.of(ClassDesc.of("java.lang.Runnable")))
                .build();
        final ClassHeaderModel sub = ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                .name("Sub")
                .superclass(ClassType.parameterized(
                        ClassDesc.of("Hdr$GI"),
                        TypeArgument.exact(ClassType.of(ConstantDescs.CD_String))))
                .build();

        assertAll(
                () -> verify(
                        hdr,
                        "Ljava/lang/Object;Ljava/lang/Comparable<LHdr;>;",
                        "Ljava/lang/Object;Ljava/lang/Comparable<LHdr;>;"),
                () -> verify(
                        interfaceHeader,
                        "<T:Ljava/lang/Object;>Ljava/lang/Object;Ljava/lang/Comparable<TT;>;"
                                + "Ljava/lang/Runnable;",
                        "<T:Ljava/lang/Object;>Ljava/lang/Object;Ljava/lang/Comparable<TT;>;"
                                + "Ljava/lang/Runnable;"),
                () -> verify(sub, "LHdr$GI<Ljava/lang/String;>;", "LHdr$GI<Ljava/lang/String;>;"));
    }

    @Test
    @DisplayName("generic enclosing superclass chains retain member syntax")
    void enclosingSuperclassMatchesJavac() {
        final TypeVariable k = new TypeVariable("K", ConstantDescs.CD_Object);
        final ClassType g2 = ClassType.parameterized(
                ClassDesc.of("G2"), TypeArgument.exact(k));
        final ClassHeaderModel in2 = ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                .superclass(ClassType.member(g2, "In"))
                .build();

        verify(in2, "LG2<TK;>.In;", "LG2<TK;>.In;");
    }

    @Test
    @DisplayName("raw supertypes remain in complete signatures without creating attributes")
    void rawSupertypesNeedNoAttribute() {
        final ClassHeaderModel staticInner = ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                .name("SI")
                .superinterface(ClassType.of(ClassDesc.of("java.lang.Runnable")))
                .build();
        final ClassHeaderModel plain = ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                .name("Plain")
                .build();

        assertAll(
                () -> verify(
                        staticInner,
                        "Ljava/lang/Object;Ljava/lang/Runnable;",
                        null),
                () -> verify(plain, "Ljava/lang/Object;", null),
                () -> assertThat(staticInner.toString())
                        .isEqualTo("ClassHeaderModel[CLASS SI Ljava/lang/Object;Ljava/lang/Runnable;]"));
    }

    @Test
    @DisplayName("interfaces require exactly raw Object as their superclass")
    void interfaceSuperclassMustBeObject() {
        final ClassType genericBase = ClassType.parameterized(
                ClassDesc.of("GBase"), TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> ClassHeaderModel.builder(ClassHeaderModel.Kind.INTERFACE)
                        .superclass(genericBase)
                        .build())
                .withMessage("interface superclass must be java/lang/Object: "
                        + "LGBase<Ljava/lang/String;>;");
    }

    @Test
    @DisplayName("duplicate superinterface descriptors and type-parameter names are rejected")
    void duplicateDeclarationsAreRejected() {
        final ClassType runnable = ClassType.of(ClassDesc.of("java.lang.Runnable"));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                                .superinterface(runnable)
                                .superinterface(runnable)
                                .build())
                        .withMessage("duplicate superinterface java/lang/Runnable"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                                .typeParameter(TypeParameter.unbounded("T"))
                                .typeParameter(TypeParameter.unbounded("T"))
                                .build())
                        .withMessage("duplicate type parameter T"));
    }

    @Test
    @DisplayName("class headers reject inconsistent local type-variable erasures")
    void localTypeVariableErasuresMustMatch() {
        final TypeVariable wrong = new TypeVariable("T", ConstantDescs.CD_Number);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                        .typeParameter(TypeParameter.unbounded("T"))
                        .superinterface(ClassType.parameterized(
                                ClassDesc.of("java.lang.Comparable"), TypeArgument.exact(wrong)))
                        .build())
                .withMessage("type variable T has erasure Ljava/lang/Number; "
                        + "but its type parameter erases to Ljava/lang/Object;");
    }

    @Test
    @DisplayName("long class names are bounded in renderings")
    void longNamesAreBoundedInRenderings() {
        final ClassHeaderModel header = ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                .name("C".repeat(1_000_000))
                .build();

        assertThat(header.toString()).hasSizeLessThanOrEqualTo(302).contains("...");
    }

    @Test
    @DisplayName("builder is reusable and snapshots expose unmodifiable lists")
    void builderSnapshotsAreIndependent() {
        final ClassHeaderModel.Builder builder = ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS).name("C");
        final ClassHeaderModel first = builder.build();
        final ClassHeaderModel same = builder.build();
        builder.superinterface(ClassType.of(ClassDesc.of("java.lang.Runnable")));
        final ClassHeaderModel changed = builder.build();

        assertAll(
                () -> assertThat(first).isEqualTo(same).hasSameHashCodeAs(same).isNotSameAs(same),
                () -> assertThat(first).isNotEqualTo(changed),
                () -> assertThatExceptionOfType(UnsupportedOperationException.class)
                        .isThrownBy(() -> first.typeParameters().clear()),
                () -> assertThatExceptionOfType(UnsupportedOperationException.class)
                        .isThrownBy(() -> changed.interfaces().clear()));
    }

    @Test
    @DisplayName("class-header equality distinguishes kind and name")
    void equalityDistinguishesKindAndName() {
        final ClassHeaderModel classHeader = ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                .name("First")
                .build();
        final ClassHeaderModel interfaceHeader = ClassHeaderModel.builder(ClassHeaderModel.Kind.INTERFACE)
                .name("First")
                .build();
        final ClassHeaderModel differentlyNamed = ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                .name("Second")
                .build();

        assertAll(
                () -> assertThat(classHeader).isNotEqualTo(interfaceHeader),
                () -> assertThat(classHeader).isNotEqualTo(differentlyNamed));
    }

    @Test
    @DisplayName("builder rejects nulls and invalid class names")
    void builderRejectsInvalidScalarValues() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClassHeaderModel.builder(null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS).superclass(null))
                        .withMessage("superclass"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS).superinterface(null))
                        .withMessage("superinterface"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS).name("a/b"))
                        .withMessage("class name must not contain '/': a/b"));
    }

    /**
     * Checks complete and attribute signatures and round-trips the complete form through the JDK parser.
     *
     * @param header the model to verify
     * @param signature the literal complete signature
     * @param attribute the literal Signature attribute, or {@code null}
     */
    private static void verify(@NotNull final ClassHeaderModel header,
            @NotNull final String signature,
            @Nullable final String attribute) {
        assertAll(
                () -> assertThat(header.signatureString()).isEqualTo(signature),
                () -> assertThat(header.signatureAttribute()).isEqualTo(attribute),
                () -> assertThat(ClassSignature.parseFrom(header.signatureString()).signatureString())
                        .isEqualTo(signature));
    }
}
