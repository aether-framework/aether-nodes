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

import de.splatgames.aether.nodes.process.toolchain.ToolFeature;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallations;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolVendor;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies immutable C safety profiles and literal compiler arguments.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CSafetyProfileTest {

    @Test
    @DisplayName("release profile returns the literal GCC JSON argument list without warning suppression")
    void buildsGccJsonReleaseArguments() {
        final ToolInstallation gcc = installation(
                ToolKind.GCC, ToolVendor.GNU, ToolFeature.GCC_JSON_DIAGNOSTICS);

        final List<String> arguments = CSafetyProfile.release().arguments(gcc);

        assertThat(arguments).containsExactly(
                "-std=c11",
                "-fwrapv",
                "-fno-strict-aliasing",
                "-fno-delete-null-pointer-checks",
                "-Werror=implicit-function-declaration",
                "-Werror=incompatible-pointer-types",
                "-Werror=int-conversion",
                "-O2",
                "-fdiagnostics-format=json");
        assertThat(arguments).doesNotContain("-w");
    }

    @Test
    @DisplayName("release profile requests plain GCC diagnostics when no structured feature was proved")
    void buildsPlainGccReleaseArguments() {
        final List<String> arguments = CSafetyProfile.release().arguments(
                installation(ToolKind.GCC, ToolVendor.GNU));

        assertThat(arguments).endsWith("-fdiagnostics-color=never", "-fno-diagnostics-show-caret");
        assertThat(arguments).doesNotContain("-w");
    }

    @Test
    @DisplayName("debug profile uses clang sanitizer trap spelling")
    void buildsClangDebugArguments() {
        final List<String> arguments = CSafetyProfile.debug().arguments(
                installation(ToolKind.CLANG, ToolVendor.UPSTREAM_LLVM));

        assertThat(arguments).containsExactly(
                "-std=c11",
                "-fwrapv",
                "-fno-strict-aliasing",
                "-fno-delete-null-pointer-checks",
                "-Werror=implicit-function-declaration",
                "-Werror=incompatible-pointer-types",
                "-Werror=int-conversion",
                "-O0",
                "-g",
                "-fsanitize=undefined",
                "-fsanitize-trap=undefined",
                "-fno-color-diagnostics",
                "-fno-caret-diagnostics");
    }

    @Test
    @DisplayName("Apple cc uses clang spellings while a custom compiler uses GCC spellings")
    void selectsFamilySpecificDebugSpelling() {
        final ToolInstallation appleCc = installation(ToolKind.CC, ToolVendor.APPLE);
        final ToolInstallation custom = installation(ToolKind.custom("tcc"), ToolVendor.OTHER);

        assertThat(CSafetyProfile.debug().arguments(appleCc)).contains("-fsanitize-trap=undefined");
        assertThat(CSafetyProfile.debug().arguments(custom))
                .contains("-fsanitize-undefined-trap-on-error")
                .doesNotContain("-fsanitize-trap=undefined");
    }

    @Test
    @DisplayName("dialect and prefix maps occur before diagnostic arguments in append order")
    void appendsDialectAndPrefixMapsInOrder() {
        final ToolInstallation gcc = installation(
                ToolKind.GCC, ToolVendor.GNU, ToolFeature.GCC_JSON_DIAGNOSTICS);
        final CSafetyProfile profile = CSafetyProfile.release()
                .withDialect(CDialect.C17)
                .withFilePrefixMap(Path.of("/first"), ".")
                .withFilePrefixMap(Path.of("/second"), "");

        assertThat(profile.dialect()).isSameAs(CDialect.C17);
        assertThat(profile.filePrefixMaps()).containsExactly(Path.of("/first") + "=.", Path.of("/second") + "=");
        assertThat(profile.arguments(gcc)).containsExactly(
                "-std=c17",
                "-fwrapv",
                "-fno-strict-aliasing",
                "-fno-delete-null-pointer-checks",
                "-Werror=implicit-function-declaration",
                "-Werror=incompatible-pointer-types",
                "-Werror=int-conversion",
                "-O2",
                "-ffile-prefix-map=" + Path.of("/first") + "=.",
                "-ffile-prefix-map=" + Path.of("/second") + "=",
                "-fdiagnostics-format=json");
    }

    @Test
    @DisplayName("rejects unrepresentable prefix maps")
    void rejectsInvalidPrefixMaps() {
        final CSafetyProfile profile = CSafetyProfile.release();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> profile.withFilePrefixMap(Path.of(""), "."));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> profile.withFilePrefixMap(Path.of("a=b"), "."));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> profile.withFilePrefixMap(Path.of("a"), "b=c"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> profile.withFilePrefixMap(Path.of("a"), "b\u0000c"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> profile.withFilePrefixMap(Path.of("a"), "b\nc"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> profile.withFilePrefixMap(Path.of("a"), "b\rc"));
    }

    @Test
    @DisplayName("rejects known non-C compiler drivers")
    void rejectsNonCompilerDrivers() {
        final ToolInstallation clangCl = installation(ToolKind.CLANG_CL, ToolVendor.UPSTREAM_LLVM);
        final ToolInstallation llc = installation(ToolKind.LLC, ToolVendor.UPSTREAM_LLVM);

        assertThatIllegalArgumentException().isThrownBy(() -> CSafetyProfile.release().arguments(clangCl))
                .withMessage("clang-cl is not a C compiler driver");
        assertThatIllegalArgumentException().isThrownBy(() -> CSafetyProfile.release().arguments(llc))
                .withMessage("llc is not a C compiler driver");
    }

    @Test
    @DisplayName("rejects null arguments")
    void rejectsNulls() {
        final CSafetyProfile profile = CSafetyProfile.release();

        assertThatNullPointerException().isThrownBy(() -> profile.withDialect(null)).withMessage("dialect");
        assertThatNullPointerException().isThrownBy(() -> profile.withFilePrefixMap(null, "."))
                .withMessage("from");
        assertThatNullPointerException().isThrownBy(() -> profile.withFilePrefixMap(Path.of("a"), null))
                .withMessage("to");
        assertThatNullPointerException().isThrownBy(() -> profile.arguments(null)).withMessage("compiler");
    }

    @Test
    @DisplayName("uses shared defaults and structural copy semantics")
    void hasStructuralValueSemantics() {
        final CSafetyProfile first = CSafetyProfile.release()
                .withDialect(CDialect.C17)
                .withFilePrefixMap(Path.of("a"), "b");
        final CSafetyProfile second = CSafetyProfile.release()
                .withDialect(CDialect.C17)
                .withFilePrefixMap(Path.of("a"), "b");
        final CSafetyProfile c11 = CSafetyProfile.release().withDialect(CDialect.C11);
        final CSafetyProfile c17 = CSafetyProfile.release().withDialect(CDialect.C17);

        assertThat(CSafetyProfile.release()).isSameAs(CSafetyProfile.release());
        assertThat(CSafetyProfile.debug()).isSameAs(CSafetyProfile.debug());
        assertThat(CSafetyProfile.release().optimized()).isTrue();
        assertThat(CSafetyProfile.debug().optimized()).isFalse();
        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
        assertThat(c11.hashCode()).isNotEqualTo(c17.hashCode());
        assertThat(first.toString()).isEqualTo("CSafetyProfile[release, C17, 1 prefix maps]");
    }

    @Test
    @DisplayName("returned argument and prefix-map lists are unmodifiable")
    void returnsUnmodifiableLists() {
        final CSafetyProfile profile = CSafetyProfile.release().withFilePrefixMap(Path.of("a"), "b");
        final List<String> arguments = profile.arguments(installation(ToolKind.GCC, ToolVendor.GNU));

        assertThatThrownBy(() -> profile.filePrefixMaps().add("c=d"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> arguments.add("-w"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    /**
     * Creates a tool installation fixture without starting a process.
     *
     * @param kind tool kind
     * @param vendor version vendor
     * @param features successful feature probes
     * @return immutable installation
     */
    @NotNull
    private static ToolInstallation installation(@NotNull final ToolKind kind,
            @NotNull final ToolVendor vendor,
            @NotNull final ToolFeature @NotNull ... features) {
        return ToolInstallations.of(kind, vendor, Path.of("/fixture/" + kind.programName()), features);
    }
}
