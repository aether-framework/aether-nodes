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

package de.splatgames.aether.nodes.examples.snippets.process;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.process.toolchain.Invocation;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolchainCodes;
import de.splatgames.aether.nodes.process.toolchain.ToolchainProbe;
import de.splatgames.aether.nodes.process.toolchain.c.CBuild;
import de.splatgames.aether.nodes.process.toolchain.c.CUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Executes the compiled C build and LLVM JavaDoc snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("toolchain")
class CBuildSnippetsTest {

    /**
     * Per-test snippet input and output directory removed by JUnit.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("build executable snippet reports the requested output name")
    void buildsExecutable() {
        assumeTrue(CBuild.detect().compiler() != null, "no C compiler is available");

        assertEquals(
                "built hello",
                CBuildSnippets.buildExecutable(this.directory.resolve("hello")),
                () -> CBuild.detect().executable(
                                CUnit.of("hello.c", "#include <stdio.h>\nint main(void) { return puts(\"\") < 0; }\n"),
                                this.directory.resolve("again"))
                        .diagnostics().stream()
                        .map(diagnostic -> diagnostic.message().toPlainString())
                        .toList()
                        .toString());
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("missing configured compilers produce an unavailable diagnostic")
    void reportsMissingCompiler() {
        assertEquals("AN0785 no cc installation was found", CBuildSnippets.buildWithoutCompiler());
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("mapped unit snippet returns one generated-code rejection")
    void mapsGeneratedDiagnostic() {
        assumeTrue(CBuild.detect().compiler() != null, "no C compiler is available");

        final List<Diagnostic> diagnostics = CBuildSnippets.buildMappedUnit(this.directory.resolve("mapped.o"));

        assertEquals(1, diagnostics.size());
        assertEquals(ToolchainCodes.GENERATED_CODE_REJECTED, diagnostics.getFirst().code());
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("profile argument snippet constructs a complete generated-code invocation")
    void buildsProfileInvocation() {
        final ToolInstallation compiler = requireCompiler();
        final Path source = this.directory.resolve("program.c");
        final Path object = this.directory.resolve("program.o");

        final Invocation invocation = CBuildSnippets.profileArguments(compiler, source, object);

        assertTrue(invocation.arguments().size() > 10);
        assertTrue(invocation.generatedCode());
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("LLVM window snippet reports absence, support or the supported-version error")
    void checksLlvmWindow() {
        assertTrue(CBuildSnippets.checkLlvmWindow().matches(
                "no clang installation|LLVM \\d+ is supported|.* is outside the supported LLVM versions .*"));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("LLVM target snippet starts a module with target declarations")
    void probesLlvmTarget() {
        final ToolInstallation clang = ToolchainProbe.system().find(ToolKind.CLANG);
        assumeTrue(clang != null, "no clang installation is available");

        assertTrue(CBuildSnippets.probeLlvmTarget(Objects.requireNonNull(clang)).startsWith("target "));
    }

    /**
     * Returns an available C compiler for non-building snippet construction.
     *
     * @return discovered compiler
     */
    @NotNull
    private static ToolInstallation requireCompiler() {
        final ToolInstallation compiler = CBuild.detect().compiler();
        assumeTrue(compiler != null, "no C compiler is available");
        return Objects.requireNonNull(compiler);
    }
}
