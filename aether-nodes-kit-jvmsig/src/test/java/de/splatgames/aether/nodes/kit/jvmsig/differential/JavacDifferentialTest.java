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

package de.splatgames.aether.nodes.kit.jvmsig.differential;

import de.splatgames.aether.nodes.kit.jvmsig.model.ClassHeaderModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.MethodModel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import javax.tools.ToolProvider;
import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassSignature;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodSignature;
import java.lang.classfile.Signature;
import java.lang.classfile.attribute.ExceptionsAttribute;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.reflect.AccessFlag;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Differentially checks generated resolved models against javac class-file output.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("jdk-compiler")
class JavacDifferentialTest {

    @Test
    @DisplayName("generated constructors and headers cover varied generic declaration forms")
    void generatedConstructorsAndHeadersCoverVariedForms() {
        final List<CaseGenerator.Case> cases = CaseGenerator.generate(2_000, CaseGenerator.DEFAULT_SEED);

        assertAll(
                () -> assertThat(cases).anySatisfy(generated -> assertThat(generated.source())
                        .contains("class In<H2>")),
                () -> assertThat(cases).anySatisfy(generated -> assertThat(generated.source())
                        .startsWith("enum ").contains("java.util.List<String>")),
                () -> assertThat(cases).anySatisfy(generated -> assertThat(generated.source())
                        .startsWith("class P").containsAnyOf("? extends ", "[]")),
                () -> assertThat(cases).anySatisfy(generated -> assertThat(generated.source())
                        .contains("<T extends Runnable>")),
                () -> assertThat(cases).anySatisfy(generated -> assertThat(generated.source())
                        .contains("<T, U extends T>")),
                () -> assertThat(cases).anySatisfy(generated -> assertThat(generated.source())
                        .contains("extends GBase<Outer<")),
                () -> assertThat(cases).anySatisfy(generated -> assertThat(generated.source())
                        .contains("implements Runnable, java.io.Serializable")),
                () -> assertThat(cases).anySatisfy(generated -> assertThat(generated.source())
                        .contains("extends Comparable<")),
                () -> assertThat(cases).anySatisfy(generated -> assertThat(generated.source())
                        .containsAnyOf("extends Exception", "extends java.io.IOException", "extends RuntimeException")),
                () -> assertThat(cases).anySatisfy(generated -> assertThat(generated.source()).contains("H1")));
    }

    @Test
    @DisplayName("models match javac output for 2,000 generated declarations (needs the JDK compiler)")
    void modelsMatchJavacOutput() {
        Assumptions.assumeTrue(
                ToolProvider.getSystemJavaCompiler() != null,
                "the differential harness needs a full JDK with javac");
        final long seed = CaseGenerator.seed();
        final InMemoryJavac.GeneratedCorpus corpus = InMemoryJavac.generatedCorpus();

        for (int index = 0; index < corpus.cases().size(); index++) {
            final CaseGenerator.Case generated = corpus.cases().get(index);
            try {
                compare(generated, corpus.classes());
            } catch (final AssertionError failure) {
                throw new AssertionError("seed=" + seed + ", case=" + index + "\ndeclaration: "
                        + generated.source() + "\nmodel: " + generated.model(), failure);
            }
        }
    }

    /**
     * Dispatches one generated case to its classfile comparison.
     *
     * @param generated the model and source pair
     * @param classes parsed class files keyed by binary name
     */
    private static void compare(@NotNull final CaseGenerator.Case generated,
            @NotNull final Map<String, ClassModel> classes) {
        final ClassModel owner = classes.get(generated.binaryName());
        assertThat(owner).as("generated class %s", generated.binaryName()).isNotNull();
        switch (generated.kind()) {
            case METHOD -> compareMethod(generated, owner, (MethodModel) generated.model());
            case FIELD -> compareField(generated, owner, (JvmType) generated.model());
            case CLASS_HEADER -> compareHeader(owner, (ClassHeaderModel) generated.model());
        }
        verifyJdkRoundTrip(generated);
    }

