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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies compact segment-table validation, views and provenance lookups.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SegmentMapTest {

    @Test
    @DisplayName("index lookup selects boundary and terminal segments")
    void findsSegmentsByOffset() {
        final SegmentMap map = fixture(null);

        assertAll(
                () -> assertThat(map.size()).isEqualTo(5),
                () -> assertThat(map.length()).isEqualTo(12),
                () -> assertThat(new int[]{
                        map.start(0), map.start(1), map.start(2), map.start(3), map.start(4)
                }).containsExactly(0, 3, 5, 6, 9),
                () -> assertThat(new int[]{
                        map.indexAt(0), map.indexAt(2), map.indexAt(3), map.indexAt(5), map.indexAt(6),
                        map.indexAt(8), map.indexAt(9), map.indexAt(11), map.indexAt(12)
                }).containsExactly(0, 0, 1, 2, 3, 3, 4, 4, 4),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> map.indexAt(13))
                        .withMessage("offset 13 outside [0, 12]"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> map.indexAt(-1))
                        .withMessage("offset -1 outside [0, 12]"));
    }

    @Test
    @DisplayName("strict spelling lookup maps only one copied segment")
    void mapsStrictSpellings() {
        final SegmentMap map = fixture(null);

        assertAll(
                () -> assertThat(map.spellingOf(0, 3)).isEqualTo(Span.of(0, 2, 5)),
                () -> assertThat(map.spellingOf(1, 2)).isEqualTo(Span.of(0, 3, 4)),
                () -> assertThat(map.spellingOf(2, 4)).isNull(),
                () -> assertThat(map.spellingOf(5, 6)).isNull(),
                () -> assertThat(map.spellingOf(3, 3)).isEqualTo(Span.of(1, 0, 0)),
                () -> assertThat(map.spellingOf(12, 12)).isNull(),
                () -> assertThat(map.spellingOf(3, 5)).isEqualTo(Span.of(1, 0, 2)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> map.spellingOf(0, 13)));
    }

    @Test
    @DisplayName("covering lookup maps ordered one-to-one endpoints")
    void mapsCoveringOrigins() {
        final SegmentMap map = fixture(null);

        assertAll(
                () -> assertThat(map.coveringOrigin(3, 9)).isEqualTo(Span.of(1, 0, 8)),
                () -> assertThat(map.coveringOrigin(4, 7)).isEqualTo(Span.of(1, 1, 6)),
                () -> assertThat(map.coveringOrigin(0, 4)).isNull(),
                () -> assertThat(map.coveringOrigin(5, 6)).isNull(),
                () -> assertThat(map.coveringOrigin(9, 10)).isNull(),
                () -> assertThat(map.coveringOrigin(0, 0)).isEqualTo(Span.of(0, 2, 2)));
    }

    @Test
    @DisplayName("covering lookup rejects reversed origin order")
    void rejectsReversedCoveringOrigin() {
        final SegmentMap reversed = SegmentMap.of(
                new int[]{3, 2},
                new byte[]{1, 1},
                new int[]{1, 1},
                new int[]{5, 0},
                new int[]{3, 2},
                new int[0],
                new Span[0],
                null);

        assertAll(
                () -> assertThat(reversed.coveringOrigin(1, 4)).isNull(),
                () -> assertThat(reversed.coveringOrigin(0, 3)).isEqualTo(Span.of(1, 5, 8)));
    }

    @Test
    @DisplayName("empty maps retain one valid offset without a segment")
    void supportsEmptyMap() {
        final SegmentMap empty = emptyMap(null);

        assertAll(
                () -> assertThat(empty.size()).isZero(),
                () -> assertThat(empty.length()).isZero(),
                () -> assertThat(empty.indexAt(0)).isEqualTo(-1),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> empty.indexAt(1)),
                () -> assertThat(empty.spellingOf(0, 0)).isNull(),
                () -> assertThat(empty.coveringOrigin(0, 0)).isNull(),
                () -> assertThat(empty.asList()).isEmpty(),
                () -> assertThat(empty.toString()).isEqualTo("SegmentMap[segments=0, length=0]"));
    }

    @Test
    @DisplayName("segment records and list views expose the same immutable data")
    void exposesSegmentViews() {
        final SegmentMap map = fixture(null);
        final Segment expected = new Segment(9, 3, SegmentRole.SYNTHESIZED, Span.of(0, 0, 1), null);

        assertAll(
                () -> assertThat(map.segment(4)).isEqualTo(expected),
                () -> assertThat(map.segment(4).isOneToOne()).isFalse(),
                () -> assertThat(map.segment(1).isOneToOne()).isTrue(),
                () -> assertThat(map.segment(2).origin()).isNull(),
                () -> assertThat(map.asList().get(4)).isEqualTo(expected),
                () -> assertThatThrownBy(() -> map.asList().add(expected))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> map.segment(5))
                        .withMessage("Index 5 out of bounds for length 5"));
    }

    @Test
    @DisplayName("equal-length synthesized anchors cover but never spell")
    void treatsEqualLengthAnchorAsOneToOne() {
        final SegmentMap map = SegmentMap.of(
                new int[]{1},
                new byte[]{2},
                new int[]{0},
                new int[]{4},
                new int[]{1},
                new int[0],
                new Span[0],
                null);

        assertAll(
                () -> assertThat(map.segment(0).isOneToOne()).isTrue(),
                () -> assertThat(map.coveringOrigin(0, 1)).isEqualTo(Span.of(0, 4, 5)),
                () -> assertThat(map.spellingOf(0, 1)).isNull());
    }

    @Test
    @DisplayName("factory rejects malformed segment arrays and totals")
    void rejectsMalformedSegments() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SegmentMap.of(
                        new int[]{0}, new byte[]{2}, new int[]{-1}, new int[]{0}, new int[]{0},
                        new int[0], new Span[0], null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SegmentMap.of(
                        new int[]{1}, new byte[]{3}, new int[]{-1}, new int[]{0}, new int[]{0},
                        new int[0], new Span[0], null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SegmentMap.of(
                        new int[]{1}, new byte[]{0}, new int[]{-1}, new int[]{0}, new int[]{0},
                        new int[0], new Span[0], null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SegmentMap.of(
                        new int[]{2}, new byte[]{1}, new int[]{0}, new int[]{0}, new int[]{1},
                        new int[0], new Span[0], null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SegmentMap.of(
                        new int[]{1}, new byte[]{2}, new int[]{-1}, new int[]{1}, new int[]{0},
                        new int[0], new Span[0], null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SegmentMap.of(
                        new int[]{Integer.MAX_VALUE, 1}, new byte[]{2, 2}, new int[]{-1, -1},
                        new int[]{0, 0}, new int[]{0, 0}, new int[0], new Span[0], null)));
    }

    @Test
    @DisplayName("factory validates sparse overrides and synthesized text pool length")
    void validatesOverridesAndPool() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> fixtureWithOverrides(
                        new int[]{1, 1}, new Span[]{Span.of(0, 0, 0), Span.of(0, 0, 0)})),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> fixtureWithOverrides(
                        new int[]{5}, new Span[]{Span.of(0, 0, 0)})),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> fixture("xyz")));

        final SegmentMap pooled = fixture("x123");
        assertAll(
                () -> assertThat(pooled.synthesizedText(2)).isEqualTo("x"),
                () -> assertThat(pooled.synthesizedText(4)).isEqualTo("123"),
                () -> assertThat(pooled.synthesizedText(0)).isNull());
    }

    @Test
    @DisplayName("structural equality includes overrides and nullable pool presence")
    void comparesStoredDataStructurally() {
        final SegmentMap first = fixture(null);
        final SegmentMap equal = fixture(null);
        final SegmentMap emptyPool = emptyMap("");
        final SegmentMap noPool = emptyMap(null);
        final SegmentMap overridden = fixtureWithOverrides(new int[]{1}, new Span[]{Span.of(0, 0, 0)});

        assertAll(
                () -> assertThat(equal).isEqualTo(first),
                () -> assertThat(equal.hashCode()).isEqualTo(first.hashCode()),
                () -> assertThat(emptyPool).isNotEqualTo(noPool),
                () -> assertThat(overridden).isNotEqualTo(first),
                () -> assertThat(overridden.hasResolvedAtOverrides()).isTrue(),
                () -> assertThat(first.hasResolvedAtOverrides()).isFalse(),
                () -> assertThat(first.toString()).isEqualTo("SegmentMap[segments=5, length=12]"));
    }

    /**
     * Creates the five-segment literal table used by all lookup expectations.
     *
     * @param pool optional synthesized-text pool
     * @return the fixture table
     */
    @NotNull
    private static SegmentMap fixture(@Nullable final String pool) {
        return SegmentMap.of(
                new int[]{3, 2, 1, 3, 3},
                new byte[]{0, 1, 2, 1, 2},
                new int[]{0, 1, -1, 1, 0},
                new int[]{2, 0, 0, 5, 0},
                new int[]{3, 2, 0, 3, 1},
                new int[0],
                new Span[0],
                pool);
    }

    /**
     * Creates the fixture with caller-supplied sparse override arrays.
     *
     * @param segments override segment indices
     * @param spans override spans
     * @return the fixture table
     */
    @NotNull
    private static SegmentMap fixtureWithOverrides(@NotNull final int[] segments, @NotNull final Span[] spans) {
        return SegmentMap.of(
                new int[]{3, 2, 1, 3, 3},
                new byte[]{0, 1, 2, 1, 2},
                new int[]{0, 1, -1, 1, 0},
                new int[]{2, 0, 0, 5, 0},
                new int[]{3, 2, 0, 3, 1},
                segments,
                spans,
                null);
    }

    /**
     * Creates an empty table with optional pool presence.
     *
     * @param pool the optional empty pool
     * @return an empty segment map
     */
    @NotNull
    private static SegmentMap emptyMap(@Nullable final String pool) {
        return SegmentMap.of(
                new int[0], new byte[0], new int[0], new int[0], new int[0],
                new int[0], new Span[0], pool);
    }
}
