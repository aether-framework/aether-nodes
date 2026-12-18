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

package de.splatgames.aether.nodes.source.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies half-open range operations and the packed endpoint codec.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextRangeTest {

    @Test
    @DisplayName("valid endpoints include empty and maximum ranges")
    void acceptsValidEndpoints() {
        assertAll(
                () -> assertThat(TextRange.of(0, 0)).isEqualTo(new TextRange(0, 0)),
                () -> assertThat(TextRange.of(0, Integer.MAX_VALUE))
                        .isEqualTo(new TextRange(0, Integer.MAX_VALUE)),
                () -> assertThat(TextRange.of(Integer.MAX_VALUE, Integer.MAX_VALUE))
                        .isEqualTo(new TextRange(Integer.MAX_VALUE, Integer.MAX_VALUE)));
    }

    @Test
    @DisplayName("invalid endpoint orders use one literal validation message")
    void rejectsInvalidEndpoints() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TextRange(-1, 0))
                        .withMessage("invalid text range [-1, 0): requires 0 <= start <= end"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TextRange.of(2, 1))
                        .withMessage("invalid text range [2, 1): requires 0 <= start <= end"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TextRange.pack(3, 2))
                        .withMessage("invalid text range [3, 2): requires 0 <= start <= end"));
    }

    @Test
    @DisplayName("empty creates an equal-endpoint range and rejects a negative offset")
    void createsEmptyRange() {
        assertAll(
                () -> assertThat(TextRange.empty(4)).isEqualTo(new TextRange(4, 4)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TextRange.empty(-1))
                        .withMessage("invalid text range [-1, -1): requires 0 <= start <= end"));
    }

    @Test
    @DisplayName("length and emptiness follow the endpoint difference")
    void reportsLengthAndEmptiness() {
        assertAll(
                () -> assertThat(TextRange.of(2, 5).length()).isEqualTo(3),
                () -> assertThat(TextRange.of(2, 5).isEmpty()).isFalse(),
                () -> assertThat(TextRange.of(5, 5).length()).isZero(),
                () -> assertThat(TextRange.of(5, 5).isEmpty()).isTrue());
    }

    @Test
    @DisplayName("offset containment is half-open and empty ranges contain nothing")
    void containsOffsetsHalfOpen() {
        final TextRange range = TextRange.of(2, 5);

        assertAll(
                () -> assertThat(range.contains(2)).isTrue(),
                () -> assertThat(range.contains(4)).isTrue(),
                () -> assertThat(range.contains(5)).isFalse(),
                () -> assertThat(range.contains(-7)).isFalse(),
                () -> assertThat(TextRange.empty(2).contains(2)).isFalse());
    }

    @Test
    @DisplayName("range containment includes an empty range at the exclusive end")
    void containsRangesByEndpoints() {
        final TextRange range = TextRange.of(2, 5);

        assertAll(
                () -> assertThat(range.contains(TextRange.of(2, 5))).isTrue(),
                () -> assertThat(range.contains(TextRange.empty(5))).isTrue(),
                () -> assertThat(range.contains(TextRange.of(1, 3))).isFalse(),
                () -> assertThat(range.contains(TextRange.of(4, 6))).isFalse(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> range.contains((TextRange) null))
                        .withMessage("other"));
    }

    @Test
    @DisplayName("intersection requires a non-empty overlap")
    void intersectsOnlyOnNonEmptyOverlap() {
        assertAll(
                () -> assertThat(TextRange.of(0, 2).intersects(TextRange.of(2, 4))).isFalse(),
                () -> assertThat(TextRange.empty(1).intersects(TextRange.of(0, 5))).isFalse(),
                () -> assertThat(TextRange.of(0, 3).intersects(TextRange.of(2, 4))).isTrue(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TextRange.of(0, 1).intersects(null))
                        .withMessage("other"));
    }

    @Test
    @DisplayName("cover includes any gap between ranges")
    void coversRangesAndGap() {
        final TextRange left = TextRange.of(0, 2);

        assertAll(
                () -> assertThat(left.cover(TextRange.of(5, 7))).isEqualTo(TextRange.of(0, 7)),
                () -> assertThat(TextRange.of(5, 7).cover(left)).isEqualTo(TextRange.of(0, 7)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> left.cover(null))
                        .withMessage("other"));
    }

    @Test
    @DisplayName("shift uses wide arithmetic and rejects endpoints outside the int domain")
    void shiftsWithoutIntegerOverflow() {
        final TextRange original = TextRange.of(3, 4);

        assertAll(
                () -> assertThat(original.shift(-3)).isEqualTo(TextRange.of(0, 1)),
                () -> assertThat(original.shift(0)).isEqualTo(original),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TextRange.of(2, 5).shift(-3))
                        .withMessage("cannot shift [2, 5) by -3: the result leaves [0, 2147483647]"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TextRange.of(0, Integer.MAX_VALUE).shift(1))
                        .withMessage(
                                "cannot shift [0, 2147483647) by 1: the result leaves [0, 2147483647]"));
    }

    @Test
    @DisplayName("packing produces the literal endpoint bit patterns")
    void packsEndpoints() {
        assertAll(
                () -> assertThat(TextRange.pack(0, 0)).isZero(),
                () -> assertThat(TextRange.pack(1, 2)).isEqualTo(4_294_967_298L),
                () -> assertThat(TextRange.pack(0, Integer.MAX_VALUE)).isEqualTo(2_147_483_647L),
                () -> assertThat(TextRange.pack(Integer.MAX_VALUE, Integer.MAX_VALUE))
                        .isEqualTo(9_223_372_034_707_292_159L),
                () -> assertThat(TextRange.of(3, 7).packed()).isEqualTo(12_884_901_895L));
    }

    @Test
    @DisplayName("ordinary signed long sorting orders packed ranges lexicographically")
    void sortsPackedRanges() {
        final long[] packed = {
                TextRange.pack(7, 9),
                TextRange.pack(2, 5),
                TextRange.pack(2, 3)
        };

        Arrays.sort(packed);

        assertThat(TextRange.unpack(packed[0])).isEqualTo(TextRange.of(2, 3));
    }

    @Test
    @DisplayName("bit extraction is pure even for an invalid packed value")
    void extractsUnvalidatedBitFields() {
        assertAll(
                () -> assertThat(TextRange.startOf(-1L)).isEqualTo(-1),
                () -> assertThat(TextRange.endOf(-1L)).isEqualTo(-1),
                () -> assertThat(TextRange.startOf(0x0000000180000000L)).isEqualTo(1),
                () -> assertThat(TextRange.endOf(0x0000000180000000L)).isEqualTo(Integer.MIN_VALUE));
    }

    @Test
    @DisplayName("unpacking validates both extracted endpoints")
    void validatesUnpackedEndpoints() {
        assertAll(
                () -> assertThat(TextRange.unpack(TextRange.pack(3, 7))).isEqualTo(TextRange.of(3, 7)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TextRange.unpack(-1L))
                        .withMessage("invalid text range [-1, -1): requires 0 <= start <= end"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TextRange.unpack(0x0000000180000000L))
                        .withMessage(
                                "invalid text range [1, -2147483648): requires 0 <= start <= end"));
    }

    @Test
    @DisplayName("record equality, hash code and text expose both endpoints")
    void hasRecordValueSemantics() {
        final TextRange range = TextRange.of(2, 5);

        assertAll(
                () -> assertThat(range).isEqualTo(new TextRange(2, 5)),
                () -> assertThat(range.hashCode()).isEqualTo(new TextRange(2, 5).hashCode()),
                () -> assertThat(range).isNotEqualTo(TextRange.of(2, 6)),
                () -> assertThat(range.toString()).isEqualTo("TextRange[start=2, end=5]"));
    }

    @Test
    @DisplayName("signed packed ordering matches lexicographic range ordering")
    void packedOrderMatchesRangeOrder() {
        final SplittableRandom random = new SplittableRandom(20_260_917L);
        for (int sample = 0; sample < 10_000; sample++) {
            final int firstStart = random.nextInt() & Integer.MAX_VALUE;
            final int firstEnd = (int) random.nextLong(firstStart, (long) Integer.MAX_VALUE + 1L);
            final int secondStart = random.nextInt() & Integer.MAX_VALUE;
            final int secondEnd = (int) random.nextLong(secondStart, (long) Integer.MAX_VALUE + 1L);
            final TextRange first = TextRange.of(firstStart, firstEnd);
            final TextRange second = TextRange.of(secondStart, secondEnd);
            final int endpointOrder = firstStart == secondStart
                    ? Integer.compare(firstEnd, secondEnd)
                    : Integer.compare(firstStart, secondStart);

            assertAll(
                    () -> assertThat(Integer.signum(Long.compare(first.packed(), second.packed())))
                            .isEqualTo(Integer.signum(endpointOrder)),
                    () -> assertThat(TextRange.unpack(first.packed())).isEqualTo(first),
                    () -> assertThat(TextRange.unpack(second.packed())).isEqualTo(second));
        }
    }
}
