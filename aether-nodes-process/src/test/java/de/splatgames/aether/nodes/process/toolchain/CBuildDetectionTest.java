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

package de.splatgames.aether.nodes.process.toolchain;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.ExecLimits;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.toolchain.c.CBuild;
import de.splatgames.aether.nodes.process.toolchain.c.CUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies C compiler discovery selection with deterministic probe responses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CBuildDetectionTest {

    /**
     * Per-test executable fixtures and output paths.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("discovery prefers GCC when clang is below the supported LLVM minimum")
    void selectsGccAfterUnsupportedClang() throws IOException {
        final ToolchainProbe probe = probe()
                .withConfigured(ToolKind.CLANG, executable(this.directory.resolve("clang-16")))
                .withConfigured(ToolKind.GCC, executable(this.directory.resolve("gcc")));

        final CBuild build = CBuild.detect(probe);

        assertThat(build.compiler()).isNotNull();
        assertThat(build.compiler().kind()).isSameAs(ToolKind.GCC);
    }

    @Test
    @DisplayName("a sole unsupported clang remains selected to report AN0786")
    void retainsOnlyUnsupportedClang() throws IOException {
        final ToolchainProbe probe = probe()
                .withConfigured(ToolKind.CLANG, executable(this.directory.resolve("clang-16")));
        final CBuild build = CBuild.detect(probe);

        final ToolResult result = build.object(CUnit.of("program.c", ""), this.directory.resolve("program.o"));

        assertThat(build.compiler()).isNotNull();
        assertThat(build.compiler().kind()).isSameAs(ToolKind.CLANG);
        assertThat(result).isInstanceOf(ToolResult.Unavailable.class);
        assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code())
                .containsExactly(ToolchainCodes.UNSUPPORTED_LLVM_VERSION);
    }

    @Test
    @DisplayName("newer clang is selected by default and rejected only by a strict window")
    void selectsUntestedNewerClang() throws IOException {
        final ToolchainProbe probe = probe()
                .withConfigured(ToolKind.CLANG, executable(this.directory.resolve("clang-23")));
        final CBuild build = CBuild.detect(probe);

        final ToolResult result = build.withWindow(
                de.splatgames.aether.nodes.process.toolchain.llvm.LlvmWindow.supported()).object(
                CUnit.of("program.c", ""), this.directory.resolve("program.o"));

        assertThat(build.compiler()).isNotNull();
        assertThat(build.compiler().kind()).isSameAs(ToolKind.CLANG);
        assertThat(result).isInstanceOf(ToolResult.Unavailable.class);
        assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code())
                .containsExactly(ToolchainCodes.UNSUPPORTED_LLVM_VERSION);
    }

    @Test
    @DisplayName("a clang-backed cc installation follows the LLVM fallback policy")
    void appliesFallbackPolicyToClangBackedCc() throws IOException {
        final ToolchainProbe probe = probe()
                .withConfigured(ToolKind.CC, executable(this.directory.resolve("clang-16-cc")));
        final CBuild build = CBuild.detect(probe);

        final ToolResult result = build.object(CUnit.of("program.c", ""), this.directory.resolve("program.o"));

        assertThat(build.compiler()).isNotNull();
        assertThat(build.compiler().kind()).isSameAs(ToolKind.CC);
        assertThat(result).isInstanceOf(ToolResult.Unavailable.class);
        assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code())
                .containsExactly(ToolchainCodes.UNSUPPORTED_LLVM_VERSION);
    }

    /**
     * Creates a probe whose candidate search considers only paths configured by each test.
     *
     * @return probe using deterministic process responses
     */
    @NotNull
    private static ToolchainProbe probe() {
        return ToolchainProbe.create(
                OsFamily.LINUX,
                Map.of(),
                KnownLocations.of(List.of(), List.of()),
                CBuildDetectionTest::run);
    }

    /**
     * Supplies version identities and successful feature answers for the deterministic C compiler fixtures.
     *
     * @param command requested probe command
     * @param limits requested execution bounds
     * @param cancellation cooperative cancellation token
     * @return successful process-shaped probe response
     */
    @NotNull
    private static ProbeRun run(@NotNull final Command command,
            @NotNull final ExecLimits limits,
            @NotNull final Cancellation cancellation) {
        cancellation.checkCancelled();
        final Path path = Path.of(command.program());
        final Path fileName = path.getFileName();
        final String program = fileName == null ? command.program() : fileName.toString();
        if (program.startsWith("clang")) {
            final String version = program.contains("23") ? "23.0.0" : "16.0.6";
            return new ProbeRun(
                    ProbeRun.Status.EXITED,
                    0,
                    "Debian clang version " + version + "\nTarget: x86_64-pc-linux-gnu",
                    "",
                    "");
        }
        if (program.equals("gcc") && command.arguments().equals(List.of("-v"))) {
            return new ProbeRun(ProbeRun.Status.EXITED, 0, "", "gcc version 12.2.0", "");
        }
        return new ProbeRun(ProbeRun.Status.EXITED, 0, "", "", "");
    }

    /**
     * Creates one executable candidate file without starting it.
     *
     * @param path candidate path
     * @return absolute normalized executable path
     * @throws IOException if the fixture file cannot be created
     */
    @NotNull
    private static Path executable(@NotNull final Path path) throws IOException {
        Files.createFile(path);
        path.toFile().setExecutable(true, false);
        return path.toAbsolutePath().normalize();
    }
}
