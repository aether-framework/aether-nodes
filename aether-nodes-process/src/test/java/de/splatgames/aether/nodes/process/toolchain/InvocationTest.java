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
import de.splatgames.aether.nodes.process.exec.Stdin;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.ToolLocation;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.ToolSeverity;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies invocation defaults, validation, path resolution and builder snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InvocationTest {

    @Test
    @DisplayName("uses parser, mapper, environment, stdin and demangler defaults")
    void usesInvocationDefaults() {
        final ToolInstallation compiler = ToolInstallations.of(
                ToolKind.CLANG, ToolVendor.UPSTREAM_LLVM, Path.of("clang"));
        final Invocation invocation = Invocation.builder(compiler).build();

        assertThat(invocation.tool()).isSameAs(compiler);
        assertThat(invocation.arguments()).isEmpty();
        assertThat(invocation.inputs()).isEmpty();
        assertThat(invocation.outputs()).isEmpty();
        assertThat(invocation.parser().parse("x.c:1:2: error: bad", null).diagnostics().get(0))
                .satisfies(diagnostic -> {
                    assertThat(diagnostic.severity()).isEqualTo(ToolSeverity.ERROR);
                    assertThat(diagnostic.location().columnKind()).isEqualTo(ToolLocation.ColumnKind.BYTE);
                });
        assertThat(invocation.mapper().map(ToolLocation.of(
                "x.c", 1, 2, ToolLocation.ColumnKind.BYTE))).isNull();
        assertThat(invocation.environment().resolve(Map.of("HOME", "home")))
                .containsEntry("LC_ALL", "C")
                .containsEntry("LANG", "C");
        assertThat(invocation.workingDirectory()).isNull();
        assertThat(invocation.stdin()).isEqualTo(Stdin.empty());
        assertThat(invocation.demangler().apply("symbol")).isEqualTo("symbol");
        assertThat(invocation.generatedCode()).isFalse();
    }

    @Test
    @DisplayName("enables response files only for supported compiler, linker and archive families")
    void derivesResponseFileDefaults() {
        assertThat(invocation(ToolKind.CLANG).responseFilesAllowed()).isTrue();
        assertThat(invocation(ToolKind.LLD).responseFilesAllowed()).isTrue();
        assertThat(invocation(ToolKind.AR).responseFilesAllowed()).isTrue();
        assertThat(invocation(ToolKind.LLVM_AR).responseFilesAllowed()).isTrue();
        assertThat(invocation(ToolKind.LLC).responseFilesAllowed()).isFalse();
        assertThat(invocation(ToolKind.WASM_OPT).responseFilesAllowed()).isFalse();
        assertThat(invocation(ToolKind.custom("other")).responseFilesAllowed()).isFalse();
    }

    @Test
    @DisplayName("argument calls append and reject null or NUL values")
    void appendsValidatedArguments() {
        final Invocation.Builder builder = Invocation.builder(installation(ToolKind.CLANG));
        builder.arguments("-c", "source.c");
        builder.arguments(List.of("-o", "output.o"));

        assertThat(builder.build().arguments()).containsExactly("-c", "source.c", "-o", "output.o");
        assertThatNullPointerException().isThrownBy(() -> builder.arguments((String[]) null));
        assertThatNullPointerException().isThrownBy(() -> builder.arguments(java.util.Arrays.asList("ok", null)))
                .withMessageContaining("arguments[1]");
        assertThatIllegalArgumentException().isThrownBy(() -> builder.arguments("bad\0argument"))
                .withMessageContaining("arguments[0]");
        assertThat(builder.build().arguments()).containsExactly("-c", "source.c", "-o", "output.o");
    }

    @Test
    @DisplayName("relative declarations require and resolve against an explicit working directory")
    void resolvesDeclaredPaths(@NotNull @TempDir final Path directory) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Invocation.builder(installation(ToolKind.CLANG)).output(Path.of("out.o")).build())
                .withMessageContaining("output");

        final Invocation invocation = Invocation.builder(installation(ToolKind.CLANG))
                .workingDirectory(directory)
                .input(Path.of("source.c"))
                .input(Path.of("source.c"))
                .output(Path.of("build/../out.o"))
                .output(directory.resolve("out.o"))
                .build();

        assertThat(invocation.workingDirectory()).isEqualTo(directory.toAbsolutePath().normalize());
        assertThat(invocation.inputs()).containsExactly(directory.resolve("source.c").toAbsolutePath().normalize());
        assertThat(invocation.outputs()).containsExactly(directory.resolve("out.o").toAbsolutePath().normalize());
    }

    @Test
    @DisplayName("builder reuse creates independent snapshots of every mutable collection")
    void reusesBuilderIndependently(@NotNull @TempDir final Path directory) {
        final Invocation.Builder builder = Invocation.builder(installation(ToolKind.CLANG))
                .workingDirectory(directory)
                .arguments("one")
                .input(Path.of("one.c"));
        final Invocation first = builder.build();
        builder.arguments("two").input(Path.of("two.c")).responseFiles(false).generatedCode(true);
        final Invocation second = builder.build();

        assertThat(first.arguments()).containsExactly("one");
        assertThat(first.inputs()).containsExactly(directory.resolve("one.c").toAbsolutePath().normalize());
        assertThat(first.responseFilesAllowed()).isTrue();
        assertThat(first.generatedCode()).isFalse();
        assertThat(second.arguments()).containsExactly("one", "two");
        assertThat(second.inputs()).hasSize(2);
        assertThat(second.responseFilesAllowed()).isFalse();
        assertThat(second.generatedCode()).isTrue();
    }

    @Test
    @DisplayName("custom values are retained and debug text never exposes arguments")
    void retainsCustomPolicies(@NotNull @TempDir final Path directory) {
        final ProcessEnvironment environment = ProcessEnvironment.empty().with("ONLY", "value");
        final Stdin stdin = Stdin.utf8("input");
        final Invocation invocation = Invocation.builder(installation(ToolKind.CLANG))
                .arguments("secret-value")
                .workingDirectory(directory)
                .parser((stderr, structured) -> de.splatgames.aether.nodes.process.toolchain.diagnostic.ParsedToolOutput
                        .empty())
                .mapper(location -> null)
                .environment(environment)
                .stdin(stdin)
                .demangler(symbol -> "guest-" + symbol)
                .responseFiles(false)
                .build();

        assertThat(invocation.environment()).isSameAs(environment);
        assertThat(invocation.stdin()).isSameAs(stdin);
        assertThat(invocation.demangler().apply("name")).isEqualTo("guest-name");
        assertThat(invocation.responseFilesAllowed()).isFalse();
        assertThat(invocation.toString())
                .isEqualTo("Invocation[clang 1 arguments, generatedCode=false]")
                .doesNotContain("secret-value");
    }

    @Test
    @DisplayName("builder setters reject null values")
    void rejectsNullBuilderValues() {
        final Invocation.Builder builder = Invocation.builder(installation(ToolKind.CLANG));

        assertThatNullPointerException().isThrownBy(() -> Invocation.builder(null));
        assertThatNullPointerException().isThrownBy(() -> builder.arguments((List<String>) null));
        assertThatNullPointerException().isThrownBy(() -> builder.input(null));
        assertThatNullPointerException().isThrownBy(() -> builder.output(null));
        assertThatNullPointerException().isThrownBy(() -> builder.parser(null));
        assertThatNullPointerException().isThrownBy(() -> builder.mapper(null));
        assertThatNullPointerException().isThrownBy(() -> builder.environment(null));
        assertThatNullPointerException().isThrownBy(() -> builder.workingDirectory(null));
        assertThatNullPointerException().isThrownBy(() -> builder.stdin(null));
        assertThatNullPointerException().isThrownBy(() -> builder.demangler(null));
    }

    /**
     * Creates one default invocation for a kind.
     *
     * @param kind requested kind
     * @return default invocation
     */
    @NotNull
    private static Invocation invocation(@NotNull final ToolKind kind) {
        return Invocation.builder(installation(kind)).build();
    }

    /**
     * Creates a fixture installation with a vendor appropriate for parser defaults.
     *
     * @param kind requested kind
     * @return immutable fixture installation
     */
    @NotNull
    private static ToolInstallation installation(@NotNull final ToolKind kind) {
        final ToolVendor vendor = kind.equals(ToolKind.GCC) ? ToolVendor.GNU : ToolVendor.UPSTREAM_LLVM;
        return ToolInstallations.of(kind, vendor, Path.of(kind.programName()));
    }
}
