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

import de.splatgames.aether.nodes.process.exec.ProcessEnvironment;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.DiagnosticParsers;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.LocationMapper;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.PresumedNames;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cross-checks invocation and diagnostic conversion against optional installed compilers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("toolchain")
@DisplayName("Installed tool invocation")
class InvocationRunnerRealToolsTest {

    /**
     * Literal GCC path supplied by the Linux toolchain image.
     */
    private static final Path GCC = Path.of("/usr/bin/gcc");

    /**
     * Literal clang 21 path supplied by the Linux toolchain image.
     */
    private static final Path CLANG_21 = Path.of("/usr/lib/llvm-21/bin/clang");

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("GCC maps a generated undeclared identifier to the exact guest span when installed")
    void mapsGccGeneratedFailure(@NotNull @TempDir final Path temporary) throws IOException {
        final ToolInstallation gcc = installed(ToolKind.GCC, GCC);
        final MappingFixture fixture = mappingFixture(temporary);
        final Invocation invocation = Invocation.builder(gcc)
                .arguments(DiagnosticParsers.diagnosticArguments(gcc))
                .arguments("-fsyntax-only", fixture.generated().toString())
                .input(fixture.generated())
                .generatedCode(true)
                .mapper(fixture.mapper())
                .environment(environment(temporary))
                .build();

        final ToolResult result = InvocationRunner.builder().build().run(invocation);

        assertThat(result).isInstanceOf(ToolResult.Failed.class);
        assertThat(result.diagnostics()).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isSameAs(ToolchainCodes.GENERATED_CODE_REJECTED);
            assertThat(diagnostic.message().toPlainString()).isEqualTo(
                    "the backend produced code that `gcc` rejected: "
                            + "'missing' undeclared (first use in this function)");
            assertThat(diagnostic.labels()).singleElement()
                    .satisfies(label -> assertThat(label.span()).isEqualTo(fixture.unit().span(13, 20)));
        });
        assertThat(fixture.mappedLine().get()).isEqualTo(2);
        assertThat(fixture.mappedColumn().get()).isEqualTo(9);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("clang 21 maps a generated undeclared identifier to the exact guest span when installed")
    void mapsClangGeneratedFailure(@NotNull @TempDir final Path temporary) throws IOException {
        final ToolInstallation clang = installed(ToolKind.CLANG, CLANG_21);
        final MappingFixture fixture = mappingFixture(temporary);
        final Invocation invocation = Invocation.builder(clang)
                .arguments(DiagnosticParsers.diagnosticArguments(clang))
                .arguments("-fsyntax-only", fixture.generated().toString())
                .input(fixture.generated())
                .generatedCode(true)
                .mapper(fixture.mapper())
                .environment(environment(temporary))
                .build();

        final ToolResult result = InvocationRunner.builder().build().run(invocation);

        assertThat(result).isInstanceOf(ToolResult.Failed.class);
        assertThat(result.diagnostics()).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isSameAs(ToolchainCodes.GENERATED_CODE_REJECTED);
            assertThat(diagnostic.message().toPlainString()).isEqualTo(
                    "the backend produced code that `clang` rejected: use of undeclared identifier 'missing'");
            assertThat(diagnostic.labels()).singleElement()
                    .satisfies(label -> assertThat(label.span()).isEqualTo(fixture.unit().span(13, 20)));
        });
        assertThat(fixture.mappedLine().get()).isEqualTo(2);
        assertThat(fixture.mappedColumn().get()).isEqualTo(9);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("GCC linker output becomes AN0790 without a source label when installed")
    void convertsUndefinedLinkerSymbol(@NotNull @TempDir final Path temporary) throws IOException {
        final ToolInstallation gcc = installed(ToolKind.GCC, GCC);
        final Path source = Files.writeString(
                temporary.resolve("undefined.c"),
                "extern int missing_symbol(int); int main(void) { return missing_symbol(1); }\n");
        final Path executable = temporary.resolve("program");
        final Invocation invocation = Invocation.builder(gcc)
                .arguments(DiagnosticParsers.diagnosticArguments(gcc))
                .arguments(source.toString(), "-o", executable.toString())
                .input(source)
                .output(executable)
                .environment(environment(temporary))
                .build();

        final ToolResult result = InvocationRunner.builder().build().run(invocation);

        assertThat(result).isInstanceOf(ToolResult.Failed.class);
        assertThat(result.diagnostics())
                .filteredOn(diagnostic -> diagnostic.code() == ToolchainCodes.UNDEFINED_SYMBOL)
                .singleElement()
                .satisfies(diagnostic -> {
                    assertThat(diagnostic.message().toPlainString())
                            .isEqualTo("linking failed: undefined symbol `missing_symbol`");
                    assertThat(diagnostic.labels()).isEmpty();
                });
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("clang 21 accepts a 131072-byte definition through a response file when installed")
    void usesClangResponseFile(@NotNull @TempDir final Path temporary) throws IOException {
        final ToolInstallation clang = installed(ToolKind.CLANG, CLANG_21);
        final Path source = Files.writeString(temporary.resolve("empty.c"), "");
        final String definition = "-DX=" + "x".repeat(131_068);
        final Invocation invocation = Invocation.builder(clang)
                .arguments("-fsyntax-only", "-x", "c", definition, source.toString())
                .input(source)
                .environment(environment(temporary))
                .build();

        final ToolResult result = InvocationRunner.builder().build().run(invocation);

        assertThat(definition.getBytes(java.nio.charset.StandardCharsets.UTF_8)).hasSize(131_072);
        assertThat(result).isInstanceOf(ToolResult.Succeeded.class);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("GCC produces its declared object file when installed")
    void compilesObjectWithGcc(@NotNull @TempDir final Path temporary) throws IOException {
        final ToolInstallation gcc = installed(ToolKind.GCC, GCC);
        final Path source = Files.writeString(
                temporary.resolve("answer.c"), "int answer(void) { return 42; }\n");
        final Path object = temporary.resolve("answer.o");
        final Invocation invocation = Invocation.builder(gcc)
                .arguments(DiagnosticParsers.diagnosticArguments(gcc))
                .arguments("-c", source.toString(), "-o", object.toString())
                .input(source)
                .output(object)
                .environment(environment(temporary))
                .build();

        final ToolResult result = InvocationRunner.builder().build().run(invocation);

        assertThat(result).isInstanceOf(ToolResult.Succeeded.class);
        assertThat(((ToolResult.Succeeded) result).outputs()).containsExactly(object);
        assertThat(object).isRegularFile();
    }

    /**
     * Creates a generated source and records the exact refined-map request.
     *
     * @param temporary caller-owned fixture directory
     * @return source-map fixture
     * @throws IOException if the generated source cannot be written
     */
    @NotNull
    private static MappingFixture mappingFixture(@NotNull final Path temporary) throws IOException {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.ae", "first\nsecond\nmissing\n"));
        final PresumedNames.Builder names = PresumedNames.builder();
        final String presumedName = names.register(unit);
        final String generatedText = "#line 2 \"" + presumedName + "\"\n"
                + "int main(void) {\n"
                + "  return missing;\n"
                + "}\n";
        final Path generated = Files.writeString(temporary.resolve("generated.c"), generatedText);
        final AtomicInteger mappedLine = new AtomicInteger(-1);
        final AtomicInteger mappedColumn = new AtomicInteger(-1);
        final LocationMapper mapper = LocationMapper.of(
                names.build(),
                sources,
                generated.getFileName().toString(),
                generatedText,
                (line, column) -> {
                    mappedLine.set(line);
                    mappedColumn.set(column);
                    return unit.span(13, 20);
                });
        return new MappingFixture(unit, generated, mapper, mappedLine, mappedColumn);
    }

    /**
     * Builds the deterministic child environment required by compiler tests.
     *
     * @param temporary caller-owned fixture directory
     * @return minimal environment with a private compiler temporary directory
     */
    @NotNull
    private static ProcessEnvironment environment(@NotNull final Path temporary) {
        return ProcessEnvironment.minimal().with("TMPDIR", temporary.toString());
    }

    /**
     * Returns a process-free installation fixture or aborts the current optional-tool test.
     *
     * <p>Discovery has its own real-tool coverage. Building the value directly limits optional-tool coverage to five
     * intentional compiler invocations instead of repeating version and feature probes for every test.
     *
     * @param kind requested compiler kind
     * @param path literal optional-tool path
     * @return installation fixture for the executable
     */
    @NotNull
    private static ToolInstallation installed(@NotNull final ToolKind kind, @NotNull final Path path) {
        Assumptions.assumeTrue(Files.isExecutable(path), path + " is not installed");
        if (kind.equals(ToolKind.GCC)) {
            return ToolInstallations.of(kind, ToolVendor.GNU, path, ToolFeature.GCC_JSON_DIAGNOSTICS);
        }
        return ToolInstallations.of(kind, ToolVendor.UPSTREAM_LLVM, path);
    }

    /**
     * Groups generated-source mapping fixtures and recorded map arguments.
     *
     * @param unit guest source unit
     * @param generated generated C source
     * @param mapper configured source-location mapper
     * @param mappedLine last generated line requested by the mapper
     * @param mappedColumn last generated UTF-16 column requested by the mapper
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MappingFixture(@NotNull SourceUnit unit,
            @NotNull Path generated,
            @NotNull LocationMapper mapper,
            @NotNull AtomicInteger mappedLine,
            @NotNull AtomicInteger mappedColumn) {
    }
}
