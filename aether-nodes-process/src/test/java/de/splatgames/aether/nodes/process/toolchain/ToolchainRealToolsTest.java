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

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Cross-checks discovery against optional tools installed on the test host.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("toolchain")
@DisplayName("Installed toolchains")
class ToolchainRealToolsTest {

    @Test
    @Timeout(60)
    @DisplayName("configured clang 17 reports upstream identity and pre-debug-record features when installed")
    void probesClang17WhenInstalled() {
        final Path path = Path.of("/usr/lib/llvm-17/bin/clang");
        Assumptions.assumeTrue(Files.isExecutable(path), "clang 17 is not installed at the test path");

        final ToolInstallation clang = ToolchainProbe.system()
                .withConfigured(ToolKind.CLANG, path)
                .find(ToolKind.CLANG);

        assertAll(
                () -> assertThat(clang.version().major()).isEqualTo(17),
                () -> assertThat(clang.version().vendor()).isEqualTo(ToolVendor.UPSTREAM_LLVM),
                () -> assertThat(clang.version().llvmMajor()).hasValue(17),
                () -> assertThat(clang.features()).contains(
                        ToolFeature.SARIF_DIAGNOSTICS,
                        ToolFeature.RSP_QUOTING,
                        ToolFeature.WASM32_TARGET),
                () -> assertThat(clang.features()).doesNotContain(ToolFeature.DEBUG_RECORDS));
    }

    @Test
    @Timeout(60)
    @DisplayName("configured clang 21 accepts debug records when installed")
    void probesClang21WhenInstalled() {
        final Path path = Path.of("/usr/lib/llvm-21/bin/clang");
        Assumptions.assumeTrue(Files.isExecutable(path), "clang 21 is not installed at the test path");

        final ToolInstallation clang = ToolchainProbe.system()
                .withConfigured(ToolKind.CLANG, path)
                .find(ToolKind.CLANG);

        assertThat(clang.version().major()).isEqualTo(21);
        assertThat(clang.features()).contains(ToolFeature.DEBUG_RECORDS);
    }

    @Test
    @Timeout(60)
    @DisplayName("installed GCC feature probes agree with the reported major")
    void probesGccWhenInstalled() {
        final Path path = Path.of("/usr/bin/gcc");
        Assumptions.assumeTrue(Files.isExecutable(path), "GCC is not installed at the test path");

        final ToolInstallation gcc = ToolchainProbe.system()
                .withConfigured(ToolKind.GCC, path)
                .find(ToolKind.GCC);

        assertThat(gcc.version().vendor()).isEqualTo(ToolVendor.GNU);
        if (gcc.version().major() <= 15) {
            assertThat(gcc.features()).contains(ToolFeature.GCC_JSON_DIAGNOSTICS);
        } else {
            assertThat(gcc.features()).doesNotContain(ToolFeature.GCC_JSON_DIAGNOSTICS);
        }
        if (gcc.version().major() >= 13) {
            assertThat(gcc.features()).contains(ToolFeature.SARIF_DIAGNOSTICS);
        } else {
            assertThat(gcc.features()).doesNotContain(ToolFeature.SARIF_DIAGNOSTICS);
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("configured llc 21 reports target and debug-record support when installed")
    void probesLlc21WhenInstalled() {
        final Path path = Path.of("/usr/lib/llvm-21/bin/llc");
        Assumptions.assumeTrue(Files.isExecutable(path), "llc 21 is not installed at the test path");

        final ToolInstallation llc = ToolchainProbe.system()
                .withConfigured(ToolKind.LLC, path)
                .find(ToolKind.LLC);

        assertAll(
                () -> assertThat(llc.defaultTarget()).isNotNull(),
                () -> assertThat(llc.features()).contains(
                        ToolFeature.WASM32_TARGET, ToolFeature.DEBUG_RECORDS));
    }

    @Test
    @Timeout(60)
    @DisplayName("configured ld.lld retains its driver path instead of the shared real binary when installed")
    void keepsLldDriverPathWhenInstalled() {
        final Path path = Path.of("/usr/bin/ld.lld-17");
        Assumptions.assumeTrue(Files.isExecutable(path), "ld.lld 17 is not installed at the test path");

        final ToolInstallation lld = ToolchainProbe.system()
                .withConfigured(ToolKind.LLD, path)
                .find(ToolKind.LLD);

        assertThat(lld.executable()).isEqualTo(path);
        assertThat(lld.realPath()).isNotEqualTo(path);
    }

    @Test
    @Timeout(60)
    @DisplayName("configured wasm-opt reports Binaryen identity when installed")
    void probesWasmOptWhenInstalled() {
        final Path path = Path.of("/usr/bin/wasm-opt");
        Assumptions.assumeTrue(Files.isExecutable(path), "wasm-opt is not installed at the test path");

        final ToolInstallation wasmOpt = ToolchainProbe.system()
                .withConfigured(ToolKind.WASM_OPT, path)
                .find(ToolKind.WASM_OPT);

        assertThat(wasmOpt.version().vendor()).isEqualTo(ToolVendor.BINARYEN);
        assertThat(wasmOpt.features()).isEmpty();
    }

    @Test
    @Timeout(60)
    @DisplayName("system clang discovery is stable across a memoized second call when clang is installed")
    void memoizesSystemClangWhenInstalled() {
        final ToolInstallation first = ToolchainProbe.system().find(ToolKind.CLANG);
        Assumptions.assumeTrue(first != null, "no clang installation is discoverable");

        final ToolInstallation second = ToolchainProbe.system().find(ToolKind.CLANG);

        assertThat(second).isEqualTo(first);
    }
}
