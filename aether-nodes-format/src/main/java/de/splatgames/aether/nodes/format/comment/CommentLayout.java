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

package de.splatgames.aether.nodes.format.comment;

import de.splatgames.aether.nodes.format.internal.CancellationCadence;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Derives raw line-boundary and blank-line facts from one materialized tree text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CommentLayout {

    /**
     * Prevents instantiation of the stateless scanner.
     *
     * @throws AssertionError always
     */
    private CommentLayout() {
        throw new AssertionError("no instances");
    }

    /**
     * Computes all layout facts with the formatter's deliberately narrow whitespace vocabulary.
     *
     * @param text the complete syntax-tree text
     * @param range the comment's absolute range
     * @param cadence the shared cancellation cadence
     * @return the four immutable layout facts
     * @throws NullPointerException if an argument is {@code null}
     * @throws IndexOutOfBoundsException if the range does not fit the text
     */
    @NotNull
    static Facts facts(@NotNull final String text, @NotNull final TextRange range,
                       @NotNull final CancellationCadence cadence) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(cadence, "cadence");
        Objects.checkFromToIndex(range.start(), range.end(), text.length());
        final int start = range.start();
        final int end = range.end();

        int before = start;
        while (before > 0 && isHorizontal(text.charAt(before - 1))) {
            cadence.step();
            before--;
        }
        final boolean lineBreakBefore = before == 0 || isTerminatorUnit(text.charAt(before - 1));

        final int retainedTerminator = endingTerminatorLength(text, start, end);
        int after = end;
        while (after < text.length() && isHorizontal(text.charAt(after))) {
            cadence.step();
            after++;
        }
        final boolean lineBreakAfter = retainedTerminator > 0
                || after == text.length() || isTerminatorUnit(text.charAt(after));

        int runStart = start;
        while (runStart > 0 && isLayoutUnit(text.charAt(runStart - 1))) {
            cadence.step();
            runStart--;
        }
        final int beforeTerminators = countTerminators(text, runStart, start, cadence);
        final int blankLinesBefore = runStart == 0
                ? beforeTerminators : Math.max(0, beforeTerminators - 1);

        int runEnd = end;
        while (runEnd < text.length() && isLayoutUnit(text.charAt(runEnd))) {
            cadence.step();
            runEnd++;
        }
        final int afterTerminators = countTerminators(text, end - retainedTerminator, runEnd, cadence);
        final int blankLinesAfter = Math.max(0, afterTerminators - 1);

        return new Facts(lineBreakBefore, lineBreakAfter, blankLinesBefore, blankLinesAfter);
    }

    /**
     * Reports whether a unit is one of the only whitespace units skipped around a comment.
     *
     * @param unit the UTF-16 unit to inspect
     * @return {@code true} for space or tab
     */
    @Contract(pure = true)
    private static boolean isHorizontal(final char unit) {
        return unit == ' ' || unit == '\t';
    }

    /**
     * Reports whether a unit participates in a supported physical line terminator.
     *
     * @param unit the UTF-16 unit to inspect
     * @return {@code true} for CR or LF
     */
    @Contract(pure = true)
    private static boolean isTerminatorUnit(final char unit) {
        return unit == '\r' || unit == '\n';
    }

    /**
     * Reports whether a unit belongs to a maximal blank-line scan.
     *
     * @param unit the UTF-16 unit to inspect
     * @return {@code true} for space, tab, CR or LF
     */
    @Contract(pure = true)
    private static boolean isLayoutUnit(final char unit) {
        return isHorizontal(unit) || isTerminatorUnit(unit);
    }

    /**
     * Returns the supported line terminator retained at the end of a non-empty comment.
     *
     * @param text the complete syntax-tree text
     * @param start the comment start
     * @param end the comment end
     * @return zero, one or two UTF-16 units
     */
    @Contract(pure = true)
    private static int endingTerminatorLength(@NotNull final String text, final int start, final int end) {
        if (end <= start) {
            return 0;
        }
        final char last = text.charAt(end - 1);
        if (last == '\n') {
            return end - start >= 2 && text.charAt(end - 2) == '\r' ? 2 : 1;
        }
        return last == '\r' ? 1 : 0;
    }

    /**
     * Counts CRLF pairs as one terminator and lone CR or LF units as one each.
     *
     * @param text the complete syntax-tree text
     * @param start the inclusive scan start
     * @param end the exclusive scan end
     * @param cadence the shared cancellation cadence
     * @return the line-terminator count
     */
    private static int countTerminators(@NotNull final String text, final int start, final int end,
                                        @NotNull final CancellationCadence cadence) {
        int count = 0;
        int index = start;
        while (index < end) {
            cadence.step();
            final char unit = text.charAt(index++);
            if (unit == '\r') {
                if (index < end && text.charAt(index) == '\n') {
                    index++;
                }
                count++;
            } else if (unit == '\n') {
                count++;
            }
        }
        return count;
    }

    /**
     * Carries the four facts consumed together by the placement walk.
     *
     * @param lineBreakBefore whether the comment starts after a line boundary
     * @param lineBreakAfter whether the comment ends before a line boundary
     * @param blankLinesBefore blank lines before the comment
     * @param blankLinesAfter blank lines after the comment
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Facts(boolean lineBreakBefore, boolean lineBreakAfter, int blankLinesBefore, int blankLinesAfter) {
    }
}
