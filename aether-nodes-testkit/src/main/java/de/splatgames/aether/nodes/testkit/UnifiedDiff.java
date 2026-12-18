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

package de.splatgames.aether.nodes.testkit;

import de.splatgames.aether.nodes.testkit.internal.VisibleText;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Produces deterministic GNU-style unified diffs for snapshot text.
 *
 * <p>Lines are separated only by line feed. Carriage returns remain line content, and the presence or absence of a
 * final line feed participates in equality. The default result carries three context lines and always names its sides
 * {@code expected} and {@code actual}. Changed hunks containing invisible characters gain a machine-readable visible
 * rendering after the ordinary diff.
 *
 * <h2>Limits</h2>
 * A greedy forward Myers search is limited to {@value #MAX_EDIT_DISTANCE} edits and {@value #MAX_WORK} search steps.
 * When either limit is exceeded, the entire changed middle is rendered as one replacement and a note records the
 * fallback. Insert-only and delete-only comparisons need no search and therefore remain exact at any line count.
 *
 * <h2>Thread safety and performance</h2>
 * All methods are pure, deterministic and thread-safe. Storage is linear in input lines plus quadratic in the smaller
 * of the actual edit distance and {@value #MAX_EDIT_DISTANCE}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SnapshotMismatchError
 */
public final class UnifiedDiff {

    /**
     * Number of unchanged lines shown around a change by the short overload.
     */
    public static final int DEFAULT_CONTEXT = 3;

    /**
     * Largest edit distance for which the exact Myers script is retained.
     */
    public static final int MAX_EDIT_DISTANCE = 1_000;

    /**
     * Largest number of diagonal and snake steps spent in one Myers search.
     */
    public static final long MAX_WORK = 50_000_000L;

    /**
     * Context accepted by the public formatter is bounded to keep failure messages predictable.
     */
    private static final int MAX_CONTEXT = 100;

    /**
     * Note emitted after hunks when bounded search falls back to a whole-middle replacement.
     */
    private static final String LIMITED_NOTE =
            "note: more than 1000 lines changed or the diff exceeded its work limit; "
                    + "the changed region is shown as one replacement\n";

    /**
     * Prevents utility-class instantiation.
     */
    private UnifiedDiff() {
    }

    /**
     * Computes a unified diff with {@value #DEFAULT_CONTEXT} unchanged lines around each change.
     *
     * @param expected expected snapshot text
     * @param actual actual snapshot text
     * @return an empty string for equal input, otherwise a newline-terminated unified diff
     * @throws NullPointerException if {@code expected} or {@code actual} is {@code null}
     * @see #unified(String, String, int)
     */
    @NotNull
    @Contract(pure = true)
    public static String unified(@NotNull final String expected, @NotNull final String actual) {
        return unified(expected, actual, DEFAULT_CONTEXT);
    }

    /**
     * Computes a unified diff with a caller-selected context width.
     *
     * <p>Change runs separated by at most twice {@code context} equal lines share one hunk. Within each change run,
     * deletions precede insertions. Every emitted line, including missing-final-newline markers, limit notes and
     * visible renderings, ends with a line feed.
     *
     * @param expected expected snapshot text
     * @param actual actual snapshot text
     * @param context unchanged lines retained before and after changes, from {@code 0} through {@code 100}
     * @return an empty string for equal input, otherwise a newline-terminated unified diff
     * @throws NullPointerException if {@code expected} or {@code actual} is {@code null}
     * @throws IllegalArgumentException if {@code context} is outside {@code 0..100}
     */
    @NotNull
    @Contract(pure = true)
    public static String unified(@NotNull final String expected,
            @NotNull final String actual,
            @Range(from = 0, to = 100) final int context) {
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(actual, "actual");
        if (context < 0 || context > MAX_CONTEXT) {
            throw new IllegalArgumentException("context must be between 0 and 100: " + context);
        }
        if (expected.equals(actual)) {
            return "";
        }

        final List<Line> expectedLines = lines(expected);
        final List<Line> actualLines = lines(actual);
        final Map<Line, Integer> interned = new HashMap<>();
        final int[] expectedIds = intern(expectedLines, interned);
        final int[] actualIds = intern(actualLines, interned);
        int prefix = 0;
        while (prefix < expectedIds.length && prefix < actualIds.length
                && expectedIds[prefix] == actualIds[prefix]) {
            prefix++;
        }
        int suffix = 0;
        while (suffix < expectedIds.length - prefix && suffix < actualIds.length - prefix
                && expectedIds[expectedIds.length - suffix - 1] == actualIds[actualIds.length - suffix - 1]) {
            suffix++;
        }

        final SearchResult middle = search(
                expectedLines.subList(prefix, expectedLines.size() - suffix),
                actualLines.subList(prefix, actualLines.size() - suffix),
                expectedIds,
                actualIds,
                prefix);
        final List<Op> script = new ArrayList<>(prefix + middle.operations().size() + suffix);
        for (int index = 0; index < prefix; index++) {
            script.add(new Op(OpKind.EQUAL, expectedLines.get(index)));
        }
        script.addAll(middle.operations());
        for (int index = expectedLines.size() - suffix; index < expectedLines.size(); index++) {
            script.add(new Op(OpKind.EQUAL, expectedLines.get(index)));
        }
        final List<Op> canonical = canonicalize(script);
        final List<Hunk> hunks = hunks(canonical, context);
        return render(canonical, hunks, middle.limited());
    }

    /**
     * Splits text at line feeds while retaining final-line termination as line state.
     *
     * @param text text to split
     * @return logical lines without a trailing empty line
     */
    @NotNull
    private static List<Line> lines(@NotNull final String text) {
        final List<Line> result = new ArrayList<>();
        int start = 0;
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == '\n') {
                result.add(new Line(text.substring(start, index), true));
                start = index + 1;
            }
        }
        if (start < text.length()) {
            result.add(new Line(text.substring(start), false));
        }
        return result;
    }

    /**
     * Assigns stable integer identities in first-appearance order without iterating the backing hash map.
     *
     * @param lines lines to intern
     * @param identities identities already assigned to earlier lines
     * @return one identity per input line
     */
    @NotNull
    private static int[] intern(@NotNull final List<Line> lines, @NotNull final Map<Line, Integer> identities) {
        final int[] result = new int[lines.size()];
        for (int index = 0; index < lines.size(); index++) {
            final Line line = lines.get(index);
            final Integer existing = identities.get(line);
            if (existing == null) {
                final int assigned = identities.size();
                identities.put(line, assigned);
                result[index] = assigned;
            } else {
                result[index] = existing;
            }
        }
        return result;
    }

    /**
     * Computes an exact bounded Myers script or the deterministic whole-middle fallback.
     *
     * @param expectedLines trimmed expected middle
     * @param actualLines trimmed actual middle
     * @param expectedIds identities for all expected lines
     * @param actualIds identities for all actual lines
     * @param prefix number of identities trimmed from the front
     * @return operations for the changed middle and whether search was limited
     */
    @NotNull
    private static SearchResult search(@NotNull final List<Line> expectedLines,
            @NotNull final List<Line> actualLines,
            @NotNull final int[] expectedIds,
            @NotNull final int[] actualIds,
            final int prefix) {
        final int expectedSize = expectedLines.size();
        final int actualSize = actualLines.size();
        if (expectedSize == 0) {
            final List<Op> operations = new ArrayList<>(actualSize);
            for (final Line line : actualLines) {
                operations.add(new Op(OpKind.INSERT, line));
            }
            return new SearchResult(operations, false);
        }
        if (actualSize == 0) {
            final List<Op> operations = new ArrayList<>(expectedSize);
            for (final Line line : expectedLines) {
                operations.add(new Op(OpKind.DELETE, line));
            }
            return new SearchResult(operations, false);
        }
        if (Math.abs((long) expectedSize - actualSize) > MAX_EDIT_DISTANCE) {
            return fallback(expectedLines, actualLines);
        }

        final int[] expected = new int[expectedSize];
        final int[] actual = new int[actualSize];
        System.arraycopy(expectedIds, prefix, expected, 0, expectedSize);
        System.arraycopy(actualIds, prefix, actual, 0, actualSize);
        final int vectorOffset = MAX_EDIT_DISTANCE + 1;
        final int[] vector = new int[2 * MAX_EDIT_DISTANCE + 3];
        final List<int[]> trace = new ArrayList<>(MAX_EDIT_DISTANCE + 1);
        vector[vectorOffset + 1] = 0;
        long work = 0;
        for (int distance = 0; distance <= MAX_EDIT_DISTANCE; distance++) {
            for (int diagonal = -distance; diagonal <= distance; diagonal += 2) {
                work++;
                if (work > MAX_WORK) {
                    return fallback(expectedLines, actualLines);
                }
                final int vectorIndex = vectorOffset + diagonal;
                int x;
                if (diagonal == -distance
                        || (diagonal != distance && vector[vectorIndex - 1] < vector[vectorIndex + 1])) {
                    x = vector[vectorIndex + 1];
                } else {
                    x = vector[vectorIndex - 1] + 1;
                }
                int y = x - diagonal;
                while (x < expectedSize && y < actualSize && expected[x] == actual[y]) {
                    x++;
                    y++;
                    work++;
                    if (work > MAX_WORK) {
                        return fallback(expectedLines, actualLines);
                    }
                }
                vector[vectorIndex] = x;
                if (x >= expectedSize && y >= actualSize) {
                    trace.add(snapshot(vector, vectorOffset, distance));
                    return new SearchResult(
                            backtrack(trace, expectedLines, actualLines, distance),
                            false);
                }
            }
            trace.add(snapshot(vector, vectorOffset, distance));
        }
        return fallback(expectedLines, actualLines);
    }

    /**
     * Copies the active diagonal range after one edit-distance layer.
     *
     * @param vector shared Myers frontier
     * @param offset index representing diagonal zero
     * @param distance current edit distance
     * @return compact diagonal snapshot indexed from {@code -distance}
     */
    @NotNull
    private static int[] snapshot(@NotNull final int[] vector, final int offset, final int distance) {
        final int[] result = new int[2 * distance + 1];
        for (int diagonal = -distance; diagonal <= distance; diagonal++) {
            result[diagonal + distance] = vector[offset + diagonal];
        }
        return result;
    }

    /**
     * Reconstructs a forward edit script from saved Myers frontiers.
     *
     * @param trace frontier after each completed distance
     * @param expected expected middle lines
     * @param actual actual middle lines
     * @param distance completed edit distance
     * @return forward operations for the middle
     */
    @NotNull
    private static List<Op> backtrack(@NotNull final List<int[]> trace,
            @NotNull final List<Line> expected,
            @NotNull final List<Line> actual,
            final int distance) {
        int x = expected.size();
        int y = actual.size();
        final List<Op> reversed = new ArrayList<>(expected.size() + actual.size());
        for (int layer = distance; layer > 0; layer--) {
            final int diagonal = x - y;
            final int[] previous = trace.get(layer - 1);
            final int previousDiagonal;
            if (diagonal == -layer
                    || (diagonal != layer
                    && frontier(previous, layer - 1, diagonal - 1)
                    < frontier(previous, layer - 1, diagonal + 1))) {
                previousDiagonal = diagonal + 1;
            } else {
                previousDiagonal = diagonal - 1;
            }
            final int previousX = frontier(previous, layer - 1, previousDiagonal);
            final int previousY = previousX - previousDiagonal;
            while (x > previousX && y > previousY) {
                x--;
                y--;
                reversed.add(new Op(OpKind.EQUAL, expected.get(x)));
            }
            if (x == previousX) {
                y--;
                reversed.add(new Op(OpKind.INSERT, actual.get(y)));
            } else {
                x--;
                reversed.add(new Op(OpKind.DELETE, expected.get(x)));
            }
        }
        while (x > 0 && y > 0) {
            x--;
            y--;
            reversed.add(new Op(OpKind.EQUAL, expected.get(x)));
        }
        Collections.reverse(reversed);
        return reversed;
    }

    /**
     * Reads a diagonal from a compact frontier snapshot.
     *
     * @param frontier compact frontier
     * @param distance frontier distance
     * @param diagonal diagonal to read
     * @return furthest expected-side position
     */
    private static int frontier(@NotNull final int[] frontier, final int distance, final int diagonal) {
        return frontier[diagonal + distance];
    }

    /**
     * Creates the bounded-search fallback: all expected lines deleted, then all actual lines inserted.
     *
     * @param expected expected middle lines
     * @param actual actual middle lines
     * @return limited fallback operations
     */
    @NotNull
    private static SearchResult fallback(@NotNull final List<Line> expected, @NotNull final List<Line> actual) {
        final List<Op> operations = new ArrayList<>(expected.size() + actual.size());
        for (final Line line : expected) {
            operations.add(new Op(OpKind.DELETE, line));
        }
        for (final Line line : actual) {
            operations.add(new Op(OpKind.INSERT, line));
        }
        return new SearchResult(operations, true);
    }

    /**
     * Reorders each maximal non-equal run to deletions followed by insertions while preserving side order.
     *
     * @param operations raw forward operations
     * @return canonical operations
     */
    @NotNull
    private static List<Op> canonicalize(@NotNull final List<Op> operations) {
        final List<Op> result = new ArrayList<>(operations.size());
        int index = 0;
        while (index < operations.size()) {
            final Op operation = operations.get(index);
            if (operation.kind() == OpKind.EQUAL) {
                result.add(operation);
                index++;
                continue;
            }
            final List<Op> deletions = new ArrayList<>();
            final List<Op> insertions = new ArrayList<>();
            while (index < operations.size() && operations.get(index).kind() != OpKind.EQUAL) {
                final Op changed = operations.get(index);
                if (changed.kind() == OpKind.DELETE) {
                    deletions.add(changed);
                } else {
                    insertions.add(changed);
                }
                index++;
            }
            result.addAll(deletions);
            result.addAll(insertions);
        }
        return result;
    }

    /**
     * Groups changes into context-expanded hunks.
     *
     * @param operations canonical script
     * @param context requested context width
     * @return non-overlapping hunk ranges in operation indices
     */
    @NotNull
    private static List<Hunk> hunks(@NotNull final List<Op> operations, final int context) {
        final List<Integer> changes = new ArrayList<>();
        for (int index = 0; index < operations.size(); index++) {
            if (operations.get(index).kind() != OpKind.EQUAL) {
                changes.add(index);
            }
        }
        final List<Hunk> result = new ArrayList<>();
        int first = changes.getFirst();
        int last = first;
        for (int index = 1; index < changes.size(); index++) {
            final int next = changes.get(index);
            if (next - last - 1 <= 2 * context) {
                last = next;
            } else {
                result.add(new Hunk(Math.max(0, first - context), Math.min(operations.size(), last + context + 1)));
                first = next;
                last = next;
            }
        }
        result.add(new Hunk(Math.max(0, first - context), Math.min(operations.size(), last + context + 1)));
        return result;
    }

    /**
     * Renders headers, hunks, optional limit note and optional visible-differences block.
     *
     * @param operations canonical script
     * @param hunks hunk operation ranges
     * @param limited whether bounded search used the fallback
     * @return complete newline-terminated diff
     */
    @NotNull
    private static String render(@NotNull final List<Op> operations,
            @NotNull final List<Hunk> hunks,
            final boolean limited) {
        final StringBuilder result = new StringBuilder();
        result.append("--- expected\n+++ actual\n");
        int position = 0;
        int expectedBefore = 0;
        int actualBefore = 0;
        for (final Hunk hunk : hunks) {
            while (position < hunk.start()) {
                final OpKind kind = operations.get(position).kind();
                if (kind != OpKind.INSERT) {
                    expectedBefore++;
                }
                if (kind != OpKind.DELETE) {
                    actualBefore++;
                }
                position++;
            }
            appendHunk(result, operations, hunk, expectedBefore, actualBefore);
            while (position < hunk.end()) {
                final OpKind kind = operations.get(position).kind();
                if (kind != OpKind.INSERT) {
                    expectedBefore++;
                }
                if (kind != OpKind.DELETE) {
                    actualBefore++;
                }
                position++;
            }
        }
        if (limited) {
            result.append(LIMITED_NOTE);
        }
        boolean visibleHeader = false;
        for (final Hunk hunk : hunks) {
            boolean hunkNeedsVisible = false;
            for (int index = hunk.start(); index < hunk.end(); index++) {
                final Op operation = operations.get(index);
                if (operation.kind() != OpKind.EQUAL && VisibleText.hasInvisible(operation.line().text())) {
                    hunkNeedsVisible = true;
                    break;
                }
            }
            if (hunkNeedsVisible) {
                if (!visibleHeader) {
                    result.append("visible differences:\n");
                    visibleHeader = true;
                }
                for (int index = hunk.start(); index < hunk.end(); index++) {
                    final Op operation = operations.get(index);
                    if (operation.kind() != OpKind.EQUAL) {
                        result.append(operation.kind() == OpKind.DELETE ? '-' : '+');
                        result.append('"').append(VisibleText.escape(operation.line().text())).append("\"\n");
                    }
                }
            }
        }
        return result.toString();
    }

    /**
     * Appends one hunk with line-range counts derived from its side positions and contained operations.
     *
     * @param destination output builder
     * @param operations complete script
     * @param hunk operation range to append
     * @param expectedBefore expected-side lines preceding the hunk
     * @param actualBefore actual-side lines preceding the hunk
     */
    private static void appendHunk(@NotNull final StringBuilder destination,
            @NotNull final List<Op> operations,
            @NotNull final Hunk hunk,
            final int expectedBefore,
            final int actualBefore) {
        int expectedCount = 0;
        int actualCount = 0;
        for (int index = hunk.start(); index < hunk.end(); index++) {
            final OpKind kind = operations.get(index).kind();
            if (kind != OpKind.INSERT) {
                expectedCount++;
            }
            if (kind != OpKind.DELETE) {
                actualCount++;
            }
        }
        destination.append("@@ -");
        appendRange(destination, expectedBefore, expectedCount);
        destination.append(" +");
        appendRange(destination, actualBefore, actualCount);
        destination.append(" @@\n");
        for (int index = hunk.start(); index < hunk.end(); index++) {
            final Op operation = operations.get(index);
            destination.append(switch (operation.kind()) {
                case EQUAL -> ' ';
                case DELETE -> '-';
                case INSERT -> '+';
            });
            destination.append(operation.line().text()).append('\n');
            if (!operation.line().terminated()) {
                destination.append("\\ No newline at end of file\n");
            }
        }
    }

    /**
     * Appends one GNU-compatible hunk range, omitting {@code ,1} and anchoring an empty range after its preceding line.
     *
     * @param destination output builder
     * @param before number of side lines before the hunk
     * @param count number of side lines in the hunk
     */
    private static void appendRange(@NotNull final StringBuilder destination, final int before, final int count) {
        final int start = count == 0 ? before : before + 1;
        destination.append(start);
        if (count != 1) {
            destination.append(',').append(count);
        }
    }

    /**
     * Represents one logical line and whether its source spelling ended in a line feed.
     *
     * @param text line content excluding line feed
     * @param terminated whether a line feed terminated the line
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Line(@NotNull String text, boolean terminated) {

        /**
         * Validates line content.
         *
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Line {
            Objects.requireNonNull(text, "text");
        }
    }

    /**
     * Kind of one forward edit-script operation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum OpKind {

        /**
         * Line present identically on both sides.
         */
        EQUAL,

        /**
         * Line present only on the expected side.
         */
        DELETE,

        /**
         * Line present only on the actual side.
         */
        INSERT
    }

    /**
     * Couples one edit operation with its side-appropriate line.
     *
     * @param kind operation kind
     * @param line line consumed or produced by the operation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Op(@NotNull OpKind kind, @NotNull Line line) {

        /**
         * Validates operation components.
         *
         * @throws NullPointerException if {@code kind} or {@code line} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Op {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(line, "line");
        }
    }

    /**
     * Carries the changed-middle script and bounded-search fallback status.
     *
     * @param operations forward operations for the changed middle
     * @param limited whether bounded search used a fallback
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SearchResult(@NotNull List<Op> operations, boolean limited) {

        /**
         * Freezes the operation sequence.
         *
         * @throws NullPointerException if {@code operations} is {@code null} or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private SearchResult {
            operations = List.copyOf(operations);
        }
    }

    /**
     * Defines a half-open operation range rendered as one hunk.
     *
     * @param start inclusive operation index
     * @param end exclusive operation index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Hunk(int start, int end) {
    }
}
