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
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies class-type canonicalization, signatures, equality, and deep iterative operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassTypeTest {

    @Test
    @DisplayName("class descriptors expose internal and conservative simple names")
    void classDescriptorsExposeNames() {
        final ClassType entry = ClassType.of(ClassDesc.of("java.util.Map$Entry"));
        final ClassType unnamed = ClassType.of(ClassDesc.of("Foo"));
        final ClassType namedVoid = ClassType.of(ClassDesc.of("void"));

        assertAll(
                () -> assertThat(entry.internalName()).isEqualTo("java/util/Map$Entry"),
                () -> assertThat(entry.simpleName()).isEqualTo("Map$Entry"),
                () -> assertThat(unnamed.simpleName()).isEqualTo("Foo"),
                () -> assertThat(namedVoid.descriptorString()).isEqualTo("Lvoid;"));
    }

    @Test
    @DisplayName("primitive, array, and signature-breaking class descriptors are rejected")
    void invalidClassDescriptorsAreRejected() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassType.of(ConstantDescs.CD_int))
                        .withMessage("class type must be a class or interface type: I"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassType.of(ConstantDescs.CD_int.arrayType()))
                        .withMessage("class type must be a class or interface type: [I"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassType.of(ClassDesc.ofDescriptor("La<b;")))
                        .withMessage("class type must not contain '<': a<b"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassType.of(ClassDesc.ofDescriptor("La:b;")))
                        .withMessage("class type must not contain ':': a:b"));
    }

    @Test
    @DisplayName("an outer chain is retained only when it is generic")
    void outerChainRequiresGenericInformation() {
        final ClassType rawE = ClassType.of(ClassDesc.of("E"));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ClassType(rawE, ClassDesc.of("E$Inner"), List.of()))
                .withMessage("outer type must be omitted unless it is parameterized: E");
    }

    @Test
    @DisplayName("a retained outer must be the immediate binary-name prefix")
    void retainedOuterMustOwnMember() {
        final ClassType genericE = ClassType.parameterized(
                ClassDesc.of("E"), TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ClassType(genericE, ClassDesc.of("F$Inner"), List.of()))
                        .withMessage("class F$Inner is not a member of E"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ClassType(genericE, ClassDesc.of("E$"), List.of()))
                        .withMessage("class E$ is not a member of E"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ClassType(genericE, ClassDesc.of("Ea$Inner"), List.of()))
                        .withMessage("class Ea$Inner is not a member of E"));
    }

    @Test
    @DisplayName("member factory writes generic outer syntax and flattens raw outers")
    void memberFactoryUsesCanonicalOuterSyntax() {
        final ClassType genericE = ClassType.parameterized(
                ClassDesc.of("E"), TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));
        final ClassType inner = ClassType.member(genericE, "Inner");
        final ClassType entry = ClassType.member(
                ClassType.of(ConstantDescs.CD_Map),
                "Entry",
                TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)),
                TypeArgument.exact(ClassType.of(ConstantDescs.CD_Integer)));

        assertAll(
                () -> assertThat(inner.descriptorString()).isEqualTo("LE$Inner;"),
                () -> assertThat(inner.signatureString()).isEqualTo("LE<Ljava/lang/String;>.Inner;"),
                () -> assertThat(inner.simpleName()).isEqualTo("Inner"),
                () -> assertThat(entry.outer()).isNull(),
                () -> assertThat(entry.signatureString())
                        .isEqualTo("Ljava/util/Map$Entry<Ljava/lang/String;Ljava/lang/Integer;>;"));
    }

    @Test
    @DisplayName("member names may contain dollar signs but reject signature terminators")
    void memberNamesFollowSignatureIdentifierRules() {
        final ClassType genericE = ClassType.parameterized(
                ClassDesc.of("E"), TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));
        final ClassType dollar = ClassType.member(genericE, "C$D");

        assertAll(
                () -> assertThat(dollar.signatureString()).isEqualTo("LE<Ljava/lang/String;>.C$D;"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassType.member(genericE, ""))
                        .withMessage("member type name must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassType.member(genericE, "A:B"))
                        .withMessage("member type name must not contain ':': A:B"));
    }

    @Test
    @DisplayName("deep member chains preserve empty generic segments")
    void deepMemberChainMatchesJavacForm() {
        final ClassType e = ClassType.parameterized(
                ClassDesc.of("E"), TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));
        final ClassType a2 = ClassType.member(e, "A2", TypeArgument.exact(ClassType.of(ConstantDescs.CD_Integer)));
        final ClassType b2 = ClassType.member(a2, "B2");
        final ClassType c2 = ClassType.member(b2, "C2", TypeArgument.exact(ClassType.of(ConstantDescs.CD_Long)));

        assertAll(
                () -> assertThat(b2.isGeneric()).isTrue(),
                () -> assertThat(c2.descriptorString()).isEqualTo("LE$A2$B2$C2;"),
                () -> assertThat(c2.signatureString()).isEqualTo(
                        "LE<Ljava/lang/String;>.A2<Ljava/lang/Integer;>.B2.C2<Ljava/lang/Long;>;"));
    }

    @Test
    @DisplayName("wildcard arrays retain their generic component signature")
    void wildcardArrayRetainsGenericSignature() {
        final ArrayType result = ArrayType.of(
                ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.unbounded()), 1);

        assertAll(
                () -> assertThat(result.descriptorString()).isEqualTo("[Ljava/util/List;"),
                () -> assertThat(result.signatureString()).isEqualTo("[Ljava/util/List<*>;"));
    }

    @Test
    @DisplayName("class equality and hashes are structural and deterministic")
    void equalityAndHashesAreStructuralAndDeterministic() {
        final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
        final ClassType first = ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.exact(t));
        final ClassType same = ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.exact(t));
        final ClassType different = ClassType.parameterized(
                ConstantDescs.CD_List, TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));

        assertAll(
                () -> assertThat(first).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo(different),
                () -> assertThat(ClassType.of(ConstantDescs.CD_String).hashCode()).isEqualTo(1_379_658_506),
                () -> assertThat(first.toString()).isEqualTo("ClassType[Ljava/util/List<TT;>;]"));
    }

    @Test
    @DisplayName("argument lists are copied, unmodifiable, and reject null elements by index")
    void argumentListsAreDefensive() {
        final List<TypeArgument> source = new ArrayList<>();
        source.add(TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));
        final ClassType list = new ClassType(null, ConstantDescs.CD_List, source);
        source.clear();
        final List<TypeArgument> withNull = new ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertThat(list.arguments()).hasSize(1),
                () -> org.assertj.core.api.Assertions.assertThatExceptionOfType(UnsupportedOperationException.class)
                        .isThrownBy(() -> list.arguments().clear()),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ClassType(null, ConstantDescs.CD_List, withNull))
                        .withMessage("arguments[0]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClassType.parameterized(ConstantDescs.CD_List, (TypeArgument) null))
                        .withMessage("arguments[0]"));
    }

    @Test
    @DisplayName("bounded class rendering retains complete supplementary characters")
    void boundedRenderingRetainsCompleteSupplementaryCharacters() {
        final ClassType type = ClassType.of(ClassDesc.of("𝔸".repeat(300)));
        final String rendering = type.toString();
        final int lastCharacter = rendering.length() - 6;

        assertAll(
                () -> assertThat(rendering).hasSize(269).endsWith("𝔸...]"),
                () -> assertThat(Character.isHighSurrogate(rendering.charAt(lastCharacter))).isTrue(),
                () -> assertThat(Character.isLowSurrogate(rendering.charAt(lastCharacter + 1))).isTrue());
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("one hundred thousand generic levels are safe on a small stack")
    void veryDeepGenericTypesAreIterative() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> verifyDeepType(), "deep-jvm-type", 256L * 1024L);
        thread.setUncaughtExceptionHandler((final Thread ignored, final Throwable throwable) -> failure.set(throwable));

        thread.start();
        thread.join();

        assertThat(failure.get()).isNull();
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("five thousand generic outer segments are safe on a small stack")
    void veryDeepOuterChainsAreIterative() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, ClassTypeTest::verifyDeepOuterChain, "deep-outer-chain", 256L * 1024L);
        thread.setUncaughtExceptionHandler((final Thread ignored, final Throwable throwable) -> failure.set(throwable));

        thread.start();
        thread.join();

        assertThat(failure.get()).isNull();
    }

    /**
     * Builds and checks two deep values entirely on the deliberately small-stack thread.
     */
    private static void verifyDeepType() {
        JvmType first = ClassType.of(ConstantDescs.CD_String);
        JvmType second = ClassType.of(ConstantDescs.CD_String);
        for (int index = 0; index < 100_000; index++) {
            first = ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.exact(first));
            second = ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.exact(second));
        }
        final JvmType firstResult = first;
        final JvmType secondResult = second;
        final String signature = firstResult.signatureString();
        assertAll(
                () -> assertThat(signature).startsWith("Ljava/util/List<Ljava/util/List<"),
                () -> assertThat(signature).endsWith(">;>;"),
                () -> assertThat(signature.substring(1_600_000, 1_600_018))
                        .isEqualTo("Ljava/lang/String;"),
                () -> assertThat(signature).hasSize(1_800_018),
                () -> assertThat(firstResult).isEqualTo(secondResult),
                () -> assertThat(firstResult.hashCode()).isEqualTo(secondResult.hashCode()),
                () -> assertThat(firstResult.toString()).hasSize(270),
                () -> assertThat(firstResult.descriptorString()).isEqualTo("Ljava/util/List;"));
    }

    /**
     * Builds equal deep outer chains and checks all iterative value operations.
     */
    private static void verifyDeepOuterChain() {
        ClassType first = ClassType.parameterized(
                ClassDesc.of("E"), TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));
        ClassType second = ClassType.parameterized(
                ClassDesc.of("E"), TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));
        for (int index = 0; index < 5_000; index++) {
            first = ClassType.member(first, "a", TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));
            second = ClassType.member(second, "a", TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));
        }
        final ClassType firstResult = first;
        final ClassType secondResult = second;
        final String signature = firstResult.signatureString();
        assertAll(
                () -> assertThat(signature).startsWith("LE<Ljava/lang/String;>.a<Ljava/lang/String;>"),
                () -> assertThat(signature).endsWith(".a<Ljava/lang/String;>;"),
                () -> assertThat(firstResult).isEqualTo(secondResult),
                () -> assertThat(firstResult.hashCode()).isEqualTo(secondResult.hashCode()),
                () -> assertThat(firstResult.toString()).hasSize(270));
    }
}
