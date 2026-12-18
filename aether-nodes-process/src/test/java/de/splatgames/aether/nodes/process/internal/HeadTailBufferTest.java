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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact non-overlapping prefix and suffix capture across chunk boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HeadTailBufferTest {

    @Test
    @DisplayName("head and tail boundaries retain exact non-overlapping bytes")
    void capturesBoundaries() {
        assertSnapshot(0, new byte[0], new byte[0]);
        assertSnapshot(1, new byte[] {0}, new byte[0]);
        assertSnapshot(3, new byte[] {0, 1, 2}, new byte[0]);
        assertSnapshot(4, new byte[] {0, 1, 2}, new byte[] {3});
        assertSnapshot(5, new byte[] {0, 1, 2}, new byte[] {3, 4});
        assertSnapshot(6, new byte[] {0, 1, 2}, new byte[] {4, 5});
    }

    @Test
    @DisplayName("every two-chunk split produces the same snapshot as one append")
    void isIndependentOfChunkSplits() {
        final byte[] data = bytes(20);
        final HeadTailBuffer oneShot = new HeadTailBuffer(7, 5);
        oneShot.append(data, 0, data.length);
        final HeadTailBuffer.Snapshot expected = oneShot.snapshot();
        for (int split = 0; split <= data.length; split++) {
            final HeadTailBuffer chunked = new HeadTailBuffer(7, 5);
            chunked.append(data, 0, split);
            chunked.append(data, split, data.length - split);
            final HeadTailBuffer.Snapshot actual = chunked.snapshot();
            assertAll(
                    () -> assertThat(actual.head()).containsExactly(expected.head()),
                    () -> assertThat(actual.tail()).containsExactly(expected.tail()),
                    () -> assertThat(actual.total()).isEqualTo(20));
        }
    }

    @Test
    @DisplayName("a three-byte ring wraps over ten single-byte appends")
    void wrapsRing() {
        final HeadTailBuffer buffer = new HeadTailBuffer(0, 3);
        final byte[] data = bytes(10);
        for (int index = 0; index < data.length; index++) {
            buffer.append(data, index, 1);
        }
        assertThat(buffer.snapshot().tail()).containsExactly(7, 8, 9);
    }

    @Test
    @DisplayName("freeze ignores later appends and snapshots allocate fresh arrays")
    void freezesAndCopiesSnapshots() {
        final HeadTailBuffer buffer = new HeadTailBuffer(2, 2);
        buffer.append(new byte[] {1, 2, 3}, 0, 3);
        buffer.freeze();
        buffer.append(new byte[] {4, 5}, 0, 2);
        final HeadTailBuffer.Snapshot first = buffer.snapshot();
        final HeadTailBuffer.Snapshot second = buffer.snapshot();
        first.head()[0] = 9;
        first.tail()[0] = 9;
        assertAll(
                () -> assertThat(buffer.isFrozen()).isTrue(),
                () -> assertThat(buffer.total()).isEqualTo(3),
                () -> assertThat(second.head()).containsExactly(1, 2),
                () -> assertThat(second.tail()).containsExactly(3),
                () -> assertThat(second.head()).isNotSameAs(first.head()),
                () -> assertThat(second.tail()).isNotSameAs(first.tail()));
    }

    /**
     * Asserts one boundary length using head three and tail two.
     *
     * @param length source length
     * @param head expected prefix
     * @param tail expected suffix
     */
    private static void assertSnapshot(final int length,
            @NotNull final byte @NotNull [] head,
            @NotNull final byte @NotNull [] tail) {
        final HeadTailBuffer buffer = new HeadTailBuffer(3, 2);
        final byte[] data = bytes(length);
        buffer.append(data, 0, data.length);
        final HeadTailBuffer.Snapshot snapshot = buffer.snapshot();
        assertAll(
                () -> assertThat(snapshot.head()).containsExactly(head),
                () -> assertThat(snapshot.tail()).containsExactly(tail),
                () -> assertThat(snapshot.total()).isEqualTo(length));
    }

    /**
     * Produces literal ascending byte values for small boundary scenarios.
     *
     * @param length byte count
     * @return ascending bytes from zero
     */
    @NotNull
    private static byte[] bytes(final int length) {
        final byte[] result = new byte[length];
        IntStream.range(0, length).forEach(index -> result[index] = (byte) index);
        return result;
    }
}
