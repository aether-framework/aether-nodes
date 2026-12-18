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
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies interval-map highlight normalization against literal and pointwise oracles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HighlightNormalizerTest {

    @Test
    @DisplayName("splits longer syntactic tokens around a shorter semantic token")
    void splitsLongerToken() {
        assertThat(normalize(List.of(
                painted(0, 10, HighlightKind.VARIABLE, 0, 0),
                painted(2, 8, HighlightKind.PARAMETER, 1, 0))))
                .containsExactly(
                        new HighlightToken(0, 2, HighlightKind.VARIABLE, 0),
                        new HighlightToken(2, 8, HighlightKind.PARAMETER, 0),
                        new HighlightToken(8, 10, HighlightKind.VARIABLE, 0));
    }

    @Test
    @DisplayName("lets later equal semantic emissions and equal-length semantic layers win")
    void resolvesEqualRanges() {
        assertThat(normalize(List.of(
                painted(0, 3, HighlightKind.VARIABLE, 0, 0),
                painted(0, 3, HighlightKind.FUNCTION, 1, 0),
                painted(0, 3, HighlightKind.METHOD, 1, 1))))
                .containsExactly(new HighlightToken(0, 3, HighlightKind.METHOD, 0));
    }

    @Test
    @DisplayName("lets shorter syntactic tokens win over a spanning semantic token")
    void prefersShorterAcrossLayers() {
        assertThat(normalize(List.of(
                painted(0, 2, HighlightKind.VARIABLE, 0, 0),
                painted(3, 5, HighlightKind.VARIABLE, 0, 1),
                painted(0, 5, HighlightKind.TYPE, 1, 0))))
                .containsExactly(
                        new HighlightToken(0, 2, HighlightKind.VARIABLE, 0),
                        new HighlightToken(2, 3, HighlightKind.TYPE, 0),
                        new HighlightToken(3, 5, HighlightKind.VARIABLE, 0));
    }

    @Test
    @DisplayName("merges only pieces from one emission and filters without clipping")
    void mergesByEmissionAndFilters() {
        final List<HighlightNormalizer.Painted> paints = List.of(
                painted(0, 10, HighlightKind.VARIABLE, 0, 0),
                painted(2, 4, HighlightKind.PARAMETER, 1, 0),
                painted(4, 6, HighlightKind.PARAMETER, 1, 1));

        assertThat(HighlightNormalizer.normalize(paints, TextRange.of(5, 7), Cancellation.NONE))
                .containsExactly(
                        new HighlightToken(4, 6, HighlightKind.PARAMETER, 0),
                        new HighlightToken(6, 10, HighlightKind.VARIABLE, 0));
    }

    @Test
    @DisplayName("matches a seeded pointwise winner oracle")
    void matchesPointwiseOracle() {
        final SplittableRandom random = new SplittableRandom(0x1DE3A11L);
        for (int sample = 0; sample < 2_000; sample++) {
            final int count = random.nextInt(17);
            final ArrayList<HighlightNormalizer.Painted> paints = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                final int start = random.nextInt(63);
                final int end = random.nextInt(start + 1, 65);
                final int layer = random.nextInt(2);
                final HighlightKind kind = layer == 0 ? HighlightKind.VARIABLE : HighlightKind.FUNCTION;
                paints.add(painted(start, end, kind, layer, index));
            }

            assertThat(normalize(paints)).isEqualTo(pointwise(paints));
        }
    }

    /**
     * Creates one paint operation with no modifiers.
     *
     * @param start the start offset
     * @param end the end offset
     * @param kind the highlight kind
     * @param layer the layer
     * @param order the emission order
     * @return the paint operation
     */
    @NotNull
    private static HighlightNormalizer.Painted painted(final int start, final int end,
                                                        @NotNull final HighlightKind kind,
                                                        final int layer, final int order) {
        return new HighlightNormalizer.Painted(start, end, kind, 0, layer, order);
    }

    /**
     * Normalizes without a range filter.
     *
     * @param paints the paint operations
     * @return normalized highlight tokens
     */
    @NotNull
    private static List<HighlightToken> normalize(@NotNull final List<HighlightNormalizer.Painted> paints) {
        return HighlightNormalizer.normalize(paints, null, Cancellation.NONE);
    }

    /**
     * Computes a per-offset winner model independent of interval-map splitting.
     *
     * @param paints the source paint operations
     * @return normalized model tokens
     */
    @NotNull
    private static List<HighlightToken> pointwise(@NotNull final List<HighlightNormalizer.Painted> paints) {
        final int[] owners = new int[64];
        Arrays.fill(owners, -1);
        for (int id = 0; id < paints.size(); id++) {
            final HighlightNormalizer.Painted candidate = paints.get(id);
            for (int offset = candidate.start(); offset < candidate.end(); offset++) {
                final int owner = owners[offset];
                if (owner < 0 || wins(candidate, paints.get(owner))) {
                    owners[offset] = id;
                }
            }
        }
        final ArrayList<HighlightToken> result = new ArrayList<>();
        int start = 0;
        while (start < owners.length) {
            final int owner = owners[start];
            if (owner < 0) {
                start++;
                continue;
            }
            int end = start + 1;
            while (end < owners.length && owners[end] == owner) {
                end++;
            }
            final HighlightNormalizer.Painted paint = paints.get(owner);
            result.add(new HighlightToken(start, end, paint.kind(), paint.modifiers()));
            start = end;
        }
        return result;
    }

    /**
     * Applies the winner priority to one point.
     *
     * @param candidate the later candidate under consideration
     * @param current the current winner
     * @return {@code true} when the candidate paints after the current winner
     */
    private static boolean wins(@NotNull final HighlightNormalizer.Painted candidate,
                                @NotNull final HighlightNormalizer.Painted current) {
        final int candidateLength = candidate.end() - candidate.start();
        final int currentLength = current.end() - current.start();
        return candidateLength < currentLength
                || candidateLength == currentLength && (candidate.layer() > current.layer()
                || candidate.layer() == current.layer() && candidate.order() > current.order());
    }
}
