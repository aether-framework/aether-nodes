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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Resolves overlapping syntactic and semantic tokens into disjoint highlighted segments.
 *
 * <p>Longer tokens paint first, then lower layers, then earlier emissions. Later paints therefore win: a shorter token
 * beats a longer token, the semantic layer beats an equal-length syntactic token and a later same-layer emission beats
 * an earlier one. The interval map keeps the operation at {@code O(n log n)} without iterating individual offsets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class HighlightNormalizer {

    /**
     * Cancellation polling mask for every 1,024 processed values.
     */
    private static final int POLL_MASK = 1_023;

    /**
     * Prevents construction of the static normalizer.
     */
    private HighlightNormalizer() {
        throw new AssertionError("no instances");
    }

    /**
     * Normalizes emitted paint operations and optionally filters them by an intersecting request range.
     *
     * <p>Filtering never clips a segment: a segment that starts before the request is returned whole when it
     * intersects. Adjacent pieces merge only when they came from the same original emission.
     *
     * @param tokens the syntactic and semantic paint operations
     * @param range the requested range, or {@code null} for the whole file
     * @param cancellation cancellation polled at most every 1,024 operations
     * @return immutable sorted non-overlapping highlight tokens
     * @throws NullPointerException if {@code tokens}, an element or {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public static List<HighlightToken> normalize(@NotNull final List<Painted> tokens,
                                                 @Nullable final TextRange range,
                                                 @NotNull final Cancellation cancellation) {
        final List<Painted> input = List.copyOf(Objects.requireNonNull(tokens, "tokens"));
        Objects.requireNonNull(cancellation, "cancellation");
        final Painted[] sorted = input.toArray(Painted[]::new);
        Arrays.sort(sorted, HighlightNormalizer::comparePainted);

        final TreeMap<Integer, Segment> segments = new TreeMap<>();
        for (int index = 0; index < sorted.length; index++) {
            if ((index & POLL_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final Painted painted = sorted[index];
            splitAt(segments, painted.start());
            splitAt(segments, painted.end());
            segments.subMap(painted.start(), true, painted.end(), false).clear();
            segments.put(painted.start(), new Segment(
                    painted.start(), painted.end(), painted.kind(), painted.modifiers(), index));
        }

        final ArrayList<HighlightToken> result = new ArrayList<>();
        Segment pending = null;
        int visited = 0;
        for (final Segment segment : segments.values()) {
            if ((visited++ & POLL_MASK) == 0) {
                cancellation.checkCancelled();
            }
            if (pending != null && pending.end() == segment.start() && pending.id() == segment.id()) {
                pending = new Segment(
                        pending.start(), segment.end(), pending.kind(), pending.modifiers(), pending.id());
            } else {
                addIfRequested(result, pending, range);
                pending = segment;
            }
        }
        addIfRequested(result, pending, range);
        return List.copyOf(result);
    }

    /**
     * Orders paint operations from weakest to strongest according to the normalization contract.
     *
     * @param left the first operation
     * @param right the second operation
     * @return a negative, zero or positive comparator result
     */
    private static int comparePainted(@NotNull final Painted left, @NotNull final Painted right) {
        int result = Integer.compare(right.end() - right.start(), left.end() - left.start());
        if (result == 0) {
            result = Integer.compare(left.layer(), right.layer());
        }
        if (result == 0) {
            result = Integer.compare(left.order(), right.order());
        }
        return result;
    }

    /**
     * Splits the existing interval containing one interior boundary.
     *
     * @param segments the disjoint interval map
     * @param offset the boundary offset
     */
    private static void splitAt(@NotNull final TreeMap<Integer, Segment> segments, final int offset) {
        final Map.Entry<Integer, Segment> entry = segments.floorEntry(offset);
        if (entry == null) {
            return;
        }
        final Segment segment = entry.getValue();
        if (segment.start() < offset && segment.end() > offset) {
            segments.put(segment.start(), new Segment(
                    segment.start(), offset, segment.kind(), segment.modifiers(), segment.id()));
            segments.put(offset, new Segment(
                    offset, segment.end(), segment.kind(), segment.modifiers(), segment.id()));
        }
    }

    /**
     * Emits one pending segment when it intersects the requested range.
     *
     * @param result the normalized result under construction
     * @param segment the pending segment, or {@code null} before the first segment
     * @param range the request filter, or {@code null}
     */
    private static void addIfRequested(@NotNull final List<HighlightToken> result,
                                       @Nullable final Segment segment,
                                       @Nullable final TextRange range) {
        if (segment != null && (range == null
                || segment.start() < range.end() && segment.end() > range.start())) {
            result.add(new HighlightToken(
                    segment.start(), segment.end(), segment.kind(), segment.modifiers()));
        }
    }

    /**
     * Captures one valid non-empty paint operation before overlap normalization.
     *
     * @param start the inclusive UTF-16 start offset
     * @param end the exclusive UTF-16 end offset
     * @param kind the highlight kind
     * @param modifiers the standard modifier mask
     * @param layer zero for syntactic classification and one for semantic emission
     * @param order the emission index within its layer
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Painted(int start, int end, @NotNull HighlightKind kind, int modifiers, int layer, int order) {

        /**
         * Requires a non-empty range and non-null kind.
         *
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalArgumentException if {@code start} is negative or not before {@code end}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Painted {
            if (start < 0 || start >= end) {
                throw new IllegalArgumentException("painted range must be non-empty: " + start + ".." + end);
            }
            Objects.requireNonNull(kind, "kind");
        }
    }

    /**
     * Stores one disjoint interval and the sorted paint operation that owns it.
     *
     * @param start the inclusive segment start
     * @param end the exclusive segment end
     * @param kind the winning kind
     * @param modifiers the winning modifier mask
     * @param id the owning operation's sorted-array index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Segment(int start, int end, @NotNull HighlightKind kind, int modifiers, int id) {
    }
}
