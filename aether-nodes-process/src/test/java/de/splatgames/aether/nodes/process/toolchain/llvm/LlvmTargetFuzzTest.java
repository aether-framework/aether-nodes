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

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks totality and round-trip invariants of LLVM module-header parsing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LlvmTargetFuzzTest {

    @FuzzTest
    void parseIsTotal(@NotNull final byte @NotNull [] bytes) {
        final String module = new String(bytes, StandardCharsets.UTF_8);
        final LlvmTarget target = LlvmTarget.parse(module);
        if (target != null) {
            assertThat(target.triple()).isNotEmpty().doesNotContain("\"", "\\", "\n", "\r", "\u0000", "\u007f");
            assertThat(target.dataLayout()).doesNotContain("\"", "\\", "\n", "\r", "\u0000", "\u007f");
            assertThat(LlvmTarget.parse(target.header())).isEqualTo(target);
        }
    }
}
