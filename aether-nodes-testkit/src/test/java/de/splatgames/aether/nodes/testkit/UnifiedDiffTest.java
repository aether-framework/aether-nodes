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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies unified-diff compatibility, limits, visible differences and patch round trips.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnifiedDiffTest {

    /**
     * Hunk-header grammar emitted by the production formatter.
     */
    private static final Pattern HUNK_HEADER = Pattern.compile(
            "@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@");

    @Test
    @DisplayName("a replacement is rendered with three default context lines")
    void rendersReplacement() {
        assertThat(UnifiedDiff.unified("a\nb\nc\n", "a\nX\nc\n")).isEqualTo("""
                --- expected
                +++ actual
                @@ -1,3 +1,3 @@
                 a
                -b
                +X
                 c
                """);
    }

    @Test
    @DisplayName("insertion into empty text uses a zero-length expected range")
    void rendersInsertionIntoEmptyText() {
        assertThat(UnifiedDiff.unified("", "x\n")).isEqualTo("""
                --- expected
                +++ actual
                @@ -0,0 +1 @@
                +x
                """);
    }

    @Test
    @DisplayName("a final-line-feed change carries the missing-newline marker")
    void rendersMissingFinalNewline() {
        assertThat(UnifiedDiff.unified("a\nb", "a\nb\n")).isEqualTo("""
                --- expected
                +++ actual
                @@ -1,2 +1,2 @@
                 a
                -b
                \\ No newline at end of file
                +b
                """);
    }

    @Test
    @DisplayName("zero context anchors insertions and deletions after their preceding line")
    void zeroContextRanges() {
        assertAll(
                () -> assertThat(UnifiedDiff.unified("a\nb\nc\n", "a\nb\nN\nc\n", 0)).isEqualTo("""
                        --- expected
                        +++ actual
                        @@ -2,0 +3 @@
                        +N
                        """),
                () -> assertThat(UnifiedDiff.unified("a\nb\nc\n", "a\nc\n", 0)).isEqualTo("""
                        --- expected
                        +++ actual
                        @@ -2 +1,0 @@
                        -b
                        """));
    }

    @Test
    @DisplayName("default context merges changes six equal lines apart and splits changes seven apart")
    void mergesAndSplitsHunks() {
        final String expected = numberedLines(20);
        final String split = """
                1
                2
                T
                4
                5
                6
                7
                8
                9
                U
                11
                12
                13
                14
                15
                16
                17
                V
                19
                20
                """;
        final String merged = """
                1
                2
                T
                4
                5
                6
                7
                8
                U
                10
                11
                12
                13
                14
                15
                16
                17
                18
                19
                20
                """;

        assertAll(
                () -> assertThat(headers(UnifiedDiff.unified(expected, split)))
                        .containsExactly("@@ -1,13 +1,13 @@", "@@ -15,6 +15,6 @@"),
                () -> assertThat(headers(UnifiedDiff.unified(expected, merged)))
                        .containsExactly("@@ -1,12 +1,12 @@"));
    }

    @Test
    @DisplayName("carriage returns and tabs gain a visible-differences rendering")
    void rendersInvisibleDifferences() {
        assertAll(
                () -> assertThat(UnifiedDiff.unified("a\r\n", "a\n")).isEqualTo(
                        "--- expected\n+++ actual\n@@ -1 +1 @@\n-a\r\n+a\n"
                                + "visible differences:\n-\"a\\r\"\n+\"a\"\n"),
                () -> assertThat(UnifiedDiff.unified("a\tb\n", "a    b\n"))
                        .endsWith("visible differences:\n-\"a\\tb\"\n+\"a    b\"\n"),
                () -> assertThat(UnifiedDiff.unified("a \n", "a\n"))
                        .endsWith("visible differences:\n-\"a \"\n+\"a\"\n"));
    }

    @Test
    @DisplayName("equal input is empty and context outside zero through one hundred is rejected")
    void validatesInput() {
        assertAll(
                () -> assertThat(UnifiedDiff.unified("same", "same")).isEmpty(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> UnifiedDiff.unified("a", "b", -1))
                        .withMessage("context must be between 0 and 100: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> UnifiedDiff.unified("a", "b", 101))
                        .withMessage("context must be between 0 and 100: 101"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> UnifiedDiff.unified(null, ""))
                        .withMessage("expected"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> UnifiedDiff.unified("", null))
                        .withMessage("actual"));
    }

    @Test
    @DisplayName("edit distance one thousand is exact and one thousand two uses the bounded fallback")
    void editDistanceLimit() {
        final String expectedAtLimit = prefixedLines("e", 500);
        final String actualAtLimit = prefixedLines("a", 500);
        final String expectedOver = prefixedLines("e", 501);
        final String actualOver = prefixedLines("a", 501);

        final String atLimit = UnifiedDiff.unified(expectedAtLimit, actualAtLimit);
        final String over = UnifiedDiff.unified(expectedOver, actualOver);

        assertAll(
                () -> assertThat(atLimit)
                        .contains("@@ -1,500 +1,500 @@\n")
                        .doesNotContain("note:"),
                () -> assertThat(over)
                        .contains("@@ -1,501 +1,501 @@\n")
                        .contains("note: more than 1000 lines changed or the diff exceeded its work limit; "
                                + "the changed region is shown as one replacement\n"),
                () -> assertThat(over.indexOf("-e501\n")).isLessThan(over.indexOf("+a1\n")));
    }

    @Test
    @DisplayName("an insertion-only diff does not use the edit-distance fallback")
    void insertionOnlyDoesNotUseFallback() {
        assertThat(UnifiedDiff.unified("", prefixedLines("a", 1_500)))
                .contains("@@ -0,0 +1,1500 @@\n")
                .doesNotContain("note:");
    }

    @FuzzTest
    @DisplayName("every generated unified diff patches expected text into actual text")
    void patchRoundTrip(@NotNull final FuzzedDataProvider data) {
        final int context = data.consumeInt(0, 5);
        final String expected = data.consumeString(4_096);
        final String actual = data.consumeRemainingAsString();

        final String diff = UnifiedDiff.unified(expected, actual, context);

        assertAll(
                () -> assertThat(diff.isEmpty()).isEqualTo(expected.equals(actual)),
                () -> assertThat(apply(expected, diff)).isEqualTo(actual));
    }

    /**
     * Builds literal decimal lines {@code 1} through {@code count} for hunk-boundary scenarios.
     *
     * @param count number of lines
     * @return final-line-feed-terminated text
     */
    @NotNull
    private static String numberedLines(final int count) {
        final StringBuilder result = new StringBuilder();
        for (int value = 1; value <= count; value++) {
            result.append(value).append('\n');
        }
        return result.toString();
    }

    /**
     * Builds uniquely prefixed lines for deterministic edit-distance boundaries.
     *
     * @param prefix line prefix
     * @param count number of lines
     * @return final-line-feed-terminated text
     */
    @NotNull
    private static String prefixedLines(@NotNull final String prefix, final int count) {
        final StringBuilder result = new StringBuilder();
        for (int value = 1; value <= count; value++) {
            result.append(prefix).append(value).append('\n');
        }
        return result.toString();
    }

    /**
     * Extracts hunk headers without interpreting platform line endings.
     *
     * @param diff complete unified diff
     * @return hunk headers in output order
     */
    @NotNull
    private static List<String> headers(@NotNull final String diff) {
        final List<String> result = new ArrayList<>();
        for (final String line : splitLf(diff)) {
            if (line.startsWith("@@ ")) {
                result.add(line);
            }
        }
        return result;
    }

    /**
     * Applies emitted hunks to expected text while checking every context and deletion line.
     *
     * @param expected source side of the diff
     * @param diff emitted diff, possibly empty
     * @return reconstructed actual text
     */
    @NotNull
    private static String apply(@NotNull final String expected, @NotNull final String diff) {
        if (diff.isEmpty()) {
            return expected;
        }
        final List<FuzzLine> source = sourceLines(expected);
        final List<String> output = splitLf(diff);
        final List<FuzzLine> result = new ArrayList<>();
        int sourceIndex = 0;
        int outputIndex = 2;
        while (outputIndex < output.size()) {
            final String headerText = output.get(outputIndex);
            if (headerText.startsWith("note:") || headerText.equals("visible differences:")) {
                break;
            }
            final Matcher matcher = HUNK_HEADER.matcher(headerText);
            if (!matcher.matches()) {
                throw new AssertionError("unexpected diff line outside hunk: " + headerText);
            }
            final HunkCounts counts = counts(matcher);
            final int hunkSourceStart = counts.expectedCount() == 0
                    ? counts.expectedStart()
                    : counts.expectedStart() - 1;
            while (sourceIndex < hunkSourceStart) {
                result.add(source.get(sourceIndex));
                sourceIndex++;
            }
            outputIndex++;
            int expectedConsumed = 0;
            int actualProduced = 0;
            while (expectedConsumed < counts.expectedCount() || actualProduced < counts.actualCount()) {
                final String operation = output.get(outputIndex);
                final char kind = operation.charAt(0);
                final String text = operation.substring(1);
                boolean terminated = true;
                if (outputIndex + 1 < output.size()
                        && output.get(outputIndex + 1).equals("\\ No newline at end of file")) {
                    terminated = false;
                    outputIndex++;
                }
                final FuzzLine line = new FuzzLine(text, terminated);
                if (kind == ' ' || kind == '-') {
                    if (!source.get(sourceIndex).equals(line)) {
                        throw new AssertionError("diff line does not match expected text");
                    }
                    sourceIndex++;
                    expectedConsumed++;
                }
                if (kind == ' ' || kind == '+') {
                    result.add(line);
                    actualProduced++;
                }
                outputIndex++;
            }
        }
        while (sourceIndex < source.size()) {
            result.add(source.get(sourceIndex));
            sourceIndex++;
        }
        final StringBuilder rebuilt = new StringBuilder();
        for (final FuzzLine line : result) {
            rebuilt.append(line.text());
            if (line.terminated()) {
                rebuilt.append('\n');
            }
        }
        return rebuilt.toString();
    }

    /**
     * Parses numeric hunk ranges, where omitted counts mean one line.
     *
     * @param matcher matched hunk header
     * @return expected and actual starts and counts
     */
    @NotNull
    private static HunkCounts counts(@NotNull final Matcher matcher) {
        return new HunkCounts(
                Integer.parseInt(matcher.group(1)),
                matcher.group(2) == null ? 1 : Integer.parseInt(matcher.group(2)),
                Integer.parseInt(matcher.group(3)),
                matcher.group(4) == null ? 1 : Integer.parseInt(matcher.group(4)));
    }

    /**
     * Splits only at LF and drops the final empty piece.
     *
     * @param text newline-terminated formatter output
     * @return lines without LF units
     */
    @NotNull
    private static List<String> splitLf(@NotNull final String text) {
        final List<String> result = new ArrayList<>();
        int start = 0;
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == '\n') {
                result.add(text.substring(start, index));
                start = index + 1;
            }
        }
        if (start < text.length()) {
            result.add(text.substring(start));
        }
        return result;
    }

    /**
     * Splits source text with final-line-feed state retained on each line.
     *
     * @param text source text
     * @return logical source lines
     */
    @NotNull
    private static List<FuzzLine> sourceLines(@NotNull final String text) {
        final List<FuzzLine> result = new ArrayList<>();
        int start = 0;
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == '\n') {
                result.add(new FuzzLine(text.substring(start, index), true));
                start = index + 1;
            }
        }
        if (start < text.length()) {
            result.add(new FuzzLine(text.substring(start), false));
        }
        return result;
    }

    /**
     * Represents one fuzz-oracle line with final-line-feed state.
     *
     * @param text content without LF
     * @param terminated whether LF terminated the line
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FuzzLine(@NotNull String text, boolean terminated) {

        /**
         * Validates line content.
         *
         * @param text content without LF
         * @param terminated whether LF terminated the line
         * @throws NullPointerException if {@code text} is {@code null}
         */
        private FuzzLine {
            Objects.requireNonNull(text, "text");
        }
    }

    /**
     * Holds parsed hunk positions and side counts.
     *
     * @param expectedStart expected-side start field
     * @param expectedCount expected-side line count
     * @param actualStart actual-side start field
     * @param actualCount actual-side line count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record HunkCounts(int expectedStart, int expectedCount, int actualStart, int actualCount) {
    }
}
