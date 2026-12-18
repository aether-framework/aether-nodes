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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Tests stable and open tool-kind identities.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("ToolKind")
class ToolKindTest {

    @Test
    @DisplayName("predefined kinds retain declaration order, program names and version arguments")
    void exposesBuiltIns() {
        final List<ToolKind> kinds = ToolKind.builtIn();

        assertThat(kinds).containsExactly(
                ToolKind.CLANG,
                ToolKind.CLANG_CL,
                ToolKind.GCC,
                ToolKind.CC,
                ToolKind.LLC,
                ToolKind.OPT,
                ToolKind.LLVM_AS,
                ToolKind.LLVM_AR,
                ToolKind.LLD,
                ToolKind.WASM_LD,
                ToolKind.WASM_OPT,
                ToolKind.AR,
                ToolKind.WASM_TOOLS);
        assertThat(kinds).extracting(ToolKind::name).containsExactly(
                "clang", "clang-cl", "gcc", "cc", "llc", "opt", "llvm-as", "llvm-ar", "lld", "wasm-ld",
                "wasm-opt", "ar", "wasm-tools");
        assertThat(kinds).extracting(ToolKind::programName).containsExactly(
                "clang", "clang-cl", "gcc", "cc", "llc", "opt", "llvm-as", "llvm-ar", "ld.lld", "wasm-ld",
                "wasm-opt", "ar", "wasm-tools");
        assertThat(ToolKind.GCC.versionArguments()).containsExactly("-v");
        assertThat(ToolKind.CC.versionArguments()).containsExactly("-v");
        assertThat(ToolKind.CLANG.versionArguments()).containsExactly("--version");
        assertThat(kinds).isUnmodifiable();
    }

    @Test
    @DisplayName("custom returns canonical predefined values and otherwise preserves the name")
    void createsCustomKinds() {
        final ToolKind custom = ToolKind.custom("x86_64-w64-mingw32-gcc");
        final ToolKind lldProgram = ToolKind.custom("ld.lld");

        assertSame(ToolKind.CLANG, ToolKind.custom("clang"));
        assertThat(custom.name()).isEqualTo("x86_64-w64-mingw32-gcc");
        assertThat(custom.programName()).isEqualTo("x86_64-w64-mingw32-gcc");
        assertThat(custom.versionArguments()).containsExactly("--version");
        assertThat(lldProgram).isNotEqualTo(ToolKind.LLD);
        assertThat(lldProgram.programName()).isEqualTo("ld.lld");
        assertThat(ToolKind.custom("other")).isEqualTo(ToolKind.custom("other"));
        assertThat(custom.toString()).isEqualTo("x86_64-w64-mingw32-gcc");
    }

    @Test
    @DisplayName("custom rejects absent or malformed names")
    void rejectsInvalidNames() {
        assertThatNullPointerException().isThrownBy(() -> ToolKind.custom(null)).withMessageContaining("name");
        for (final String name : List.of("", "Clang", "-x", "a b", "a".repeat(65), "ü")) {
            assertThatIllegalArgumentException().isThrownBy(() -> ToolKind.custom(name));
        }
    }

    @Test
    @DisplayName("name hashes remain distributed for simultaneously held custom kinds")
    void distributesHashes() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(ToolKind.custom("tool-" + index).hashCode());
        }

        assertThat(hashes).hasSizeGreaterThan(990);
    }
}
