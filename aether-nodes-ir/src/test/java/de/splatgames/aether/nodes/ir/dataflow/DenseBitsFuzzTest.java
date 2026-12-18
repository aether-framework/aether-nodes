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

package de.splatgames.aether.nodes.ir.dataflow;

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.BitSet;

/**
 * Fuzzes persistent bit-vector operations against {@link BitSet}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DenseBitsFuzzTest {

    /**
     * Maximum decoded operations per fuzz input.
     */
    private static final int MAX_OPERATIONS = 512;

    /**
     * Number of persistent values in the decoded operation pool.
     */
    private static final int POOL_SIZE = 8;

    /**
     * Exclusive upper bound for decoded bit indices.
     */
    private static final int BIT_LIMIT = 4_096;

    @FuzzTest
    @DisplayName("bounded operation scripts match BitSet and preserve canonical value contracts")
    void fuzzOperations(@NotNull final byte[] data) {
        final DenseBits[] values = new DenseBits[POOL_SIZE];
        final BitSet[] mirrors = new BitSet[POOL_SIZE];
        for (int index = 0; index < POOL_SIZE; index++) {
            values[index] = DenseBits.empty();
            mirrors[index] = new BitSet(BIT_LIMIT);
        }

        int cursor = 0;
        final int operations = Math.min(MAX_OPERATIONS, data.length / 4);
        for (int operation = 0; operation < operations; operation++) {
            final int selector = Byte.toUnsignedInt(data[cursor++]) % 5;
            final int target = Byte.toUnsignedInt(data[cursor++]) % POOL_SIZE;
            final int argument = Byte.toUnsignedInt(data[cursor++]) % POOL_SIZE;
            final int bit = ((Byte.toUnsignedInt(data[cursor++]) << 4) | operation) % BIT_LIMIT;
            switch (selector) {
                case 0 -> {
                    values[target] = values[target].with(bit);
                    mirrors[target].set(bit);
                }
                case 1 -> {
                    values[target] = values[target].without(bit);
                    mirrors[target].clear(bit);
                }
                case 2 -> {
                    values[target] = values[target].union(values[argument]);
                    mirrors[target].or(mirrors[argument]);
                }
                case 3 -> {
                    values[target] = values[target].intersection(values[argument]);
                    mirrors[target].and(mirrors[argument]);
                }
                case 4 -> {
                    values[target] = values[target].minus(values[argument]);
                    mirrors[target].andNot(mirrors[argument]);
                }
                default -> throw new AssertionError("unreachable operation selector");
            }
            verify(values[target], mirrors[target]);
        }
    }

    /**
     * Compares all observable membership, ordering and canonical-empty properties.
     *
     * @param value the dense value under test
     * @param mirror the mutable reference value
     */
    @SuppressWarnings("ReferenceEquality")
    private static void verify(@NotNull final DenseBits value, @NotNull final BitSet mirror) {
        if (value.cardinality() != mirror.cardinality()) {
            throw new AssertionError("cardinality differed from BitSet");
        }
        if (mirror.isEmpty() && value != DenseBits.empty()) {
            throw new AssertionError("empty result was not canonical");
        }
        final ArrayList<Integer> actual = new ArrayList<>();
        value.forEach(actual::add);
        if (actual.size() != mirror.cardinality()) {
            throw new AssertionError("forEach count differed from cardinality");
        }
        int position = 0;
        for (int bit = mirror.nextSetBit(0); bit >= 0; bit = mirror.nextSetBit(bit + 1)) {
            if (!value.get(bit) || actual.get(position) != bit || value.nextSetBit(bit) != bit) {
                throw new AssertionError("membership or order differed from BitSet");
            }
            position++;
        }
        final DenseBits rebuilt = actual.stream().reduce(
                DenseBits.empty(),
                (bits, bit) -> bits.with(bit),
                DenseBits::union);
        if (!value.equals(rebuilt) || value.hashCode() != rebuilt.hashCode()) {
            throw new AssertionError("equal reconstructed value had different equality or hash");
        }
    }
}
