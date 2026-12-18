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

package de.splatgames.aether.nodes.testkit.internal;

import de.splatgames.aether.nodes.testkit.corpus.Corpus;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses compatibility-stable corpus-file syntax and splices individual expected sections.
 *
 * <p>Parsing is iterative and preserves the original file text beside normalized case values. Expected-section offsets
 * refer to that original text, allowing one update to leave every header, attribute and input byte untouched.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CorpusFile {

    /**
     * Opening-header grammar with an optional custom separator suffix.
     */
    private static final Pattern OPENING = Pattern.compile("={3,}(?:\\|(.*))?");

    /**
     * Parsed cases in file order.
     */
    private final List<Case> cases;

    /**
     * Original complete corpus text.
     */
    private final String text;

    /**
     * Freezes parsed cases and their original source text.
     *
     * @param cases parsed cases in file order
     * @param text original complete text
     */
    private CorpusFile(@NotNull final List<Case> cases, @NotNull final String text) {
        this.cases = List.copyOf(cases);
        this.text = text;
    }

    /**
     * Parses one LF-only corpus file.
     *
     * @param text complete file text
     * @param name display name used in failures
     * @return parsed immutable corpus file
     * @throws NullPointerException if {@code text} or {@code name} is {@code null}
     * @throws IllegalArgumentException if the corpus syntax is malformed or contains more than
     *                                  {@link Corpus#MAX_CASES_PER_FILE} cases
     */
    @NotNull
    public static CorpusFile parse(@NotNull final String text, @NotNull final String name) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(name, "name");
        final int carriage = text.indexOf('\r');
        if (carriage >= 0) {
            throw failure(name, lineAt(text, carriage), "corpus files must use LF line endings");
        }
        final List<Line> lines = lines(text);
        final List<Case> cases = new ArrayList<>();
        final Map<String, Integer> names = new HashMap<>();
        int index = 0;
        while (index < lines.size()) {
            final Line openingLine = lines.get(index);
            final Matcher openingMatcher = OPENING.matcher(openingLine.content());
            if (!openingMatcher.matches()) {
                if (!openingLine.content().isBlank()) {
                    throw failure(name, index + 1, "content before the first case header must be blank");
                }
                index++;
                continue;
            }
            final int headerLine = index + 1;
            final String opening = openingLine.content();
            final String suffix = openingMatcher.group(1) == null ? "" : openingMatcher.group(1);
            index++;
            if (index >= lines.size()) {
                throw failure(name, headerLine, "case header has no name line");
            }
            final String caseName = lines.get(index).content();
            final int nameLine = index + 1;
            if (caseName.isBlank()) {
                throw failure(name, nameLine, "case name must not be blank");
            }
            final Integer firstLine = names.putIfAbsent(caseName, nameLine);
            if (firstLine != null) {
                throw failure(name, nameLine, "duplicate case name " + caseName
                        + "; first declared on line " + firstLine);
            }
            index++;
            boolean skip = false;
            Boolean expectErrors = null;
            final Set<String> attributes = new HashSet<>();
            while (index < lines.size() && lines.get(index).content().startsWith(":")) {
                final String attribute = lines.get(index).content();
                if (!attribute.equals(":skip") && !attribute.equals(":error") && !attribute.equals(":ok")) {
                    throw failure(name, index + 1, "unknown case attribute " + attribute);
                }
                if (!attributes.add(attribute)) {
                    throw failure(name, index + 1, "repeated case attribute " + attribute);
                }
                if (attribute.equals(":skip")) {
                    skip = true;
                } else if (attribute.equals(":error")) {
                    if (Boolean.FALSE.equals(expectErrors)) {
                        throw failure(name, index + 1, "case must not declare both :error and :ok");
                    }
                    expectErrors = Boolean.TRUE;
                } else {
                    if (Boolean.TRUE.equals(expectErrors)) {
                        throw failure(name, index + 1, "case must not declare both :error and :ok");
                    }
                    expectErrors = Boolean.FALSE;
                }
                index++;
            }
            if (index >= lines.size() || !lines.get(index).content().equals(opening)) {
                throw failure(name, Math.min(index + 1, lines.size()),
                        "closing case header must equal " + opening);
            }
            index++;
            final int inputStart = index < lines.size() ? lines.get(index).start() : text.length();
            int separatorIndex = -1;
            int nextHeaderIndex = -1;
            while (index < lines.size()) {
                final String content = lines.get(index).content();
                if (isSeparator(content, suffix)) {
                    separatorIndex = index;
                    break;
                }
                if (OPENING.matcher(content).matches()) {
                    nextHeaderIndex = index;
                    break;
                }
                index++;
            }
            final int inputEnd;
            if (separatorIndex >= 0) {
                inputEnd = lines.get(separatorIndex).start();
            } else if (nextHeaderIndex >= 0) {
                inputEnd = lines.get(nextHeaderIndex).start();
            } else {
                inputEnd = text.length();
            }
            final String input = dropOneTrailingLineFeed(text.substring(inputStart, inputEnd));
            final String expected;
            final int expectedStart;
            final int expectedEnd;
            if (separatorIndex >= 0) {
                expectedStart = lines.get(separatorIndex).after();
                index = separatorIndex + 1;
                while (index < lines.size() && !isOpeningForSuffix(lines, index, suffix)) {
                    index++;
                }
                nextHeaderIndex = index < lines.size() ? index : -1;
                expectedEnd = nextHeaderIndex >= 0 ? lines.get(nextHeaderIndex).start() : text.length();
                expected = normalizeExpected(text.substring(expectedStart, expectedEnd));
            } else {
                expectedStart = inputEnd;
                expectedEnd = inputEnd;
                expected = null;
                index = nextHeaderIndex >= 0 ? nextHeaderIndex : lines.size();
            }
            cases.add(new Case(
                    caseName,
                    headerLine,
                    suffix,
                    skip,
                    expectErrors,
                    input,
                    expected,
                    expectedStart,
                    expectedEnd));
            if (cases.size() > Corpus.MAX_CASES_PER_FILE) {
                throw failure(name, headerLine, "corpus file contains more than "
                        + Corpus.MAX_CASES_PER_FILE + " cases");
            }
        }
        return new CorpusFile(cases, text);
    }

    /**
     * Returns parsed cases in file order, including skipped cases.
     *
     * @return immutable ordered cases
     */
    @NotNull
    public @Unmodifiable List<Case> cases() {
        return this.cases;
    }

    /**
     * Returns the original complete file text.
     *
     * @return byte-preserving decoded text
     */
    @NotNull
    public String text() {
        return this.text;
    }

    /**
     * Replaces or inserts one case's expected section without changing any other source byte.
     *
     * <p>The replacement must round-trip through corpus parsing exactly and must preserve every declared case. This
     * prevents an update from writing carriage returns, collapsed trailing blank lines or header text that would change
     * the file's structure.
     *
     * @param caseName exact declared case name
     * @param expected replacement expected text
     * @return complete updated corpus text
     * @throws NullPointerException if {@code caseName} or {@code expected} is {@code null}
     * @throws IllegalArgumentException if the file has no case named {@code caseName} or the expected text cannot be
     *                                  represented without changing the corpus structure
     */
    @NotNull
    public String replaceExpectation(@NotNull final String caseName, @NotNull final String expected) {
        Objects.requireNonNull(caseName, "caseName");
        Objects.requireNonNull(expected, "expected");
        for (final Case item : this.cases) {
            if (item.name().equals(caseName)) {
                final String replacement;
                if (item.expected() != null) {
                    final String separatorTerminator = item.expectedStart() > 0
                            && this.text.charAt(item.expectedStart() - 1) != '\n' ? "\n" : "";
                    replacement = this.text.substring(0, item.expectedStart())
                            + separatorTerminator
                            + expected
                            + this.text.substring(item.expectedEnd());
                } else {
                    final StringBuilder insertion = new StringBuilder();
                    if (item.expectedStart() > 0 && this.text.charAt(item.expectedStart() - 1) != '\n') {
                        insertion.append('\n');
                    }
                    insertion.append("---");
                    if (!item.suffix().isEmpty()) {
                        insertion.append('|').append(item.suffix());
                    }
                    insertion.append('\n').append(expected);
                    replacement = this.text.substring(0, item.expectedStart())
                            + insertion
                            + this.text.substring(item.expectedStart());
                }
                this.validateReplacement(caseName, expected, replacement);
                return replacement;
            }
        }
        throw new IllegalArgumentException("unknown corpus case " + caseName);
    }

    /**
     * Validates that a candidate update is parsed as the same cases and preserves its requested expected text.
     *
     * @param caseName updated case name
     * @param expected requested expected text
     * @param replacement complete candidate corpus text
     * @throws IllegalArgumentException if the candidate cannot preserve the corpus structure and expected text
     */
    private void validateReplacement(@NotNull final String caseName,
            @NotNull final String expected,
            @NotNull final String replacement) {
        final CorpusFile parsed;
        try {
            parsed = parse(replacement, "updated corpus");
        } catch (final IllegalArgumentException exception) {
            throw cannotRepresent(caseName, exception);
        }
        if (!this.hasSameCaseNames(parsed)) {
            throw cannotRepresent(caseName, null);
        }
        for (final Case item : parsed.cases) {
            if (item.name().equals(caseName) && expected.equals(item.expected())) {
                return;
            }
        }
        throw cannotRepresent(caseName, null);
    }

    /**
     * Reports whether another parsed file retains exactly this file's declared case names in order.
     *
     * @param parsed candidate parsed file
     * @return {@code true} when both files have equal ordered case names
     */
    private boolean hasSameCaseNames(@NotNull final CorpusFile parsed) {
        if (this.cases.size() != parsed.cases.size()) {
            return false;
        }
        for (int index = 0; index < this.cases.size(); index++) {
            if (!this.cases.get(index).name().equals(parsed.cases.get(index).name())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Creates an actionable failure for expected text that would not survive a corpus update.
     *
     * @param caseName updated case name
     * @param cause parsing failure, or {@code null} when parsing changed the case structure
     * @return expected-text representability failure
     */
    @NotNull
    private static IllegalArgumentException cannotRepresent(@NotNull final String caseName,
            @Nullable final IllegalArgumentException cause) {
        final String message = "corpus case " + caseName
                + ": expected text cannot be represented without changing corpus structure; use matching custom "
                + "===|suffix and ---|suffix separators for header-looking expected text; carriage returns and more "
                + "than one trailing line feed are unsupported";
        return cause == null ? new IllegalArgumentException(message) : new IllegalArgumentException(message, cause);
    }

    /**
     * Splits complete text into physical lines while retaining character offsets and line terminators.
     *
     * @param text complete LF-only text
     * @return physical lines, including a final empty line after a trailing line feed
     */
    @NotNull
    private static List<Line> lines(@NotNull final String text) {
        final List<Line> result = new ArrayList<>();
        int start = 0;
        while (true) {
            final int newline = text.indexOf('\n', start);
            if (newline < 0) {
                result.add(new Line(text.substring(start), start, text.length()));
                return result;
            }
            result.add(new Line(text.substring(start, newline), start, newline + 1));
            start = newline + 1;
        }
    }

    /**
     * Reports whether one expectation line begins the next case.
     *
     * <p>A custom suffix protects every bare header-looking expected line, including a sequence that otherwise forms a
     * complete default-separator case. Only an opening header with an explicit suffix starts another case.
     *
     * @param lines complete physical lines
     * @param index candidate header index
     * @param suffix current case suffix
     * @return {@code true} when the candidate starts the next case
     */
    private static boolean isOpeningForSuffix(@NotNull final List<Line> lines,
            final int index,
            @NotNull final String suffix) {
        final Matcher matcher = OPENING.matcher(lines.get(index).content());
        return matcher.matches() && (suffix.isEmpty() || matcher.group(1) != null);
    }

    /**
     * Reports whether a line is the case's configured expectation separator.
     *
     * @param line physical line content
     * @param suffix opening-header suffix
     * @return {@code true} when the line has at least three hyphens and the exact optional suffix
     */
    private static boolean isSeparator(@NotNull final String line, @NotNull final String suffix) {
        final int bar = line.indexOf('|');
        final String hyphens = bar < 0 ? line : line.substring(0, bar);
        if (hyphens.length() < 3 || !hyphens.chars().allMatch(unit -> unit == '-')) {
            return false;
        }
        return suffix.isEmpty() ? bar < 0 : bar == hyphens.length() && line.substring(bar + 1).equals(suffix);
    }

    /**
     * Removes exactly one final line feed from an input section.
     *
     * @param input raw input section
     * @return input with at most one trailing line feed removed
     */
    @NotNull
    private static String dropOneTrailingLineFeed(@NotNull final String input) {
        return input.endsWith("\n") ? input.substring(0, input.length() - 1) : input;
    }

    /**
     * Collapses every trailing line feed and restores one for non-empty expected text.
     *
     * @param raw raw expected section
     * @return normalized stored expectation
     */
    @NotNull
    private static String normalizeExpected(@NotNull final String raw) {
        int end = raw.length();
        while (end > 0 && raw.charAt(end - 1) == '\n') {
            end--;
        }
        return end == 0 ? "" : raw.substring(0, end) + '\n';
    }

    /**
     * Computes a one-based physical line at a character offset.
     *
     * @param text complete text
     * @param offset zero-based character offset
     * @return one-based line
     */
    private static int lineAt(@NotNull final String text, final int offset) {
        int line = 1;
        for (int index = 0; index < offset; index++) {
            if (text.charAt(index) == '\n') {
                line++;
            }
        }
        return line;
    }

    /**
     * Creates a source-named corpus syntax failure.
     *
     * @param name corpus display name
     * @param line one-based physical line
     * @param message failure detail
     * @return corpus parse exception
     */
    @NotNull
    private static IllegalArgumentException failure(@NotNull final String name,
            final int line,
            @NotNull final String message) {
        return new IllegalArgumentException(name + ':' + line + ": " + message);
    }

    /**
     * Describes one parsed corpus case and its expected-section splice range.
     *
     * <p>The input preserves all characters except exactly one final line feed. A present expected section is
     * normalized to zero or one trailing line feed; {@code null} means that no separator was present. Offsets index
     * the original
     * complete corpus text.
     *
     * @param name unique non-blank name within the file
     * @param headerLine one-based opening-header line
     * @param suffix optional custom separator suffix
     * @param skip whether no test node is produced
     * @param expectErrors {@code true} for {@code :error}, {@code false} for {@code :ok}, or {@code null}
     * @param input parsed input text
     * @param expected normalized expectation, or {@code null} when missing
     * @param expectedStart start offset for replacement or insertion
     * @param expectedEnd exclusive replacement end offset
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public record Case(@NotNull String name,
            @Range(from = 1, to = Integer.MAX_VALUE) int headerLine,
            @NotNull String suffix,
            boolean skip,
            @Nullable Boolean expectErrors,
            @NotNull String input,
            @Nullable String expected,
            @Range(from = 0, to = Integer.MAX_VALUE) int expectedStart,
            @Range(from = 0, to = Integer.MAX_VALUE) int expectedEnd) {

        /**
         * Validates required text and source offsets.
         *
         * @throws NullPointerException if {@code name}, {@code suffix} or {@code input} is {@code null}
         * @throws IllegalArgumentException if the name is blank, the header line is below one or the expected offsets
         *                                  do not satisfy {@code 0 <= expectedStart <= expectedEnd}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Case {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(suffix, "suffix");
            Objects.requireNonNull(input, "input");
            if (name.isBlank()) {
                throw new IllegalArgumentException("name must not be blank");
            }
            if (headerLine < 1) {
                throw new IllegalArgumentException("headerLine must be at least 1: " + headerLine);
            }
            if (expectedStart < 0 || expectedEnd < expectedStart) {
                throw new IllegalArgumentException("invalid expected range [" + expectedStart + ", "
                        + expectedEnd + ")");
            }
        }
    }

    /**
     * Maps one physical line to its source offsets.
     *
     * @param content line content without the line feed
     * @param start zero-based content start
     * @param after offset after the line feed, or end of input when absent
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Line(@NotNull String content, int start, int after) {
    }
}
