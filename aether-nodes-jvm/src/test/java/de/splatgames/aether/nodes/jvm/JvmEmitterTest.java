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

import de.splatgames.aether.nodes.jvm.line.LineMapper;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static java.lang.constant.ConstantDescs.CD_int;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordinary emission, defaults, determinism and concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmEmitterTest {

    @Test
    @DisplayName("defaults emit a Java 25 class with literal metrics and path")
    void emitsClassWithMetrics() {
        final JvmEmitter emitter = JvmEmitter.defaults();
        final JvmEmitResult result = emitAnswer(emitter, true);
        final EmittedClass emitted = result.emittedOrThrow();

        assertAll(
                () -> assertThat(emitter).isSameAs(JvmEmitter.defaults()),
                () -> assertThat(emitter.classFileVersion()).isEqualTo(69),
                () -> assertThat(emitter.verifyPolicy()).isSameAs(VerifyPolicy.NEVER),
                () -> assertThat(emitter.methodSizeWarning()).isEqualTo(8_000),
                () -> assertThat(emitter.failureDumpDirectory()).isNull(),
                () -> assertThat(emitted.classFilePath()).isEqualTo("com/example/Answer.class"),
                () -> assertThat(emitted.bytes()).startsWith(
                        (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE,
                        (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x45),
                () -> assertThat(emitted.methods()).containsExactly(
                        new MethodMetrics("answer", MethodTypeDesc.of(CD_int), 3, 1, 0)),
                () -> assertThat(emitted.warnings()).isEmpty(),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.isEmitted()).isTrue());
    }

    @Test
    @DisplayName("the no-lines overload is identical to passing LineMapper.none")
    void overloadUsesNoLineMapper() {
        final JvmEmitResult shortResult = emitAnswer(JvmEmitter.defaults(), false);
        final JvmEmitResult explicitResult = emitAnswer(JvmEmitter.defaults(), true);

        assertThat(shortResult).isEqualTo(explicitResult);
    }

    @Test
    @DisplayName("emit rejects null arguments and non-class descriptors")
    void rejectsInvalidArguments() {
        final JvmEmitter emitter = JvmEmitter.defaults();
        final ClassDesc name = ClassDesc.of("p.C");

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> emitter.emit(null, classBuilder -> {
                })).withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> emitter.emit(name, null))
                        .withMessage("body"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> emitter.emit(name, null, classBuilder -> {
                                }))
                        .withMessage("lines"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> emitter.emit(name, LineMapper.none(), null))
                        .withMessage("body"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> emitter.emit(CD_int, classBuilder -> {
                                }))
                        .withMessageContaining("class-or-interface"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> emitter.emit(CD_int.arrayType(), classBuilder -> {
                                }))
                        .withMessageContaining("class-or-interface"));
    }

    @Test
    @DisplayName("body exceptions propagate with their original identity")
    void propagatesBodyException() {
        final IllegalStateException failure = new IllegalStateException("body");

        assertThatThrownBy(() -> JvmEmitter.defaults().emit(ClassDesc.of("p.C"), classBuilder -> {
            throw failure;
        })).isSameAs(failure);
    }

    @Test
    @DisplayName("synchronous class-file builder misuse remains an exception")
    void propagatesSynchronousBuilderException() {
        assertThatIllegalArgumentException().isThrownBy(() -> JvmEmitter.defaults().emit(
                        ClassDesc.of("p.C"), classBuilder -> classBuilder.withMethodBody(
                                "m", MethodTypeDesc.of(CD_int), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                code -> code.iload(70_000).ireturn())))
                .withMessage("Invalid slot index :70000");
    }

    @Test
    @DisplayName("identical bodies emit byte-identical classes")
    void emitsDeterministically() {
        final byte[] first = emitAnswer(JvmEmitter.defaults(), true).emittedOrThrow().bytes();
        final byte[] second = emitAnswer(JvmEmitter.defaults(), true).emittedOrThrow().bytes();

        assertThat(first).containsExactly(second);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("one emitter produces identical bytes from eight concurrent threads")
    void emitsConcurrently() throws Exception {
        final JvmEmitter emitter = JvmEmitter.defaults();
        final List<Callable<byte[]>> tasks = new ArrayList<>();
        for (int index = 0; index < 64; index++) {
            tasks.add(() -> emitAnswer(emitter, true).emittedOrThrow().bytes());
        }

        final List<Future<byte[]>> futures;
        try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
            futures = executor.invokeAll(tasks, 2, TimeUnit.SECONDS);
            for (final Future<byte[]> future : futures) {
                assertThat(future.isCancelled()).isFalse();
            }
            final byte[] expected = futures.getFirst().get(60, TimeUnit.SECONDS);
            for (final Future<byte[]> future : futures) {
                assertThat(future.get(60, TimeUnit.SECONDS)).containsExactly(expected);
            }
        }
    }

    /**
     * Emits the representative answer method through either public overload.
     *
     * @param emitter immutable emitter under test
     * @param explicitLines whether to pass the no-line strategy explicitly
     * @return the immutable emission result
     */
    @NotNull
    private static JvmEmitResult emitAnswer(@NotNull final JvmEmitter emitter, final boolean explicitLines) {
        if (explicitLines) {
            return emitter.emit(ClassDesc.of("com.example.Answer"), LineMapper.none(), classBuilder ->
                    classBuilder.withMethodBody(
                            "answer", MethodTypeDesc.of(CD_int),
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                            code -> code.bipush(42).ireturn()));
        }
        return emitter.emit(ClassDesc.of("com.example.Answer"), classBuilder ->
                classBuilder.withMethodBody(
                        "answer", MethodTypeDesc.of(CD_int),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.bipush(42).ireturn()));
    }
}
