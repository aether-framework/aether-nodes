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

package de.splatgames.aether.nodes.process.toolchain.c;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.process.toolchain.ToolFeature;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallations;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolResult;
import de.splatgames.aether.nodes.process.toolchain.ToolVendor;
import de.splatgames.aether.nodes.process.toolchain.ToolchainCodes;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.PresumedNames;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Verifies C build filesystem, invocation, mapping and cancellation boundaries with POSIX shell compilers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("posix")
class CBuildProcessTest {

    /**
     * Per-test fixture and output directory removed by JUnit.
     */
    @TempDir
    @NotNull
    Path directory;

    @BeforeEach
    void requirePosix() {
        assumeFalse(System.getProperty("os.name", "").startsWith("Windows"), "POSIX shell fixture is required");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("object build writes UTF-8 input, redirects temporaries and declares the absolute output")
    void buildsObjectInPrivateDirectory() throws IOException {
        final ToolInstallation compiler = FakeCompilers.recording(
                this.directory,
                "record-object",
                ToolKind.GCC,
                ToolVendor.GNU);
        final Path output = this.directory.resolve("out/program.o");

        final ToolResult result = CBuild.of(compiler).object(
                CUnit.of("program.c", "int value(void) { return 7; }\n"), output);

        assertThat(result).isInstanceOf(ToolResult.Succeeded.class);
        final ToolResult.Succeeded succeeded = (ToolResult.Succeeded) result;
        assertThat(succeeded.outputs()).containsExactly(output.toAbsolutePath().normalize());
        final Path executable = compiler.executable();
        final Path workingDirectory = Path.of(Files.readString(Path.of(executable + ".cwd.txt")).strip());
        final List<String> arguments = Files.readAllLines(Path.of(executable + ".args-1.txt"));
        assertThat(arguments).startsWith(
                "-std=c11",
                "-fwrapv",
                "-fno-strict-aliasing",
                "-fno-delete-null-pointer-checks",
                "-Werror=implicit-function-declaration",
                "-Werror=incompatible-pointer-types",
                "-Werror=int-conversion",
                "-O2");
        assertThat(arguments).contains("-ffile-prefix-map=" + workingDirectory + "=.");
        assertThat(arguments).endsWith(
                "-fdiagnostics-color=never",
                "-fno-diagnostics-show-caret",
                "-c",
                "-x",
                "c",
                "program.c",
                "-o",
                "aether-nodes private output.o");
        final Path temporaries = Path.of(Files.readString(Path.of(executable + ".tmpdir.txt")).strip());
        assertThat(temporaries.getParent().toRealPath().resolve(temporaries.getFileName()))
                .isEqualTo(workingDirectory.getParent().toRealPath().resolve(workingDirectory.getFileName()));
        assertThat(Files.readAllBytes(Path.of(executable + ".unit-copy")))
                .containsExactly("int value(void) { return 7; }\n".getBytes(StandardCharsets.UTF_8));
        assertThat(workingDirectory).doesNotExist();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("executable build uses one compiler-driver run and retains the requested executable suffix")
    void buildsExecutableInOneRun() throws IOException {
        final ToolInstallation compiler = FakeCompilers.recording(
                this.directory,
                "record-executable",
                ToolKind.GCC,
                ToolVendor.GNU,
                ToolFeature.GCC_JSON_DIAGNOSTICS);
        final Path output = this.directory.resolve("program.exe");

        final ToolResult result = CBuild.of(compiler).executable(
                CUnit.of("program.c", "int main(void) { return 0; }\n"), output);

        assertThat(result).isInstanceOf(ToolResult.Succeeded.class);
        final ToolResult.Succeeded succeeded = (ToolResult.Succeeded) result;
        assertThat(succeeded.outputs()).containsExactly(output.toAbsolutePath().normalize());
        assertThat(Files.readString(Path.of(compiler.executable() + ".count")).strip()).isEqualTo("1");
        assertThat(Files.readAllLines(Path.of(compiler.executable() + ".args-1.txt")))
                .containsSubsequence(
                        "-fdiagnostics-format=json",
                        "-x",
                        "c",
                        "program.c",
                        "-o",
                        "aether-nodes private output.exe")
                .doesNotContain("-c", "program.c.o");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("a source named output never aliases the compiler's private object or executable output")
    void keepsPrivateOutputSeparateFromUnitFileName() throws IOException {
        final ToolInstallation compiler = FakeCompilers.rejectingOutputCollision(
                this.directory,
                "reject-output-collision",
                ToolKind.GCC,
                ToolVendor.GNU);
        final CBuild build = CBuild.of(compiler);
        final Path object = this.directory.resolve("program.o");
        final Path executable = this.directory.resolve("program");
        final CUnit unit = CUnit.of("output", "int main(void) { return 0; }\n");

        final ToolResult objectResult = build.object(unit, object);
        final ToolResult executableResult = build.executable(unit, executable);

        assertThat(objectResult).isInstanceOf(ToolResult.Succeeded.class);
        assertThat(executableResult).isInstanceOf(ToolResult.Succeeded.class);
        assertThat(object).isRegularFile();
        assertThat(executable).isRegularFile();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("relative output resolves against the JVM directory and its missing parent is created")
    void resolvesRelativeOutput() throws IOException {
        final ToolInstallation compiler = FakeCompilers.recording(
                this.directory,
                "record-relative",
                ToolKind.GCC,
                ToolVendor.GNU);
        final Path absolute = this.directory.resolve("relative/output.o").toAbsolutePath().normalize();
        final Path relative = Path.of("").toAbsolutePath().normalize().relativize(absolute);

        final ToolResult result = CBuild.of(compiler).object(CUnit.of("program.c", ""), relative);

        assertThat(result).isInstanceOf(ToolResult.Succeeded.class);
        assertThat(((ToolResult.Succeeded) result).outputs()).containsExactly(absolute);
        assertThat(absolute.getParent()).isDirectory();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("regular-file output parent fails before the compiler runs")
    void rejectsRegularFileOutputParent() throws IOException {
        final ToolInstallation compiler = FakeCompilers.recording(
                this.directory,
                "record-no-run",
                ToolKind.GCC,
                ToolVendor.GNU);
        final Path parent = this.directory.resolve("not-a-directory");
        Files.writeString(parent, "file", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> CBuild.of(compiler).object(CUnit.of("program.c", ""), parent.resolve("out.o")))
                .isInstanceOf(UncheckedIOException.class);
        assertThat(Path.of(compiler.executable() + ".count")).doesNotExist();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("an output directory fails as an unchecked filesystem error after a successful compiler run")
    void rejectsOutputDirectoryAfterCompilation() throws IOException {
        final ToolInstallation compiler = FakeCompilers.recording(
                this.directory,
                "record-output-directory",
                ToolKind.GCC,
                ToolVendor.GNU);
        final Path output = this.directory.resolve("existing-directory");
        Files.createDirectory(output);

        assertThatThrownBy(() -> CBuild.of(compiler).object(CUnit.of("program.c", "int value;\n"), output))
                .isInstanceOf(UncheckedIOException.class);
        assertThat(Path.of(compiler.executable() + ".count")).exists();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("a successful build replaces an existing regular output file")
    void replacesExistingRegularOutput() throws IOException {
        final ToolInstallation compiler = FakeCompilers.recording(
                this.directory,
                "record-replace-output",
                ToolKind.GCC,
                ToolVendor.GNU);
        final Path output = this.directory.resolve("program.o");
        Files.writeString(output, "previous", StandardCharsets.UTF_8);

        final ToolResult result = CBuild.of(compiler).object(CUnit.of("program.c", "int value;\n"), output);

        assertThat(result).isInstanceOf(ToolResult.Succeeded.class);
        assertThat(Files.readString(output)).isEmpty();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("a failed build leaves an existing requested output file unchanged")
    void retainsExistingOutputAfterCompilerFailure() throws IOException {
        final ToolInstallation compiler = FakeCompilers.failing(
                this.directory,
                "fail-with-existing-output",
                ToolKind.GCC,
                ToolVendor.GNU,
                "program.c:1:1: error: rejected\n");
        final Path output = this.directory.resolve("program.o");
        Files.writeString(output, "previous", StandardCharsets.UTF_8);

        final ToolResult result = CBuild.of(compiler).object(CUnit.of("program.c", "int value;\n"), output);

        assertThat(result).isInstanceOf(ToolResult.Failed.class);
        assertThat(Files.readString(output)).isEqualTo("previous");
    }

    @Test
    @DisplayName("clang debug builds use a fixed compilation directory for a private path containing equals")
    void protectsClangDebugPathsContainingEquals() {
        final ToolInstallation compiler = ToolInstallations.of(
                ToolKind.CLANG, ToolVendor.UPSTREAM_LLVM, Path.of("/fixture/clang"));
        final List<String> arguments = CBuild.privateDirectoryArguments(
                CSafetyProfile.debug(), compiler, Path.of("/temporary=directory"), null);

        assertThat(arguments).contains("-fdebug-compilation-dir=.")
                .doesNotContain("-ffile-prefix-map=/temporary=directory=.")
                .endsWith("-fno-color-diagnostics", "-fno-caret-diagnostics");
    }

    @Test
    @DisplayName("only clang debug builds turn off the record of the command line in debug information")
    void keepsPrivateDirectoryOutOfRecordedCommandLine() {
        final Path directory = Path.of("/temporary");
        final ToolInstallation clang = ToolInstallations.of(
                ToolKind.CLANG, ToolVendor.UPSTREAM_LLVM, Path.of("/fixture/clang"));
        final ToolInstallation gcc = ToolInstallations.of(
                ToolKind.GCC, ToolVendor.GNU, Path.of("/fixture/gcc"));

        assertThat(CBuild.privateDirectoryArguments(CSafetyProfile.debug(), clang, directory, null))
                .contains("-gno-record-command-line")
                .endsWith("-fno-color-diagnostics", "-fno-caret-diagnostics");
        assertThat(CBuild.privateDirectoryArguments(CSafetyProfile.release(), clang, directory, null))
                .doesNotContain("-gno-record-command-line");
        assertThat(CBuild.privateDirectoryArguments(CSafetyProfile.debug(), gcc, directory, null))
                .doesNotContain("-gno-record-command-line");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("compiler rejection maps a presumed source position to an AN0787 primary span")
    void mapsGeneratedCompilerError() throws IOException {
        final String stderr = "main.tiny:2:1: error: use of undeclared identifier 'undefined_name'\n";
        final ToolInstallation compiler = FakeCompilers.failing(
                this.directory,
                "failing-compile",
                ToolKind.CLANG,
                ToolVendor.UPSTREAM_LLVM,
                stderr);
        final SourceMap sources = SourceMap.create();
        final SourceUnit guest = sources.addRoot(SourceText.of("main.tiny", "first\nmissing\n"));
        final PresumedNames.Builder names = PresumedNames.builder();
        final String key = names.register(guest);
        final CUnit unit = new CUnit(
                "program.c",
                "#line 1 \"" + key + "\"\nint main(void) { return undefined_name; }\n",
                names.build(),
                sources,
                null);

        final ToolResult result = CBuild.of(compiler).object(unit, this.directory.resolve("bad.o"));

        assertThat(result).isInstanceOf(ToolResult.Failed.class);
        final ToolResult.Failed failed = (ToolResult.Failed) result;
        assertThat(failed.diagnostics()).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isSameAs(ToolchainCodes.GENERATED_CODE_REJECTED);
            assertThat(diagnostic.anchorSpan()).isEqualTo(guest.span(6, 13));
        });
        final Path workingDirectory = Path.of(Files.readString(
                Path.of(compiler.executable() + ".cwd.txt")).strip());
        assertThat(workingDirectory).doesNotExist();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("generated-source mapping refines a physical compiler position to its guest span")
    void mapsGeneratedSourcePosition() throws IOException {
        final ToolInstallation compiler = FakeCompilers.failing(
                this.directory,
                "failing-generated-source-map",
                ToolKind.CLANG,
                ToolVendor.UPSTREAM_LLVM,
                "program.c:1:5: error: generated expression is invalid\n");
        final SourceMap sources = SourceMap.create();
        final SourceUnit guest = sources.addRoot(SourceText.of("guest.tiny", "value\n"));
        final CUnit unit = new CUnit(
                "program.c",
                "int value;\n",
                PresumedNames.builder().build(),
                sources,
                (line, column) -> guest.span(1, 4));

        final ToolResult result = CBuild.of(compiler).object(unit, this.directory.resolve("mapped-source.o"));

        assertThat(result).isInstanceOf(ToolResult.Failed.class);
        assertThat(result.diagnostics()).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isSameAs(ToolchainCodes.GENERATED_CODE_REJECTED);
            assertThat(diagnostic.anchorSpan()).isEqualTo(guest.span(1, 4));
        });
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("an empty executable unit reports its missing main symbol without a backend bug")
    void preservesUndefinedSymbolClassification() throws IOException {
        final String stderr = """
                /usr/bin/ld: program.c:(.text+0x6): undefined reference to `main'
                collect2: error: ld returned 1 exit status
                """;
        final ToolInstallation compiler = FakeCompilers.failing(
                this.directory,
                "failing-link",
                ToolKind.GCC,
                ToolVendor.GNU,
                stderr);

        final ToolResult result = CBuild.of(compiler).executable(
                CUnit.of("program.c", ""), this.directory.resolve("bad-program"));

        assertThat(result).isInstanceOf(ToolResult.Failed.class);
        final ToolResult.Failed failed = (ToolResult.Failed) result;
        assertThat(failed.diagnostics()).extracting(diagnostic -> diagnostic.code())
                .containsExactly(ToolchainCodes.UNDEFINED_SYMBOL)
                .doesNotContain(ToolchainCodes.GENERATED_CODE_REJECTED);
        assertThat(failed.diagnostics()).extracting(diagnostic -> diagnostic.message().toPlainString())
                .containsExactly("linking failed: undefined symbol `main`");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("unpaired surrogate is written with UTF-8 replacement instead of aborting")
    void replacesUnpairedSurrogate() throws IOException {
        final ToolInstallation compiler = FakeCompilers.recording(
                this.directory,
                "record-surrogate",
                ToolKind.GCC,
                ToolVendor.GNU);

        final ToolResult result = CBuild.of(compiler).object(
                CUnit.of("program.c", "int \uD800;\n"),
                this.directory.resolve("surrogate.o"));

        assertThat(result).isInstanceOf(ToolResult.Succeeded.class);
        assertThat(Files.readAllBytes(Path.of(compiler.executable() + ".unit-copy")))
                .containsExactly("int ?;\n".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("cancellation terminates the owned process and removes the private build directory")
    void cleansAfterCancellation() throws Exception {
        final ToolInstallation compiler = FakeCompilers.blocking(
                this.directory,
                "blocking-compiler",
                ToolKind.GCC,
                ToolVendor.GNU);
        final Path ready = Path.of(compiler.executable() + ".ready").getFileName();
        final ExecutorService executor = Executors.newSingleThreadExecutor();
        try (CancellationSource source = CancellationSource.create();
             WatchService watcher = this.directory.getFileSystem().newWatchService()) {
            this.directory.register(watcher, StandardWatchEventKinds.ENTRY_CREATE);
            final Future<ToolResult> future = executor.submit(() -> CBuild.of(compiler).object(
                    CUnit.of("program.c", "int value;\n"),
                    this.directory.resolve("cancelled.o"),
                    source.token()));
            assertThat(awaitCreated(watcher, ready, Duration.ofSeconds(60))).isTrue();
            assertThat(source.cancel()).isTrue();

            assertThatThrownBy(() -> future.get(60, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(CancelledException.class);
            final long parentPid = Long.parseLong(Files.readString(
                    Path.of(compiler.executable() + ".pid")).strip());
            final long childPid = Long.parseLong(Files.readString(
                    Path.of(compiler.executable() + ".child-pid")).strip());
            assertThat(awaitProcessDeath(parentPid)).isTrue();
            assertThat(awaitProcessDeath(childPid)).isTrue();
            final Path workingDirectory = Path.of(Files.readString(
                    Path.of(compiler.executable() + ".cwd.txt")).strip());
            assertThat(workingDirectory).doesNotExist();
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        }
    }

    /**
     * Waits for an owned fixture process to exit under the standard hang bound.
     *
     * @param pid recorded process identifier
     * @return {@code true} when the process is absent or has exited
     * @throws InterruptedException if the waiting thread is interrupted
     * @throws ExecutionException if the process completion future fails
     * @throws java.util.concurrent.TimeoutException if the process remains alive after sixty seconds
     */
    private static boolean awaitProcessDeath(final long pid)
            throws InterruptedException, ExecutionException, java.util.concurrent.TimeoutException {
        final ProcessHandle process = ProcessHandle.of(pid).orElse(null);
        if (process == null) {
            return true;
        }
        process.onExit().get(60, TimeUnit.SECONDS);
        return !process.isAlive();
    }

    /**
     * Waits under one monotonic deadline for a named create event.
     *
     * @param watcher registered fixture-directory watcher
     * @param fileName relative file name to observe
     * @param timeout maximum wait
     * @return whether the file's create event was observed
     * @throws InterruptedException if the test thread is interrupted
     */
    private static boolean awaitCreated(@NotNull final WatchService watcher,
            @NotNull final Path fileName,
            @NotNull final Duration timeout) throws InterruptedException {
        final long deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            final long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                return false;
            }
            final WatchKey key = watcher.poll(remaining, TimeUnit.NANOSECONDS);
            if (key == null) {
                return false;
            }
            boolean found = false;
            for (final WatchEvent<?> event : key.pollEvents()) {
                if (fileName.equals(event.context())) {
                    found = true;
                }
            }
            if (!key.reset()) {
                return found;
            }
            if (found) {
                return true;
            }
        }
    }
}
