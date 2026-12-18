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

package de.splatgames.aether.nodes.ide.relex;

import de.splatgames.aether.nodes.ide.TextReplacement;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * Summarizes the one contiguous text interval affected by one or more replacements.
 *
 * <p>The old text's interval {@code [start, oldEnd)} becomes the new text's interval
 * {@code [start, newEnd)}. The old and new texts agree before {@link #start()} and after their respective end offsets.
 * Offsets count UTF-16 code units.
 *
 * <h2>Sequential replacements</h2>
 * {@link #covering(List)} accepts edits in application order: every replacement range is relative to the text produced
 * by all preceding replacements. The method computes only the covering interval and cannot verify it against the old or
 * new text lengths.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=coveringDelta :
 * final List<TextReplacement> replacements = List.of(
 *         new TextReplacement(TextRange.of(0, 1), "x"),
 *         new TextReplacement(TextRange.of(5, 6), "y"));
 * return TextDelta.covering(replacements);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param start the first offset at which the texts may differ
 * @param oldEnd the exclusive affected end in the old text
 * @param newEnd the exclusive affected end in the new text
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextReplacement
 */
@ApiStatus.Experimental
public record TextDelta(@Range(from = 0, to = Integer.MAX_VALUE) int start,
                        @Range(from = 0, to = Integer.MAX_VALUE) int oldEnd,
                        @Range(from = 0, to = Integer.MAX_VALUE) int newEnd) {

    /**
     * Validates the ordering of the three endpoints.
     *
     * @throws IllegalArgumentException if {@code start} is negative, {@code oldEnd} precedes {@code start}, or
     *                                  {@code newEnd} precedes {@code start}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TextDelta {
        if (start < 0) {
            throw new IllegalArgumentException("start must be non-negative: " + start);
        }
        if (oldEnd < start) {
            throw new IllegalArgumentException("oldEnd " + oldEnd + " precedes start " + start);
        }
        if (newEnd < start) {
            throw new IllegalArgumentException("newEnd " + newEnd + " precedes start " + start);
        }
    }

    /**
     * Returns the offset added to positions in the unchanged suffix.
     *
     * @return {@code newEnd - oldEnd}; negative values mean the text became shorter
     */
    @Contract(pure = true)
    public int shift() {
        return this.newEnd - this.oldEnd;
    }

    /**
     * Summarizes one replacement.
     *
     * @param replacement the replacement to summarize
     * @return a new delta whose old interval is the replacement range
     * @throws NullPointerException if {@code replacement} is {@code null}
     * @throws IllegalArgumentException if the new end exceeds {@link Integer#MAX_VALUE}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static TextDelta of(@NotNull final TextReplacement replacement) {
        Objects.requireNonNull(replacement, "replacement");
        final int start = replacement.range().start();
        final long newEnd = (long) start + replacement.newText().length();
        return new TextDelta(start, replacement.range().end(), checkedEndpoint(newEnd, "newEnd"));
    }

    /**
     * Computes one delta covering a non-empty sequence of replacements.
     *
     * <p>Each replacement is interpreted against the text resulting from the preceding replacement. Iteration order is
     * preserved, and the input is traversed through its iterator rather than indexed. The returned delta describes the
     * smallest prefix and suffix boundaries known to remain unchanged. It does not verify replacement ranges against
     * concrete text; that validation occurs when a relexer applies the delta.
     *
     * @param sequential the non-empty replacements in application order
     * @return a new delta covering every replacement
     * @throws NullPointerException if {@code sequential} or one of its elements is {@code null}
     * @throws IllegalArgumentException if {@code sequential} is empty or a computed endpoint exceeds
     *                                  {@link Integer#MAX_VALUE}
     */
    @NotNull
    @Contract(pure = true)
    public static TextDelta covering(@NotNull final List<TextReplacement> sequential) {
        Objects.requireNonNull(sequential, "sequential");
        final Iterator<TextReplacement> iterator = sequential.iterator();
        if (!iterator.hasNext()) {
            throw new IllegalArgumentException("sequential must not be empty");
        }

        final TextReplacement first = Objects.requireNonNull(iterator.next(), "sequential[0]");
        long coveredStart = first.range().start();
        long coveredOldEnd = first.range().end();
        long coveredNewEnd = coveredStart + first.newText().length();
        checkedEndpoint(coveredNewEnd, "newEnd");

        int index = 1;
        while (iterator.hasNext()) {
            final TextReplacement replacement = Objects.requireNonNull(
                    iterator.next(), "sequential[" + index + "]");
            final long replacementStart = replacement.range().start();
            final long replacementEnd = replacement.range().end();
            final long priorNewEnd = coveredNewEnd;
            coveredStart = Math.min(coveredStart, replacementStart);
            coveredOldEnd += Math.max(0L, replacementEnd - priorNewEnd);
            coveredNewEnd = Math.max(priorNewEnd, replacementEnd) + replacement.newText().length()
                    - (replacementEnd - replacementStart);
            checkedEndpoint(coveredOldEnd, "oldEnd");
            checkedEndpoint(coveredNewEnd, "newEnd");
            index++;
        }
        return new TextDelta((int) coveredStart, (int) coveredOldEnd, (int) coveredNewEnd);
    }

    /**
     * Narrows a computed endpoint after checking the public offset range.
     *
     * @param value the endpoint computed with wide arithmetic
     * @param name the endpoint name used in the failure message
     * @return {@code value} narrowed to an integer
     * @throws IllegalArgumentException if {@code value} exceeds {@link Integer#MAX_VALUE}
     */
    private static int checkedEndpoint(final long value, @NotNull final String name) {
        if (value > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(name + " " + value + " exceeds " + Integer.MAX_VALUE);
        }
        return (int) value;
    }

    /**
     * Compares all three endpoints component by component.
     *
     * @param object the value to compare
     * @return {@code true} when every endpoint is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof TextDelta other
                && this.start == other.start
                && this.oldEnd == other.oldEnd
                && this.newEnd == other.newEnd);
    }

    /**
     * Mixes all three endpoints so nearby ranges remain well distributed.
     *
     * @return a deterministic endpoint hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return (this.start * 0x9E3779B1 + this.oldEnd) * 0x85EBCA6B + this.newEnd;
    }
}
