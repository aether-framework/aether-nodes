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

package de.splatgames.aether.nodes.source;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes segment-table validation and lookup invariants over compact array inputs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SegmentMapFuzzTest {

    @FuzzTest
    @DisplayName("validated segment tables keep starts lookups views and equality consistent")
    void segmentTables(@NotNull final FuzzedDataProvider data) {
        final int size = data.consumeInt(0, 64);
        final int[] lengths = new int[size];
        final byte[] roles = new byte[size];
        final int[] originUnits = new int[size];
        final int[] originStarts = new int[size];
        final int[] originLengths = new int[size];
        for (int index = 0; index < size; index++) {
            lengths[index] = data.consumeInt();
            roles[index] = data.consumeByte();
            originUnits[index] = data.consumeInt();
            originStarts[index] = data.consumeInt();
            originLengths[index] = data.consumeInt();
        }

        final int overrideCount = data.consumeInt(0, 64);
        final int[] overrideSegments = new int[overrideCount];
        final Span[] overrides = new Span[overrideCount];
        for (int index = 0; index < overrideCount; index++) {
            overrideSegments[index] = data.consumeInt();
            final int unit = data.consumeInt() & Integer.MAX_VALUE;
            final int start = data.consumeInt() & Integer.MAX_VALUE;
            overrides[index] = Span.of(unit, start, start);
        }
        final String pool = data.consumeBoolean() ? data.consumeRemainingAsString() : null;
        final SegmentMap map = tryCreate(
                lengths, roles, originUnits, originStarts, originLengths, overrideSegments, overrides, pool);
        if (map == null) {
            return;
        }

        for (int index = 0; index < map.size(); index++) {
            if (map.indexAt(map.start(index)) != index) {
                throw new AssertionError("segment start did not resolve to its index");
            }
            if (!map.asList().get(index).equals(map.segment(index))) {
                throw new AssertionError("list view disagreed with segment accessor");
            }
            final int start = map.start(index);
            final int end = start + map.segmentLength(index);
            assertMappedRange(map.spellingOf(start, end), map, start);
            assertMappedRange(map.coveringOrigin(start, end), map, start);
        }
        if (map.size() > 0 && map.indexAt(map.length()) != map.size() - 1) {
            throw new AssertionError("table end did not resolve to the final segment");
        }

        final SegmentMap equal = SegmentMap.of(
                lengths.clone(), roles.clone(), originUnits.clone(), originStarts.clone(), originLengths.clone(),
                overrideSegments.clone(), overrides.clone(), pool);
        if (!map.equals(equal) || map.hashCode() != equal.hashCode()) {
            throw new AssertionError("cloned table data changed structural equality");
        }
    }

    /**
     * Constructs a fuzz table while treating documented validation failures as rejected inputs.
     *
     * @param lengths segment lengths
     * @param roles encoded roles
     * @param originUnits encoded origin units
     * @param originStarts origin starts
     * @param originLengths origin lengths
     * @param overrideSegments sparse override indices
     * @param overrides sparse override spans
     * @param pool optional synthesized-text pool
     * @return a valid map, or {@code null} when validation rejects the input
     */
    @Nullable
    private static SegmentMap tryCreate(@NotNull final int[] lengths, @NotNull final byte[] roles,
                                        @NotNull final int[] originUnits, @NotNull final int[] originStarts,
                                        @NotNull final int[] originLengths,
                                        @NotNull final int[] overrideSegments,
                                        @NotNull final Span[] overrides, @Nullable final String pool) {
        try {
            return SegmentMap.of(
                    lengths, roles, originUnits, originStarts, originLengths, overrideSegments, overrides, pool);
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * Checks the universal shape of a non-null mapped result.
     *
     * @param mapped the optional mapped span
     * @param map the source segment table
     * @param start the queried expanded start
     */
    private static void assertMappedRange(@Nullable final Span mapped, @NotNull final SegmentMap map,
                                          final int start) {
        if (mapped == null) {
            return;
        }
        if (mapped.start() > mapped.end()) {
            throw new AssertionError("mapped range reversed its endpoints");
        }
        final Span origin = map.origin(map.indexAt(start));
        if (origin == null || !mapped.unit().equals(origin.unit())) {
            throw new AssertionError("mapped range changed the first segment's origin unit");
        }
    }
}
