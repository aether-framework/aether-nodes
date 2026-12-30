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

import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.Exec;
import de.splatgames.aether.nodes.process.exec.ExecOutcome;
import de.splatgames.aether.nodes.process.exec.ExecResult;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolResult;
import de.splatgames.aether.nodes.process.toolchain.ToolchainCodes;
import de.splatgames.aether.nodes.process.toolchain.ToolchainProbe;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.PresumedNames;
import de.splatgames.aether.nodes.process.toolchain.llvm.LlvmUnderTest;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Exercises C builds against installed gcc and each selected clang without running undefined behaviour.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("toolchain")
class CBuildRealToolsTest {

    /**
     * Release fixture whose naive signed-overflow comparison requires {@code -fwrapv} to print zero.
     */
    @NotNull
    private static final String NAIVE_WRAP = """
            #include <limits.h>
            #include <stdio.h>
            __attribute__((noinline)) static int f(int x) { return x + 1 > x; }
            int main(void) { printf("%d\\n", f(INT_MAX)); return 0; }
            """;

    /**
     * Conversion that gcc accepts as a warning unless the profile's guard remains effective.
     */
    @NotNull
    private static final String BAD_CONVERSION = "int main(void) { int x = \"s\"; return x; }\n";

    /**
     * Program whose unresolved external reaches the linker.
     */
    @NotNull
    private static final String MISSING_EXTERN = """
            extern int missing_symbol(void);
            int main(void) { return missing_symbol(); }
            """;

    /**
     * Well-defined runnable program plus an uncalled undefined-behaviour function used only to compile sanitizer
     * instrumentation.
     */
    @NotNull
    private static final String DEBUG_SOURCE = """
            #include <stdint.h>
            #include <stdio.h>
            __attribute__((noinline)) static int shift_ub(int x) { return x << 32; }
            int main(void) {
                volatile int32_t a = 2147483647;
                int32_t b = (int32_t)((uint32_t)a + (uint32_t)1);
                printf("%d\\n", (int)b);
                return 0;
            }
            """;

    /**
     * System gcc discovered once so feature probes are not repeated for every real-tool method.
     */
    @Nullable
    private static final ToolInstallation GCC = discoverGcc();

