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

package de.splatgames.aether.nodes.diagnostic.render.internal;

import de.splatgames.aether.nodes.diagnostic.render.GlyphSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Computes the window, underline and non-crossing message rows for one source line.
 *
 * <p>The immutable value retains only windowed text and rows, so storage is bounded by the available source columns
 * plus message text rather than the source line's raw width. Message placement is quadratic in the number of labelled
 * messages on one line in the worst case. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SnippetLayout {

    /**
     * First source display column retained by the window.
     */
    private final int windowStart;

    /**
     * Display width of the complete rendered source window, including fold markers.
     */
    private final int windowWidth;

    /**
     * Whether a fold marker precedes retained source text.
     */
    private final boolean foldedLeft;

    /**
     * Whether a fold marker follows retained source text.
     */
    private final boolean foldedRight;

    /**
     * Prepared and windowed source text including fold markers.
     */
    @NotNull
    private final String lineText;

    /**
     * Painted single-line annotation row with trailing blanks removed.
     */
    @NotNull
    private final String underline;

    /**
     * Non-inline label-message rows with trailing blanks removed.
     */
    @NotNull
    private final List<String> messageRows;

    /**
     * Connector positions and primary/secondary roles for each message row.
     */
    @NotNull
    private final List<List<Connector>> messageConnectors;

    /**
     * Window-relative inline message column, or {@code -1}.
     */
    private final int inlineMessageColumn;

    /**
     * Inline message text, or the empty string.
     */
    @NotNull
    private final String inlineMessage;

    /**
     * Stores one fully computed source-line layout.
     *
     * @param windowStart first retained source display column
     * @param windowWidth complete rendered window width
     * @param foldedLeft whether a leading fold marker is present
     * @param foldedRight whether a trailing fold marker is present
     * @param lineText complete rendered source text
     * @param underline painted underline text
     * @param messageRows painted message rows
     * @param messageConnectors styled connector positions for each message row
     * @param inlineMessageColumn inline message column, or {@code -1}
     * @param inlineMessage inline message text, or empty
     */
    private SnippetLayout(final int windowStart, final int windowWidth, final boolean foldedLeft,
                          final boolean foldedRight, @NotNull final String lineText,
                          @NotNull final String underline, @NotNull final List<String> messageRows,
                          @NotNull final List<List<Connector>> messageConnectors,
                          final int inlineMessageColumn, @NotNull final String inlineMessage) {
        this.windowStart = windowStart;
        this.windowWidth = windowWidth;
        this.foldedLeft = foldedLeft;
        this.foldedRight = foldedRight;
        this.lineText = lineText;
        this.underline = underline;
        this.messageRows = List.copyOf(messageRows);
        this.messageConnectors = messageConnectors.stream().map(List::copyOf).toList();
        this.inlineMessageColumn = inlineMessageColumn;
        this.inlineMessage = inlineMessage;
    }

    /**
     * Computes a bounded layout for one prepared source line.
     *
     * <p>Annotation columns are measured in the unwindowed prepared line. Empty annotations become one-column markers.
     * Long lines reserve six columns for conservative fold-marker accounting and retain at least one content column.
     *
     * @param cells the prepared source line
     * @param annotations single-line annotations in stable model order
     * @param availableColumns the positive display-column budget after gutters and lanes
     * @param glyphs the renderer-owned glyph repertoire
     * @return a new immutable line layout
     * @throws NullPointerException if {@code cells}, {@code annotations}, an annotation or {@code glyphs} is null
     * @throws IllegalArgumentException if {@code availableColumns} is not positive
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static SnippetLayout of(@NotNull final LineCells cells,
                                   @NotNull final List<Annotation> annotations,
                                   final int availableColumns, @NotNull final GlyphSet glyphs) {
        return of(cells, annotations, annotations, availableColumns, glyphs);
    }

    /**
     * Computes a bounded layout with additional annotations used only to choose the source window.
     *
     * <p>The window annotations let multi-line endpoints remain visible without painting them as ordinary single-line
     * underlines. Painted annotation columns and focus-only columns use the same unwindowed prepared-line coordinates.
     *
     * @param cells the prepared source line
     * @param annotations single-line annotations painted in stable model order
     * @param windowAnnotations annotations considered when choosing the retained source window
     * @param availableColumns the positive display-column budget after gutters and lanes
     * @param glyphs the renderer-owned glyph repertoire
     * @return a new immutable line layout
     * @throws NullPointerException if a required argument or annotation is {@code null}
     * @throws IllegalArgumentException if {@code availableColumns} is not positive
     */
    @NotNull
    @Contract(value = "_, _, _, _, _ -> new", pure = true)
    public static SnippetLayout of(@NotNull final LineCells cells,
                                   @NotNull final List<Annotation> annotations,
                                   @NotNull final List<Annotation> windowAnnotations,
                                   final int availableColumns, @NotNull final GlyphSet glyphs) {
        Objects.requireNonNull(cells, "cells");
        Objects.requireNonNull(annotations, "annotations");
        Objects.requireNonNull(windowAnnotations, "windowAnnotations");
        Objects.requireNonNull(glyphs, "glyphs");
        if (availableColumns < 1) {
            throw new IllegalArgumentException("availableColumns must be positive: " + availableColumns);
        }
        final List<Annotation> copy = List.copyOf(annotations);
        final List<Annotation> focus = List.copyOf(windowAnnotations);
        final Window window = window(cells, focus, availableColumns, glyphs);
        final int count = copy.size();
        final int[] starts = new int[count];
        final int[] ends = new int[count];
        final String[] messages = new String[count];
        for (int index = 0; index < count; index++) {
            final Annotation annotation = copy.get(index);
            final int originalStart = Math.max(0, Math.min(annotation.startColumn(), cells.width()));
            final int originalEnd = Math.max(originalStart, Math.min(annotation.endColumn(), cells.width()));
            final int shiftedStart;
            final int shiftedEnd;
            if (originalEnd < window.start()) {
                shiftedStart = window.prefixWidth();
                shiftedEnd = shiftedStart + 1;
            } else if (originalStart > window.end()) {
                shiftedStart = window.prefixWidth() + window.contentWidth();
                shiftedEnd = shiftedStart + 1;
            } else {
                shiftedStart = clamp(originalStart - window.start(), 0, window.contentWidth())
                        + window.prefixWidth();
                final int candidateEnd = clamp(originalEnd - window.start(), 0, window.contentWidth())
                        + window.prefixWidth();
                shiftedEnd = Math.max(shiftedStart + 1, candidateEnd);
            }
            starts[index] = shiftedStart;
            ends[index] = shiftedEnd;
            messages[index] = annotation.message();
        }

        final String underline = paintUnderline(copy, starts, ends, glyphs);
        final int inline = inlineCandidate(copy, starts, ends, messages, underline, availableColumns, glyphs);
        final String inlineMessage = inline < 0 ? "" : Objects.requireNonNull(messages[inline], "message");
        final MessageLayout messageLayout = paintMessages(copy, starts, ends, messages, inline, availableColumns,
                glyphs);
        return new SnippetLayout(window.start(), window.renderedWidth(), window.foldedLeft(), window.foldedRight(),
                window.text(), underline, messageLayout.rows(), messageLayout.connectors(),
                inline < 0 ? -1 : starts[inline], inlineMessage);
    }

    /**
     * Returns the first retained source display column.
     *
     * @return a non-negative source display column
     */
    @Contract(pure = true)
    public int windowStart() {
        return this.windowStart;
    }

    /**
     * Returns the complete source-window width including fold markers.
     *
     * @return the rendered display-column count
     */
    @Contract(pure = true)
    public int windowWidth() {
        return this.windowWidth;
    }

    /**
     * Reports whether source text was omitted before the retained window.
     *
     * @return {@code true} when a leading fold marker is present
     */
    @Contract(pure = true)
    public boolean foldedLeft() {
        return this.foldedLeft;
    }

    /**
     * Reports whether source text was omitted after the retained window.
     *
     * @return {@code true} when a trailing fold marker is present
     */
    @Contract(pure = true)
    public boolean foldedRight() {
        return this.foldedRight;
    }

    /**
     * Returns windowed prepared source text including fold markers.
     *
     * @return immutable one-line source text
     */
    @NotNull
    @Contract(pure = true)
    public String lineText() {
        return this.lineText;
    }

    /**
     * Returns the painted single-line underline with trailing blanks removed.
     *
     * @return underline glyphs and interior blanks, possibly empty
     */
    @NotNull
    @Contract(pure = true)
    public String underline() {
        return this.underline;
    }

    /**
     * Returns non-inline message rows with trailing blanks removed.
     *
     * @return an unmodifiable list in top-to-bottom order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> messageRows() {
        return this.messageRows;
    }

    /**
     * Returns styled connector positions for one non-inline message row.
     *
     * @param row zero-based message-row index
     * @return an unmodifiable list ordered by UTF-16 index in the row string
     * @throws IndexOutOfBoundsException if {@code row} is outside {@link #messageRows()}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Connector> messageConnectors(final int row) {
        return this.messageConnectors.get(row);
    }

    /**
     * Returns the window-relative column of the inline message's connector.
     *
     * @return a non-negative column, or {@code -1} when no message is inline
     */
    @Contract(pure = true)
    public int inlineMessageColumn() {
        return this.inlineMessageColumn;
    }

    /**
     * Returns the selected inline message.
     *
     * @return sanitized message text, or the empty string
     */
    @NotNull
    @Contract(pure = true)
    public String inlineMessage() {
        return this.inlineMessage;
    }

    /**
     * Assigns non-crossing rows to right-to-left message starts.
     *
     * <p>Inputs are processed in array order. {@code widths[index]} is the message display width without the required
     * one-column separator. The result contains one zero-based row index per input.
     *
     * @param startColumns non-negative connector columns in processing order
     * @param widths non-negative message display widths in matching order
     * @return a new row-index array
     * @throws NullPointerException if an array is {@code null}
     * @throws IllegalArgumentException if lengths differ or a value is negative
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static int[] placeMessages(@NotNull final int[] startColumns, @NotNull final int[] widths) {
        Objects.requireNonNull(startColumns, "startColumns");
        Objects.requireNonNull(widths, "widths");
        if (startColumns.length != widths.length) {
            throw new IllegalArgumentException("startColumns and widths must have equal lengths");
        }
        final int[] result = new int[startColumns.length];
        final List<Integer> rowStarts = new ArrayList<>();
        final List<Integer> lowerRowMinimums = new ArrayList<>();
        for (int index = 0; index < startColumns.length; index++) {
            final int start = startColumns[index];
            final int width = widths[index];
            if (start < 0 || width < 0) {
                throw new IllegalArgumentException("message columns and widths must not be negative");
            }
            final int need = saturatedAdd(saturatedAdd(start, width), 1);
            int row = -1;
            for (int candidate = 0; candidate < rowStarts.size(); candidate++) {
                if (need <= rowStarts.get(candidate) && lowerRowMinimums.get(candidate) >= need) {
                    row = candidate;
                    break;
                }
            }
            if (row < 0) {
                row = rowStarts.size();
                rowStarts.add(Integer.MAX_VALUE);
                lowerRowMinimums.add(Integer.MAX_VALUE);
            }
            rowStarts.set(row, Math.min(rowStarts.get(row), start));
            for (int candidate = 0; candidate < row; candidate++) {
                lowerRowMinimums.set(candidate, Math.min(lowerRowMinimums.get(candidate), start));
            }
            result[index] = row;
        }
        return result;
    }

    /**
     * Allocates the lowest available lane to sorted multi-line intervals.
     *
     * <p>Intervals are processed by start line, end line and original index regardless of input order. A lane becomes
     * reusable only after its previous interval's end line, so labels sharing an endpoint remain concurrent.
     *
     * @param startLines inclusive non-negative start lines
     * @param endLines inclusive end lines not before their starts
     * @param maxLanes the non-negative lane limit
     * @return a new lane array in original input order; {@code -1} marks overflow
     * @throws NullPointerException if an array is {@code null}
     * @throws IllegalArgumentException if lengths differ, a range is invalid or {@code maxLanes} is negative
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static int[] allocateLanes(@NotNull final int[] startLines, @NotNull final int[] endLines,
                                      final int maxLanes) {
        Objects.requireNonNull(startLines, "startLines");
        Objects.requireNonNull(endLines, "endLines");
        if (startLines.length != endLines.length) {
            throw new IllegalArgumentException("startLines and endLines must have equal lengths");
        }
        if (maxLanes < 0) {
            throw new IllegalArgumentException("maxLanes must not be negative: " + maxLanes);
        }
        final Integer[] order = new Integer[startLines.length];
        for (int index = 0; index < startLines.length; index++) {
            if (startLines[index] < 0 || endLines[index] < startLines[index]) {
                throw new IllegalArgumentException("invalid line interval at index " + index);
            }
            order[index] = index;
        }
        Arrays.sort(order, Comparator.comparingInt((final Integer index) -> startLines[index])
                .thenComparingInt(index -> endLines[index]).thenComparingInt(Integer::intValue));
        final int[] laneEnds = new int[maxLanes];
        Arrays.fill(laneEnds, -1);
        final int[] result = new int[startLines.length];
        Arrays.fill(result, -1);
        for (final int index : order) {
            for (int lane = 0; lane < maxLanes; lane++) {
                if (laneEnds[lane] < startLines[index]) {
                    result[index] = lane;
                    laneEnds[lane] = endLines[index];
                    break;
                }
            }
        }
        return result;
    }

    /**
     * Returns a bounded window-and-row-count summary.
     *
     * @return text containing only window geometry and row counts
     */
    @NotNull
    @Override
    public String toString() {
        return "SnippetLayout[window=" + this.windowStart + "+" + this.windowWidth
                + ", messageRows=" + this.messageRows.size() + "]";
    }

    /**
     * Describes one single-line annotation before windowing.
     *
     * <p>Columns use prepared-line display coordinates. A zero-width interval becomes a one-column marker. The
     * optional message must already be sanitized for one-line output.
     *
     * @param startColumn inclusive source display column
     * @param endColumn exclusive source display column
     * @param primary whether primary glyphs are used
     * @param message optional sanitized label text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Annotation(int startColumn, int endColumn, boolean primary, @Nullable String message) {

        /**
         * Rejects negative or reversed display-column intervals.
         *
         * @throws IllegalArgumentException if a column is negative or the end precedes the start
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Annotation {
            if (startColumn < 0 || endColumn < startColumn) {
                throw new IllegalArgumentException(
                        "invalid annotation columns: " + startColumn + ".." + endColumn);
            }
        }
    }

    /**
     * Computes the retained source substring and fold markers.
     *
     * @param cells the prepared line
     * @param annotations copied annotations
     * @param availableColumns source-column budget
     * @param glyphs selected glyph repertoire
     * @return complete immutable window data
     */
    @NotNull
    private static Window window(@NotNull final LineCells cells, @NotNull final List<Annotation> annotations,
                                 final int availableColumns, @NotNull final GlyphSet glyphs) {
        if (cells.width() <= availableColumns) {
            return new Window(0, cells.width(), 0, 0, false, false, cells.text());
        }
        int left = 0;
        int right = 0;
        if (!annotations.isEmpty()) {
            left = Integer.MAX_VALUE;
            for (final Annotation annotation : annotations) {
                left = Math.min(left, annotation.startColumn());
                right = Math.max(right, annotation.endColumn());
            }
        }
        final int content = Math.max(1, availableColumns - 6);
        final int annotationWidth = Math.max(0, right - left);
        int start = annotationWidth <= content
                ? Math.max(0, left - (content - annotationWidth) / 2)
                : Math.max(0, left - 4);
        start = Math.min(start, Math.max(0, cells.width() - content));
        final int end = Math.min(cells.width(), saturatedAdd(start, content));
        final boolean foldedLeft = start > 0;
        final boolean foldedRight = end < cells.width();
        final String fold = glyphs == GlyphSet.ASCII ? "..." : "…";
        final int prefix = foldedLeft ? (glyphs == GlyphSet.ASCII ? 3 : 1) : 0;
        final int suffix = foldedRight ? (glyphs == GlyphSet.ASCII ? 3 : 1) : 0;
        final int fromIndex = cells.indexAtColumn(start);
        final int toIndex = cells.indexAtColumn(end);
        final String text = (foldedLeft ? fold : "") + cells.text().substring(fromIndex, toIndex)
                + (foldedRight ? fold : "");
        return new Window(start, end, prefix, suffix, foldedLeft, foldedRight, text);
    }

    /**
     * Paints annotations in deterministic priority order.
     *
     * @param annotations source annotations
     * @param starts shifted inclusive starts
     * @param ends shifted exclusive ends
     * @param glyphs selected glyph repertoire
     * @return trailing-space-trimmed underline text
     */
    @NotNull
    private static String paintUnderline(@NotNull final List<Annotation> annotations, @NotNull final int[] starts,
                                         @NotNull final int[] ends, @NotNull final GlyphSet glyphs) {
        int width = 0;
        final Integer[] order = new Integer[annotations.size()];
        for (int index = 0; index < annotations.size(); index++) {
            order[index] = index;
            width = Math.max(width, ends[index]);
        }
        Arrays.sort(order, Comparator.comparing((final Integer index) -> annotations.get(index).primary())
                .thenComparing((final Integer index) -> ends[index] - starts[index], Comparator.reverseOrder())
                .thenComparingInt(Integer::intValue));
        final char[] row = new char[width];
        Arrays.fill(row, ' ');
        for (final int index : order) {
            final char mark = annotations.get(index).primary()
                    ? (glyphs == GlyphSet.ASCII ? '^' : '━')
                    : (glyphs == GlyphSet.ASCII ? '-' : '─');
            Arrays.fill(row, starts[index], ends[index], mark);
        }
        return trim(row);
    }

    /**
     * Selects the one eligible inline message without promoting alternatives.
     *
     * <p>The candidate with the greatest start column wins; equal starts use the greatest end column and then the
     * greatest original annotation index. Equal spans therefore give the later annotation the inline position.
     *
     * @param annotations copied annotations
     * @param starts shifted starts
     * @param ends shifted ends
     * @param messages sanitized messages
     * @param underline painted underline
     * @param availableColumns row-width budget
     * @param glyphs selected glyph repertoire
     * @return annotation index, or {@code -1}
     */
    private static int inlineCandidate(@NotNull final List<Annotation> annotations,
                                       @NotNull final int[] starts, @NotNull final int[] ends,
                                       @NotNull final String[] messages, @NotNull final String underline,
                                       final int availableColumns, @NotNull final GlyphSet glyphs) {
        int candidate = -1;
        for (int index = 0; index < annotations.size(); index++) {
            if (candidate < 0 || starts[index] > starts[candidate]
                    || (starts[index] == starts[candidate] && ends[index] > ends[candidate])
                    || (starts[index] == starts[candidate] && ends[index] == ends[candidate]
                    && index > candidate)) {
                candidate = index;
            }
        }
        if (candidate < 0 || messages[candidate] == null) {
            return -1;
        }
        for (int index = 0; index < annotations.size(); index++) {
            if (index != candidate && starts[index] >= ends[candidate]) {
                return -1;
            }
        }
        final String message = Objects.requireNonNull(messages[candidate], "message");
        final int underlineWidth = TextSanitizer.displayWidth(underline, 0, underline.length(), 4, glyphs);
        final int messageWidth = TextSanitizer.displayWidth(message, 0, message.length(), 4, glyphs);
        return saturatedAdd(saturatedAdd(underlineWidth, 1), messageWidth) <= availableColumns ? candidate : -1;
    }

    /**
     * Places every non-inline message and paints non-crossing connectors.
     *
     * @param annotations copied annotations
     * @param starts shifted starts
     * @param ends shifted ends
     * @param messages sanitized messages
     * @param inline annotation index already placed inline, or {@code -1}
     * @param availableColumns display-column budget for every message row
     * @param glyphs selected glyph repertoire
     * @return immutable top-to-bottom rows
     */
    @NotNull
    private static MessageLayout paintMessages(@NotNull final List<Annotation> annotations,
                                              @NotNull final int[] starts, @NotNull final int[] ends,
                                              @NotNull final String[] messages, final int inline,
                                              final int availableColumns, @NotNull final GlyphSet glyphs) {
        final List<Integer> order = new ArrayList<>();
        for (int index = 0; index < annotations.size(); index++) {
            if (index != inline && messages[index] != null) {
                order.add(index);
            }
        }
        order.sort(Comparator.comparingInt((final Integer index) -> starts[index]).reversed()
                .thenComparing(Comparator.comparingInt((final Integer index) -> ends[index]).reversed())
                .thenComparing(Comparator.reverseOrder()));
        final int[] messageStarts = new int[order.size()];
        final int[] widths = new int[order.size()];
        final String[] shownMessages = new String[order.size()];
        for (int index = 0; index < order.size(); index++) {
            final int source = order.get(index);
            final String message = Objects.requireNonNull(messages[source], "message");
            messageStarts[index] = starts[source];
            final int availableMessageColumns = Math.max(0, availableColumns - messageStarts[index]);
            final String shown = TextSanitizer.middleElide(message, availableMessageColumns, glyphs);
            shownMessages[index] = shown;
            widths[index] = TextSanitizer.displayWidth(shown, 0, shown.length(), 4, glyphs);
        }
        final int[] depths = placeMessages(messageStarts, widths);
        int rowCount = 0;
        for (final int depth : depths) {
            rowCount = Math.max(rowCount, depth + 1);
        }
        final List<String> result = new ArrayList<>(rowCount);
        final List<List<Connector>> connectorRows = new ArrayList<>(rowCount);
        for (int row = 0; row < rowCount; row++) {
            int width = 0;
            for (int index = 0; index < order.size(); index++) {
                if (depths[index] == row) {
                    width = Math.max(width, saturatedAdd(messageStarts[index], widths[index]));
                } else if (depths[index] > row) {
                    width = Math.max(width, messageStarts[index] + 1);
                }
            }
            final String[] textAt = new String[width];
            final int[] textWidths = new int[width];
            final boolean[] occupied = new boolean[width];
            for (int index = 0; index < order.size(); index++) {
                if (depths[index] != row) {
                    continue;
                }
                final String message = shownMessages[index];
                final int start = messageStarts[index];
                if (start < width) {
                    textAt[start] = message;
                    textWidths[start] = widths[index];
                    final int occupiedEnd = Math.min(width, saturatedAdd(start, Math.max(1, widths[index])));
                    Arrays.fill(occupied, start, occupiedEnd, true);
                }
            }
            final int[] connectorSources = new int[width];
            Arrays.fill(connectorSources, -1);
            for (int index = 0; index < order.size(); index++) {
                final int column = messageStarts[index];
                if (depths[index] > row && column < width && !occupied[column]
                        && connectorSources[column] < 0) {
                    connectorSources[column] = order.get(index);
                }
            }
            final StringBuilder rendered = new StringBuilder();
            final List<Connector> rowConnectors = new ArrayList<>();
            int column = 0;
            while (column < width) {
                if (textAt[column] != null) {
                    rendered.append(textAt[column]);
                    column += Math.max(1, textWidths[column]);
                } else if (connectorSources[column] >= 0) {
                    rowConnectors.add(new Connector(rendered.length(),
                            annotations.get(connectorSources[column]).primary()));
                    rendered.append(glyphs == GlyphSet.ASCII ? '|' : '│');
                    column++;
                } else {
                    rendered.append(' ');
                    column++;
                }
            }
            result.add(trim(rendered.toString()));
            connectorRows.add(List.copyOf(rowConnectors));
        }
        return new MessageLayout(List.copyOf(result), List.copyOf(connectorRows));
    }

    /**
     * Removes trailing blanks from a rendered row.
     *
     * @param row rendered row
     * @return trailing-space-free prefix
     */
    @NotNull
    private static String trim(@NotNull final String row) {
        int end = row.length();
        while (end > 0 && row.charAt(end - 1) == ' ') {
            end--;
        }
        return row.substring(0, end);
    }

    /**
     * Removes trailing blanks from one row buffer.
     *
     * @param row the mutable row buffer
     * @return an immutable trimmed string
     */
    @NotNull
    private static String trim(@NotNull final char[] row) {
        int end = row.length;
        while (end > 0 && row[end - 1] == ' ') {
            end--;
        }
        return new String(row, 0, end);
    }

    /**
     * Clamps one integer to inclusive bounds.
     *
     * @param value the candidate value
     * @param minimum the inclusive lower bound
     * @param maximum the inclusive upper bound
     * @return the nearest in-range value
     */
    private static int clamp(final int value, final int minimum, final int maximum) {
        return Math.max(minimum, Math.min(value, maximum));
    }

    /**
     * Adds non-negative integers without wrapping.
     *
     * @param left first value
     * @param right second value
     * @return the exact sum or {@link Integer#MAX_VALUE}
     */
    private static int saturatedAdd(final int left, final int right) {
        final long sum = (long) left + right;
        return sum >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum;
    }

    /**
     * Identifies one styled connector in a rendered message row.
     *
     * @param index UTF-16 index of the one-character connector
     * @param primary whether the connector uses the primary underline role
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Connector(int index, boolean primary) {
    }

    /**
     * Carries painted message rows and their connector metadata together.
     *
     * @param rows immutable rendered rows
     * @param connectors immutable connector lists matching the rows
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MessageLayout(@NotNull List<String> rows,
                                 @NotNull List<List<Connector>> connectors) {
    }

    /**
     * Carries one computed source window without exposing construction details.
     *
     * @param start first retained source display column
     * @param end exclusive retained source display column
     * @param prefixWidth leading fold-marker width
     * @param suffixWidth trailing fold-marker width
     * @param foldedLeft whether source was omitted before the window
     * @param foldedRight whether source was omitted after the window
     * @param text rendered source text including markers
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Window(int start, int end, int prefixWidth, int suffixWidth, boolean foldedLeft,
                          boolean foldedRight, @NotNull String text) {

        /**
         * Returns retained source content width.
         *
         * @return {@code end - start}
         */
        private int contentWidth() {
            return this.end - this.start;
        }

        /**
         * Returns the complete rendered display width.
         *
         * @return content plus both fold markers
         */
        private int renderedWidth() {
            return saturatedAdd(saturatedAdd(this.contentWidth(), this.prefixWidth), this.suffixWidth);
        }
    }
}
