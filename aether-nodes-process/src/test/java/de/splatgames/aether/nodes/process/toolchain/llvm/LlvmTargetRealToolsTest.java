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

import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.Exec;
import de.splatgames.aether.nodes.process.exec.ExecOutcome;
import de.splatgames.aether.nodes.process.exec.ExecResult;
import de.splatgames.aether.nodes.process.toolchain.Invocation;
import de.splatgames.aether.nodes.process.toolchain.InvocationRunner;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Probes real clang target headers and compiles one generated LLVM module per selected installation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("toolchain")
class LlvmTargetRealToolsTest {

    /**
     * Per-test LLVM input and output directory removed by JUnit.
     */
    @TempDir
    @NotNull
    Path directory;

    @ParameterizedTest(name = "rejects an unknown target with {0}")
    @MethodSource("de.splatgames.aether.nodes.process.toolchain.llvm.LlvmUnderTest#clangArguments")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("an unknown real target produces no invented target header")
    void rejectsUnknownTarget(@Nullable final Path clangPath) {
        assumeTrue(clangPath != null, "no tested clang installation is available");
        final ToolInstallation clang = LlvmUnderTest.install(Objects.requireNonNull(clangPath, "clangPath"));

        assertThat(LlvmTarget.probe(clang, "bogus-triple-x")).isNull();
    }

    @ParameterizedTest(name = "probes and uses {0}")
    @MethodSource("de.splatgames.aether.nodes.process.toolchain.llvm.LlvmUnderTest#clangArguments")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("probed default header compiles and the wasm32 target has a 32-bit pointer layout")
    void probesAndUsesTargets(@Nullable final Path clangPath) throws IOException {
        assumeTrue(clangPath != null, "no tested clang installation is available");
        final ToolInstallation clang = LlvmUnderTest.install(Objects.requireNonNull(clangPath, "clangPath"));
        final LlvmTarget target = LlvmTarget.probe(clang, null);
        assertThat(target).isNotNull();
        assertThat(target.triple()).isEqualTo(clang.defaultTarget());
        assertThat(target.dataLayout()).matches("[eE]-.*");
        final Path module = this.directory.resolve("program.ll");
        final Path executable = this.directory.resolve("program");
        Files.writeString(module, target.header() + "define i32 @main() {\n  ret i32 7\n}\n",
                StandardCharsets.UTF_8);
        final Invocation invocation = Invocation.builder(clang)
                .arguments(List.of("-x", "ir", module.toString(), "-o", executable.toString()))
                .input(module)
                .output(executable)
                .generatedCode(true)
                .build();

        final ToolResult build = InvocationRunner.builder().build().run(invocation);
        final ExecResult run = Exec.run(Command.of(executable.toString()));
        final LlvmTarget wasm = LlvmTarget.probe(clang, "wasm32-unknown-unknown");

        assertThat(build).isInstanceOf(ToolResult.Succeeded.class);
        assertThat(run.outcome()).isEqualTo(new ExecOutcome.Exited(7));
        assertThat(wasm).isNotNull();
        assertThat(wasm.triple()).isEqualTo("wasm32-unknown-unknown");
        assertThat(wasm.dataLayout()).contains("-p:32:32-");
    }
}
