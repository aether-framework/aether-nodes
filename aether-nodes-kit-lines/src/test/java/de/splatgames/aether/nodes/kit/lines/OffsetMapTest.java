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

package de.splatgames.aether.nodes.kit.lines;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies offset-map construction, lookup laws and deterministic hash distribution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OffsetMapTest {

    @Test
    @DisplayName("an identity map performs direct mapping and clamps inverse offsets")
    void mapsIdentityRanges() {
        final OffsetMap map = OffsetMap.identity(3, 4);

        assertAll(
                () -> assertThat(map.logicalLength()).isEqualTo(4),
                () -> assertThat(map.segmentCount()).isEqualTo(1),
                () -> assertThat(map.segmentLogicalStart(0)).isZero(),
                () -> assertThat(map.segmentSourceStart(0)).isEqualTo(3),
                () -> assertThat(map.segmentLength(0)).isEqualTo(4),
                () -> assertThat(map.isInserted(0)).isFalse(),
                () -> assertThat(new int[]{map.toSource(0), map.toSource(1), map.toSource(2),
                        map.toSource(3), map.toSource(4)}).containsExactly(3, 4, 5, 6, 7),
                () -> assertThat(map.toLogical(2)).isZero(),
                () -> assertThat(map.toLogical(3)).isZero(),
                () -> assertThat(map.toLogical(6)).isEqualTo(3),
                () -> assertThat(map.toLogical(9)).isEqualTo(4),
                () -> assertThat(map.sourceStart()).isEqualTo(3),
                () -> assertThat(map.sourceEnd()).isEqualTo(7));
    }

    @Test
    @DisplayName("an inserted joiner maps to its anchor with distinct inclusive and exclusive boundaries")
    void mapsInsertedJoiner() {
        final OffsetMap map = OffsetMap.builder()
                .copy(0, 1)
                .insert(1, 1)
                .copy(3, 1)
                .build();

        assertAll(
                () -> assertThat(map.segmentCount()).isEqualTo(3),
                () -> assertThat(new int[]{map.segmentLogicalStart(0), map.segmentLogicalStart(1),
                        map.segmentLogicalStart(2)}).containsExactly(0, 1, 2),
                () -> assertThat(new int[]{map.toSource(0), map.toSource(1), map.toSource(2), map.toSource(3)})
                        .containsExactly(0, 1, 3, 4),
                () -> assertThat(new int[]{map.toSourceEnd(1), map.toSourceEnd(2), map.toSourceEnd(3)})
                        .containsExactly(1, 1, 4),
                () -> assertThat(new int[]{map.toLogical(1), map.toLogical(2), map.toLogical(3), map.toLogical(4)})
                        .containsExactly(1, 1, 2, 3),
                () -> assertThat(map.toLogical(-5)).isZero(),
                () -> assertThat(map.toLogical(100)).isEqualTo(3));
    }

    @Test
    @DisplayName("consecutive insertions retain source-monotone anchors")
    void retainsConsecutiveInsertionsWithMonotoneAnchors() {
        final OffsetMap map = OffsetMap.builder()
                .copy(0, 1)
                .insert(5, 1)
                .insert(5, 1)
                .copy(5, 1)
                .build();

        assertAll(
                () -> assertThat(map.segmentCount()).isEqualTo(4),
                () -> assertThat(new int[]{map.segmentSourceStart(0), map.segmentSourceStart(1),
                        map.segmentSourceStart(2), map.segmentSourceStart(3)}).containsExactly(0, 5, 5, 5),
                () -> assertThat(new int[]{map.toSource(0), map.toSource(1), map.toSource(2), map.toSource(3),
                        map.toSource(4)}).containsExactly(0, 5, 5, 5, 6),
                () -> assertThat(new int[]{map.toSourceEnd(0), map.toSourceEnd(1), map.toSourceEnd(2),
                        map.toSourceEnd(3), map.toSourceEnd(4)}).containsExactly(0, 1, 5, 5, 6),
                () -> assertThat(new int[]{map.toLogical(1), map.toLogical(2), map.toLogical(4), map.toLogical(5)})
                        .containsExactly(1, 1, 1, 3),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OffsetMap.builder().copy(0, 1).insert(5, 1).insert(2, 1))
                        .withMessage("anchor 2 is before previous inserted anchor 5"));
    }

    @Test
    @DisplayName("zero-length insertions and copied pieces retain their mapping boundaries")
    void retainsZeroLengthSegments() {
        final OffsetMap emptyJoiner = OffsetMap.builder()
                .copy(0, 1)
                .insert(1, 0)
                .copy(3, 1)
                .build();
        final OffsetMap emptyFirstPiece = OffsetMap.builder()
                .copy(2, 0)
                .insert(2, 0)
                .copy(4, 1)
                .build();

        assertAll(
                () -> assertThat(emptyJoiner.segmentCount()).isEqualTo(3),
                () -> assertThat(emptyJoiner.segmentLength(1)).isZero(),
                () -> assertThat(emptyJoiner.isInserted(1)).isTrue(),
                () -> assertThat(emptyJoiner.toSource(1)).isEqualTo(3),
                () -> assertThat(emptyJoiner.toSourceEnd(1)).isEqualTo(1),
                () -> assertThat(emptyFirstPiece.segmentCount()).isEqualTo(3),
                () -> assertThat(emptyFirstPiece.toSource(0)).isEqualTo(4),
                () -> assertThat(OffsetMap.identity(8, 0).toSource(0)).isEqualTo(8));
    }

    @Test
    @DisplayName("adjacent contiguous copied ranges merge into the identity representation")
    void mergesContiguousCopies() {
        final OffsetMap built = OffsetMap.builder().copy(0, 2).copy(2, 3).build();
        final OffsetMap identity = OffsetMap.identity(0, 5);

        assertAll(
                () -> assertThat(built.segmentCount()).isEqualTo(1),
                () -> assertThat(built).isEqualTo(identity),
                () -> assertThat(identity).isEqualTo(built),
                () -> assertThat(built.hashCode()).isEqualTo(identity.hashCode()));
    }

    @Test
    @DisplayName("a builder rejects invalid sequence shapes")
    void rejectsInvalidBuilderSequences() {
        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> OffsetMap.builder().insert(0, 0))
                        .withMessageContaining("starts with a copied segment"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> OffsetMap.builder().build())
                        .withMessageContaining("at least one copied segment"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> OffsetMap.builder().copy(0, 1).insert(1, 0).build())
                        .withMessageContaining("ends with a copied segment"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OffsetMap.builder().copy(5, 2).copy(6, 1))
                        .withMessageContaining("sourceStart 6")
                        .withMessageContaining("end 7"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OffsetMap.builder().copy(0, 1).insert(10, 0).copy(2, 1))
                        .withMessageContaining("inserted anchor 10"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OffsetMap.builder().copy(5, 2).insert(6, 0))
                        .withMessageContaining("anchor 6")
                        .withMessageContaining("end 7"));
    }

    @Test
    @DisplayName("a builder rejects negative values and integer overflow")
    void rejectsInvalidBuilderValues() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OffsetMap.identity(-1, 0))
                        .withMessageContaining("sourceStart")
                        .withMessageContaining("-1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OffsetMap.identity(0, -1))
                        .withMessageContaining("length")
                        .withMessageContaining("-1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OffsetMap.identity(Integer.MAX_VALUE, 1))
                        .withMessageContaining("exceeds"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OffsetMap.builder().copy(0, 1).insert(-1, 0))
                        .withMessageContaining("anchor")
                        .withMessageContaining("-1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OffsetMap.builder().copy(0, 1).insert(1, -1))
                        .withMessageContaining("length")
                        .withMessageContaining("-1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OffsetMap.builder().copy(0, Integer.MAX_VALUE)
                                .insert(Integer.MAX_VALUE, 1))
                        .withMessageContaining("logical length"));
    }

    @Test
    @DisplayName("a successful build consumes its builder")
    void rejectsUseAfterBuild() {
        final OffsetMap.Builder builder = OffsetMap.builder().copy(0, 1);
        final OffsetMap built = builder.build();

        assertAll(
                () -> assertThat(built.logicalLength()).isEqualTo(1),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.copy(1, 1)),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.insert(1, 0)),
                () -> assertThatIllegalStateException().isThrownBy(builder::build));
    }

    @Test
    @DisplayName("logical and segment accessors reject every offset beyond their inclusive domains")
    void rejectsOutOfBoundsLookups() {
        final OffsetMap map = OffsetMap.builder().copy(0, 1).insert(1, 1).copy(3, 1).build();

        assertAll(
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> map.toSource(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> map.toSource(4)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> map.toSourceEnd(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> map.toSourceEnd(4)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> map.segmentLogicalStart(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> map.segmentLogicalStart(3)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> map.segmentSourceStart(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> map.segmentLength(3)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> map.isInserted(3)));
    }

    @Test
    @DisplayName("small maps obey monotonicity and copied-region round-trip laws")
    void obeysLookupLawsExhaustively() {
        for (int firstStart = 0; firstStart <= 3; firstStart++) {
            for (int firstLength = 0; firstLength <= 3; firstLength++) {
                final int firstEnd = firstStart + firstLength;
                for (int gap = 0; gap <= 3; gap++) {
                    final int anchor = firstEnd + gap;
                    for (int insertedLength = 0; insertedLength <= 3; insertedLength++) {
                        for (int secondGap = 0; secondGap <= 3; secondGap++) {
                            final int secondStart = anchor + secondGap;
                            for (int secondLength = 0; secondLength <= 3; secondLength++) {
                                final OffsetMap map = OffsetMap.builder()
                                        .copy(firstStart, firstLength)
                                        .insert(anchor, insertedLength)
                                        .copy(secondStart, secondLength)
                                        .build();
                                assertLaws(map);
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("four-segment maps preserve consecutive anchors and copied-region lookup laws exhaustively")
    void obeysConsecutiveInsertionLawsExhaustively() {
        for (int firstStart = 0; firstStart <= 3; firstStart++) {
            for (int firstLength = 0; firstLength <= 3; firstLength++) {
                final int firstEnd = firstStart + firstLength;
                for (int firstAnchorGap = 0; firstAnchorGap <= 3; firstAnchorGap++) {
                    final int firstAnchor = firstEnd + firstAnchorGap;
                    for (int firstInsertedLength = 0; firstInsertedLength <= 3; firstInsertedLength++) {
                        for (int secondAnchorGap = 0; secondAnchorGap <= 3; secondAnchorGap++) {
                            final int secondAnchor = firstAnchor + secondAnchorGap;
                            for (int secondInsertedLength = 0; secondInsertedLength <= 3;
                                    secondInsertedLength++) {
                                for (int finalGap = 0; finalGap <= 3; finalGap++) {
                                    final int finalStart = secondAnchor + finalGap;
                                    for (int finalLength = 0; finalLength <= 3; finalLength++) {
                                        final OffsetMap map = OffsetMap.builder()
                                                .copy(firstStart, firstLength)
                                                .insert(firstAnchor, firstInsertedLength)
                                                .insert(secondAnchor, secondInsertedLength)
                                                .copy(finalStart, finalLength)
                                                .build();
                                        assertCopiedRoundTrips(map);
                                        for (int source = firstEnd; source < finalStart; source++) {
                                            check(map.toLogical(source) == firstLength,
                                                    "removed-source gap mapped after an inserted segment");
                                        }
                                        assertMonotoneMappings(map);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("all valid builder sequences through four requested segments obey lookup laws")
    void obeysAllShortBuilderSequencesExhaustively() {
        for (int requestedSegments = 1; requestedSegments <= 4; requestedSegments++) {
            final int interiorSegments = Math.max(0, requestedSegments - 2);
            final int kindCombinations = 1 << interiorSegments;
            final int valueCombinations = 1 << (requestedSegments * 4);
            for (int kindMask = 0; kindMask < kindCombinations; kindMask++) {
                for (int encodedValues = 0; encodedValues < valueCombinations; encodedValues++) {
                    int values = encodedValues;
                    int lastCopiedEnd = -1;
                    int maximumAnchor = -1;
                    int previousSegmentSource = -1;
                    boolean sourceOrdered = true;
                    boolean valid = true;
                    final OffsetMap.Builder builder = OffsetMap.builder();
                    for (int segment = 0; segment < requestedSegments; segment++) {
                        final int sourceStart = values & 3;
                        final int length = (values >>> 2) & 3;
                        values >>>= 4;
                        final boolean inserted = segment > 0
                                && segment + 1 < requestedSegments
                                && ((kindMask >>> (segment - 1)) & 1) != 0;
                        sourceOrdered &= previousSegmentSource <= sourceStart;
                        previousSegmentSource = sourceStart;
                        if (inserted) {
                            if (sourceStart < lastCopiedEnd || sourceStart < maximumAnchor) {
                                valid = false;
                                break;
                            }
                            check(builder.insert(sourceStart, length) == builder,
                                    "insert did not return its builder");
                            maximumAnchor = Math.max(maximumAnchor, sourceStart);
                        } else {
                            if (lastCopiedEnd >= 0
                                    && (sourceStart < lastCopiedEnd || sourceStart < maximumAnchor)) {
                                valid = false;
                                break;
                            }
                            check(builder.copy(sourceStart, length) == builder,
                                    "copy did not return its builder");
                            lastCopiedEnd = sourceStart + length;
                            maximumAnchor = lastCopiedEnd;
                        }
                    }
                    if (!valid) {
                        continue;
                    }
                    final OffsetMap map = builder.build();
                    assertCopiedRoundTrips(map);
                    if (sourceOrdered) {
                        assertMonotoneMappings(map);
                    }
                    for (int source = -1; source <= 7; source++) {
                        check(map.toLogical(source) == referenceToLogical(map, source),
                                "source-to-logical lookup differs from the segment oracle");
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("equality hashing and summaries are canonical and deterministic")
    void comparesHashesAndSummarizes() {
        final OffsetMap identity = OffsetMap.identity(3, 4);
        final OffsetMap built = OffsetMap.builder().copy(3, 4).build();
        final OffsetMap different = OffsetMap.identity(3, 5);

        assertAll(
                () -> assertThat(identity).isEqualTo(built),
                () -> assertThat(identity).isNotEqualTo(different),
                () -> assertThat(identity).isNotEqualTo(null),
                () -> assertThat(identity).isNotEqualTo("map"),
                () -> assertThat(identity.hashCode()).isEqualTo(-628_278_920),
                () -> assertThat(identity.toString()).isEqualTo("OffsetMap[length=4, segments=1]"));
    }

    @Test
    @DisplayName("single-segment hashes distinguish a dense grid of starts and lengths")
    void distributesIdentityHashes() {
        final Set<Integer> hashes = new HashSet<>();
        for (int sourceStart = 0; sourceStart < 2_000; sourceStart++) {
            for (int length = 0; length < 200; length++) {
                hashes.add(OffsetMap.identity(sourceStart, length).hashCode());
            }
        }

        assertThat(hashes).hasSize(400_000);
    }

    @Test
    @DisplayName("two-piece hashes distinguish starts and removed-source gaps")
    void distributesTwoPieceHashes() {
        final Set<Integer> hashes = new HashSet<>();
        for (int sourceStart = 0; sourceStart < 400; sourceStart++) {
            for (int gap = 0; gap < 200; gap++) {
                final OffsetMap map = OffsetMap.builder()
                        .copy(sourceStart, 1)
                        .insert(sourceStart + 1, 0)
                        .copy(sourceStart + 1 + gap, 1)
                        .build();
                hashes.add(map.hashCode());
            }
        }

        assertThat(hashes).hasSize(80_000);
    }

    /**
     * Checks monotonic and copied-region lookup laws through the map's published segment view.
     *
     * @param map the source-ordered map to verify
     */
    private static void assertLaws(@NotNull final OffsetMap map) {
        assertMonotoneMappings(map);
        assertCopiedRoundTrips(map);
    }

    /**
     * Checks start- and end-biased monotonicity over every logical boundary.
     *
     * @param map the source-ordered map to verify
     */
    private static void assertMonotoneMappings(@NotNull final OffsetMap map) {
        int previousSource = Integer.MIN_VALUE;
        int previousEnd = Integer.MIN_VALUE;
        for (int logical = 0; logical <= map.logicalLength(); logical++) {
            final int source = map.toSource(logical);
            final int sourceEnd = map.toSourceEnd(logical);
            check(source >= previousSource, "start-biased source mapping moved backwards");
            check(sourceEnd >= previousEnd, "end-biased source mapping moved backwards");
            previousSource = source;
            previousEnd = sourceEnd;
        }
    }

    /**
     * Checks both mapping round trips for every copied character.
     *
     * @param map the map to verify
     */
    private static void assertCopiedRoundTrips(@NotNull final OffsetMap map) {
        for (int segment = 0; segment < map.segmentCount(); segment++) {
            if (map.isInserted(segment)) {
                continue;
            }
            final int logicalStart = map.segmentLogicalStart(segment);
            final int sourceStart = map.segmentSourceStart(segment);
            for (int offset = 0; offset < map.segmentLength(segment); offset++) {
                final int logical = logicalStart + offset;
                final int source = sourceStart + offset;
                check(map.toLogical(map.toSource(logical)) == logical,
                        "logical-to-source-to-logical round trip failed");
                check(map.toSource(map.toLogical(source)) == source,
                        "source-to-logical-to-source round trip failed");
            }
        }
    }

    /**
     * Computes inverse clamping independently through the published segment sequence.
     *
     * @param map the map to inspect
     * @param source the arbitrary source offset
     * @return the expected clamped logical offset
     */
    private static int referenceToLogical(@NotNull final OffsetMap map, final int source) {
        if (source < map.sourceStart()) {
            return 0;
        }
        if (source >= map.sourceEnd()) {
            return map.logicalLength();
        }
        int precedingLogicalEnd = 0;
        for (int segment = 0; segment < map.segmentCount(); segment++) {
            if (map.isInserted(segment)) {
                continue;
            }
            final int sourceStart = map.segmentSourceStart(segment);
            final int length = map.segmentLength(segment);
            if (source < sourceStart) {
                return precedingLogicalEnd;
            }
            if (source < sourceStart + length) {
                return map.segmentLogicalStart(segment) + source - sourceStart;
            }
            precedingLogicalEnd = map.segmentLogicalStart(segment) + length;
        }
        return map.logicalLength();
    }

    /**
     * Fails one hot-loop lookup law without allocating an assertion object on success.
     *
     * @param condition the lookup-law result
     * @param message the stable failure message
     */
    private static void check(final boolean condition, @NotNull final String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
