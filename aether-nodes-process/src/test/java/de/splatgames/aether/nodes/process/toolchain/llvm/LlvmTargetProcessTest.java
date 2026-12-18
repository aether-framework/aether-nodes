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

package de.splatgames.aether.nodes.process.toolchain.llvm;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallations;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolVendor;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Verifies target probing at the external-process boundary with bounded shell fixtures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("posix")
class LlvmTargetProcessTest {

    /**
     * Per-test fixture directory removed by JUnit.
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
    @DisplayName("runs one empty-module command and parses its target")
    void probesDefaultTarget() throws IOException {
        final Path script = this.moduleScript("default-clang", 0);
        final ToolInstallation clang = ToolInstallations.of(
                ToolKind.CLANG, ToolVendor.UPSTREAM_LLVM, script);

        final LlvmTarget target = LlvmTarget.probe(clang, null);

        assertThat(target).isEqualTo(new LlvmTarget("x86_64-pc-linux-gnu", "e-m:e-i64:64"));
        assertThat(Files.readAllLines(Path.of(script + ".args")))
                .containsExactly("-S", "-emit-llvm", "-x", "c", "-", "-o", "-");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("passes a requested target as one leading argument")
    void probesRequestedTarget() throws IOException {
        final Path script = this.moduleScript("target-clang", 0);
        final ToolInstallation clang = ToolInstallations.of(
                ToolKind.CLANG, ToolVendor.UPSTREAM_LLVM, script);

        final LlvmTarget target = LlvmTarget.probe(clang, "wasm32-unknown-unknown");

        assertThat(target).isEqualTo(new LlvmTarget("x86_64-pc-linux-gnu", "e-m:e-i64:64"));
        assertThat(Files.readAllLines(Path.of(script + ".args")))
                .containsExactly(
                        "--target=wasm32-unknown-unknown", "-S", "-emit-llvm", "-x", "c", "-", "-o", "-");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("returns null when the clang process exits unsuccessfully")
    void returnsNullForFailedRun() throws IOException {
        final Path script = this.moduleScript("failed-clang", 1);
        final ToolInstallation clang = ToolInstallations.of(
                ToolKind.CLANG, ToolVendor.UPSTREAM_LLVM, script);

        assertThat(LlvmTarget.probe(clang, null)).isNull();
        assertThat(Path.of(script + ".args")).exists();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("pre-cancellation prevents the clang process from starting")
    void honoursPreCancellation() throws IOException {
        final Path script = this.moduleScript("cancelled-clang", 0);
        final ToolInstallation clang = ToolInstallations.of(
                ToolKind.CLANG, ToolVendor.UPSTREAM_LLVM, script);

        assertThatThrownBy(() -> LlvmTarget.probe(clang, null, () -> true))
                .isInstanceOf(CancelledException.class);
        assertThat(Path.of(script + ".args")).doesNotExist();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("invalid triples and non-clang installations do not start the fixture")
    void rejectsUnsafeInputsWithoutStartingAProcess() throws IOException {
        final Path script = this.moduleScript("guarded-clang", 0);
        final ToolInstallation clang = ToolInstallations.of(
                ToolKind.CLANG, ToolVendor.UPSTREAM_LLVM, script);
        final ToolInstallation gcc = ToolInstallations.of(ToolKind.GCC, ToolVendor.GNU, script);

        assertThat(LlvmTarget.probe(clang, "-o/tmp/output")).isNull();
        assertThat(LlvmTarget.probe(gcc, null)).isNull();
        assertThat(Path.of(script + ".args")).doesNotExist();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("pre-cancellation takes precedence over validation without starting a process")
    void cancellationTakesPrecedenceOverValidation() throws IOException {
        final Path script = this.moduleScript("cancelled-invalid-clang", 0);
        final ToolInstallation clang = ToolInstallations.of(
                ToolKind.CLANG, ToolVendor.UPSTREAM_LLVM, script);
        final ToolInstallation gcc = ToolInstallations.of(ToolKind.GCC, ToolVendor.GNU, script);

        assertThatThrownBy(() -> LlvmTarget.probe(clang, "-o/tmp/output", () -> true))
                .isInstanceOf(CancelledException.class);
        assertThatThrownBy(() -> LlvmTarget.probe(gcc, null, () -> true))
                .isInstanceOf(CancelledException.class);
        assertThat(Path.of(script + ".args")).doesNotExist();
    }

    /**
     * Writes an executable shell fixture that records arguments and prints one LLVM target header.
     *
     * @param name script file name
     * @param exitCode process exit code
     * @return executable script path
     * @throws IOException if the fixture cannot be written or made executable
     */
    @NotNull
    private Path moduleScript(@NotNull final String name, final int exitCode) throws IOException {
        final Path script = this.directory.resolve(name);
        final String text = """
                #!/bin/sh
                printf '%s\n' "$@" > "$0.args"
                printf '%s\n' 'target datalayout = "e-m:e-i64:64"'
                printf '%s\n' 'target triple = "x86_64-pc-linux-gnu"'
                exit EXIT_CODE
                """.replace("EXIT_CODE", Integer.toString(exitCode));
        Files.writeString(script, text, StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"));
        return script;
    }
}
