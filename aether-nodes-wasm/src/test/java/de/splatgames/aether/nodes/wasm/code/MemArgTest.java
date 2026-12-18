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

package de.splatgames.aether.nodes.wasm.code;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies memory-immediate range checks, unsigned rendering and hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MemArgTest {

    @Test
    @DisplayName("accepts boundary alignment exponents and renders offsets as unsigned")
    void acceptsBoundariesAndRendersUnsignedOffset() {
        final MemArg lowest = new MemArg(0, -1L);
        final MemArg highest = new MemArg(63, 0L);

        assertAll(
                () -> assertThat(lowest).hasToString(
                        "MemArg[align=0, offset=18446744073709551615]"),
                () -> assertThat(highest.align()).isEqualTo(63),
                () -> assertThat(highest.offset()).isZero());
    }

    @Test
    @DisplayName("rejects alignment exponents outside zero through sixty-three")
    void rejectsInvalidAlignment() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new MemArg(-1, 0))
                        .withMessage("memarg alignment exponent must be between 0 and 63: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new MemArg(64, 0))
                        .withMessage("memarg alignment exponent must be between 0 and 63: 64"));
    }

    @Test
    @DisplayName("distributes common alignment and offset combinations across distinct hashes")
    void distributesHashes() {
        final Set<Integer> hashes = new HashSet<>();
        for (int align = 0; align <= 4; align++) {
            for (long offset = 0; offset < 200; offset++) {
                hashes.add(new MemArg(align, offset).hashCode());
            }
        }

        assertThat(hashes).hasSize(1_000);
    }
}
