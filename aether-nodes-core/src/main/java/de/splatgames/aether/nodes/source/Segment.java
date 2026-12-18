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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Presents one contiguous run of an expanded unit's provenance table.
 *
 * <p>Definition and argument segments always copy one-to-one from their origin. A synthesized segment may have no
 * origin, an arbitrary anchor or an equal-length origin. An equal-length synthesized anchor is indistinguishable from a
 * spelling in the compact representation and therefore counts as one-to-one, although {@link SegmentMap#spellingOf(int,
 * int)} still excludes synthesized text.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param start the segment's inclusive offset in the expanded unit
 * @param length the positive number of UTF-16 code units in the segment
 * @param role how the segment was produced
 * @param origin the optional copied spelling or anchor span
 * @param resolvedAt the optional span whose context overrides ordinary hygiene resolution
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SegmentMap#segment(int)
 */
public record Segment(@Range(from = 0, to = Integer.MAX_VALUE) int start,
                      @Range(from = 1, to = Integer.MAX_VALUE) int length,
                      @NotNull SegmentRole role,
                      @Nullable Span origin,
                      @Nullable Span resolvedAt) {

    /**
     * Validates and creates a segment view.
     *
     * @throws NullPointerException if {@code role} is {@code null}
     * @throws IllegalArgumentException if the start or length is invalid, the end exceeds the signed-int range or a
     *         copied segment lacks an equal-length origin
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Segment {
        Objects.requireNonNull(role, "role");
        if (start < 0) {
            throw new IllegalArgumentException("segment start must not be negative: " + start);
        }
        if (length < 1) {
            throw new IllegalArgumentException("segment length must be positive: " + length);
        }
        if ((long) start + length > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "segment end exceeds 2147483647: " + start + " + " + length);
        }
        if ((role == SegmentRole.DEFINITION || role == SegmentRole.ARGUMENT)
                && (origin == null || origin.length() != length)) {
            throw new IllegalArgumentException("copied segment requires a one-to-one origin: " + role);
        }
    }

    /**
     * Reports whether the origin maps every segment offset one-to-one.
     *
     * <p>An equal-length synthesized anchor counts as one-to-one even though it is not a spelling segment.
     *
     * @return {@code true} when an origin exists and has the segment's length
     */
    @Contract(pure = true)
    public boolean isOneToOne() {
        return this.origin != null && this.origin.length() == this.length;
    }

    /**
     * Returns the exclusive end offset in the expanded unit.
     *
     * @return {@code start + length}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = Integer.MAX_VALUE) int end() {
        return this.start + this.length;
    }
}