    /**
     * Round-trips every generated encoding through the corresponding JDK parser.
     *
     * @param generated the generated declaration and expected model
     */
    private static void verifyJdkRoundTrip(@NotNull final CaseGenerator.Case generated) {
        switch (generated.kind()) {
            case METHOD -> {
                final MethodModel method = (MethodModel) generated.model();
                assertAll(
                        () -> assertThat(java.lang.constant.MethodTypeDesc.ofDescriptor(method.descriptorString())
                                .descriptorString()).isEqualTo(method.descriptorString()),
                        () -> assertThat(MethodSignature.parseFrom(method.signatureString()).signatureString())
                                .isEqualTo(method.signatureString()));
            }
            case FIELD -> {
                final JvmType type = (JvmType) generated.model();
                assertAll(
                        () -> assertThat(java.lang.constant.ClassDesc.ofDescriptor(type.descriptorString())
                                .descriptorString()).isEqualTo(type.descriptorString()),
                        () -> assertThat(Signature.parseFrom(type.signatureString()).signatureString())
                                .isEqualTo(type.signatureString()));
            }
            case CLASS_HEADER -> {
                final ClassHeaderModel header = (ClassHeaderModel) generated.model();
                if (header.signatureAttribute() != null) {
                    assertThat(ClassSignature.parseFrom(header.signatureAttribute()).signatureString())
                            .isEqualTo(header.signatureAttribute());
                }
            }
        }
    }

    /**
     * Compares method descriptor, Signature attribute, varargs flag, and Exceptions attribute.
     *
     * @param generated the method case
     * @param owner the parsed owner class
     * @param expected the resolved expected model
     */
    private static void compareMethod(@NotNull final CaseGenerator.Case generated,
            @NotNull final ClassModel owner,
            @NotNull final MethodModel expected) {
        final java.lang.classfile.MethodModel method = requireMethod(owner, generated.memberName());
        final List<String> expectedExceptions = new ArrayList<>();
        for (final JvmType exceptionType : expected.exceptionTypes()) {
            final String descriptor = exceptionType.erasure().descriptorString();
            expectedExceptions.add(descriptor.substring(1, descriptor.length() - 1));
        }
        final List<String> actualExceptions = method.findAttribute(Attributes.exceptions())
                .map(ExceptionsAttribute::exceptions)
                .orElse(List.of())
                .stream()
                .map(entry -> entry.asInternalName())
                .toList();

        assertAll(
                () -> assertThat(method.methodType().stringValue()).isEqualTo(expected.descriptorString()),
                () -> assertThat(signature(method)).isEqualTo(expected.signatureAttribute()),
                () -> assertThat(method.flags().has(AccessFlag.VARARGS)).isEqualTo(expected.isVarargs()),
                () -> assertThat(actualExceptions).containsExactlyElementsOf(expectedExceptions));
    }

    /**
     * Compares a field descriptor and Signature attribute.
     *
     * @param generated the field case
     * @param owner the parsed owner class
     * @param expected the resolved expected field type
     */
    private static void compareField(@NotNull final CaseGenerator.Case generated,
            @NotNull final ClassModel owner,
            @NotNull final JvmType expected) {
        final FieldModel field = requireField(owner, generated.memberName());
        final String expectedSignature = expected.isGeneric() ? expected.signatureString() : null;

        assertAll(
                () -> assertThat(field.fieldType().stringValue()).isEqualTo(expected.descriptorString()),
                () -> assertThat(signature(field)).isEqualTo(expectedSignature));
    }

    /**
     * Compares the complete class signature's attribute presence and value.
     *
     * @param actual the parsed class
     * @param expected the resolved expected header
     */
    private static void compareHeader(@NotNull final ClassModel actual,
            @NotNull final ClassHeaderModel expected) {
        assertThat(signature(actual)).isEqualTo(expected.signatureAttribute());
    }


    /**
     * Finds a generated method or constructor by its JVM name.
     *
     * @param owner the parsed owner class
     * @param name the method name
     * @return the matching method
     * @throws AssertionError if no method has the requested name
     */
    @NotNull
    private static java.lang.classfile.MethodModel requireMethod(@NotNull final ClassModel owner,
            @NotNull final String name) {
        for (final java.lang.classfile.MethodModel candidate : owner.methods()) {
            if (candidate.methodName().equalsString(name)) {
                return candidate;
            }
        }
        throw new AssertionError("missing method " + name);
    }

    /**
     * Finds a generated field by name.
     *
     * @param owner the parsed owner class
     * @param name the field name
     * @return the matching field
     * @throws AssertionError if no field has the requested name
     */
    @NotNull
    private static FieldModel requireField(@NotNull final ClassModel owner,
            @NotNull final String name) {
        for (final FieldModel candidate : owner.fields()) {
            if (candidate.fieldName().equalsString(name)) {
                return candidate;
            }
        }
        throw new AssertionError("missing field " + name);
    }

    /**
     * Extracts a nullable Signature attribute value from a classfile element.
     *
     * @param element the attributed classfile element
     * @return the raw signature text, or {@code null} when absent
     */
    @Nullable
    private static String signature(@NotNull final AttributedElement element) {
        return element.findAttribute(Attributes.signature())
                .map(SignatureAttribute::signature)
                .map(entry -> entry.stringValue())
                .orElse(null);
    }
}
