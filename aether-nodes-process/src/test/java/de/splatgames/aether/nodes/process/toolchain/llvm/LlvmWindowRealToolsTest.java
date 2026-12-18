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

import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Checks the supported LLVM window against each real selected clang installation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("toolchain")
class LlvmWindowRealToolsTest {

    @ParameterizedTest(name = "checks {0}")
    @MethodSource("de.splatgames.aether.nodes.process.toolchain.llvm.LlvmUnderTest#clangArguments")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("selected clang lies in the tested window and matches an explicitly requested matrix major")
    void checksSelectedClang(@Nullable final Path clangPath) {
        assumeTrue(clangPath != null, "no tested clang installation is available");
        final ToolInstallation clang = LlvmUnderTest.install(Objects.requireNonNull(clangPath, "clangPath"));

        assertThat(LlvmWindow.supported().check(clang)).isNull();
        assertThat(clang.version().llvmMajor()).isPresent();
        final String requested = System.getProperty("aether.llvm.major");
        if (requested != null) {
            assertThat(clang.version().llvmMajor().orElseThrow()).isEqualTo(Integer.parseInt(requested));
        }
    }
}
