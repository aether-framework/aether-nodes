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

package de.splatgames.aether.nodes.format.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Computes bounded line-based edit scripts with Myers's shortest-edit-path algorithm.
 *
 * <p>Line contents include their terminators, so changing LF to CRLF changes the corresponding line. The search records
 * only the reachable diagonal slice for each edit distance. If the configured distance is exceeded, one replacement of
 * the unmatched middle keeps time and memory bounded. Hash maps assign equality ids but are never iterated into output.
 * Operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class MyersLines {

    /**
     * Sentinel for a diagonal that lies outside the edit graph.
     */
    private static final int UNREACHABLE = -1;

    /**
     * Prevents construction of the stateless operation container.
     */
    private MyersLines() {
        throw new AssertionError("no instances");
    }

    /**
     * Computes line-aligned edits or one bounded fallback replacement.
     *
     * @param unit source unit attached to every returned span
     * @param oldText original text whose coordinates the edits use
     * @param newText replacement text
     * @param maximumOperations maximum inserted plus deleted lines searched by Myers's algorithm
     * @param cancellation token checked before and during proportional work
     * @return an unmodifiable start-sorted list of non-overlapping edits
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code maximumOperations} is negative
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public static @Unmodifiable List<TextEdit> minimalEdits(@NotNull final SourceId unit,
            @NotNull final String oldText,
            @NotNull final String newText,
            final int maximumOperations,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(oldText, "oldText");
        Objects.requireNonNull(newText, "newText");
        Objects.requireNonNull(cancellation, "cancellation");
        if (maximumOperations < 0) {
            throw new IllegalArgumentException("maximumOperations must be non-negative: " + maximumOperations);
        }

        final CancellationCadence cadence = new CancellationCadence(cancellation);
        cadence.start();
        if (oldText.equals(newText)) {
            return List.of();
        }

        final Map<String, Integer> lineIds = new HashMap<>();
        final LineSequence oldLines = split(oldText, lineIds, cadence);
        final LineSequence newLines = split(newText, lineIds, cadence);
        final int oldCount = oldLines.count();
        final int newCount = newLines.count();

        int prefix = 0;
        final int commonLimit = Math.min(oldCount, newCount);
        while (prefix < commonLimit && oldLines.id(prefix) == newLines.id(prefix)) {
            cadence.step();
            prefix++;
        }
        int suffix = 0;
        while (suffix < commonLimit - prefix
                && oldLines.id(oldCount - suffix - 1) == newLines.id(newCount - suffix - 1)) {
            cadence.step();
            suffix++;
        }

        final int oldMiddleEnd = oldCount - suffix;
        final int newMiddleEnd = newCount - suffix;
        final int oldMiddleCount = oldMiddleEnd - prefix;
        final int newMiddleCount = newMiddleEnd - prefix;
        if (oldMiddleCount == 0 || newMiddleCount == 0) {
            return singleEdit(unit, oldText, newText, oldLines, newLines, prefix, oldMiddleEnd, newMiddleEnd);
        }

        final int possibleDistance = oldMiddleCount + newMiddleCount;
        final int searchLimit = Math.min(maximumOperations, possibleDistance);
        final int[][] trace = new int[searchLimit + 1][];
        int[] previous = null;
        int foundDistance = -1;
        for (int distance = 0; distance <= searchLimit && foundDistance < 0; distance++) {
            final int[] current = new int[distance * 2 + 1];
            java.util.Arrays.fill(current, UNREACHABLE);
            for (int diagonal = -distance; diagonal <= distance; diagonal += 2) {
                cadence.step();
                int x;
                if (distance == 0) {
                    x = 0;
                } else {
                    final int left = value(previous, distance - 1, diagonal - 1);
                    final int down = value(previous, distance - 1, diagonal + 1);
                    if (diagonal == -distance || (diagonal != distance && left < down)) {
                        x = down;
                    } else {
                        x = left == UNREACHABLE ? UNREACHABLE : left + 1;
                    }
                }
                if (x == UNREACHABLE) {
                    continue;
                }
                int y = x - diagonal;
                if (x < 0 || x > oldMiddleCount || y < 0 || y > newMiddleCount) {
                    continue;
                }
                while (x < oldMiddleCount && y < newMiddleCount
                        && oldLines.id(prefix + x) == newLines.id(prefix + y)) {
                    cadence.step();
                    x++;
                    y++;
                }
                current[diagonal + distance] = x;
                if (x == oldMiddleCount && y == newMiddleCount) {
                    foundDistance = distance;
                    break;
                }
            }
            trace[distance] = current;
            previous = current;
        }

        if (foundDistance < 0) {
            return singleEdit(unit, oldText, newText, oldLines, newLines, prefix, oldMiddleEnd, newMiddleEnd);
        }
        final List<Match> matches = backtrack(
                trace, foundDistance, prefix, oldMiddleCount, newMiddleCount, cadence);
        return hunks(unit, oldText, newText, oldLines, newLines, matches, prefix, oldMiddleEnd, newMiddleEnd,
                cadence);
    }

    /**
     * Splits text into line contents retaining each CR, LF or CRLF terminator.
     *
     * @param text text to split
     * @param ids shared content-to-id map
     * @param cadence cancellation cadence for each produced line
     * @return immutable arrays of line ids and starts
     */
    @NotNull
    private static LineSequence split(@NotNull final String text, @NotNull final Map<String, Integer> ids,
                                      @NotNull final CancellationCadence cadence) {
        final ArrayList<Integer> lineIds = new ArrayList<>();
        final ArrayList<Integer> starts = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            starts.add(start);
            int end = start;
            while (end < text.length()) {
                final char unit = text.charAt(end);
                if (unit == '\r' || unit == '\n') {
                    if (unit == '\r' && end + 1 < text.length() && text.charAt(end + 1) == '\n') {
                        end += 2;
                    } else {
                        end++;
                    }
                    break;
                }
                end++;
            }
            final String line = text.substring(start, end);
            Integer id = ids.get(line);
            if (id == null) {
                id = ids.size();
                ids.put(line, id);
            }
            lineIds.add(id);
            cadence.step();
            start = end;
        }
        starts.add(text.length());
        final int[] idArray = new int[lineIds.size()];
        final int[] startArray = new int[starts.size()];
        for (int index = 0; index < lineIds.size(); index++) {
            idArray[index] = lineIds.get(index);
        }
        for (int index = 0; index < starts.size(); index++) {
            startArray[index] = starts.get(index);
        }
        return new LineSequence(idArray, startArray);
    }

    /**
     * Reads one diagonal from a compact slice.
     *
     * @param slice values for {@code [-distance, distance]}
     * @param distance edit distance represented by the slice
     * @param diagonal requested diagonal
     * @return the furthest old-line coordinate, or {@link #UNREACHABLE}
     */
    private static int value(@NotNull final int[] slice, final int distance, final int diagonal) {
        if (diagonal < -distance || diagonal > distance || ((diagonal + distance) & 1) != 0) {
            return UNREACHABLE;
        }
        return slice[diagonal + distance];
    }

    /**
     * Reconstructs matching line pairs from the shortest path.
     *
     * @param trace compact diagonal slices through the final distance
     * @param distance final edit distance
     * @param prefix common-line prefix offset
     * @param oldCount old middle length
     * @param newCount new middle length
     * @param cadence cancellation cadence for each recovered operation
     * @return matches in increasing document order
     */
    @NotNull
    private static List<Match> backtrack(@NotNull final int[][] trace, final int distance, final int prefix,
                                         final int oldCount, final int newCount,
                                         @NotNull final CancellationCadence cadence) {
        final ArrayList<Match> reversed = new ArrayList<>();
        int x = oldCount;
        int y = newCount;
        for (int currentDistance = distance; currentDistance > 0; currentDistance--) {
            cadence.step();
            final int diagonal = x - y;
            final int[] previous = trace[currentDistance - 1];
            final int left = value(previous, currentDistance - 1, diagonal - 1);
            final int down = value(previous, currentDistance - 1, diagonal + 1);
            final int previousDiagonal;
            if (diagonal == -currentDistance
                    || (diagonal != currentDistance && left < down)) {
                previousDiagonal = diagonal + 1;
            } else {
                previousDiagonal = diagonal - 1;
            }
            final int previousX = value(previous, currentDistance - 1, previousDiagonal);
            final int previousY = previousX - previousDiagonal;
            while (x > previousX && y > previousY) {
                cadence.step();
                reversed.add(new Match(prefix + x - 1, prefix + y - 1));
                x--;
                y--;
            }
            if (x == previousX) {
                y--;
            } else {
                x--;
            }
        }
        while (x > 0 && y > 0) {
            cadence.step();
            reversed.add(new Match(prefix + x - 1, prefix + y - 1));
            x--;
            y--;
        }
        Collections.reverse(reversed);
        return reversed;
    }

    /**
     * Converts matched pairs into maximal unmatched line runs.
     *
     * @param unit source unit for edit spans
     * @param oldText original text
     * @param newText replacement text
     * @param oldLines split original lines
     * @param newLines split replacement lines
     * @param matches matching middle lines in document order
     * @param prefix first middle line index
     * @param oldMiddleEnd exclusive old middle line index
     * @param newMiddleEnd exclusive new middle line index
     * @param cadence cancellation cadence for each match
     * @return frozen edits in ascending input order
     */
    @NotNull
    private static List<TextEdit> hunks(@NotNull final SourceId unit, @NotNull final String oldText,
                                        @NotNull final String newText, @NotNull final LineSequence oldLines,
                                        @NotNull final LineSequence newLines, @NotNull final List<Match> matches,
                                        final int prefix, final int oldMiddleEnd, final int newMiddleEnd,
                                        @NotNull final CancellationCadence cadence) {
        final ArrayList<TextEdit> edits = new ArrayList<>();
        int oldCursor = prefix;
        int newCursor = prefix;
        for (final Match match : matches) {
            cadence.step();
            addEdit(unit, oldText, newText, oldLines, newLines, edits,
                    oldCursor, match.oldIndex, newCursor, match.newIndex);
            oldCursor = match.oldIndex + 1;
            newCursor = match.newIndex + 1;
        }
        addEdit(unit, oldText, newText, oldLines, newLines, edits,
                oldCursor, oldMiddleEnd, newCursor, newMiddleEnd);
        return List.copyOf(edits);
    }

    /**
     * Appends one non-empty unmatched run as an edit.
     *
     * @param unit source unit for the span
     * @param oldText original text used to guard no-op runs
     * @param newText replacement text
     * @param oldLines original line starts
     * @param newLines replacement line starts
     * @param edits mutable result in document order
     * @param oldStart first removed line
     * @param oldEnd exclusive removed line
     * @param newStart first inserted line
     * @param newEnd exclusive inserted line
     */
    private static void addEdit(@NotNull final SourceId unit, @NotNull final String oldText,
                                @NotNull final String newText, @NotNull final LineSequence oldLines,
                                @NotNull final LineSequence newLines, @NotNull final List<TextEdit> edits,
                                final int oldStart, final int oldEnd, final int newStart, final int newEnd) {
        if (oldStart == oldEnd && newStart == newEnd) {
            return;
        }
        final int startOffset = oldLines.start(oldStart);
        final int endOffset = oldLines.start(oldEnd);
        final String replacement = newText.substring(newLines.start(newStart), newLines.start(newEnd));
        if (oldText.regionMatches(startOffset, replacement, 0, endOffset - startOffset)
                && endOffset - startOffset == replacement.length()) {
            return;
        }
        edits.add(new TextEdit(Span.of(unit, startOffset, endOffset), replacement));
    }

    /**
     * Creates one edit covering the complete unmatched middle.
     *
     * @param unit source unit for the span
     * @param oldText original text used to reject a no-op fallback
     * @param newText replacement text
     * @param oldLines original line starts
     * @param newLines replacement line starts
     * @param prefix first unmatched line
     * @param oldMiddleEnd exclusive old unmatched line
     * @param newMiddleEnd exclusive new unmatched line
     * @return an empty list for a no-op, otherwise one edit
     */
    @NotNull
    private static List<TextEdit> singleEdit(@NotNull final SourceId unit, @NotNull final String oldText,
                                             @NotNull final String newText, @NotNull final LineSequence oldLines,
                                             @NotNull final LineSequence newLines, final int prefix,
                                             final int oldMiddleEnd, final int newMiddleEnd) {
        final ArrayList<TextEdit> edits = new ArrayList<>(1);
        addEdit(unit, oldText, newText, oldLines, newLines, edits,
                prefix, oldMiddleEnd, prefix, newMiddleEnd);
        return List.copyOf(edits);
    }

    /**
     * Stores compact line identities and every line start plus the end-of-text sentinel.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LineSequence {

        /**
         * Equality ids for line contents including terminators.
         */
        @NotNull
        private final int[] ids;

        /**
         * Line starts followed by the text-length sentinel.
         */
        @NotNull
        private final int[] starts;

        /**
         * Captures already private arrays owned by one split operation.
         *
         * @param ids line equality ids
         * @param starts line starts and end sentinel
         * @throws NullPointerException if {@code ids} or {@code starts} is {@code null}
         */
        LineSequence(@NotNull final int[] ids, @NotNull final int[] starts) {
            this.ids = Objects.requireNonNull(ids, "ids");
            this.starts = Objects.requireNonNull(starts, "starts");
        }

        /**
         * Returns the number of physical lines.
         *
         * @return the id-array length
         */
        int count() {
            return this.ids.length;
        }

        /**
         * Returns one line's shared content identity.
         *
         * @param index line index
         * @return equality id assigned during splitting
         */
        int id(final int index) {
            return this.ids[index];
        }

        /**
         * Returns one line start or the end-of-text sentinel.
         *
         * @param index line boundary index
         * @return UTF-16 offset in the original text
         */
        int start(final int index) {
            return this.starts[index];
        }
    }

    /**
     * Stores one equal old/new middle-line pair during backtracking.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Match {

        /**
         * Matching old line index.
         */
        private final int oldIndex;

        /**
         * Matching new line index.
         */
        private final int newIndex;

        /**
         * Captures one matching line pair.
         *
         * @param oldIndex old line index
         * @param newIndex new line index
         */
        Match(final int oldIndex, final int newIndex) {
            this.oldIndex = oldIndex;
            this.newIndex = newIndex;
        }
    }
}
