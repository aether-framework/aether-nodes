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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.Label;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static java.lang.constant.ConstantDescs.CD_Object;
import static java.lang.constant.ConstantDescs.CD_boolean;
import static java.lang.constant.ConstantDescs.CD_int;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies declared, user-supplied and resource-parsed hierarchy resolution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmEmitterHierarchyTest {

    @Test
    @DisplayName("an undeclared generated merge reports the full missing binary name")
    void reportsUnresolvedGeneratedType() {
        final ClassDesc a = ClassDesc.of("gen.A");
        final ClassDesc b = ClassDesc.of("gen.B");
        final JvmEmitResult result = JvmEmitterBuilderTest.emitMerge(
                JvmEmitter.defaults(), ClassDesc.of("p.Merge"), a, b);
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.UNRESOLVED_TYPE);

        assertAll(
                () -> assertThat(failed.partialBytes()).isNull(),
                () -> assertThat(failed.diagnostic().message().toPlainString()).isEqualTo(
                        "class hierarchy lookup for `p.Merge` cannot resolve `gen.A`"),
                () -> assertThat(failed.diagnostic().notes().getFirst().message().toPlainString()).isEqualTo(
                        "declare generated classes with declareClass or declareInterface, or configure a resolver or "
                                + "hierarchy loader"));
    }

    @Test
    @DisplayName("declared generated classes make an otherwise unresolved merge emit")
    void resolvesDeclaredGeneratedTypes() {
        final ClassDesc a = ClassDesc.of("gen.A");
        final ClassDesc b = ClassDesc.of("gen.B");
        final JvmEmitter emitter = JvmEmitter.builder()
                .declareClass(a, CD_Object)
                .declareClass(b, CD_Object)
                .build();

        assertThat(JvmEmitterBuilderTest.emitMerge(emitter, ClassDesc.of("p.Merge"), a, b))
                .isInstanceOf(JvmEmitResult.Emitted.class);
    }

    @Test
    @DisplayName("a stack-map merge involving this requires the emitted class declaration")
    void resolvesEmittedClassItself() {
        final ClassDesc base = ClassDesc.of("gen.Base");
        final ClassDesc child = ClassDesc.of("gen.Child");
        final JvmEmitResult missing = emitSelfMerge(JvmEmitter.defaults(), child, base);
        final JvmEmitResult.Failed failed = requireFailure(missing, JvmEmitFailure.UNRESOLVED_TYPE);
        final JvmEmitter declared = JvmEmitter.builder()
                .declareClass(base, CD_Object)
                .declareClass(child, base)
                .build();

        assertAll(
                () -> assertThat(failed.diagnostic().message().toPlainString()).isEqualTo(
                        "class hierarchy lookup for `gen.Child` cannot resolve `gen.Child`"),
                () -> assertThat(failed.diagnostic().notes().getFirst().message().toPlainString()).isEqualTo(
                        "declare the emitted class itself with declareClass or declareInterface"),
                () -> assertThat(emitSelfMerge(declared, child, base))
                        .isInstanceOf(JvmEmitResult.Emitted.class));
    }

    @Test
    @DisplayName("a written hierarchy that contradicts its declaration is INVALID_CLASS")
    void rejectsDeclaredHierarchyMismatch() {
        final ClassDesc base = ClassDesc.of("gen.Base");
        final ClassDesc child = ClassDesc.of("gen.Child");
        final JvmEmitter emitter = JvmEmitter.builder().declareClass(child, base).build();
        final JvmEmitResult result = emitter.emit(child, classBuilder -> classBuilder.withSuperclass(CD_Object));
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.INVALID_CLASS);

        assertAll(
                () -> assertThat(failed.partialBytes()).isNotNull(),
                () -> assertThat(failed.diagnostic().message().toPlainString()).isEqualTo(
                        "generated class `gen.Child` could not be built: declared hierarchy of gen.Child "
                                + "(superclass gen.Base) differs from the written class "
                                + "(superclass java.lang.Object)"));
    }

    @Test
    @DisplayName("a non-class written superclass is INVALID_CLASS after writing")
    void reportsNonClassWrittenSuperclass() {
        final ClassDesc name = ClassDesc.of("p.NonClassSuperclass");
        final JvmEmitter emitter = JvmEmitter.builder().declareClass(name, CD_Object).build();
        final JvmEmitResult result = emitter.emit(
                name, classBuilder -> classBuilder.withSuperclass(CD_int.arrayType()));
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.INVALID_CLASS);

        assertAll(
                () -> assertThat(failed.partialBytes()).isNotNull(),
                () -> assertThat(failed.diagnostic().message().toPlainString()).isEqualTo(
                        "generated class `p.NonClassSuperclass` could not be built: "
                                + "type must be a class-or-interface descriptor: ArrayClassDesc[int, 1]"));
    }

    @Test
    @DisplayName("a user resolver failure during stack-map generation propagates by identity")
    void propagatesUserResolverFromBuild() {
        final IllegalStateException failure = new IllegalStateException("resolver");
        final JvmEmitter emitter = JvmEmitter.builder().resolver(type -> {
            throw failure;
        }).build();

        assertThatThrownBy(() -> JvmEmitterBuilderTest.emitMerge(
                emitter, ClassDesc.of("p.Merge"), ClassDesc.of("gen.A"), ClassDesc.of("gen.B")))
                .isSameAs(failure);
    }

    @Test
    @DisplayName("a user resolver IllegalArgumentException propagates from a version 50 stack-map fallback")
    void propagatesUserResolverFromVersion50BuildFallback() {
        final IllegalArgumentException failure = new IllegalArgumentException("version 50 resolver");
        final JvmEmitter emitter = JvmEmitter.builder()
                .classFileVersion(50)
                .resolver(type -> {
                    throw failure;
                })
                .build();

        assertThatThrownBy(() -> JvmEmitterBuilderTest.emitMerge(
                emitter, ClassDesc.of("p.Version50Merge"), ClassDesc.of("gen.A"), ClassDesc.of("gen.B")))
                .isSameAs(failure);
    }

    @Test
    @DisplayName("a user resolver failure wrapped by verification propagates by identity")
    void propagatesUserResolverFromVerification() {
        final IllegalStateException failure = new IllegalStateException("verify resolver");
        final JvmEmitter emitter = JvmEmitter.builder()
                .verify(VerifyPolicy.ALWAYS)
                .resolver(type -> {
                    throw failure;
                })
                .build();

        assertThatThrownBy(() -> emitIncompatibleReturn(
                emitter, ClassDesc.of("gen.A"), ClassDesc.of("gen.B")))
                .isSameAs(failure);
    }

    @Test
    @DisplayName("a malformed fallback resource becomes an unresolved diagnostic note")
    void reportsFallbackResourceFailure() {
        final ResourceLoader loader = new ResourceLoader(Map.of(
                "gen/A.class", new byte[]{1, 2, 3}));
        final JvmEmitter emitter = JvmEmitter.builder().hierarchyLoader(loader).build();
        final JvmEmitResult result = JvmEmitterBuilderTest.emitMerge(
                emitter, ClassDesc.of("p.Merge"), ClassDesc.of("gen.A"), ClassDesc.of("gen.B"));
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.UNRESOLVED_TYPE);

        assertThat(failed.diagnostic().notes()).extracting(note -> note.message().toPlainString())
                .containsExactly(
                        "declare generated classes with declareClass or declareInterface, or configure a resolver or "
                                + "hierarchy loader",
                        "reading gen.A failed: java.io.EOFException");
    }

    @Test
    @DisplayName("a configured hierarchy loader resolves generated class resources")
    void resolvesThroughConfiguredLoader() {
        final ClassDesc a = ClassDesc.of("hidden.A");
        final ClassDesc b = ClassDesc.of("hidden.B");
        final byte[] aBytes = ClassFile.of().build(a, classBuilder -> classBuilder.withSuperclass(CD_Object));
        final byte[] bBytes = ClassFile.of().build(b, classBuilder -> classBuilder.withSuperclass(CD_Object));
        final Map<String, byte[]> resources = new LinkedHashMap<>();
        resources.put("hidden/A.class", aBytes);
        resources.put("hidden/B.class", bBytes);
        final ResourceLoader loader = new ResourceLoader(resources);
        final JvmEmitResult withoutLoader = JvmEmitterBuilderTest.emitMerge(
                JvmEmitter.defaults(), ClassDesc.of("p.Merge"), a, b);
        final JvmEmitResult withLoader = JvmEmitterBuilderTest.emitMerge(
                JvmEmitter.builder().hierarchyLoader(loader).build(), ClassDesc.of("p.Merge"), a, b);

        assertAll(
                () -> assertThat(withoutLoader).isInstanceOf(JvmEmitResult.Failed.class),
                () -> assertThat(withLoader).isInstanceOf(JvmEmitResult.Emitted.class));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("large copy verification preserves its unresolved target for whole-class verification")
    void preservesLargeCopyUnresolvedType() {
        final ClassDesc source = ClassDesc.of("gen.A");
        final ClassDesc target = ClassDesc.of("gen.B");
        final JvmEmitResult result = emitLargeIncompatibleReturn(
                JvmEmitter.builder().verify(VerifyPolicy.ALWAYS).build(), source, target);
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.UNRESOLVED_TYPE);

        assertAll(
                () -> assertThat(failed.partialBytes()).isNotNull(),
                () -> assertThat(failed.verifyErrors()).hasSize(1),
                () -> assertThat(failed.diagnostic().message().toPlainString()).isEqualTo(
                        "class hierarchy lookup for `p.LargeVerifyHierarchy` cannot resolve `gen.B`"));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("a resolver cycle across declarations returns an invalid class failure")
    void rejectsCrossSourceSuperclassCycle() {
        final ClassDesc a = ClassDesc.of("gen.A");
        final ClassDesc b = ClassDesc.of("gen.B");
        final JvmEmitter emitter = JvmEmitter.builder()
                .declareClass(a, b)
                .resolver(type -> type.equals(b)
                        ? ClassHierarchyResolver.ClassHierarchyInfo.ofClass(a)
                        : null)
                .build();
        final JvmEmitResult result = emitter.emit(ClassDesc.of("p.Cycle"), classBuilder -> classBuilder
                .withMethodBody(
                        "choose", MethodTypeDesc.of(CD_Object, CD_boolean),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            final Label stringBranch = code.newLabel();
                            final Label done = code.newLabel();
                            code.iload(0).ifeq(stringBranch).aconst_null().checkcast(a).goto_(done);
                            code.labelBinding(stringBranch).aconst_null().checkcast(ClassDesc.of("java.lang.String"));
                            code.labelBinding(done).areturn();
                        }));
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.INVALID_CLASS);

        assertAll(
                () -> assertThat(failed.partialBytes()).isNull(),
                () -> assertThat(failed.diagnostic().message().toPlainString())
                        .contains("cyclic superclass hierarchy"));
    }

    @Test
    @DisplayName("verification reports its missing target type rather than a generic verifier failure")
    void reportsVerifierUnresolvedType() {
        final ClassDesc a = ClassDesc.of("gen.A");
        final ClassDesc b = ClassDesc.of("gen.B");
        final JvmEmitResult result = emitIncompatibleReturn(
                JvmEmitter.builder().verify(VerifyPolicy.ALWAYS).build(), a, b);
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.UNRESOLVED_TYPE);

        assertAll(
                () -> assertThat(failed.partialBytes()).isNotNull(),
                () -> assertThat(failed.verifyErrors()).hasSize(1),
                () -> assertThat(failed.diagnostic().message().toPlainString()).isEqualTo(
                        "class hierarchy lookup for `p.VerifyHierarchy` cannot resolve `gen.B`"));
    }

    /**
     * Emits an instance branch merging the receiver with its declared base type.
     *
     * @param emitter configured emitter
     * @param child emitted child descriptor
     * @param base expected direct superclass and method return type
     * @return emission result
     */
    @NotNull
    private static JvmEmitResult emitSelfMerge(@NotNull final JvmEmitter emitter,
            @NotNull final ClassDesc child,
            @NotNull final ClassDesc base) {
        return emitter.emit(child, classBuilder -> classBuilder
                .withSuperclass(base)
                .withMethodBody(
                        "choose", MethodTypeDesc.of(base, CD_boolean), ClassFile.ACC_PUBLIC, code -> {
                            final Label useBase = code.newLabel();
                            final Label done = code.newLabel();
                            code.iload(1).ifeq(useBase).aload(0).goto_(done);
                            code.labelBinding(useBase).aconst_null().checkcast(base);
                            code.labelBinding(done).areturn();
                        }));
    }

    /**
     * Emits a large method that returns an unrelated generated source type as another generated target type.
     *
     * @param emitter configured verifying emitter
     * @param source actual parameter and returned stack type
     * @param target declared method return type
     * @return emission result
     */
    @NotNull
    private static JvmEmitResult emitLargeIncompatibleReturn(@NotNull final JvmEmitter emitter,
            @NotNull final ClassDesc source,
            @NotNull final ClassDesc target) {
        return emitter.emit(ClassDesc.of("p.LargeVerifyHierarchy"), classBuilder -> classBuilder.withMethodBody(
                "convert", MethodTypeDesc.of(target, source), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                    code.aload(0);
                    for (int index = 0; index < 33_000; index++) {
                        code.nop();
                    }
                    code.areturn();
                }));
    }

    /**
     * Emits a method that returns an unrelated generated source type as another generated target type.
     *
     * @param emitter configured verifying emitter
     * @param source actual parameter and returned stack type
     * @param target declared method return type
     * @return emission result
     */
    @NotNull
    private static JvmEmitResult emitIncompatibleReturn(@NotNull final JvmEmitter emitter,
            @NotNull final ClassDesc source,
            @NotNull final ClassDesc target) {
        return emitter.emit(ClassDesc.of("p.VerifyHierarchy"), classBuilder -> classBuilder.withMethodBody(
                "convert", MethodTypeDesc.of(target, source),
                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                code -> code.aload(0).areturn()));
    }

    /**
     * Requires one failed result with the expected classification.
     *
     * @param result result under test
     * @param failure expected classification
     * @return failed result
     */
    @NotNull
    private static JvmEmitResult.Failed requireFailure(@NotNull final JvmEmitResult result,
            @NotNull final JvmEmitFailure failure) {
        assertThat(result).isInstanceOf(JvmEmitResult.Failed.class);
        final JvmEmitResult.Failed failed = (JvmEmitResult.Failed) result;
        assertThat(failed.failure()).isSameAs(failure);
        return failed;
    }

    /**
     * Supplies selected in-memory class resources before delegating to the system loader.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ResourceLoader extends ClassLoader {

        /**
         * Resource bytes keyed by slash-separated class resource name.
         */
        @NotNull
        private final Map<String, byte[]> resources;

        /**
         * Creates a loader over defensive byte-array copies.
         *
         * @param resources resource bytes by name
         */
        private ResourceLoader(@NotNull final Map<String, byte[]> resources) {
            super(ClassLoader.getSystemClassLoader());
            final Map<String, byte[]> copy = new LinkedHashMap<>();
            for (final Map.Entry<String, byte[]> entry : resources.entrySet()) {
                copy.put(entry.getKey(), entry.getValue().clone());
            }
            this.resources = Map.copyOf(copy);
        }

        /**
         * Returns an in-memory resource or delegates to the system loader.
         *
         * @param name resource name
         * @return a fresh byte stream, or the parent result
         */
        @Nullable
        @Override
        public InputStream getResourceAsStream(@NotNull final String name) {
            final byte[] bytes = this.resources.get(name);
            return bytes == null ? super.getResourceAsStream(name) : new ByteArrayInputStream(bytes);
        }
    }
}
