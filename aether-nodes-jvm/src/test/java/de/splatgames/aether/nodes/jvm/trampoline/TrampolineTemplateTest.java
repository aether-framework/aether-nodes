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

package de.splatgames.aether.nodes.jvm.trampoline;

import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.define.DefinerAnchor;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeElement;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.DynamicConstantDesc;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.function.IntBinaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic naming, emission and caching of trampoline templates.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TrampolineTemplateTest {

    @Test
    @DisplayName("the IntBinaryOperator template matches its Java 25 golden bytes")
    void matchesGoldenIntBinaryOperatorTemplate() throws Exception {
        final EmittedClass emitted = intBinaryOperatorTemplate();

        assertAll(
                () -> assertThat(emitted.size()).isEqualTo(593),
                () -> assertThat(sha256(emitted.bytes()))
                        .isEqualTo("579ab44b58b516b5595c4de311d22129c1624e3c379d0ed0b79c0b2d8a71bcc8"));
    }

    @Test
    @DisplayName("the template contains only the fixed forwarding instructions")
    void writesFixedInstructions() throws Exception {
        final byte[] bytes = intBinaryOperatorTemplate().bytes();
        final java.lang.classfile.ClassModel model = ClassFile.of().parse(bytes);
        final MethodModel constructor = method(model.methods(), "<init>");
        final MethodModel apply = method(model.methods(), "applyAsInt");
        final List<CodeElement> elements = apply.code().orElseThrow().elementList();
        final DynamicConstantDesc<MethodHandle> target = DynamicConstantDesc.ofNamed(
                ConstantDescs.BSM_CLASS_DATA, ConstantDescs.DEFAULT_NAME, ConstantDescs.CD_MethodHandle);

        assertAll(
                () -> assertThat(model.flags().flagsMask()).isEqualTo(0x1031),
                () -> assertThat(model.interfaces().stream().map(entry -> entry.asSymbol()).toList())
                        .containsExactly(ClassDesc.of("java.util.function.IntBinaryOperator")),
                () -> assertThat(constructor.flags().flagsMask()).isEqualTo(ClassFile.ACC_PUBLIC),
                () -> assertThat(apply.flags().flagsMask()).isEqualTo(
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL),
                () -> assertThat(elements).hasSize(5),
                () -> assertThat(elements.get(0)).isInstanceOfSatisfying(
                        ConstantInstruction.class,
                        instruction -> assertAll(
                                () -> assertThat(instruction.opcode()).isEqualTo(Opcode.LDC),
                                () -> assertThat(instruction.constantValue()).isEqualTo(target))),
                () -> assertLoad(elements.get(1), TypeKind.INT, 1),
                () -> assertLoad(elements.get(2), TypeKind.INT, 2),
                () -> assertThat(elements.get(3)).isInstanceOfSatisfying(
                        InvokeInstruction.class,
                        instruction -> assertAll(
                                () -> assertThat(instruction.opcode()).isEqualTo(Opcode.INVOKEVIRTUAL),
                                () -> assertThat(instruction.owner().asSymbol())
                                        .isEqualTo(ConstantDescs.CD_MethodHandle),
                                () -> assertThat(instruction.name().stringValue()).isEqualTo("invokeExact"),
                                () -> assertThat(instruction.typeSymbol().descriptorString()).isEqualTo("(II)I"))),
                () -> assertThat(elements.get(4)).isInstanceOfSatisfying(
                        ReturnInstruction.class,
                        instruction -> assertAll(
                                () -> assertThat(instruction.opcode()).isEqualTo(Opcode.IRETURN),
                                () -> assertThat(instruction.typeKind()).isEqualTo(TypeKind.INT))),
                () -> assertThat(ClassFile.of().verify(bytes)).isEmpty());
    }

    @Test
    @DisplayName("two-slot parameters advance following local slots by two")
    void usesLongAndDoubleSlotsCorrectly() throws Exception {
        final Method method = LongDoubleInt.class.getMethod("apply", long.class, double.class, int.class);
        final EmittedClass emitted = TrampolineTemplate.of(LongDoubleInt.class, method, "p");
        final MethodModel apply = method(ClassFile.of().parse(emitted.bytes()).methods(), "apply");
        final List<LoadInstruction> loads = apply.code().orElseThrow().elementList().stream()
                .filter(LoadInstruction.class::isInstance)
                .map(LoadInstruction.class::cast)
                .toList();

        assertAll(
                () -> assertThat(loads).extracting(LoadInstruction::slot).containsExactly(1, 3, 5),
                () -> assertThat(loads).extracting(LoadInstruction::typeKind)
                        .containsExactly(TypeKind.LONG, TypeKind.DOUBLE, TypeKind.INT));
    }

    @Test
    @DisplayName("template names fall back when their modified UTF-8 form exceeds the class-file limit")
    void fallsBackToPlainNameWhenTooLong() {
        assertAll(
                () -> assertThat(TrampolineTemplate.simpleClassName("p", "x".repeat(70_000)))
                        .isEqualTo("Trampoline"),
                () -> assertThat(TrampolineTemplate.simpleClassName("", "Fn"))
                        .isEqualTo("Trampoline$Fn"));
    }

    @Test
    @DisplayName("template names retain exactly 65535 modified UTF-8 bytes and reject one more")
    void keepsNameAtExactLimit() {
        final String exactAscii = "x".repeat(65_522);
        final String overAscii = "x".repeat(65_523);
        final String exactNul = "\0".repeat(32_762);
        final String overNul = "\0".repeat(32_763);
        final String exactTwoByte = "߿".repeat(32_762);
        final String overTwoByte = "߿".repeat(32_763);
        final String exactThreeByte = "x" + "ࠀ".repeat(21_841);
        final String overThreeByte = exactThreeByte + "ࠀ";
        final String acceptedSurrogates = "𐀀".repeat(10_920);
        final String rejectedSurrogates = acceptedSurrogates + "𐀀";

        assertAll(
                () -> assertThat(TrampolineTemplate.simpleClassName("p", exactAscii))
                        .isEqualTo("Trampoline$" + exactAscii),
                () -> assertThat(TrampolineTemplate.simpleClassName("p", overAscii)).isEqualTo("Trampoline"),
                () -> assertThat(TrampolineTemplate.simpleClassName("", exactNul))
                        .isEqualTo("Trampoline$" + exactNul),
                () -> assertThat(TrampolineTemplate.simpleClassName("", overNul)).isEqualTo("Trampoline"),
                () -> assertThat(TrampolineTemplate.simpleClassName("", exactTwoByte))
                        .isEqualTo("Trampoline$" + exactTwoByte),
                () -> assertThat(TrampolineTemplate.simpleClassName("", overTwoByte)).isEqualTo("Trampoline"),
                () -> assertThat(TrampolineTemplate.simpleClassName("", exactThreeByte))
                        .isEqualTo("Trampoline$" + exactThreeByte),
                () -> assertThat(TrampolineTemplate.simpleClassName("", overThreeByte)).isEqualTo("Trampoline"),
                () -> assertThat(TrampolineTemplate.simpleClassName("", acceptedSurrogates))
                        .isEqualTo("Trampoline$" + acceptedSurrogates),
                () -> assertThat(TrampolineTemplate.simpleClassName("", rejectedSurrogates))
                        .isEqualTo("Trampoline"));
    }

    @Test
    @DisplayName("the cache is shared by package key and separated between packages")
    void cacheIsPerPackage() throws Exception {
        final Method method = IntBinaryOperator.class.getMethod("applyAsInt", int.class, int.class);
        final EmittedClass first = TrampolineTemplate.of(IntBinaryOperator.class, method, "p");
        final EmittedClass same = TrampolineTemplate.of(IntBinaryOperator.class, method, "p");
        final EmittedClass other = TrampolineTemplate.of(IntBinaryOperator.class, method, "q");

        assertAll(
                () -> assertThat(same).isSameAs(first),
                () -> assertThat(other).isNotSameAs(first),
                () -> assertThat(other.name().packageName()).isEqualTo("q"));
    }

    /**
     * Returns the framework-package template whose bytes have a checked golden hash.
     *
     * @return immutable IntBinaryOperator template
     * @throws NoSuchMethodException if the JDK interface changes unexpectedly
     */
    @NotNull
    private static EmittedClass intBinaryOperatorTemplate() throws NoSuchMethodException {
        final Method method = IntBinaryOperator.class.getMethod("applyAsInt", int.class, int.class);
        return TrampolineTemplate.of(
                IntBinaryOperator.class, method, DefinerAnchor.framework().packageName());
    }

    /**
     * Finds one parsed method by exact name.
     *
     * @param methods parsed class methods
     * @param name requested method name
     * @return the matching parsed method
     * @throws IllegalArgumentException if the method is absent
     */
    @NotNull
    private static MethodModel method(@NotNull final List<MethodModel> methods, @NotNull final String name) {
        return methods.stream()
                .filter(method -> method.methodName().equalsString(name))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("missing method " + name));
    }

    /**
     * Asserts one local-load instruction's kind and slot.
     *
     * @param element code element expected to be a load
     * @param kind expected local kind
     * @param slot expected local slot
     */
    private static void assertLoad(@NotNull final CodeElement element, @NotNull final TypeKind kind, final int slot) {
        assertThat(element).isInstanceOfSatisfying(
                LoadInstruction.class,
                instruction -> assertAll(
                        () -> assertThat(instruction.typeKind()).isEqualTo(kind),
                        () -> assertThat(instruction.slot()).isEqualTo(slot)));
    }

    /**
     * Computes the lowercase hexadecimal SHA-256 used by the golden assertion.
     *
     * @param bytes complete class-file bytes
     * @return 64 lowercase hexadecimal digits
     * @throws java.security.NoSuchAlgorithmException if the mandatory SHA-256 provider is unavailable
     */
    @NotNull
    private static String sha256(@NotNull final byte[] bytes) throws java.security.NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    /**
     * Declares a descriptor with adjacent two-slot parameters.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface LongDoubleInt {

        /**
         * Receives long, double and int values.
         *
         * @param first long value
         * @param second double value
         * @param third integer value
         * @return fixture result
         */
        long apply(final long first, final double second, final int third);
    }
}
