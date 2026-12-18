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
import de.splatgames.aether.nodes.process.toolchain.ToolResult;
import de.splatgames.aether.nodes.process.toolchain.ToolchainProbe;
import de.splatgames.aether.nodes.process.toolchain.c.CBuild;
import de.splatgames.aether.nodes.process.toolchain.c.CDialect;
import de.splatgames.aether.nodes.process.toolchain.c.CSafetyProfile;
import de.splatgames.aether.nodes.process.toolchain.c.CUnit;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.PresumedNames;
import de.splatgames.aether.nodes.process.toolchain.llvm.LlvmTarget;
import de.splatgames.aether.nodes.process.toolchain.llvm.LlvmWindow;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Supplies compiled snippets for the C build facade and LLVM target helpers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CBuildSnippets {

    /**
     * Prevents construction of the snippet utility.
     */
    private CBuildSnippets() {
    }

    /**
     * Builds a hello-world executable and classifies its result.
     *
     * @param output requested executable path
     * @return short result description
     */
    @NotNull
    public static String buildExecutable(@NotNull final Path output) {
        // @formatter:off
        // @start region="buildExecutable"
        final CUnit unit = CUnit.of("hello.c", "#include <stdio.h>\nint main(void) { puts(\"hello\"); return 0; }\n");
        final ToolResult result = CBuild.detect().executable(unit, output);
        return switch (result) {
            case ToolResult.Succeeded succeeded -> "built " + succeeded.outputs().getFirst().getFileName();
            case ToolResult.Failed failed -> "failed with " + failed.diagnostics().size() + " diagnostics";
            case ToolResult.Crashed crashed -> "the compiler crashed";
            case ToolResult.Unavailable unavailable -> "no usable C compiler";
        };
        // @end
        // @formatter:on
    }

    /**
     * Reports C-build detection failure when every supported compiler path is missing.
     *
     * @return the first diagnostic code and plain message
     */
    @NotNull
    public static String buildWithoutCompiler() {
        // @formatter:off
        // @start region="buildWithoutCompiler"
        final Path missing = Path.of("missing-toolchain").toAbsolutePath();
        final ToolchainProbe probe = ToolchainProbe.system()
                .withConfigured(ToolKind.CLANG, missing.resolve("clang"))
                .withConfigured(ToolKind.GCC, missing.resolve("gcc"))
                .withConfigured(ToolKind.CC, missing.resolve("cc"));
        final CUnit unit = CUnit.of("answer.c", "int main(void) { return 42; }\n");
        final ToolResult result = CBuild.detect(probe).executable(unit, Path.of("answer"));
        final Diagnostic diagnostic = result.diagnostics().getFirst();
        final String message = diagnostic.message().toPlainString().replace("`", "");
        return diagnostic.code().id() + " " + message;
        // @end
        // @formatter:on
    }

    /**
     * Builds a generated unit whose presumed source name maps diagnostics to guest code.
     *
     * @param output requested object path
     * @return immutable build diagnostics
     */
    @NotNull
    public static List<Diagnostic> buildMappedUnit(@NotNull final Path output) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit guest = sources.addRoot(SourceText.of(
                "main.tiny", "int main(void) { return missing; }\n"));
        // @formatter:off
        // @start region="buildMappedUnit"
        final PresumedNames.Builder names = PresumedNames.builder();
        final String key = names.register(guest);
        final String text = "#line 1 \"" + key + "\"\nint main(void) { return missing; }\n";
        final CUnit unit = new CUnit("program.c", text, names.build(), sources, null);
        return CBuild.detect().object(unit, output).diagnostics();
        // @end
        // @formatter:on
    }

    /**
     * Builds a custom generated-code invocation from a debug profile.
     *
     * @param compiler selected C compiler
     * @param source absolute input source path
     * @param object absolute output object path
     * @return immutable invocation ready for a runner
     */
    @NotNull
    public static Invocation profileArguments(@NotNull final ToolInstallation compiler,
            @NotNull final Path source,
            @NotNull final Path object) {
        // @formatter:off
        // @start region="profileArguments"
        final List<String> arguments = new ArrayList<>(
                CSafetyProfile.debug().withDialect(CDialect.C17).arguments(compiler));
        arguments.addAll(List.of("-c", source.toString(), "-o", object.toString()));
        return Invocation.builder(compiler)
                .arguments(arguments)
                .input(source)
                .output(object)
                .generatedCode(true)
                .build();
        // @end
        // @formatter:on
    }

    /**
     * Checks the system clang installation against the tested LLVM window.
     *
     * @return absence, support or rejection text
     */
    @NotNull
    public static String checkLlvmWindow() {
        // @formatter:off
        // @start region="checkLlvmWindow"
        final ToolInstallation clang = ToolchainProbe.system().find(ToolKind.CLANG);
        if (clang == null) {
            return "no clang installation";
        }
        final Diagnostic problem = LlvmWindow.supported().check(clang);
        return problem == null
                ? "LLVM " + clang.version().llvmMajor().getAsInt() + " is supported"
                : problem.message().toPlainString();
        // @end
        // @formatter:on
    }

    /**
     * Probes one clang installation and prefixes a minimal LLVM module with its target header.
     *
     * @param clang selected clang installation
     * @return complete module text, or empty text when probing fails
     */
    @NotNull
    public static String probeLlvmTarget(@NotNull final ToolInstallation clang) {
        // @formatter:off
        // @start region="probeLlvmTarget"
        final LlvmTarget target = LlvmTarget.probe(clang, null);
        if (target == null) {
            return "";
        }
        return target.header() + "define i32 @main() {\n  ret i32 0\n}\n";
        // @end
        // @formatter:on
    }
}
