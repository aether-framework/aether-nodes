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

import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallations;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolVendor;
import de.splatgames.aether.nodes.process.toolchain.ToolVersion;
import de.splatgames.aether.nodes.process.toolchain.ToolchainCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies LLVM version-window boundaries and diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LlvmWindowTest {

    /**
     * Matrix declaration line and each quoted major.
     */
    @NotNull
    private static final Pattern MATRIX = Pattern.compile("^\\s*llvm:\\s*\\[(.*)]\\s*$");

    /**
     * Quoted matrix major.
     */
    @NotNull
    private static final Pattern MAJOR = Pattern.compile("'([0-9]+)'");

    @Test
    @DisplayName("declares LLVM 17 through 21 as the tested window")
    void declaresTestedWindow() {
        final LlvmWindow window = LlvmWindow.supported();

        assertThat(window.minimumMajor()).isEqualTo(17);
        assertThat(window.maximumTestedMajor()).isEqualTo(21);
        assertThat(window.allowsUntested()).isFalse();
    }

    @Test
    @DisplayName("checks strict and untested boundaries")
    void checksBoundaries() {
        final LlvmWindow strict = LlvmWindow.supported();
        final LlvmWindow untested = strict.allowUntested();

        assertThat(List.of(
                strict.contains(Integer.MIN_VALUE),
                strict.contains(0),
                strict.contains(16),
                strict.contains(17),
                strict.contains(21),
                strict.contains(22),
                strict.contains(Integer.MAX_VALUE)))
                .containsExactly(false, false, false, true, true, false, false);
        assertThat(List.of(
                untested.contains(Integer.MIN_VALUE),
                untested.contains(16),
                untested.contains(17),
                untested.contains(21),
                untested.contains(22),
                untested.contains(Integer.MAX_VALUE)))
                .containsExactly(false, false, true, true, true, true);
    }

    @Test
    @DisplayName("accepts tested majors and conditionally accepts newer ones")
    void acceptsSupportedMajors() {
        final LlvmWindow strict = LlvmWindow.supported();
        final LlvmWindow untested = strict.allowUntested();

        assertThat(strict.check(clang(17))).isNull();
        assertThat(strict.check(clang(21))).isNull();
        assertThat(strict.check(clang(22))).isNotNull();
        assertThat(untested.check(clang(22))).isNull();
    }

    @Test
    @DisplayName("reports the complete diagnostic for an LLVM version below the minimum")
    void reportsVersionBelowMinimum() {
        final ToolInstallation clang = clang(16);
        final var diagnostic = LlvmWindow.supported().check(clang);

        assertThat(diagnostic).isNotNull();
        assertThat(diagnostic.code()).isSameAs(ToolchainCodes.UNSUPPORTED_LLVM_VERSION);
        assertThat(diagnostic.severity()).isSameAs(Severity.ERROR);
        assertThat(diagnostic.message().toPlainString())
                .isEqualTo("`clang` 16.0.6 is outside the supported LLVM versions 17 to 21");
        assertThat(diagnostic.labels()).isEmpty();
        assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                .containsExactly(
                        Path.of("/fixture/clang").toAbsolutePath() + ": clang version 16.0.6",
                        "select an LLVM installation from 17 to 21");
        assertThat(diagnostic.notes()).extracting(note -> note.kind())
                .containsExactly(NoteKind.NOTE, NoteKind.HELP);
    }

    @Test
    @DisplayName("explains a newer untested LLVM version")
    void explainsNewerVersion() {
        final var diagnostic = LlvmWindow.supported().check(clang(22));

        assertThat(diagnostic).isNotNull();
        assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                .containsExactly(
                        Path.of("/fixture/clang").toAbsolutePath() + ": clang version 22.0.0",
                        "LLVM 22 is newer than the newest tested version",
                        "select an LLVM installation from 17 to 21");
    }

    @Test
    @DisplayName("explains mapped and unmapped Apple clang versions")
    void explainsAppleVersions() {
        final ToolInstallation mapped = versioned(
                ToolKind.CLANG,
                ToolVendor.APPLE,
                15,
                0,
                0,
                OptionalInt.of(16),
                "Apple clang version 15.0.0");
        final ToolInstallation unmapped = versioned(
                ToolKind.CLANG,
                ToolVendor.APPLE,
                16,
                0,
                0,
                OptionalInt.empty(),
                "Apple clang version 16.0.0");
        final var mappedProblem = LlvmWindow.supported().allowUntested().check(mapped);
        final var unmappedProblem = LlvmWindow.supported().check(unmapped);

        assertThat(mappedProblem).isNotNull();
        assertThat(mappedProblem.notes()).extracting(note -> note.message().toPlainString())
                .contains("Apple clang 15.0.0 is based on LLVM 16");
        assertThat(unmappedProblem).isNotNull();
        assertThat(unmappedProblem.notes()).extracting(note -> note.message().toPlainString())
                .contains("the LLVM version behind this Apple clang build is not known");
        assertThat(LlvmWindow.supported().allowUntested().check(unmapped)).isNull();
    }

    @Test
    @DisplayName("rejects a non-LLVM tool in both window modes")
    void rejectsNonLlvmTool() {
        final ToolInstallation gcc = versioned(
                ToolKind.GCC,
                ToolVendor.GNU,
                12,
                2,
                0,
                OptionalInt.empty(),
                "gcc version 12.2.0");
        final var strict = LlvmWindow.supported().check(gcc);
        final var untested = LlvmWindow.supported().allowUntested().check(gcc);

        assertThat(strict).isNotNull();
        assertThat(strict.notes()).extracting(note -> note.message().toPlainString())
                .contains("gcc does not report an LLVM version");
        assertThat(untested).isNotNull();
    }

    @Test
    @DisplayName("shares idempotent configurations with structural text and hashes")
    void sharesConfigurations() {
        final LlvmWindow strict = LlvmWindow.supported();
        final LlvmWindow untested = strict.allowUntested();

        assertThat(strict).isEqualTo(LlvmWindow.supported()).hasSameHashCodeAs(LlvmWindow.supported());
        assertThat(untested).isSameAs(untested.allowUntested()).isNotEqualTo(strict);
        assertThat(strict.toString()).isEqualTo("LlvmWindow[17..21]");
        assertThat(untested.toString()).isEqualTo("LlvmWindow[17..21, untested allowed]");
    }

    @Test
    @DisplayName("rejects a null installation")
    void rejectsNullInstallation() {
        assertThatNullPointerException().isThrownBy(() -> LlvmWindow.supported().check(null))
                .withMessage("tool");
    }

    @Test
    @DisplayName("toolchain matrix covers every tested LLVM major when the workflow is available")
    void matrixCoversTheWindow() throws IOException {
        final Path workflow = Path.of("../.github/workflows/toolchains.yml");
        assumeTrue(Files.isRegularFile(workflow), "workflow is unavailable outside the reactor checkout");
        final List<Integer> majors = new ArrayList<>();
        int declarations = 0;
        for (final String line : Files.readAllLines(workflow)) {
            final Matcher matrix = MATRIX.matcher(line);
            if (matrix.matches()) {
                declarations++;
                final Matcher major = MAJOR.matcher(matrix.group(1));
                while (major.find()) {
                    majors.add(Integer.parseInt(major.group(1)));
                }
            }
        }

        final LlvmWindow window = LlvmWindow.supported();
        final List<Integer> expected = IntStream.rangeClosed(window.minimumMajor(), window.maximumTestedMajor())
                .boxed()
                .toList();
        assertThat(declarations).isEqualTo(1);
        assertThat(majors).containsExactlyElementsOf(expected);
    }

    /**
     * Creates an upstream clang fixture with one LLVM major.
     *
     * @param major upstream LLVM major
     * @return immutable clang installation
     */
    @NotNull
    private static ToolInstallation clang(final int major) {
        return versioned(
                ToolKind.CLANG,
                ToolVendor.UPSTREAM_LLVM,
                major,
                0,
                major == 16 ? 6 : 0,
                OptionalInt.of(major),
                "clang version " + major + ".0." + (major == 16 ? 6 : 0));
    }

    /**
     * Creates a fixture with an exact version identity.
     *
     * @param kind tool kind
     * @param vendor version vendor
     * @param major displayed major
     * @param minor displayed minor
     * @param patch displayed patch
     * @param llvmMajor optional upstream LLVM major
     * @param versionLine identifying line
     * @return immutable installation
     */
    @NotNull
    private static ToolInstallation versioned(@NotNull final ToolKind kind,
            @NotNull final ToolVendor vendor,
            final int major,
            final int minor,
            final int patch,
            @NotNull final OptionalInt llvmMajor,
            @NotNull final String versionLine) {
        final ToolVersion version = new ToolVersion(vendor, "", major, minor, patch, llvmMajor, versionLine);
        return ToolInstallations.versioned(kind, version, Path.of("/fixture/" + kind.programName()));
    }
}
