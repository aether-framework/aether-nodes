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

package de.splatgames.aether.nodes.wasm.testing;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.wasm.internal.Leb128;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes exact-length unsigned integer writing against the shared decoder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UncheckedModuleWriterFuzzTest {

    @FuzzTest
    @EnabledIfEnvironmentVariable(named = "JAZZER_FUZZ", matches = "1")
    void paddedIntegersDecode(final long value, final int length) {
        final boolean inRange = value >= 0 && value <= 0xFFFF_FFFFL;
        final boolean validLength = length >= 1 && length <= 5;
        final boolean fits = validLength && (length == 5 || value >= 0 && value < 1L << (length * 7));
        try {
            final byte[] bytes = UncheckedModuleWriter.fragment().u32Padded(value, length).toBytes();
            final Leb128.Decoded decoded = Leb128.decode(bytes, 0, bytes.length, Leb128.Format.U32);
            assertThat(inRange && fits).isTrue();
            assertThat(decoded).isEqualTo(new Leb128.Decoded(value, length, Leb128.Status.OK));
        } catch (final IllegalArgumentException exception) {
            assertThat(inRange && fits).isFalse();
        }
    }

    @Test
    @DisplayName("boundary padded integers decode to their value and requested length")
    void boundarySeedsDecode() {
        paddedIntegersDecode(0, 1);
        paddedIntegersDecode(127, 1);
        paddedIntegersDecode(128, 2);
        paddedIntegersDecode(4_294_967_295L, 5);
    }
}
