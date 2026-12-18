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

package de.splatgames.aether.nodes.wasm.type;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies every abstract heap-type byte, keyword and declaration position.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AbsHeapTypeTest {

    @Test
    @DisplayName("abstract heap types expose exact binary bytes in declaration order")
    void exposesExactBytes() {
        assertAll(
                () -> assertThat(AbsHeapType.values()).hasSize(12),
                () -> assertThat(Arrays.stream(AbsHeapType.values()).mapToInt(AbsHeapType::byteCode).toArray())
                        .containsExactly(0x74, 0x73, 0x72, 0x71, 0x70, 0x6F, 0x6E, 0x6D, 0x6C, 0x6B, 0x6A, 0x69));
    }

    @Test
    @DisplayName("abstract heap types expose exact text keywords in declaration order")
    void exposesExactKeywords() {
        assertThat(Arrays.stream(AbsHeapType.values()).map(AbsHeapType::toString).toList()).containsExactly(
                "noexn", "nofunc", "noextern", "none", "func", "extern",
                "any", "eq", "i31", "struct", "array", "exn");
    }
}
