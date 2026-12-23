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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies validation, merging and the forward-only lookup of filter ranges.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class UncolouredRangesTest {

    @Test
    @DisplayName("without ranges no piece is skipped")
    void acceptsEverythingWithoutRanges() {
        assertThat(skipped(UncolouredRanges.none(), 4)).isEmpty();
        assertThat(skipped(ranges(4), 4)).isEmpty();
        assertThat(skipped(ranges(4, TextRange.of(2, 2), TextRange.of(4, 4)), 4)).isEmpty();
    }

    @Test
    @DisplayName("unsorted, nested, overlapping, adjacent and equal ranges skip exactly their characters")
    void mergesRanges() {
        final UncolouredRanges uncoloured = ranges(20,
                TextRange.of(15, 17), TextRange.of(2, 6), TextRange.of(3, 4), TextRange.of(5, 8),
                TextRange.of(8, 9), TextRange.of(15, 17), TextRange.of(12, 12));

        assertThat(skipped(uncoloured, 20)).containsExactly(2, 3, 4, 5, 6, 7, 8, 15, 16);
    }

    @Test
    @DisplayName("a piece needs a shared character, a common border is not enough")
    void separatesTouchingPieces() {
        final UncolouredRanges uncoloured = ranges(20, TextRange.of(4, 6), TextRange.of(10, 12));

        assertThat(uncoloured.intersects(0, 4)).isFalse();
        assertThat(uncoloured.intersects(0, 5)).isTrue();
        assertThat(uncoloured.intersects(5, 9)).isTrue();
        assertThat(uncoloured.intersects(6, 10)).isFalse();
        assertThat(uncoloured.intersects(6, 20)).isTrue();
        assertThat(uncoloured.intersects(12, 20)).isFalse();
    }

    @Test
    @DisplayName("null values and ranges beyond the text are rejected, a range up to the end is not")
    void validatesRanges() {
        assertThatNullPointerException().isThrownBy(() -> UncolouredRanges.of(null, 1, Cancellation.NONE))
                .withMessage("provided");
        assertThatNullPointerException().isThrownBy(() -> UncolouredRanges.of(List.of(), 1, null))
                .withMessage("cancellation");
        assertThatNullPointerException().isThrownBy(() -> UncolouredRanges.of(
                Arrays.asList(TextRange.of(0, 1), null), 1, Cancellation.NONE));
        assertThatIllegalArgumentException().isThrownBy(() -> ranges(3, TextRange.of(0, 4)))
                .withMessage("uncoloured range ends beyond text length: 4 > 3");
        assertThatIllegalArgumentException().isThrownBy(() -> ranges(3, TextRange.of(4, 4)));
        assertThat(skipped(ranges(3, TextRange.of(2, 3)), 3)).containsExactly(2);
    }

    @Test
    @DisplayName("preparing many ranges polls cancellation")
    void pollsCancellation() {
        final List<TextRange> many = new ArrayList<>(Collections.nCopies(3_000, TextRange.of(0, 1)));
        final AtomicInteger polls = new AtomicInteger();

        assertThatExceptionOfType(CancelledException.class).isThrownBy(() ->
                UncolouredRanges.of(many, 1, () -> polls.incrementAndGet() > 4));
        assertThat(polls).hasValue(5);
    }

    /**
     * Prepares ranges without cancellation.
     *
     * @param textLength the text length
     * @param ranges the provided ranges
     * @return ranges for one walk
     */
    @NotNull
    private static UncolouredRanges ranges(final int textLength, @NotNull final TextRange @NotNull ... ranges) {
        return UncolouredRanges.of(List.of(ranges), textLength, Cancellation.NONE);
    }

    /**
     * Walks a text in pieces of one character.
     *
     * @param uncoloured the ranges to ask
     * @param textLength the text length
     * @return the offsets of the skipped characters in ascending order
     */
    @NotNull
    private static List<Integer> skipped(@NotNull final UncolouredRanges uncoloured, final int textLength) {
        final ArrayList<Integer> result = new ArrayList<>();
        for (int offset = 0; offset < textLength; offset++) {
            if (uncoloured.intersects(offset, offset + 1)) {
                result.add(offset);
            }
        }
        return List.copyOf(result);
    }
}