    /**
     * Per-test output directory removed by JUnit.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("gcc release build proves wrapping signed arithmetic and produces an ELF output on Linux")
    void gccReleaseWrapsSignedArithmetic() throws IOException {
        final ToolInstallation gcc = gcc();
        final Path executable = this.directory.resolve("naive-wrap");

        final ToolResult result = CBuild.of(gcc).executable(CUnit.of("program.c", NAIVE_WRAP), executable);

        assertThat(result).isInstanceOf(ToolResult.Succeeded.class);
        final ExecResult run = run(executable);
        assertThat(run.outcome()).isEqualTo(new ExecOutcome.Exited(0));
        assertThat(run.stdout().utf8()).isEqualTo(platformLines("0\n"));
        if (System.getProperty("os.name", "").equals("Linux")) {
            assertThat(Files.readAllBytes(executable)).startsWith(
                    (byte) 0x7f, (byte) 0x45, (byte) 0x4c, (byte) 0x46);
        }
    }

    @ParameterizedTest(name = "maps diagnostics with {0}")
    @MethodSource("de.splatgames.aether.nodes.process.toolchain.llvm.LlvmUnderTest#clangArguments")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("clang maps presumed and generated-file diagnostics separately")
    void clangMapsGeneratedDiagnostics(@Nullable final Path clangPath) {
        assumeTrue(clangPath != null, "no tested clang installation is available");
        this.assertMappedDiagnostics(LlvmUnderTest.install(Objects.requireNonNull(clangPath, "clangPath")));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("gcc maps presumed and generated-file diagnostics separately")
    void gccMapsGeneratedDiagnostics() {
        this.assertMappedDiagnostics(gcc());
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("gcc rejects a conversion that would otherwise be a warning")
    void gccRejectsBadConversion() {
        final ToolResult result = CBuild.of(gcc()).object(
                CUnit.of("program.c", BAD_CONVERSION), this.directory.resolve("bad.o"));

        assertThat(result).isInstanceOf(ToolResult.Failed.class);
        assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code())
                .contains(ToolchainCodes.GENERATED_CODE_REJECTED);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("gcc reports a missing external as AN0790 without a backend bug")
    void gccReportsMissingExternal() {
        final ToolResult result = CBuild.of(gcc()).executable(
                CUnit.of("program.c", MISSING_EXTERN), this.directory.resolve("missing"));

        assertThat(result).isInstanceOf(ToolResult.Failed.class);
        assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code())
                .contains(ToolchainCodes.UNDEFINED_SYMBOL)
                .doesNotContain(ToolchainCodes.GENERATED_CODE_REJECTED);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("gcc debug outputs are reproducible and the defined path remains runnable")
    void gccDebugBuildIsReproducible() throws IOException {
        this.assertReproducibleBuild(gcc(), CSafetyProfile.debug(), DEBUG_SOURCE, "-2147483648\n");
    }

    @ParameterizedTest(name = "reproduces debug output with {0}")
    @MethodSource("de.splatgames.aether.nodes.process.toolchain.llvm.LlvmUnderTest#clangArguments")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("clang debug outputs are reproducible and the defined path remains runnable")
    void clangDebugBuildIsReproducible(@Nullable final Path clangPath) throws IOException {
        assumeTrue(clangPath != null, "no tested clang installation is available");
        this.assertReproducibleBuild(
                LlvmUnderTest.install(Objects.requireNonNull(clangPath, "clangPath")),
                CSafetyProfile.debug(),
                DEBUG_SOURCE,
                "-2147483648\n");
    }

    @ParameterizedTest(name = "reproduces debug output when {0} records its command line")
    @MethodSource("de.splatgames.aether.nodes.process.toolchain.llvm.LlvmUnderTest#clangArguments")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("clang debug outputs are reproducible when the installation records command lines by default")
    void recordingClangDebugBuildIsReproducible(@Nullable final Path clangPath) throws IOException {
        assumeTrue(clangPath != null, "no tested clang installation is available");
        assumeTrue(!OsFamily.current().isWindows(), "a POSIX shell is required");
        final Path recording = this.directory.resolve("clang");
        Files.writeString(recording, "#!/bin/sh\nexec '" + clangPath + "' -grecord-command-line \"$@\"\n");
        assertThat(recording.toFile().setExecutable(true)).isTrue();

        this.assertReproducibleBuild(
                LlvmUnderTest.install(recording), CSafetyProfile.debug(), DEBUG_SOURCE, "-2147483648\n");
    }

    @ParameterizedTest(name = "reproduces release output with {0}")
    @MethodSource("de.splatgames.aether.nodes.process.toolchain.llvm.LlvmUnderTest#clangArguments")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("clang release executable outputs are reproducible and preserve wrapping signed arithmetic")
    void clangReleaseBuildIsReproducible(@Nullable final Path clangPath) throws IOException {
        assumeTrue(clangPath != null, "no tested clang installation is available");
        this.assertReproducibleBuild(
                LlvmUnderTest.install(Objects.requireNonNull(clangPath, "clangPath")),
                CSafetyProfile.release(),
                NAIVE_WRAP,
                "0\n");
    }

    /**
     * Compiles the two-position mapping fixture and checks literal guest attribution.
     *
     * @param compiler real compiler installation
     */
    private void assertMappedDiagnostics(@NotNull final ToolInstallation compiler) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit guest = sources.addRoot(SourceText.of(
                "main.tiny", "ignored\nint main(void) { return helper(undefined_name); }\n"));
        final PresumedNames.Builder names = PresumedNames.builder();
        final String key = names.register(guest);
        final String text = """
                #include <stdint.h>
                int32_t helper(int32_t a) { return a; }
                #line 2 "KEY"
                int main(void) { return helper(undefined_name); }
                #line 6 "program.c"
                int tail(void) { return also_undefined; }
                """.replace("KEY", key);
        final CUnit unit = new CUnit("program.c", text, names.build(), sources, null);

