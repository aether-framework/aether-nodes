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

package de.splatgames.aether.nodes.testkit.fixture;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses fixture markup with one iterative pass and resolves explicit locations when each virtual file closes.
 *
 * <p>Keeping mutable line indexes and pending annotations in a dedicated parser prevents partially built state from
 * escaping through the immutable public fixture types.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FixtureParser {

    /**
     * Grammar for an explicit one-based line and column range.
     */
    private static final Pattern EXPLICIT_LOCATION = Pattern.compile("~@(\\d+):(\\d+)\\.\\.(\\d+):(\\d+)");

    /**
     * Finds each non-whitespace header field without relying on String splitting semantics.
     */
    private static final Pattern HEADER_FIELD = Pattern.compile("\\S+");

    /**
     * Grammar for a feature or severity tag token.
     */
    private static final Pattern TAG_TOKEN = Pattern.compile(
            "([A-Za-z_][A-Za-z0-9_-]*)(?:\\[([^\\]\\s\\[]+)])?(:?)");

    /**
     * Exact severity names accepted before a trailing colon.
     */
    private static final List<String> SEVERITY_TAGS = List.of(
            "error",
            "warning",
            "bug",
            "info",
            "hint",
            "note",
            "help");

    /**
     * Prevents utility-class instantiation.
     */
    private FixtureParser() {
    }

    /**
     * Parses one bounded fixture string.
     *
     * @param text complete fixture text
     * @param syntax marker set
     * @return immutable parsed fixture
     * @throws NullPointerException if {@code text} or {@code syntax} is {@code null}
     * @throws IllegalArgumentException if the text is too long or the markup is malformed
     */
    @NotNull
    static Fixture parse(@NotNull final String text, @NotNull final FixtureSyntax syntax) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(syntax, "syntax");
        if (text.length() > Fixture.MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException("fixture text has " + text.length()
                    + " UTF-16 code units, more than the limit of " + Fixture.MAX_TEXT_LENGTH);
        }
        final boolean endsWithNewline = !text.isEmpty() && text.endsWith("\n");
        final String[] split = text.split("\n", -1);
        final int lineCount = endsWithNewline ? split.length - 1 : split.length;
        final List<FixtureFile> files = new ArrayList<>();
        final Map<String, Integer> pathLines = new HashMap<>();
        FileBuilder current = null;
        for (int index = 0; index < lineCount; index++) {
            final String line = split[index];
            final int fixtureLine = index + 1;
            if (isHeader(line, syntax.fileHeader())) {
                if (current != null) {
                    files.add(current.finish());
                }
                current = parseHeader(line, syntax, fixtureLine, pathLines);
            } else {
                final int markerStart = annotationMarkerStart(line, syntax.annotationPrefix());
                if (current == null) {
                    current = defaultFile(syntax, fixtureLine, pathLines);
                }
                if (markerStart >= 0) {
                    parseAnnotation(current, line, markerStart, fixtureLine);
                } else {
                    appendSourceLine(current, line, syntax.cursor(), index + 1 < lineCount || endsWithNewline);
                }
            }
        }
        if (current == null) {
            current = defaultFile(syntax, 1, pathLines);
        }
        files.add(current.finish());
        return new Fixture(files, syntax);
    }

    /**
     * Reports whether a physical line is a header, including a marker whose trailing whitespace is omitted.
     *
     * @param line physical fixture line
     * @param marker configured header marker
     * @return {@code true} when the line begins a virtual-file header
     */
    private static boolean isHeader(@NotNull final String line, @NotNull final String marker) {
        return line.startsWith(marker) || line.equals(marker.stripTrailing());
    }

    /**
     * Parses a header path and metadata into a new file builder.
     *
     * @param line physical header line
     * @param syntax active marker set
     * @param fixtureLine one-based physical line
     * @param pathLines paths already opened and their lines
     * @return a new mutable file builder
     * @throws IllegalArgumentException if the header or metadata is malformed or the path is duplicated
     */
    @NotNull
    private static FileBuilder parseHeader(@NotNull final String line,
            @NotNull final FixtureSyntax syntax,
            final int fixtureLine,
            @NotNull final Map<String, Integer> pathLines) {
        final String marker = syntax.fileHeader();
        final String remainder = line.startsWith(marker) ? line.substring(marker.length()) : "";
        final String trimmed = remainder.trim();
        if (trimmed.isEmpty()) {
            throw lineError(fixtureLine, "file header has no path");
        }
        final List<String> tokens = headerFields(trimmed);
        final String path = tokens.getFirst();
        registerPath(path, fixtureLine, pathLines);
        final Map<String, String> metadata = new LinkedHashMap<>();
        for (int index = 1; index < tokens.size(); index++) {
            final String token = tokens.get(index);
            final int colon = token.indexOf(':');
            if (colon <= 0) {
                throw lineError(fixtureLine, "invalid metadata token " + token + "; expected key:value");
            }
            final String key = token.substring(0, colon);
            final String value = token.substring(colon + 1);
            if (metadata.putIfAbsent(key, value) != null) {
                throw lineError(fixtureLine, "duplicate metadata key " + key);
            }
        }
        return new FileBuilder(path, metadata);
    }

    /**
     * Collects non-whitespace fields from one already-trimmed header remainder.
     *
     * @param text trimmed header remainder
     * @return fields in source order
     */
    @NotNull
    private static List<String> headerFields(@NotNull final String text) {
        final List<String> fields = new ArrayList<>();
        final Matcher matcher = HEADER_FIELD.matcher(text);
        while (matcher.find()) {
            fields.add(matcher.group());
        }
        return fields;
    }

    /**
     * Opens the configured default file and records its path for duplicate detection.
     *
     * @param syntax active marker set
     * @param fixtureLine first physical line assigned to the default file
     * @param pathLines paths already opened and their lines
     * @return a new default-file builder
     * @throws IllegalArgumentException if the default path duplicates an earlier header
     */
    @NotNull
    private static FileBuilder defaultFile(@NotNull final FixtureSyntax syntax,
            final int fixtureLine,
            @NotNull final Map<String, Integer> pathLines) {
        registerPath(syntax.defaultFile(), fixtureLine, pathLines);
        return new FileBuilder(syntax.defaultFile(), Map.of());
    }

    /**
     * Registers one path and reports both physical lines when it was already used.
     *
     * @param path virtual file path
     * @param fixtureLine line opening the path
     * @param pathLines mutable path-to-line index
     * @throws IllegalArgumentException if {@code path} was already registered
     */
    private static void registerPath(@NotNull final String path,
            final int fixtureLine,
            @NotNull final Map<String, Integer> pathLines) {
        final Integer previous = pathLines.putIfAbsent(path, fixtureLine);
        if (previous != null) {
            throw lineError(fixtureLine, "duplicate file path " + path + "; first declared on line " + previous);
        }
    }

    /**
     * Finds an annotation marker while honoring a non-empty required prefix.
     *
     * @param line physical fixture line
     * @param prefix configured annotation prefix
     * @return marker column in the complete physical line, or {@code -1} for a source line
     */
    private static int annotationMarkerStart(@NotNull final String line, @NotNull final String prefix) {
        if (!prefix.isEmpty() && !line.startsWith(prefix)) {
            return -1;
        }
        int index = prefix.isEmpty() ? 0 : prefix.length();
        while (index < line.length() && Character.isWhitespace(line.charAt(index))) {
            index++;
        }
        return index < line.length() && (line.charAt(index) == '^' || line.charAt(index) == '~') ? index : -1;
    }

    /**
     * Parses an annotation marker, target, tag and payload into the current file.
     *
     * @param file current file builder
     * @param line complete physical annotation line
     * @param markerStart marker column in the complete line
     * @param fixtureLine one-based physical line
     * @throws IllegalArgumentException if the marker, target or tag is malformed
     */
    private static void parseAnnotation(@NotNull final FileBuilder file,
            @NotNull final String line,
            final int markerStart,
            final int fixtureLine) {
        final char marker = line.charAt(markerStart);
        final MarkerTarget target;
        if (marker == '^') {
            int end = markerStart;
            while (end < line.length() && line.charAt(end) == '^') {
                end++;
            }
            final int width = end - markerStart;
            target = new MarkerTarget(end, caretRange(file, markerStart, width, fixtureLine), null);
        } else if (line.startsWith("~?", markerStart)) {
            target = new MarkerTarget(markerStart + 2, null, null);
        } else if (line.startsWith("~^", markerStart)) {
            int end = markerStart + 1;
            while (end < line.length() && line.charAt(end) == '^') {
                end++;
            }
            final int distance = end - markerStart - 1;
            target = new MarkerTarget(end, wholeLineRange(file, distance, fixtureLine), null);
        } else if (line.startsWith("~@", markerStart)) {
            int end = markerStart;
            while (end < line.length() && !Character.isWhitespace(line.charAt(end))) {
                end++;
            }
            final String token = line.substring(markerStart, end);
            final Matcher matcher = EXPLICIT_LOCATION.matcher(token);
            if (!matcher.matches()) {
                throw lineError(fixtureLine, "invalid explicit annotation location " + token);
            }
            final ExplicitLocation location = new ExplicitLocation(
                    parsePositive(matcher.group(1), fixtureLine, "start line"),
                    parsePositive(matcher.group(2), fixtureLine, "start column"),
                    parsePositive(matcher.group(3), fixtureLine, "end line"),
                    parsePositive(matcher.group(4), fixtureLine, "end column"));
            target = new MarkerTarget(end, null, location);
        } else {
            throw lineError(fixtureLine, "invalid annotation marker");
        }
        final ParsedTag parsed = parseTag(line, target.end(), fixtureLine);
        file.annotations.add(new PendingAnnotation(
                fixtureLine,
                parsed.tag(),
                parsed.code(),
                parsed.payload(),
                target.range(),
                target.explicit()));
    }

    /**
     * Resolves a caret run against the most recent source line.
     *
     * @param file current file builder
     * @param column zero-based marker column aligned to the physical source line
     * @param width number of carets in physical UTF-16 columns
     * @param fixtureLine one-based physical line
     * @return range in stripped file text after cursor-marker translation
     * @throws IllegalArgumentException if no source line precedes the annotation or the run exceeds it
     */
    @NotNull
    private static TextRange caretRange(@NotNull final FileBuilder file,
            final int column,
            final int width,
            final int fixtureLine) {
        if (file.sourceLines.isEmpty()) {
            throw lineError(fixtureLine, "annotation before any source line");
        }
        final SourceLine source = file.sourceLines.getLast();
        if (column > source.physicalWidth() || (width > 1 && column + width > source.physicalWidth())) {
            throw lineError(fixtureLine, "caret range exceeds the preceding source line");
        }
        final int end = width == 1 ? Math.min(column + 1, source.physicalWidth()) : column + width;
        return TextRange.of(
                source.start() + source.strippedOffset(column),
                source.start() + source.strippedOffset(end));
    }

    /**
     * Resolves a relative whole-line marker against source lines in the current file only.
     *
     * @param file current file builder
     * @param distance number of source lines to walk upward
     * @param fixtureLine one-based physical line
     * @return complete content range of the selected source line
     * @throws IllegalArgumentException if the requested source line does not exist
     */
    @NotNull
    private static TextRange wholeLineRange(@NotNull final FileBuilder file,
            final int distance,
            final int fixtureLine) {
        if (distance < 1 || distance > file.sourceLines.size()) {
            throw lineError(fixtureLine, "relative annotation has no source line " + distance + " lines above");
        }
        final SourceLine source = file.sourceLines.get(file.sourceLines.size() - distance);
        return TextRange.of(source.start(), source.start() + source.width());
    }

    /**
     * Parses one positive decimal location component without allowing integer overflow to escape.
     *
     * @param text decimal component
     * @param fixtureLine one-based physical line
     * @param name component name
     * @return positive integer
     * @throws IllegalArgumentException if the value is zero, negative or outside the {@code int} range
     */
    private static int parsePositive(@NotNull final String text,
            final int fixtureLine,
            @NotNull final String name) {
        try {
            final int value = Integer.parseInt(text);
            if (value < 1) {
                throw lineError(fixtureLine, name + " must be at least 1");
            }
            return value;
        } catch (final NumberFormatException exception) {
            throw lineError(fixtureLine, name + " is outside the supported range");
        }
    }

    /**
     * Parses and validates an annotation tag and trailing payload.
     *
     * @param line complete physical annotation line
     * @param markerEnd first column after the marker
     * @param fixtureLine one-based physical line
     * @return parsed tag components
     * @throws IllegalArgumentException if the tag is absent, malformed or violates severity rules
     */
    @NotNull
    private static ParsedTag parseTag(@NotNull final String line,
            final int markerEnd,
            final int fixtureLine) {
        int start = markerEnd;
        while (start < line.length() && Character.isWhitespace(line.charAt(start))) {
            start++;
        }
        if (start == line.length()) {
            throw lineError(fixtureLine, "annotation has no tag");
        }
        int end = start;
        while (end < line.length() && !Character.isWhitespace(line.charAt(end))) {
            end++;
        }
        final String token = line.substring(start, end);
        final Matcher matcher = TAG_TOKEN.matcher(token);
        if (!matcher.matches()) {
            throw lineError(fixtureLine, "invalid annotation tag " + token);
        }
        final String tag = matcher.group(1);
        final String code = matcher.group(2);
        final boolean severity = !matcher.group(3).isEmpty();
        if (severity && !SEVERITY_TAGS.contains(tag)) {
            throw lineError(fixtureLine, "unknown severity tag " + tag);
        }
        if (!severity && code != null) {
            throw lineError(fixtureLine, "feature tag " + tag + " must not carry a code");
        }
        int payloadStart = end;
        while (payloadStart < line.length() && Character.isWhitespace(line.charAt(payloadStart))) {
            payloadStart++;
        }
        return new ParsedTag(tag, code, line.substring(payloadStart).stripTrailing());
    }

    /**
     * Removes all non-overlapping cursor markers and appends one source-line index entry.
     *
     * @param file current file builder
     * @param line physical source line
     * @param cursor configured cursor marker
     * @param appendNewline whether the physical source line retains a trailing line feed
     */
    private static void appendSourceLine(@NotNull final FileBuilder file,
            @NotNull final String line,
            @NotNull final String cursor,
            final boolean appendNewline) {
        final int start = file.text.length();
        final StringBuilder stripped = new StringBuilder(line.length());
        final List<Integer> cursorColumns = new ArrayList<>();
        int from = 0;
        int found = line.indexOf(cursor, from);
        while (found >= 0) {
            stripped.append(line, from, found);
            cursorColumns.add(found);
            file.cursorOffsets.add(start + stripped.length());
            from = found + cursor.length();
            found = line.indexOf(cursor, from);
        }
        stripped.append(line, from, line.length());
        file.text.append(stripped);
        file.sourceLines.add(new SourceLine(start, stripped.length(), line.length(), cursor.length(), cursorColumns));
        if (appendNewline) {
            file.text.append('\n');
        }
    }

    /**
     * Creates a line-numbered markup failure.
     *
     * @param fixtureLine one-based physical line
     * @param message failure detail
     * @return fixture parse exception
     */
    @NotNull
    private static IllegalArgumentException lineError(final int fixtureLine, @NotNull final String message) {
        return new IllegalArgumentException("fixture line " + fixtureLine + ": " + message);
    }

    /**
     * Accumulates one virtual file until the next header or end of input.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FileBuilder {

        /**
         * Virtual file path.
         */
        private final String path;

        /**
         * Header metadata.
         */
        private final Map<String, String> metadata;

        /**
         * Stripped source text under construction.
         */
        private final StringBuilder text = new StringBuilder();

        /**
         * Source-line index into stripped text.
         */
        private final List<SourceLine> sourceLines = new ArrayList<>();

        /**
         * Parsed annotations, including explicit locations awaiting file closure.
         */
        private final List<PendingAnnotation> annotations = new ArrayList<>();

        /**
         * Cursor offsets in source scan order.
         */
        private final List<Integer> cursorOffsets = new ArrayList<>();

        /**
         * Creates an empty builder for one path.
         *
         * @param path virtual file path
         * @param metadata validated header metadata
         */
        private FileBuilder(@NotNull final String path, @NotNull final Map<String, String> metadata) {
            this.path = path;
            this.metadata = metadata;
        }

        /**
         * Resolves deferred ranges and freezes the completed file.
         *
         * @return immutable fixture file
         * @throws IllegalArgumentException if an explicit location falls outside this file
         */
        @NotNull
        private FixtureFile finish() {
            final List<FixtureAnnotation> resolved = new ArrayList<>(this.annotations.size());
            for (final PendingAnnotation annotation : this.annotations) {
                final TextRange range = annotation.explicit() == null
                        ? annotation.range()
                        : this.resolve(annotation.explicit(), annotation.fixtureLine());
                resolved.add(new FixtureAnnotation(
                        this.path,
                        range,
                        annotation.fixtureLine(),
                        annotation.tag(),
                        annotation.code(),
                        annotation.payload()));
            }
            return new FixtureFile(this.path, this.text.toString(), this.metadata, resolved, this.cursorOffsets);
        }

        /**
         * Converts a one-based explicit line and column range to stripped-text offsets.
         *
         * @param location explicit fixture location
         * @param fixtureLine physical annotation line used for failures
         * @return validated half-open range
         * @throws IllegalArgumentException if a line or column is outside this file or the end precedes the start
         */
        @NotNull
        private TextRange resolve(@NotNull final ExplicitLocation location, final int fixtureLine) {
            final int start = this.offset(location.startLine(), location.startColumn(), fixtureLine);
            final int end = this.offset(location.endLine(), location.endColumn(), fixtureLine);
            if (start > end) {
                throw lineError(fixtureLine, "explicit annotation range ends before it starts");
            }
            return TextRange.of(start, end);
        }

        /**
         * Resolves one one-based line and UTF-16 column to a stripped-text offset.
         *
         * @param line one-based source-line number
         * @param column one-based UTF-16 column, including the insertion point after line content
         * @param fixtureLine physical annotation line used for failures
         * @return zero-based stripped-text offset
         * @throws IllegalArgumentException if the line or column is outside this file
         */
        private int offset(final int line, final int column, final int fixtureLine) {
            if (line < 1 || line > this.sourceLines.size()) {
                throw lineError(fixtureLine, "explicit annotation line " + line + " is outside file " + this.path);
            }
            final SourceLine source = this.sourceLines.get(line - 1);
            if (column < 1 || column > source.width() + 1) {
                throw lineError(fixtureLine, "explicit annotation column " + column
                        + " is outside source line " + line);
            }
            return source.start() + column - 1;
        }
    }

    /**
     * Indexes one source line before and after cursor-marker removal.
     *
     * <p>Physical caret columns map through removed cursor marker spans. A column inside a cursor marker maps to its
     * stripped insertion point.
     *
     * @param start zero-based stripped-text start offset
     * @param width stripped content length in UTF-16 code units
     * @param physicalWidth original source-line length in UTF-16 code units
     * @param cursorWidth configured cursor-marker length in UTF-16 code units
     * @param cursorColumns physical cursor-marker start columns in ascending order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SourceLine(int start,
            int width,
            int physicalWidth,
            int cursorWidth,
            @NotNull List<Integer> cursorColumns) {

        /**
         * Converts one physical source-line column into its stripped-text column.
         *
         * @param column physical UTF-16 column, including the insertion point after content
         * @return stripped UTF-16 column
         */
        private int strippedOffset(final int column) {
            int removed = 0;
            for (final int cursorColumn : this.cursorColumns) {
                if (column <= cursorColumn) {
                    return column - removed;
                }
                if (column < cursorColumn + this.cursorWidth) {
                    return cursorColumn - removed;
                }
                removed += this.cursorWidth;
            }
            return column - removed;
        }
    }

    /**
     * Carries marker parsing output before tag parsing.
     *
     * @param end first physical column after the marker
     * @param range immediately resolved target, possibly {@code null}
     * @param explicit deferred explicit target, possibly {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MarkerTarget(int end, @Nullable TextRange range, @Nullable ExplicitLocation explicit) {
    }

    /**
     * Carries one deferred one-based location.
     *
     * @param startLine one-based start line
     * @param startColumn one-based UTF-16 start column
     * @param endLine one-based end line
     * @param endColumn one-based UTF-16 end column
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ExplicitLocation(int startLine, int startColumn, int endLine, int endColumn) {
    }

    /**
     * Carries validated tag syntax and payload.
     *
     * @param tag tag identifier
     * @param code optional severity code
     * @param payload trailing payload
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ParsedTag(@NotNull String tag, @Nullable String code, @NotNull String payload) {
    }

    /**
     * Stores one annotation until an optional explicit target can be resolved at file closure.
     *
     * @param fixtureLine one-based physical line
     * @param tag tag identifier
     * @param code optional severity code
     * @param payload trailing payload
     * @param range immediately resolved target, possibly {@code null}
     * @param explicit deferred explicit target, possibly {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PendingAnnotation(int fixtureLine,
            @NotNull String tag,
            @Nullable String code,
            @NotNull String payload,
            @Nullable TextRange range,
            @Nullable ExplicitLocation explicit) {
    }
}
