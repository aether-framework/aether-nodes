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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.process.exec.ProcessEnvironment;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallations;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolResult;
import de.splatgames.aether.nodes.process.toolchain.ToolVendor;
import de.splatgames.aether.nodes.process.toolchain.ToolVersion;
import de.splatgames.aether.nodes.process.toolchain.ToolchainCodes;
import de.splatgames.aether.nodes.process.toolchain.ToolchainProbe;
import de.splatgames.aether.nodes.process.toolchain.llvm.LlvmWindow;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies C build configuration, discovery and pre-run result paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CBuildTest {

    /**
     * Per-test path space removed by JUnit.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("explicit compiler uses release and untested-allowing defaults")
    void usesDefaults() {
        final ToolInstallation gcc = ToolInstallations.of(ToolKind.GCC, ToolVendor.GNU, Path.of("/fixture/gcc"));
        final CBuild build = CBuild.of(gcc);

        assertThat(build.compiler()).isSameAs(gcc);
        assertThat(build.profile()).isSameAs(CSafetyProfile.release());
        assertThat(build.window()).isEqualTo(LlvmWindow.supported().allowUntested());
    }

    @Test
    @DisplayName("configuration copies retain compiler while replacing one policy")
    void copiesConfiguration() {
        final ToolInstallation clang = ToolInstallations.of(
                ToolKind.CLANG, ToolVendor.UPSTREAM_LLVM, Path.of("/fixture/clang"));
        final CBuild build = CBuild.of(clang);
        final CBuild debug = build.withProfile(CSafetyProfile.debug());
        final CBuild strict = debug.withWindow(LlvmWindow.supported());

        assertThat(debug).isNotSameAs(build);
        assertThat(debug.compiler()).isSameAs(clang);
        assertThat(debug.profile()).isSameAs(CSafetyProfile.debug());
        assertThat(debug.window()).isEqualTo(build.window());
        assertThat(strict).isNotSameAs(debug);
        assertThat(strict.profile()).isSameAs(CSafetyProfile.debug());
        assertThat(strict.window()).isSameAs(LlvmWindow.supported());
    }

    @Test
    @DisplayName("explicit selection rejects clang-cl and non-compiler tools")
    void rejectsNonCompilerTools() {
        final ToolInstallation clangCl = ToolInstallations.of(
                ToolKind.CLANG_CL, ToolVendor.UPSTREAM_LLVM, Path.of("/fixture/clang-cl"));
        final ToolInstallation ar = ToolInstallations.of(ToolKind.AR, ToolVendor.GNU, Path.of("/fixture/ar"));

        assertThatIllegalArgumentException().isThrownBy(() -> CBuild.of(clangCl))
                .withMessage("clang-cl is not a C compiler driver");
        assertThatIllegalArgumentException().isThrownBy(() -> CBuild.of(ar))
                .withMessage("ar is not a C compiler driver");
    }

    @Test
    @DisplayName("missing compiler returns AN0785 with clang, gcc and cc reports in order")
    void reportsMissingCompiler() {
        final Path clang = this.directory.resolve("missing-clang");
        final Path gcc = this.directory.resolve("missing-gcc");
        final Path cc = this.directory.resolve("missing-cc");
        final ToolchainProbe probe = ToolchainProbe.system()
                .withEnvironment(Map.of())
                .withConfigured(ToolKind.CLANG, clang)
                .withConfigured(ToolKind.GCC, gcc)
                .withConfigured(ToolKind.CC, cc);
        final CBuild build = CBuild.detect(probe);
        final ToolResult object = build.object(CUnit.of("program.c", ""), this.directory.resolve("program.o"));
        final ToolResult executable = build.executable(CUnit.of("program.c", ""), this.directory.resolve("program"));

        assertThat(build.compiler()).isNull();
        assertThat(object).isInstanceOf(ToolResult.Unavailable.class);
        final ToolResult.Unavailable unavailable = (ToolResult.Unavailable) object;
        assertThat(unavailable.kind()).isSameAs(ToolKind.CC);
        assertThat(unavailable.diagnostics()).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isSameAs(ToolchainCodes.TOOL_UNAVAILABLE);
            assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                    .containsExactly(
                            "configured: " + clang.toAbsolutePath().normalize() + ": not found",
                            "configured: " + gcc.toAbsolutePath().normalize() + ": not found",
                            "configured: " + cc.toAbsolutePath().normalize() + ": not found",
                            "install it, put it on PATH, or configure its location");
        });
        assertThat(executable).isInstanceOf(ToolResult.Unavailable.class);
        assertThat(Files.exists(this.directory.resolve("program.o"))).isFalse();
        assertThat(Files.exists(this.directory.resolve("program"))).isFalse();
    }

    @Test
    @DisplayName("clang below LLVM 17 returns AN0786 before creating output directories")
    void rejectsUnsupportedClangBeforeFileWork() {
        final ToolVersion version = new ToolVersion(
                ToolVendor.UPSTREAM_LLVM,
                "",
                16,
                0,
                6,
                OptionalInt.of(16),
                "clang version 16.0.6");
        final ToolInstallation clang = ToolInstallations.versioned(
                ToolKind.CLANG, version, Path.of("/fixture/clang-16"));
        final Path output = this.directory.resolve("not-created/program.o");

        final ToolResult result = CBuild.of(clang).object(CUnit.of("program.c", ""), output);

        assertThat(result).isInstanceOf(ToolResult.Unavailable.class);
        final ToolResult.Unavailable unavailable = (ToolResult.Unavailable) result;
        assertThat(unavailable.kind()).isSameAs(ToolKind.CLANG);
        assertThat(unavailable.diagnostics()).singleElement()
                .extracting(diagnostic -> diagnostic.code())
                .isSameAs(ToolchainCodes.UNSUPPORTED_LLVM_VERSION);
        assertThat(output.getParent()).doesNotExist();
    }

    @Test
    @DisplayName("a compiler that vanishes after selection returns AN0785")
    void reportsVanishedCompiler() {
        final Path missing = this.directory.resolve("vanished-gcc");
        final ToolInstallation compiler = ToolInstallations.of(ToolKind.GCC, ToolVendor.GNU, missing);

        final ToolResult result = CBuild.of(compiler).object(
                CUnit.of("program.c", "int value;\n"), this.directory.resolve("output/program.o"));

        assertThat(result).isInstanceOf(ToolResult.Unavailable.class);
        assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code())
                .containsExactly(ToolchainCodes.TOOL_UNAVAILABLE);
    }

    @Test
    @DisplayName("pre-cancellation aborts before output directory creation")
    void honoursPreCancellation() {
        final ToolInstallation gcc = ToolInstallations.of(ToolKind.GCC, ToolVendor.GNU, Path.of("/fixture/gcc"));
        final Path output = this.directory.resolve("not-created/program.o");

        assertThatThrownBy(() -> CBuild.of(gcc).object(CUnit.of("program.c", ""), output, () -> true))
                .isInstanceOf(CancelledException.class);
        assertThat(output.getParent()).doesNotExist();
    }

    @Test
    @DisplayName("build APIs reject null arguments")
    void rejectsNulls() {
        final ToolInstallation gcc = ToolInstallations.of(ToolKind.GCC, ToolVendor.GNU, Path.of("/fixture/gcc"));
        final CBuild build = CBuild.of(gcc);
        final CUnit unit = CUnit.of("program.c", "");
        final Path output = this.directory.resolve("out");

        assertThatNullPointerException().isThrownBy(() -> CBuild.detect(null)).withMessage("probe");
        assertThatNullPointerException().isThrownBy(() -> CBuild.detect(ToolchainProbe.system(), null))
                .withMessage("cancellation");
        assertThatNullPointerException().isThrownBy(() -> CBuild.of(null)).withMessage("compiler");
        assertThatNullPointerException().isThrownBy(() -> build.withProfile(null)).withMessage("profile");
        assertThatNullPointerException().isThrownBy(() -> build.withWindow(null)).withMessage("window");
        assertThatNullPointerException().isThrownBy(() -> build.object(null, output)).withMessage("unit");
        assertThatNullPointerException().isThrownBy(() -> build.object(unit, null)).withMessage("output");
        assertThatNullPointerException().isThrownBy(() -> build.object(unit, output, null))
                .withMessage("cancellation");
        assertThatNullPointerException().isThrownBy(() -> build.executable(null, output)).withMessage("unit");
        assertThatNullPointerException().isThrownBy(() -> build.executable(unit, null)).withMessage("output");
        assertThatNullPointerException().isThrownBy(() -> build.executable(unit, output, null))
                .withMessage("cancellation");
    }

    @Test
    @DisplayName("environment routes temporary files through POSIX or Windows variables")
    void configuresTemporaryEnvironment() {
        final Path temporary = Path.of("/fixture/tmp");

        assertThat(CBuild.environment(temporary, OsFamily.LINUX).toString())
                .isEqualTo("ProcessEnvironment[minimal, set TMPDIR]");
        assertThat(CBuild.environment(temporary, OsFamily.WINDOWS).toString())
                .startsWith("ProcessEnvironment[minimal, pass ")
                .endsWith(", set TEMP, set TMP]");
    }

    @Test
    @DisplayName("a Windows compiler receives exactly the minimal, Visual Studio and SDK variables in any spelling")
    void passesWindowsSdkVariables() {
        final List<String> allowed = List.of(
                "COMSPEC", "INCLUDE", "LIB", "LIBPATH", "PATH", "PATHEXT", "ProgramData", "ProgramFiles",
                "ProgramFiles(x86)", "ProgramW6432", "SystemDrive", "SYSTEMROOT", "UCRTVersion", "UniversalCRTSdkDir",
                "VCINSTALLDIR", "VCToolsInstallDir", "VCToolsVersion", "VSINSTALLDIR", "windir", "WindowsSdkDir",
                "WindowsSDKVersion");
        final Map<String, String> parent = new HashMap<>();
        for (final String name : allowed) {
            parent.put(name, "value of " + name);
        }
        parent.putAll(Map.of("TEMP", "parent", "TMP", "parent", "SECRET", "abc", "USERPROFILE", "home", "CL", "/O2"));
        final List<String> expected = new ArrayList<>(allowed);
        expected.addAll(List.of("LANG", "LC_ALL", "TEMP", "TMP"));
        final Path temporary = Path.of("/fixture/tmp");
        final ProcessEnvironment windows = CBuild.environment(temporary, OsFamily.WINDOWS);

        if (OsFamily.current().isWindows()) {
            final Map<String, String> upper = new HashMap<>();
            parent.forEach((name, value) -> upper.put(name.toUpperCase(Locale.ROOT), value));
            assertThat(windows.resolve(upper)).hasSize(expected.size()).containsKeys(expected.toArray(String[]::new));
        } else {
            // The parent spelling above is the one the names are declared with, so the POSIX lookup finds them too.
            // PATH is the only minimal Windows name that the POSIX base copies.
            expected.removeAll(List.of("COMSPEC", "PATHEXT", "SYSTEMROOT"));
        }
        assertThat(windows.resolve(parent)).containsOnlyKeys(expected.toArray(String[]::new))
                .containsEntry("INCLUDE", "value of INCLUDE")
                .containsEntry("TEMP", temporary.toString())
                .containsEntry("TMP", temporary.toString());
        assertThat(CBuild.environment(temporary, OsFamily.LINUX).resolve(parent)).doesNotContainKeys(
                "INCLUDE", "LIB", "ProgramData", "SystemDrive", "VCToolsInstallDir");
    }

    @Test
    @DisplayName("text form names the compiler or its absence and the profile")
    void rendersBoundedText() {
        final ToolInstallation gcc = ToolInstallations.of(ToolKind.GCC, ToolVendor.GNU, Path.of("/fixture/gcc"));
        final ToolchainProbe missing = ToolchainProbe.system()
                .withEnvironment(Map.of())
                .withConfigured(ToolKind.CLANG, this.directory.resolve("clang"))
                .withConfigured(ToolKind.GCC, this.directory.resolve("gcc"))
                .withConfigured(ToolKind.CC, this.directory.resolve("cc"));

        assertThat(CBuild.of(gcc).toString())
                .isEqualTo("CBuild[gcc, CSafetyProfile[release, C11, 0 prefix maps]]");
        assertThat(CBuild.detect(missing).toString())
                .isEqualTo("CBuild[no compiler, CSafetyProfile[release, C11, 0 prefix maps]]");
    }
}
