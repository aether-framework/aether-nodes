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
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;

import static java.lang.constant.ConstantDescs.CD_int;
import static java.lang.constant.ConstantDescs.CD_void;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies opt-in failure dumps and non-throwing dump I/O diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmEmitterDumpTest {

    @Test
    @DisplayName("a written verification failure dumps escaped problem and class paths")
    void dumpsWrittenFailure(@TempDir @NotNull final Path temporary) throws IOException {
        final ClassDesc name = ClassDesc.of("a b.C");
        final JvmEmitter emitter = JvmEmitter.builder()
                .verify(VerifyPolicy.ALWAYS)
                .dumpFailuresTo(temporary)
                .build();
        final JvmEmitResult result = emitBadIntReturn(emitter, name);
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.VERIFICATION_FAILED);
        final Path problem = temporary.resolve("a%0020b/C.problem.txt");
        final Path classFile = temporary.resolve("a%0020b/C.class");
        final String verifyError = failed.verifyErrors().getFirst();

        assertAll(
                () -> assertThat(Files.readString(problem, StandardCharsets.UTF_8)).isEqualTo(
                        "class: a b.C\n"
                                + "failure: VERIFICATION_FAILED\n"
                                + "diagnostic: generated class `a b.C` failed verification: " + verifyError + "\n"
                                + "verify:\n"
                                + verifyError + "\n"),
                () -> assertThat(Files.readAllBytes(classFile)).containsExactly(failed.partialBytes()));
    }

    @Test
    @DisplayName("a writer failure dumps problem detail without a class file")
    void dumpsWriterFailure(@TempDir @NotNull final Path temporary) throws IOException {
        final JvmEmitter emitter = JvmEmitter.builder().dumpFailuresTo(temporary).build();
        final JvmEmitResult result = emitter.emit(
                ClassDesc.of("p.TooLarge"), classBuilder -> classBuilder.withMethodBody(
                        "big", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            for (int index = 0; index < 70_000; index++) {
                                code.nop();
                            }
                            code.return_();
                        }));
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.CODE_TOO_LARGE);

        assertAll(
                () -> assertThat(Files.readString(
                                temporary.resolve("p/TooLarge.problem.txt"), StandardCharsets.UTF_8))
                        .isEqualTo(
                                "class: p.TooLarge\n"
                                        + "failure: CODE_TOO_LARGE\n"
                                        + "diagnostic: method `big()void` of `p.TooLarge` needs 70001 bytes of "
                                        + "bytecode; the class-file limit is 65535\n"
                                        + "detail:\n"
                                        + "Code length 70001 is outside the allowed range in big()void\n"),
                () -> assertThat(failed.partialBytes()).isNull(),
                () -> assertThat(temporary.resolve("p/TooLarge.class")).doesNotExist());
    }

    @Test
    @DisplayName("an empty dump root preserves writer and post-write failure values")
    void preservesFailuresForEmptyDumpRoot() throws IOException {
        final Path writerProblem = Path.of("DumpRootWriter.problem.txt");
        final Path postWriteProblem = Path.of("DumpRootPostWrite.problem.txt");
        final Path postWriteClass = Path.of("DumpRootPostWrite.class");
        final ClassDesc postWrite = ClassDesc.of("DumpRootPostWrite");
        final JvmEmitter writerEmitter = JvmEmitter.builder().dumpFailuresTo(Path.of("")).build();
        final JvmEmitter postWriteEmitter = JvmEmitter.builder()
                .declareClass(postWrite, ClassDesc.of("DumpRootBase"))
                .dumpFailuresTo(Path.of(""))
                .build();
        Files.deleteIfExists(writerProblem);
        Files.deleteIfExists(postWriteProblem);
        Files.deleteIfExists(postWriteClass);

        try {
            final JvmEmitResult writerResult = writerEmitter.emit(
                    ClassDesc.of("DumpRootWriter"), classBuilder -> classBuilder.withMethodBody(
                            "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                            code -> {
                            }));
            final JvmEmitResult postWriteResult = postWriteEmitter.emit(
                    postWrite, classBuilder -> classBuilder.withSuperclass(ClassDesc.of("java.lang.Object")));

            assertAll(
                    () -> assertThat(writerResult).isInstanceOf(JvmEmitResult.Failed.class),
                    () -> assertThat(postWriteResult).isInstanceOf(JvmEmitResult.Failed.class));
        } finally {
            Files.deleteIfExists(writerProblem);
            Files.deleteIfExists(postWriteProblem);
            Files.deleteIfExists(postWriteClass);
        }
    }

    @Test
    @DisplayName("a failure without bytes removes a stale class dump")
    void removesStaleClassDump(@TempDir @NotNull final Path temporary) {
        final ClassDesc name = ClassDesc.of("p.Stale");
        final JvmEmitter emitter = JvmEmitter.builder()
                .verify(VerifyPolicy.ALWAYS)
                .dumpFailuresTo(temporary)
                .build();
        final JvmEmitResult first = emitBadIntReturn(emitter, name);
        final JvmEmitResult second = emitter.emit(
                name, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> {
                        }));

        assertAll(
                () -> assertThat(first).isInstanceOf(JvmEmitResult.Failed.class),
                () -> assertThat(second).isInstanceOf(JvmEmitResult.Failed.class),
                () -> assertThat(temporary.resolve("p/Stale.class")).doesNotExist());
    }

    @Test
    @DisplayName("successful emission creates no dump files")
    void doesNotDumpSuccess(@TempDir @NotNull final Path temporary) {
        final JvmEmitter emitter = JvmEmitter.builder().dumpFailuresTo(temporary).build();
        final JvmEmitResult result = emitter.emit(
                ClassDesc.of("p.Good"), classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_int), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.iconst_0().ireturn()));

        assertAll(
                () -> assertThat(result).isInstanceOf(JvmEmitResult.Emitted.class),
                () -> assertThat(temporary.resolve("p/Good.problem.txt")).doesNotExist(),
                () -> assertThat(temporary.resolve("p/Good.class")).doesNotExist());
    }

    @Test
    @DisplayName("a regular file used as dump root adds a note instead of throwing")
    void reportsRegularDumpFile(@TempDir @NotNull final Path temporary) throws IOException {
        final Path dumpFile = temporary.resolve("failure-root");
        Files.writeString(dumpFile, "occupied", StandardCharsets.UTF_8);
        final JvmEmitter emitter = JvmEmitter.builder()
                .verify(VerifyPolicy.ALWAYS)
                .dumpFailuresTo(dumpFile)
                .build();
        final JvmEmitResult.Failed failed = requireFailure(
                emitBadIntReturn(emitter, ClassDesc.of("p.Bad")),
                JvmEmitFailure.VERIFICATION_FAILED);

        assertThat(failed.diagnostic().notes().getLast().message().toPlainString())
                .isEqualTo("failure dump could not be written: FileAlreadyExistsException");
    }

    @Test
    @DisplayName("a regular parent of the dump root reports the platform reason without throwing")
    void reportsRegularDumpParent(@TempDir @NotNull final Path temporary) throws IOException {
        final Path parent = temporary.resolve("file");
        Files.writeString(parent, "occupied", StandardCharsets.UTF_8);
        final FileSystemException platform = assertThrows(FileSystemException.class,
                () -> Files.createDirectories(parent.resolve("sub")));
        final String reason = platform.getReason() == null ? "" : ": " + platform.getReason();
        final JvmEmitter emitter = JvmEmitter.builder()
                .verify(VerifyPolicy.ALWAYS)
                .dumpFailuresTo(parent.resolve("sub"))
                .build();
        final JvmEmitResult.Failed failed = requireFailure(
                emitBadIntReturn(emitter, ClassDesc.of("p.Bad")),
                JvmEmitFailure.VERIFICATION_FAILED);

        assertThat(failed.diagnostic().notes().getLast().message().toPlainString())
                .isEqualTo("failure dump could not be written: " + platform.getClass().getSimpleName() + reason);
        if ("/".equals(temporary.getFileSystem().getSeparator())) {
            assertThat(reason).isEqualTo(": Not a directory");
        }
    }

    /**
     * Emits one method whose reference stack value is returned as an integer.
     *
     * @param emitter configured emitter
     * @param name emitted class descriptor
     * @return emission result
     */
    @NotNull
    private static JvmEmitResult emitBadIntReturn(@NotNull final JvmEmitter emitter,
            @NotNull final ClassDesc name) {
        return emitter.emit(name, classBuilder -> classBuilder.withMethodBody(
                "m", MethodTypeDesc.of(CD_int), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                code -> code.aconst_null().ireturn()));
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
}
