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

package de.splatgames.aether.nodes.process.internal;

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes capture invariants and independence from deterministic chunk splitting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HeadTailBufferFuzzTest {

    @FuzzTest
    void chunkingIndependent(@NotNull final byte @NotNull [] input) {
        final int headBytes = input.length > 0 ? Byte.toUnsignedInt(input[0]) % 65 : 0;
        final int tailBytes = input.length > 1 ? Byte.toUnsignedInt(input[1]) % 65 : 0;
        final byte[] data = input.length > 2 ? Arrays.copyOfRange(input, 2, input.length) : new byte[0];
        final HeadTailBuffer buffer = new HeadTailBuffer(headBytes, tailBytes);
        int offset = 0;
        while (offset < data.length) {
            final int length = Math.min(1 + (Byte.toUnsignedInt(data[offset]) % 17), data.length - offset);
            buffer.append(data, offset, length);
            offset += length;
        }
        final HeadTailBuffer.Snapshot snapshot = buffer.snapshot();
        final int expectedHeadLength = Math.min(data.length, headBytes);
        final int expectedTailLength = Math.min(data.length - expectedHeadLength, tailBytes);
        final byte[] expectedHead = Arrays.copyOfRange(data, 0, expectedHeadLength);
        final byte[] expectedTail = Arrays.copyOfRange(data, data.length - expectedTailLength, data.length);
        assertAll(
                () -> assertThat(snapshot.head()).containsExactly(expectedHead),
                () -> assertThat(snapshot.tail()).containsExactly(expectedTail),
                () -> assertThat(snapshot.total()).isEqualTo(data.length));
    }
}
