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

package de.splatgames.aether.nodes.jvm;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.jvm.line.JvmLineMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.List;

import static java.lang.constant.ConstantDescs.CD_int;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ownership, metadata and structural value semantics of emitted classes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EmittedClassTest {

    @Test
    @DisplayName("emitted classes copy bytes and preserve ordered metadata")
    void copiesAndExposesMetadata() {
        final byte[] input = {1, 2, 3};
        final MethodMetrics metrics = new MethodMetrics("answer", MethodTypeDesc.of(CD_int), 3, 1, 0);
        final Diagnostic warning = warning();
        final EmittedClass emitted = new EmittedClass(
                ClassDesc.of("com.example.Answer"), input, JvmLineMap.empty(), List.of(metrics), List.of(warning));
        input[0] = 99;
        final byte[] firstRead = emitted.bytes();
        firstRead[1] = 99;

        assertAll(
                () -> assertThat(emitted.name()).isEqualTo(ClassDesc.of("com.example.Answer")),
                () -> assertThat(emitted.bytes()).containsExactly(1, 2, 3),
                () -> assertThat(emitted.bytes()).isNotSameAs(firstRead),
                () -> assertThat(emitted.size()).isEqualTo(3),
                () -> assertThat(emitted.lineMap()).isSameAs(JvmLineMap.empty()),
                () -> assertThat(emitted.methods()).containsExactly(metrics),
                () -> assertThat(emitted.warnings()).containsExactly(warning),
                () -> assertThat(emitted.classFilePath()).isEqualTo("com/example/Answer.class"),
                () -> assertThat(emitted).hasToString(
                        "EmittedClass[com.example.Answer, 3 bytes, 1 methods, 1 warnings]"),
                () -> assertThatThrownBy(() -> emitted.methods().add(metrics))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> emitted.warnings().add(warning))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("class summaries bound unusually long binary names")
    void boundsLongClassNames() {
        final EmittedClass emitted = new EmittedClass(
                ClassDesc.of("p." + "A".repeat(500)), new byte[]{1}, JvmLineMap.empty(), List.of(), List.of());

        assertThat(emitted.toString())
                .hasSizeLessThanOrEqualTo(220)
                .contains("...")
                .endsWith("1 bytes, 0 methods, 0 warnings]");
    }

    @Test
    @DisplayName("constructor rejects null state and null list elements")
    void rejectsNullState() {
        final ClassDesc name = ClassDesc.of("p.C");
        final byte[] bytes = {1};
        final List<MethodMetrics> nullMethod = new ArrayList<>();
        nullMethod.add(null);
        final List<Diagnostic> nullWarning = new ArrayList<>();
        nullWarning.add(null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new EmittedClass(null, bytes, JvmLineMap.empty(), List.of(), List.of()))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new EmittedClass(name, null, JvmLineMap.empty(), List.of(), List.of()))
                        .withMessage("bytes"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new EmittedClass(name, bytes, null, List.of(), List.of()))
                        .withMessage("lineMap"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new EmittedClass(name, bytes, JvmLineMap.empty(), null, List.of()))
                        .withMessage("methods"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new EmittedClass(name, bytes, JvmLineMap.empty(), List.of(), null))
                        .withMessage("warnings"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new EmittedClass(name, bytes, JvmLineMap.empty(), nullMethod, List.of())),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new EmittedClass(name, bytes, JvmLineMap.empty(), List.of(), nullWarning)));
    }

    @Test
    @DisplayName("source-debug embedding rejects null text")
    void sourceDebugExtensionRejectsNull() {
        final ClassDesc name = ClassDesc.of("p.DebugNull");
        final byte[] bytes = ClassFile.of().build(name, _ -> {
        });
        final EmittedClass emitted = new EmittedClass(
                name, bytes, JvmLineMap.empty(), List.of(), List.of());

        assertThatNullPointerException().isThrownBy(() -> emitted.withSourceDebugExtension(null))
                .withMessage("smap");
    }

    @Test
    @DisplayName("source-debug embedding reports a full constant pool as an argument rejection")
    void sourceDebugExtensionRejectsFullConstantPool() {
        final ClassDesc name = ClassDesc.of("p.FullPool");
        final int oneFieldSize = ClassFile.of().parse(buildFields(name, 1)).constantPool().size();
        final int fieldCount = 1 + 65_535 - oneFieldSize;
        final byte[] bytes = buildFields(name, fieldCount);
        final int actualSize = ClassFile.of().parse(bytes).constantPool().size();
        final EmittedClass emitted = new EmittedClass(
                name, bytes, JvmLineMap.empty(), List.of(), List.of());

        assertAll(
                () -> assertThat(actualSize).isEqualTo(65_535),
                () -> assertThatThrownBy(() -> emitted.withSourceDebugExtension("debug"))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("could not embed source debug extension"));
    }

    @Test
    @DisplayName("equality compares all state and hashes differing class bytes apart")
    void comparesAndHashesStructurally() {
        final ClassDesc name = ClassDesc.of("p.C");
        final EmittedClass first = new EmittedClass(name, new byte[]{1, 2}, JvmLineMap.empty(), List.of(), List.of());
        final EmittedClass equal = new EmittedClass(
                ClassDesc.of("p.C"), new byte[]{1, 2}, JvmLineMap.empty(), List.of(), List.of());
        final EmittedClass differentBytes = new EmittedClass(
                name, new byte[]{1, 3}, JvmLineMap.empty(), List.of(), List.of());
        final EmittedClass differentMethods = new EmittedClass(
                name, new byte[]{1, 2}, JvmLineMap.empty(),
                List.of(new MethodMetrics("m", MethodTypeDesc.of(CD_int), 1, 1, 0)), List.of());

        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(differentBytes),
                () -> assertThat(first.hashCode()).isNotEqualTo(differentBytes.hashCode()),
                () -> assertThat(first).isNotEqualTo(differentMethods),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("p.C"));
    }

    /**
     * Builds a class with a shared field descriptor and distinct field names.
     *
     * @param name class-or-interface descriptor
     * @param count number of fields to declare
     * @return complete class-file bytes
     */
    @NotNull
    private static byte[] buildFields(@NotNull final ClassDesc name, final int count) {
        return ClassFile.of().build(name, classBuilder -> {
            for (int index = 0; index < count; index++) {
                classBuilder.withField("f" + index, CD_int, ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC);
            }
        });
    }

    /**
     * Creates one representative method-size warning.
     *
     * @return an immutable locationless diagnostic
     */
    @NotNull
    private static Diagnostic warning() {
        return Diagnostic.builder(
                        JvmCodes.METHOD_TOO_LARGE_FOR_JIT,
                        JvmCodes.METHOD_TOO_LARGE_FOR_JIT.template().bind(
                                Arg.code("method", "big()void"), Arg.code("class", "p.C"),
                                Arg.number("size", 8_001), Arg.number("limit", 8_000)))
                .note("HotSpot does not JIT-compile methods with more than 8000 bytes of bytecode")
                .help("split the guest function into smaller methods")
                .build();
    }
}
