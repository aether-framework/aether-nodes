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

import de.splatgames.aether.nodes.process.exec.Command;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Tests immutable accepted-tool installations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("ToolInstallation")
class ToolInstallationTest {

    @Test
    @DisplayName("commands prepend wrapper arguments and keep the as-found executable")
    void buildsCommands() {
        final ToolInstallation installation = installation("0".repeat(64), Path.of("/usr/bin/ccache"));

        final Command varargs = installation.command("-c", "a.c");
        final Command list = installation.command(List.of("-S", "a.c"));

        assertThat(varargs.program()).isEqualTo(Path.of("/usr/bin/ccache").toString());
        assertThat(varargs.arguments()).containsExactly("gcc", "-m32", "-c", "a.c");
        assertThat(list.arguments()).containsExactly("gcc", "-m32", "-S", "a.c");
    }

    @Test
    @DisplayName("commands reject absent arguments and NUL content")
    void validatesCommandArguments() {
        final ToolInstallation installation = installation("f".repeat(64), Path.of("/tool"));

        assertThatNullPointerException().isThrownBy(() -> installation.command((String[]) null));
        assertThatNullPointerException().isThrownBy(() -> installation.command((List<String>) null));
        assertThatNullPointerException().isThrownBy(() -> installation.command(new String[]{"-c", null}));
        assertThatIllegalArgumentException().isThrownBy(() -> installation.command("a\0b"));
    }

    @Test
    @DisplayName("features iterate in enum order and cannot be modified")
    void copiesFeatures() {
        final ToolInstallation installation = installation("1".repeat(64), Path.of("/tool"));

        assertThat(installation.features())
                .containsExactly(ToolFeature.SARIF_DIAGNOSTICS, ToolFeature.RSP_QUOTING)
                .isUnmodifiable();
        assertThat(installation.has(ToolFeature.RSP_QUOTING)).isTrue();
        assertThatNullPointerException().isThrownBy(() -> installation.has(null));
    }

    @Test
    @DisplayName("all fields define equality while fingerprints provide distributed hashes")
    void definesEqualityAndHashing() {
        final ToolInstallation first = installation("2".repeat(64), Path.of("/tool"));
        final ToolInstallation equal = installation("2".repeat(64), Path.of("/tool"));
        final ToolInstallation other = installation("3".repeat(64), Path.of("/tool"));
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            final String hex = Integer.toHexString(index);
            final String fingerprint = "0".repeat(64 - hex.length()) + hex;
            hashes.add(installation(fingerprint, Path.of("/tool")).hashCode());
        }

        assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal).isNotEqualTo(other);
        assertThat(hashes).hasSizeGreaterThan(990);
    }

    @Test
    @DisplayName("text form is literal, ordered and bounded")
    void hasBoundedText() {
        final ToolInstallation installation = installation("4".repeat(64), Path.of("/usr/local/bin/clang-21"));
        final ToolInstallation longPath = installation("5".repeat(64), Path.of("/" + "x".repeat(600)));

        assertThat(installation.toString()).isEqualTo(
                "ToolInstallation[clang 21.1.8 " + Path.of("/usr/local/bin/clang-21")
                        + " features=[sarif-diagnostics, rsp-quoting]]");
        assertThat(longPath.toString()).hasSize(512).endsWith("...");
    }

    @Test
    @DisplayName("constructor validates required values, source and fingerprint")
    void validatesConstruction() {
        final ToolVersion version = version();

        assertThatNullPointerException().isThrownBy(() -> new ToolInstallation(
                null, Path.of("/tool"), Path.of("/real"), "PATH", version, null, List.of(), Set.of(), "0".repeat(64)));
        assertThatIllegalArgumentException().isThrownBy(() -> new ToolInstallation(
                ToolKind.CLANG,
                Path.of("/tool"),
                Path.of("/real"),
                "",
                version,
                null,
                List.of(),
                Set.of(),
                "0".repeat(64)));
        assertThatIllegalArgumentException().isThrownBy(() -> new ToolInstallation(
                ToolKind.CLANG,
                Path.of("/tool"),
                Path.of("/real"),
                "PATH",
                version,
                null,
                List.of(),
                Set.of(),
                "ABC"));
    }

    /**
     * Creates one representative installation.
     *
     * @param fingerprint stable fingerprint text
     * @param executable as-found executable
     * @return immutable installation
     */
    @NotNull
    private static ToolInstallation installation(@NotNull final String fingerprint,
            @NotNull final Path executable) {
        return new ToolInstallation(
                ToolKind.CLANG,
                executable,
                Path.of("/real/clang"),
                "PATH",
                version(),
                "x86_64-pc-linux-gnu",
                List.of("gcc", "-m32"),
                Set.of(ToolFeature.RSP_QUOTING, ToolFeature.SARIF_DIAGNOSTICS),
                fingerprint);
    }

    /**
     * Creates the literal version shared by installation tests.
     *
     * @return immutable clang version
     */
    @NotNull
    private static ToolVersion version() {
        return new ToolVersion(
                ToolVendor.UPSTREAM_LLVM,
                "Debian",
                21,
                1,
                8,
                OptionalInt.of(21),
                "Debian clang version 21.1.8");
    }
}
