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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Scans annotated text while preserving every non-annotation code unit and line terminator.
 *
 * <p>The scanner recognizes only carriage return, line feed and their pair as physical line terminators. Its single
 * pass keeps physical fixture lines separate from emitted source lines so removed annotations cannot shift locations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExpectationParser {

    /**
     * Regex prefix shared by every parse invocation before quoting the caller's literal prefix.
     */
    private static final String LEADING = "^[ \\t]*";

    /**
     * Marker and severity grammar after the caller's quoted prefix.
     */
    private static final String TRAILING = "(\\^+|\\||~\\??|@\\d+:\\d+-\\d+:\\d+)[ \\t]+"
            + "(error|warning|info|hint|bug|note|help)\\b(.*)$";

    /**
     * Prevents helper instantiation.
     */
    private ExpectationParser() {
    }

    /**
     * Parses one bounded annotated input.
     *
     * @param annotatedText source and annotation lines
     * @param prefix literal text required before each marker
     * @return stripped text and immutable top-level expectations
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the text is too large, the prefix contains a line terminator or an
     *         annotation is malformed
     * @throws IllegalStateException if more than {@link DiagnosticExpectations#MAX_EXPECTATIONS} expectations occur
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static Result parse(@NotNull final String annotatedText, @NotNull final String prefix) {
        Objects.requireNonNull(annotatedText, "annotatedText");
        Objects.requireNonNull(prefix, "prefix");
        if (annotatedText.length() > DiagnosticExpectations.MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException("annotated text length " + annotatedText.length()
                    + " exceeds limit " + DiagnosticExpectations.MAX_TEXT_LENGTH);
        }
        if (prefix.indexOf('\n') >= 0 || prefix.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("annotation prefix must not contain a line terminator");
        }

        final Pattern annotation = Pattern.compile(LEADING + Pattern.quote(prefix) + TRAILING);
        final StringBuilder stripped = new StringBuilder(annotatedText.length());
        final List<DiagnosticExpectation> expectations = new ArrayList<>();
        final List<List<DiagnosticExpectation>> children = new ArrayList<>();
        int offset = 0;
        int physicalLine = 1;
        int emittedLine = 0;
        int expectationCount = 0;
        int parentIndex = -1;
        while (offset < annotatedText.length()) {
            final int contentEnd = contentEnd(annotatedText, offset);
            final int terminatorEnd = terminatorEnd(annotatedText, contentEnd);
            final String content = annotatedText.substring(offset, contentEnd);
            final Matcher matcher = annotation.matcher(content);
            if (!matcher.matches()) {
                stripped.append(annotatedText, offset, terminatorEnd);
                emittedLine++;
            } else {
                final String severityWord = matcher.group(2);
                final ParsedTail tail = parseTail(matcher.group(3), physicalLine);
                final DiagnosticExpectation parsed = expectation(
                        content, matcher, severityWord, tail, physicalLine, emittedLine);
                expectationCount++;
                if (expectationCount > DiagnosticExpectations.MAX_EXPECTATIONS) {
                    throw new IllegalStateException("line " + physicalLine + ": more than "
                            + DiagnosticExpectations.MAX_EXPECTATIONS + " diagnostic expectations");
                }
                if (severityWord.equals("note") || severityWord.equals("help")) {
                    if (parentIndex < 0) {
                        throw new IllegalArgumentException("line " + physicalLine
                                + ": note annotation without a preceding diagnostic annotation");
                    }
                    children.get(parentIndex).add(parsed);
                } else {
                    expectations.add(parsed);
                    children.add(new ArrayList<>());
                    parentIndex = expectations.size() - 1;
                }
            }
            offset = terminatorEnd;
            physicalLine++;
        }
        final List<DiagnosticExpectation> completed = new ArrayList<>(expectations.size());
        for (int index = 0; index < expectations.size(); index++) {
            final DiagnosticExpectation parent = expectations.get(index);
            completed.add(new DiagnosticExpectation(
                    parent.severity(), parent.code(), parent.messageSubstring(), parent.marker(),
                    parent.line(), parent.startColumn(), parent.endLine(), parent.endColumn(), children.get(index)));
        }
        return new Result(stripped.toString(), completed);
    }

    /**
     * Builds one expectation from matched line groups.
     *
     * @param content physical line without its terminator
     * @param matcher successful annotation matcher
     * @param severityWord parsed severity spelling
     * @param tail parsed optional code and message
     * @param physicalLine one-based physical input line
     * @param emittedLine current one-based target line count
     * @return validated expectation
     * @throws IllegalArgumentException if a location-bearing marker precedes every source line or is malformed
     */
    @NotNull
    private static DiagnosticExpectation expectation(@NotNull final String content,
            @NotNull final Matcher matcher,
            @NotNull final String severityWord,
            @NotNull final ParsedTail tail,
            final int physicalLine,
            final int emittedLine) {
        final String markerText = matcher.group(1);
        final Severity severity = severity(severityWord);
        final int markerColumn = 1 + content.codePointCount(0, matcher.start(1));
        if (markerText.charAt(0) == '^') {
            requireTargetLine(emittedLine, physicalLine);
            final int endColumn = markerColumn + markerText.length();
            return new DiagnosticExpectation(severity, tail.code(), tail.message(),
                    DiagnosticExpectation.Marker.CARETS, emittedLine, markerColumn,
                    emittedLine, endColumn, List.of());
        }
        if (markerText.equals("|")) {
            requireTargetLine(emittedLine, physicalLine);
            return new DiagnosticExpectation(severity, tail.code(), tail.message(),
                    DiagnosticExpectation.Marker.EMPTY, emittedLine, markerColumn,
                    emittedLine, markerColumn, List.of());
        }
        if (markerText.equals("~")) {
            requireTargetLine(emittedLine, physicalLine);
            return new DiagnosticExpectation(severity, tail.code(), tail.message(),
                    DiagnosticExpectation.Marker.LINE, emittedLine, 0, 0, 0, List.of());
        }
        if (markerText.equals("~?")) {
            return new DiagnosticExpectation(severity, tail.code(), tail.message(),
                    DiagnosticExpectation.Marker.ANYWHERE, 0, 0, 0, 0, List.of());
        }
        final int colon = markerText.indexOf(':');
        final int dash = markerText.indexOf('-', colon + 1);
        final int secondColon = markerText.indexOf(':', dash + 1);
        final int line = parsePositive(markerText.substring(1, colon), physicalLine);
        final int startColumn = parsePositive(markerText.substring(colon + 1, dash), physicalLine);
        final int endLine = parsePositive(markerText.substring(dash + 1, secondColon), physicalLine);
        final int endColumn = parsePositive(markerText.substring(secondColon + 1), physicalLine);
        try {
            return new DiagnosticExpectation(severity, tail.code(), tail.message(),
                    DiagnosticExpectation.Marker.EXPLICIT, line, startColumn, endLine, endColumn, List.of());
        } catch (final IllegalArgumentException exception) {
            throw new IllegalArgumentException("line " + physicalLine + ": " + exception.getMessage(), exception);
        }
    }

    /**
     * Parses the optional bracketed code and colon-introduced message.
     *
     * <p>Annotation recognition ends at the severity word. Consequently, a tail without a colon has no message and
     * is ignored rather than making the already recognized annotation malformed.
     *
     * @param remainder text after the severity word
     * @param physicalLine one-based line used in failures
     * @return parsed tail fields
     * @throws IllegalArgumentException if a bracketed code is empty or unterminated
     */
    @NotNull
    private static ParsedTail parseTail(@NotNull final String remainder, final int physicalLine) {
        String code = null;
        int cursor = 0;
        if (remainder.startsWith("[")) {
            final int close = remainder.indexOf(']');
            if (close < 0) {
                throw new IllegalArgumentException("line " + physicalLine + ": unterminated diagnostic code");
            }
            if (close == 1) {
                throw new IllegalArgumentException("line " + physicalLine + ": diagnostic code must not be empty");
            }
            code = remainder.substring(1, close);
            cursor = close + 1;
        }
        if (cursor == remainder.length()) {
            return new ParsedTail(code, "");
        }
        if (remainder.charAt(cursor) != ':') {
            return new ParsedTail(code, "");
        }
        int messageStart = cursor + 1;
        while (messageStart < remainder.length()) {
            final char unit = remainder.charAt(messageStart);
            if (unit != ' ' && unit != '\t') {
                break;
            }
            messageStart++;
        }
        return new ParsedTail(code, remainder.substring(messageStart).stripTrailing());
    }

    /**
     * Maps one grammar spelling to its model severity.
     *
     * @param word exact lower-case severity spelling
     * @return model severity, including note and help encodings
     */
    @NotNull
    private static Severity severity(@NotNull final String word) {
        return switch (word) {
            case "error" -> Severity.ERROR;
            case "warning" -> Severity.WARNING;
            case "bug" -> Severity.BUG;
            case "info", "note" -> Severity.INFO;
            case "hint", "help" -> Severity.HINT;
            default -> throw new AssertionError("unmatched severity grammar: " + word);
        };
    }

    /**
     * Rejects relative markers before any source line.
     *
     * @param emittedLine current emitted line count
     * @param physicalLine physical annotation line
     * @throws IllegalArgumentException if {@code emittedLine} is zero
     */
    private static void requireTargetLine(final int emittedLine, final int physicalLine) {
        if (emittedLine == 0) {
            throw new IllegalArgumentException("line " + physicalLine + ": annotation before any source line");
        }
    }

    /**
     * Parses a positive explicit coordinate without integer overflow.
     *
     * @param value decimal coordinate text
     * @param physicalLine physical annotation line
     * @return positive coordinate
     * @throws IllegalArgumentException if the value is zero or outside the positive {@code int} range
     */
    private static int parsePositive(@NotNull final String value, final int physicalLine) {
        try {
            final int parsed = Integer.parseInt(value);
            if (parsed < 1) {
                throw new IllegalArgumentException("coordinate must be at least 1: " + value);
            }
            return parsed;
        } catch (final NumberFormatException exception) {
            throw new IllegalArgumentException("line " + physicalLine
                    + ": coordinate is outside the integer range: " + value, exception);
        } catch (final IllegalArgumentException exception) {
            throw new IllegalArgumentException("line " + physicalLine + ": " + exception.getMessage(), exception);
        }
    }

    /**
     * Finds the exclusive line-content end under the three supported line terminators.
     *
     * @param text complete annotated text
     * @param start current line start
     * @return first carriage return, line feed or text end
     */
    private static int contentEnd(@NotNull final String text, final int start) {
        int end = start;
        while (end < text.length() && text.charAt(end) != '\r' && text.charAt(end) != '\n') {
            end++;
        }
        return end;
    }

    /**
     * Includes one complete line terminator after a content end.
     *
     * @param text complete annotated text
     * @param contentEnd exclusive content end
     * @return offset after {@code \r\n}, {@code \r}, {@code \n} or the text end
     */
    private static int terminatorEnd(@NotNull final String text, final int contentEnd) {
        if (contentEnd >= text.length()) {
            return contentEnd;
        }
        if (text.charAt(contentEnd) == '\r' && contentEnd + 1 < text.length()
                && text.charAt(contentEnd + 1) == '\n') {
            return contentEnd + 2;
        }
        return contentEnd + 1;
    }

    /**
     * Carries the stripped source and parsed top-level expectations.
     *
     * @param strippedText source text with annotation lines removed
     * @param expectations immutable top-level expectations
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Result(@NotNull String strippedText,
                  @NotNull List<DiagnosticExpectation> expectations) {

        /**
         * Validates parser result components.
         *
         * @throws NullPointerException if a component or expectation is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Result {
            Objects.requireNonNull(strippedText, "strippedText");
            expectations = List.copyOf(Objects.requireNonNull(expectations, "expectations"));
        }
    }

    /**
     * Carries one annotation's optional code and message.
     *
     * @param code code id or {@code null}
     * @param message message substring
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ParsedTail(String code, @NotNull String message) {

        /**
         * Validates the required message.
         *
         * @throws NullPointerException if {@code message} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private ParsedTail {
            Objects.requireNonNull(message, "message");
        }
    }
}
