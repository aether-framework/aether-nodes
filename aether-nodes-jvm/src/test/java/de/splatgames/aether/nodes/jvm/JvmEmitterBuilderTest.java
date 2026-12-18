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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.Label;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static java.lang.constant.ConstantDescs.CD_Object;
import static java.lang.constant.ConstantDescs.CD_boolean;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies emitter builder ranges, declarations, resolver order and snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmEmitterBuilderTest {

    @Test
    @DisplayName("builder defaults and fluent options are exposed by the built emitter")
    void configuresEmitter() {
        final Path dump = Path.of("failures");
        final JvmEmitter defaults = JvmEmitter.builder().build();
        final JvmEmitter configured = JvmEmitter.builder()
                .classFileVersion(68)
                .verify(VerifyPolicy.ALWAYS)
                .methodSizeWarning(123)
                .dumpFailuresTo(dump)
                .build();

        assertAll(
                () -> assertThat(defaults.classFileVersion()).isEqualTo(69),
                () -> assertThat(defaults.verifyPolicy()).isSameAs(VerifyPolicy.NEVER),
                () -> assertThat(defaults.methodSizeWarning()).isEqualTo(8_000),
                () -> assertThat(defaults.failureDumpDirectory()).isNull(),
                () -> assertThat(defaults).hasToString(
                        "JvmEmitter[version=69, verify=NEVER, sizeWarning=8000, declared=0]"),
                () -> assertThat(configured.classFileVersion()).isEqualTo(68),
                () -> assertThat(configured.verifyPolicy()).isSameAs(VerifyPolicy.ALWAYS),
                () -> assertThat(configured.methodSizeWarning()).isEqualTo(123),
                () -> assertThat(configured.failureDumpDirectory()).isEqualTo(dump),
                () -> assertThat(JvmEmitter.builder().dumpFailuresTo(dump).dumpFailuresTo(null).build()
                        .failureDumpDirectory()).isNull());
    }

    @Test
    @DisplayName("class-file and warning ranges accept their exact boundaries")
    void validatesNumericRanges() {
        assertAll(
                () -> assertThat(JvmEmitter.builder().classFileVersion(45).build().classFileVersion())
                        .isEqualTo(45),
                () -> assertThat(JvmEmitter.builder().classFileVersion(69).build().classFileVersion())
                        .isEqualTo(69),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> JvmEmitter.builder().classFileVersion(44))
                        .withMessage("classFileVersion must be in [45, 69]: 44"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> JvmEmitter.builder().classFileVersion(70))
                        .withMessage("classFileVersion must be in [45, 69]: 70"),
                () -> assertThat(JvmEmitter.builder().methodSizeWarning(1).build().methodSizeWarning())
                        .isEqualTo(1),
                () -> assertThat(JvmEmitter.builder().methodSizeWarning(65_535).build().methodSizeWarning())
                        .isEqualTo(65_535),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> JvmEmitter.builder().methodSizeWarning(0)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> JvmEmitter.builder().methodSizeWarning(65_536)));
    }

    @Test
    @DisplayName("verification rejects unsupported old versions while NEVER emits them")
    void validatesVerificationVersion() {
        assertThatIllegalStateException().isThrownBy(() -> JvmEmitter.builder()
                        .verify(VerifyPolicy.ALWAYS)
                        .classFileVersion(49)
                        .build())
                .withMessage("verification requires classFileVersion at least 50: 49");

        final byte[] bytes = JvmEmitter.builder().classFileVersion(49).build()
                .emit(ClassDesc.of("p.Old"), classBuilder -> {
                }).emittedOrThrow().bytes();
        assertThat(bytes).startsWith(
                (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE,
                (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x31);
    }

    @Test
    @DisplayName("declarations are idempotent but reject conflicting kinds and superclasses")
    void validatesDeclarations() {
        final ClassDesc base = ClassDesc.of("gen.Base");
        final ClassDesc child = ClassDesc.of("gen.Child");
        final ClassDesc other = ClassDesc.of("gen.Other");
        final JvmEmitter.Builder builder = JvmEmitter.builder()
                .declareClass(child, base)
                .declareClass(child, base)
                .declareInterface(other)
                .declareInterface(other);

        assertAll(
                () -> assertThat(builder.build()).hasToString(
                        "JvmEmitter[version=69, verify=NEVER, sizeWarning=8000, declared=2]"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> builder.declareClass(child, CD_Object))
                        .withMessageContaining("already declared with superclass"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> builder.declareClass(other, CD_Object))
                        .withMessageContaining("already declared as an interface"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> builder.declareInterface(child))
                        .withMessageContaining("already declared as a class"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> JvmEmitter.builder().declareClass(CD_boolean, CD_Object)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> JvmEmitter.builder().declareClass(child, CD_boolean)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> JvmEmitter.builder().declareClass(child, child))
                        .withMessageContaining("cyclic superclass declaration"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JvmEmitter.builder()
                                .declareClass(child, other)
                                .declareClass(other, child))
                        .withMessageContaining("cyclic superclass declaration"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> JvmEmitter.builder().declareInterface(CD_boolean)),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> JvmEmitter.builder().declareClass(null, base))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> JvmEmitter.builder().declareClass(child, null))
                        .withMessage("superclass"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> JvmEmitter.builder().declareInterface(null))
                        .withMessage("type"));
    }

    @Test
    @DisplayName("resolvers are consulted in registration order after declarations")
    void preservesResolverOrder() {
        final ClassDesc a = ClassDesc.of("gen.A");
        final ClassDesc b = ClassDesc.of("gen.B");
        final List<String> calls = new ArrayList<>();
        final ClassHierarchyResolver first = type -> {
            calls.add("first:" + type.displayName());
            if (type.equals(a) || type.equals(b)) {
                return ClassHierarchyResolver.ClassHierarchyInfo.ofClass(CD_Object);
            }
            return null;
        };
        final ClassHierarchyResolver second = type -> {
            calls.add("second:" + type.displayName());
            return null;
        };
        final JvmEmitter emitter = JvmEmitter.builder().resolver(first).resolver(second).build();

        assertThat(emitMerge(emitter, ClassDesc.of("p.Merge"), a, b)).isInstanceOf(JvmEmitResult.Emitted.class);
        assertAll(
                () -> assertThat(calls).contains("first:A", "first:B"),
                () -> assertThat(calls).doesNotContain("second:A", "second:B"));
    }

    @Test
    @DisplayName("declarations take precedence over user resolvers")
    void declarationsPrecedeResolvers() {
        final ClassDesc a = ClassDesc.of("gen.A");
        final ClassDesc b = ClassDesc.of("gen.B");
        final AssertionError unexpected = new AssertionError("user resolver called");
        final JvmEmitter emitter = JvmEmitter.builder()
                .declareClass(a, CD_Object)
                .declareClass(b, CD_Object)
                .resolver(type -> {
                    throw unexpected;
                })
                .build();

        assertThat(emitMerge(emitter, ClassDesc.of("p.Merge"), a, b))
                .isInstanceOf(JvmEmitResult.Emitted.class);
    }

    @Test
    @DisplayName("build snapshots reusable builder state independently")
    void snapshotsReusableBuilder() {
        final JvmEmitter.Builder builder = JvmEmitter.builder();
        final JvmEmitter first = builder.build();
        final JvmEmitter second = builder
                .methodSizeWarning(100)
                .verify(VerifyPolicy.ALWAYS)
                .build();

        assertAll(
                () -> assertThat(first.methodSizeWarning()).isEqualTo(8_000),
                () -> assertThat(first.verifyPolicy()).isSameAs(VerifyPolicy.NEVER),
                () -> assertThat(second.methodSizeWarning()).isEqualTo(100),
                () -> assertThat(second.verifyPolicy()).isSameAs(VerifyPolicy.ALWAYS),
                () -> assertThat(first).isNotSameAs(second));
    }

    @Test
    @DisplayName("reference options reject null")
    void rejectsNullOptions() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> JvmEmitter.builder().verify(null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> JvmEmitter.builder().resolver(null))
                        .withMessage("resolver"),
                () -> assertThatNullPointerException().isThrownBy(() -> JvmEmitter.builder().hierarchyLoader(null))
                        .withMessage("loader"));
    }

    /**
     * Emits a branch whose stack-map merge needs both supplied generated hierarchies.
     *
     * @param emitter configured emitter
     * @param name emitted class name
     * @param first first branch reference type
     * @param second second branch reference type
     * @return the emission result
     */
    @NotNull
    static JvmEmitResult emitMerge(@NotNull final JvmEmitter emitter,
            @NotNull final ClassDesc name,
            @NotNull final ClassDesc first,
            @NotNull final ClassDesc second) {
        return emitter.emit(name, classBuilder -> classBuilder.withMethodBody(
                "choose", MethodTypeDesc.of(CD_Object, CD_boolean),
                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                    final Label useSecond = code.newLabel();
                    final Label done = code.newLabel();
                    code.iload(0).ifeq(useSecond);
                    code.aconst_null().checkcast(first).goto_(done);
                    code.labelBinding(useSecond).aconst_null().checkcast(second);
                    code.labelBinding(done).areturn();
                }));
    }
}