        final ToolResult result = CBuild.of(compiler).object(unit, this.directory.resolve("mapped.o"));

        assertThat(result).isInstanceOf(ToolResult.Failed.class);
        final ToolResult.Failed failed = (ToolResult.Failed) result;
        assertThat(failed.diagnostics()).hasSize(2);
        assertThat(failed.diagnostics()).extracting(diagnostic -> diagnostic.code())
                .containsExactly(
                        ToolchainCodes.GENERATED_CODE_REJECTED,
                        ToolchainCodes.GENERATED_CODE_REJECTED);
        assertThat(failed.diagnostics().get(0).anchorSpan()).isEqualTo(guest.span(8, 57));
        assertThat(failed.diagnostics().get(1).anchorSpan()).isNull();
        assertThat(failed.diagnostics().get(1).notes()).extracting(note -> note.message().toPlainString())
                .contains("at program.c:6:25 of the generated code");
    }

    /**
     * Builds the same defined source twice, compares bytes and runs its defined entry path.
     *
     * @param compiler real compiler installation
     * @param profile selected safety and optimisation profile
     * @param source defined C program text
     * @param expectedOutput literal standard output from the defined entry path
     * @throws IOException if output bytes cannot be read
     */
    private void assertReproducibleBuild(@NotNull final ToolInstallation compiler,
            @NotNull final CSafetyProfile profile,
            @NotNull final String source,
            @NotNull final String expectedOutput) throws IOException {
        final CBuild build = CBuild.of(compiler).withProfile(profile);
        final Path first = this.directory.resolve("first");
        final Path second = this.directory.resolve("second");

        final ToolResult firstResult = build.executable(CUnit.of("program.c", source), first);
        final ToolResult secondResult = build.executable(CUnit.of("program.c", source), second);

        assertThat(firstResult).isInstanceOf(ToolResult.Succeeded.class);
        assertThat(secondResult).isInstanceOf(ToolResult.Succeeded.class);
        assertThat(Files.readAllBytes(first)).containsExactly(Files.readAllBytes(second));
        final ExecResult run = run(first);
        assertThat(run.outcome()).isEqualTo(new ExecOutcome.Exited(0));
        assertThat(run.stdout().utf8()).isEqualTo(platformLines(expectedOutput));
    }

    /**
     * Returns the cached exact system gcc used by real-tool tests.
     *
     * @return accepted gcc installation
     */
    @NotNull
    private static ToolInstallation gcc() {
        assumeTrue(GCC != null, "/usr/bin/gcc is not executable or was not accepted");
        return Objects.requireNonNull(GCC, "configured gcc was not accepted");
    }

    /**
     * Discovers the exact system gcc once for all methods in the test class.
     *
     * @return accepted gcc installation, or {@code null} when gcc is absent or rejected
     */
    @Nullable
    private static ToolInstallation discoverGcc() {
        final Path executable = Path.of("/usr/bin/gcc");
        if (!Files.isExecutable(executable)) {
            return null;
        }
        return ToolchainProbe.system()
                .withConfigured(ToolKind.GCC, executable)
                .find(ToolKind.GCC);
    }

    /**
     * Gives expected text the line ends that the standard output of a C program has on this platform.
     *
     * @param text expected text with line feeds
     * @return text with the line ends of the platform
     */
    @NotNull
    private static String platformLines(@NotNull final String text) {
        return text.replace("\n", System.lineSeparator());
    }

    /**
     * Runs one built executable under bounded default process limits.
     *
     * @param executable executable output path
     * @return settled execution result
     */
    @NotNull
    private static ExecResult run(@NotNull final Path executable) {
        return Exec.run(Command.of(executable.toString()));
    }
}
