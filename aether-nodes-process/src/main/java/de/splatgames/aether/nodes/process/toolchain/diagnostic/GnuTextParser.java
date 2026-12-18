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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonLimits;
import de.splatgames.aether.nodes.json.JsonParseResult;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Implements the shared line state machine for GNU text and embedded structured diagnostics.
 *
 * <p>Rules recognise source excerpts before severity markers so source text that happens to contain {@code : error: }
 * cannot become a diagnostic. Structured modes delegate only balanced JSON values whose shape is accepted by the
 * selected decoder. The parser retains no per-call state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GnuTextParser implements DiagnosticParser {

    /**
     * Maximum structured nesting accepted by the JSON reader.
     *
     * <p>A GCC child level contributes both an object and its {@code children} array, so retaining the public 32-level
     * diagnostic bound requires more than 64 JSON container levels. The larger bound remains fixed and independent of
     * input size.
     */
    private static final int MAX_JSON_DEPTH = 128;

    /**
     * Trailer emitted by clang after a homogeneous diagnostic set.
     */
    @NotNull
    private static final Pattern SIMPLE_TRAILER =
            Pattern.compile("[0-9]+ (?:error|errors|warning|warnings) generated\\.");

    /**
     * Trailer emitted by clang after warnings and errors.
     */
    @NotNull
    private static final Pattern MIXED_TRAILER =
            Pattern.compile("[0-9]+ warnings? and [0-9]+ errors? generated\\.");

    /**
     * GNU instruction line that points to a separate bug-report location.
     */
    @NotNull
    private static final Pattern GCC_INSTRUCTIONS = Pattern.compile("See <[^>]+> for instructions\\.");

    /**
     * Supported textual severity markers following a tool or location prefix.
     */
    @NotNull
    private static final List<Marker> MARKERS = List.of(
            new Marker(": fatal error: ", ToolSeverity.FATAL),
            new Marker(": internal compiler error: ", ToolSeverity.ICE),
            new Marker(": error: ", ToolSeverity.ERROR),
            new Marker(": sorry, unimplemented: ", ToolSeverity.ERROR),
            new Marker(": permerror: ", ToolSeverity.ERROR),
            new Marker(": warning: ", ToolSeverity.WARNING),
            new Marker(": anachronism: ", ToolSeverity.WARNING),
            new Marker(": pedwarn: ", ToolSeverity.WARNING),
            new Marker(": note: ", ToolSeverity.NOTE),
            new Marker(": remark: ", ToolSeverity.NOTE),
            new Marker(": debug: ", ToolSeverity.NOTE));

    /**
     * Supported severity markers that a compiler may print without a preceding location or tool name.
     */
    @NotNull
    private static final List<Marker> LOCATIONLESS_MARKERS = List.of(
            new Marker("fatal error: ", ToolSeverity.FATAL),
            new Marker("internal compiler error: ", ToolSeverity.ICE),
            new Marker("error: ", ToolSeverity.ERROR),
            new Marker("sorry, unimplemented: ", ToolSeverity.ERROR),
            new Marker("permerror: ", ToolSeverity.ERROR),
            new Marker("warning: ", ToolSeverity.WARNING),
            new Marker("anachronism: ", ToolSeverity.WARNING),
            new Marker("pedwarn: ", ToolSeverity.WARNING),
            new Marker("note: ", ToolSeverity.NOTE),
            new Marker("remark: ", ToolSeverity.NOTE),
            new Marker("debug: ", ToolSeverity.NOTE),
            new Marker("LLVM ERROR: ", ToolSeverity.ERROR));

    /**
     * Unit attached to every text location.
     */
    @NotNull
    private final ToolLocation.ColumnKind columnKind;

    /**
     * Optional structured shape recognised between text lines.
     */
    @NotNull
    private final Embedded embedded;

    /**
     * Creates one immutable parser configuration.
     *
     * @param columnKind unit attached to text columns
     * @param embedded structured format recognised in the text stream
     * @throws NullPointerException if an argument is {@code null}
     */
    GnuTextParser(@NotNull final ToolLocation.ColumnKind columnKind, @NotNull final Embedded embedded) {
        this.columnKind = Objects.requireNonNull(columnKind, "columnKind");
        this.embedded = Objects.requireNonNull(embedded, "embedded");
    }

    /**
     * Parses standard error followed by an optional separate structured capture.
     *
     * @param stderr decoded standard error
     * @param structuredOutput separate structured capture, or {@code null}
     * @return deterministic diagnostics and unparsed-line count
     * @throws NullPointerException if {@code stderr} is {@code null}
     */
    @NotNull
    @Override
    public ParsedToolOutput parse(@NotNull final String stderr, @Nullable final String structuredOutput) {
        Objects.requireNonNull(stderr, "stderr");
        final ParseState state = new ParseState();
        this.parseText(stderr, state);
        if (structuredOutput != null) {
            this.parseText(structuredOutput, state);
        }
        state.closeLast();
        if (state.diagnostics.isEmpty() && state.unparsedLines == 0) {
            return ParsedToolOutput.empty();
        }
        return new ParsedToolOutput(state.diagnostics, state.unparsedLines);
    }

    /**
     * Applies line rules to one text source while retaining cross-source output order.
     *
     * @param text text to scan
     * @param state mutable state owned by one public parse call
     */
    private void parseText(@NotNull final String text, @NotNull final ParseState state) {
        final List<Line> lines = splitLines(text);
        final int[] structuredEnds = this.embedded == Embedded.NONE ? new int[0] : EmbeddedJson.balancedEnds(text);
        boolean afterLocated = false;
        boolean afterMarker = false;
        boolean previousInclude = false;
        for (int index = 0; index < lines.size(); index++) {
            final Line lineRange = lines.get(index);
            final String line = text.substring(lineRange.start(), lineRange.end());

            if (afterLocated && index + 1 < lines.size()) {
                final Line nextRange = lines.get(index + 1);
                final String next = text.substring(nextRange.start(), nextRange.end());
                if (isMarkerLine(next)) {
                    previousInclude = false;
                    continue;
                }
            }
            if (isBlank(line)) {
                afterLocated = false;
                afterMarker = false;
                previousInclude = false;
                continue;
            }
            if (isGutter(line)) {
                previousInclude = false;
                continue;
            }
            if (isMarkerLine(line)) {
                afterMarker = true;
                previousInclude = false;
                continue;
            }

            final Header header = findHeader(line, true);
            if (afterMarker && startsWithWhitespace(line) && header == null) {
                afterLocated = false;
                afterMarker = false;
                previousInclude = false;
                continue;
            }
            afterMarker = false;

            final int jsonStart = firstNonBlank(line);
            if (this.embedded != Embedded.NONE && jsonStart >= 0 && isStructuredStart(line.charAt(jsonStart))) {
                final int absoluteStart = lineRange.start() + jsonStart;
                final int end = structuredEnds[absoluteStart];
                if (end > 0 && onlyHorizontalSpaceToLineEnd(text, lines, end, index)) {
                    final ParsedToolOutput decoded = this.decode(text.substring(absoluteStart, end));
                    if (decoded != null) {
                        state.closeLast();
                        state.diagnostics.addAll(decoded.diagnostics());
                        state.addUnparsed(decoded.unparsedLines());
                        index = lineContaining(lines, Math.max(absoluteStart, end - 1), index);
                        afterLocated = false;
                        previousInclude = false;
                        continue;
                    }
                }
            }

            if (header != null) {
                state.acceptHeader(header);
                afterLocated = header.location() != null;
                if (header.severity() == ToolSeverity.ICE) {
                    state.crashDump = true;
                }
                previousInclude = false;
                continue;
            }

            final String trimmedLeading = stripLeadingSpaceAndTab(line);
            if (trimmedLeading.startsWith("In file included from ")
                    || previousInclude && trimmedLeading.startsWith("from ")) {
                final String locationText = trimmedLeading.startsWith("In file included from ")
                        ? trimmedLeading.substring("In file included from ".length())
                        : trimmedLeading.substring("from ".length());
                final ToolLocation location = parseIncludeLocation(locationText, this.columnKind);
                if (location != null) {
                    state.pendingIncludes.add(new ToolDiagnostic(
                            ToolSeverity.NOTE, "included from here", null, location, List.of()));
                }
                afterLocated = false;
                previousInclude = true;
                continue;
            }
            previousInclude = false;

            if (isContext(line)) {
                afterLocated = false;
                continue;
            }
            if (isTrailer(line)) {
                afterLocated = false;
                continue;
            }
            if (line.startsWith(">>> ") || line.equals(">>>")) {
                if (state.last == null) {
                    state.addUnparsed(1);
                } else {
                    state.last.children.add(ToolDiagnostic.of(ToolSeverity.NOTE, line.substring(3).trim()));
                }
                afterLocated = false;
                continue;
            }
            if (line.startsWith("PLEASE submit a bug report to ")) {
                state.startTopLevel(new Draft(ToolSeverity.ICE, line, null, null, List.of()));
                state.crashDump = true;
                afterLocated = false;
                continue;
            }
            if (line.startsWith("Please submit a full bug report") || GCC_INSTRUCTIONS.matcher(line).matches()) {
                if (state.last != null && state.last.severity == ToolSeverity.ICE) {
                    state.crashDump = true;
                } else {
                    state.startTopLevel(new Draft(ToolSeverity.ICE, line, null, null, List.of()));
                    state.crashDump = true;
                }
                afterLocated = false;
                continue;
            }

            final int undefined = line.indexOf(": undefined reference to ");
            final int multiple = line.indexOf(": multiple definition of ");
            if (undefined >= 0 || multiple >= 0) {
                final int messageStart = undefined >= 0
                        ? undefined + 2
                        : multiple + 2;
                state.startTopLevel(new Draft(ToolSeverity.ERROR, line.substring(messageStart), null, null, List.of()));
                afterLocated = false;
                continue;
            }
            final int objectSection = line.indexOf(":(.");
            if (objectSection >= 0) {
                final int sectionEnd = line.indexOf("): ", objectSection + 3);
                if (sectionEnd >= 0) {
                    state.startTopLevel(new Draft(
                            ToolSeverity.ERROR, line.substring(sectionEnd + 3), null, null, List.of()));
                    afterLocated = false;
                    continue;
                }
            }
            final int programSeparator = line.indexOf(": ");
            if (programSeparator >= 0 && isLinkerProgram(line.substring(0, programSeparator))) {
                final String linkerMessage = line.substring(programSeparator + 2);
                if (isLinkerInformation(linkerMessage)) {
                    afterLocated = false;
                    continue;
                }
                state.startTopLevel(new Draft(ToolSeverity.ERROR, linkerMessage, null, null, List.of()));
                afterLocated = false;
                continue;
            }
            if (line.startsWith("Fatal: ")) {
                state.startTopLevel(new Draft(ToolSeverity.FATAL, line.substring(7), null, null, List.of()));
                afterLocated = false;
                continue;
            }
            if (state.crashDump) {
                afterLocated = false;
                continue;
            }
            state.addUnparsed(1);
            afterLocated = false;
        }
    }

    /**
     * Decodes a balanced structured value when it has the selected format's root shape.
     *
     * @param json balanced JSON text
     * @return decoded output, or {@code null} when parsing or shape validation fails
     */
    @Nullable
    private ParsedToolOutput decode(@NotNull final String json) {
        final JsonParseResult parsed = Json.read(json, JsonLimits.defaults().withMaxDepth(MAX_JSON_DEPTH));
        final JsonValue value = parsed.value();
        if (value == null) {
            return null;
        }
        return switch (this.embedded) {
            case NONE -> null;
            case GCC_JSON -> GccJsonDecoder.decode(value);
            case SARIF -> SarifDecoder.decode(value);
        };
    }

    /**
     * Finds the earliest severity marker and decodes its optional location and option suffix.
     *
     * @param line candidate line
     * @param allowInner whether one nested located header can replace an unlocated wrapper
     * @return decoded header, or {@code null} when no marker appears
     */
    @Nullable
    private Header findHeader(@NotNull final String line, final boolean allowInner) {
        Marker selected = null;
        int selectedIndex = Integer.MAX_VALUE;
        for (final Marker marker : MARKERS) {
            final int index = line.indexOf(marker.text());
            if (index >= 0 && index < selectedIndex) {
                selected = marker;
                selectedIndex = index;
            }
        }
        if (selected == null) {
            return unlocatedHeader(line);
        }
        final String head = line.substring(0, selectedIndex);
        final Header parsed = header(selected.severity(), line.substring(selectedIndex + selected.text().length()),
                parseHeaderLocation(head, this.columnKind));
        if (parsed.location() == null && allowInner) {
            final Header inner = this.findHeader(parsed.message(), false);
            if (inner != null && inner.location() != null) {
                return inner;
            }
        }
        return parsed;
    }

    /**
     * Finds a severity marker printed after optional indentation but without a location or tool prefix.
     *
     * @param line candidate line
     * @return decoded unlocated header, or {@code null} when no line-start marker appears
     */
    @Nullable
    private static Header unlocatedHeader(@NotNull final String line) {
        final String trimmed = stripLeadingSpaceAndTab(line);
        for (final Marker marker : LOCATIONLESS_MARKERS) {
            if (trimmed.startsWith(marker.text())) {
                return header(marker.severity(), trimmed.substring(marker.text().length()), null);
            }
        }
        return null;
    }

    /**
     * Creates a header after removing a recognised trailing warning-option suffix.
     *
     * @param severity normalised severity
     * @param rawMessage text after the severity marker
     * @param location optional source position
     * @return header with its optional warning option separated from its message
     */
    @NotNull
    private static Header header(@NotNull final ToolSeverity severity,
            @NotNull final String rawMessage,
            @Nullable final ToolLocation location) {
        String message = rawMessage;
        String option = null;
        if (message.endsWith("]")) {
            final int optionStart = message.lastIndexOf(" [-");
            if (optionStart >= 0) {
                final String candidate = message.substring(optionStart + 2, message.length() - 1);
                if (candidate.indexOf(' ') < 0) {
                    option = candidate;
                    message = message.substring(0, optionStart);
                }
            }
        }
        return new Header(severity, message, option, location);
    }

    /**
     * Splits only LF, CRLF, and lone CR without treating other Unicode characters as line ends.
     *
     * @param text text to split
     * @return line ranges excluding terminators
     */
    @NotNull
    private static List<Line> splitLines(@NotNull final String text) {
        if (text.isEmpty()) {
            return List.of();
        }
        final List<Line> lines = new ArrayList<>();
        int start = 0;
        int index = 0;
        while (index < text.length()) {
            final char character = text.charAt(index);
            if (character == '\n' || character == '\r') {
                lines.add(new Line(start, index));
                if (character == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
                start = index + 1;
            }
            index++;
        }
        if (start < text.length()) {
            lines.add(new Line(start, text.length()));
        }
        return lines;
    }

    /**
     * Reports whether a line contains only ordinary horizontal whitespace.
     *
     * @param line candidate line
     * @return {@code true} for empty or space-and-tab-only text
     */
    private static boolean isBlank(@NotNull final String line) {
        for (int index = 0; index < line.length(); index++) {
            final char character = line.charAt(index);
            if (character != ' ' && character != '\t') {
                return false;
            }
        }
        return true;
    }

    /**
     * Finds the first non-space-and-tab character.
     *
     * @param line candidate line
     * @return character index, or {@code -1} for a blank line
     */
    private static int firstNonBlank(@NotNull final String line) {
        for (int index = 0; index < line.length(); index++) {
            final char character = line.charAt(index);
            if (character != ' ' && character != '\t') {
                return index;
            }
        }
        return -1;
    }

    /**
     * Reports whether a compiler gutter starts after indentation and a source number or insertion marker.
     *
     * @param line candidate line
     * @return {@code true} when the prefix ends in {@code |}
     */
    private static boolean isGutter(@NotNull final String line) {
        int index = 0;
        while (index < line.length() && line.charAt(index) == ' ') {
            index++;
        }
        if (line.startsWith("+++", index)) {
            index += 3;
        } else {
            while (index < line.length() && isAsciiDigit(line.charAt(index))) {
                index++;
            }
        }
        while (index < line.length() && line.charAt(index) == ' ') {
            index++;
        }
        return index < line.length() && line.charAt(index) == '|';
    }

    /**
     * Reports whether a legacy marker line contains only whitespace, carets, and tildes.
     *
     * @param line candidate line
     * @return {@code true} when at least one caret or tilde appears and no other character does
     */
    private static boolean isMarkerLine(@NotNull final String line) {
        boolean marker = false;
        for (int index = 0; index < line.length(); index++) {
            final char character = line.charAt(index);
            if (character == '^' || character == '~') {
                marker = true;
            } else if (character != ' ' && character != '\t') {
                return false;
            }
        }
        return marker;
    }

    /**
     * Reports whether one line is compiler or linker context rather than a diagnostic.
     *
     * @param line candidate line
     * @return {@code true} for recognised context forms
     */
    private static boolean isContext(@NotNull final String line) {
        return line.endsWith(":") && (line.contains(": In ") || line.contains(": At "))
                || line.contains(": in function ")
                || line.startsWith("In module ");
    }

    /**
     * Reports whether one line is a compiler summary trailer.
     *
     * @param line candidate line
     * @return {@code true} for recognised completion text
     */
    private static boolean isTrailer(@NotNull final String line) {
        return line.equals("compilation terminated.")
                || line.startsWith("compilation terminated due to ")
                || line.endsWith(": all warnings being treated as errors")
                || SIMPLE_TRAILER.matcher(line).matches()
                || MIXED_TRAILER.matcher(line).matches();
    }

    /**
     * Parses an include-chain location after removing its punctuation terminator.
     *
     * @param text location and trailing comma or colon
     * @param kind text column kind
     * @return parsed location, or {@code null}
     */
    @Nullable
    private static ToolLocation parseIncludeLocation(@NotNull final String text,
            @NotNull final ToolLocation.ColumnKind kind) {
        String candidate = text.trim();
        if (candidate.endsWith(",") || candidate.endsWith(":")) {
            candidate = candidate.substring(0, candidate.length() - 1);
        }
        return parseGnuLocation(candidate, kind, false);
    }

    /**
     * Parses GNU or Microsoft location syntax from the end of a header prefix.
     *
     * @param head text before a severity marker
     * @param kind text column kind
     * @return parsed location, or {@code null}
     */
    @Nullable
    private static ToolLocation parseHeaderLocation(@NotNull final String head,
            @NotNull final ToolLocation.ColumnKind kind) {
        if (head.endsWith(")")) {
            final int open = head.lastIndexOf('(');
            if (open > 0) {
                final String coordinates = head.substring(open + 1, head.length() - 1);
                final int comma = coordinates.indexOf(',');
                final Integer line = parsePositive(comma < 0 ? coordinates : coordinates.substring(0, comma));
                final Integer column = comma < 0 ? Integer.valueOf(0) : parsePositive(coordinates.substring(comma + 1));
                if (line != null && column != null) {
                    final String file = removeToolPrefix(head.substring(0, open));
                    if (!file.isEmpty()) {
                        return ToolLocation.of(file, line, column, kind);
                    }
                }
            }
        }
        return parseGnuLocation(head, kind, true);
    }

    /**
     * Parses a trailing {@code file:line[:column]} location.
     *
     * @param text candidate text
     * @param kind column kind
     * @param removePrefix whether a tool prefix ending in {@code : } is removed
     * @return parsed location, or {@code null}
     */
    @Nullable
    private static ToolLocation parseGnuLocation(@NotNull final String text,
            @NotNull final ToolLocation.ColumnKind kind,
            final boolean removePrefix) {
        final int lastColon = text.lastIndexOf(':');
        if (lastColon <= 0 || lastColon == text.length() - 1) {
            return null;
        }
        final String lastText = text.substring(lastColon + 1);
        final Integer last = parsePositive(lastText);
        final int previousColon = text.lastIndexOf(':', lastColon - 1);
        final String previousText = previousColon < 0 ? "" : text.substring(previousColon + 1, lastColon);
        final Integer previous = previousColon < 0 ? null : parsePositive(previousText);
        final int line;
        final int column;
        final String rawFile;
        if (last != null) {
            if (previous != null) {
                line = previous;
                column = last;
                rawFile = text.substring(0, previousColon);
            } else {
                if (previousColon >= 0 && isDecimal(previousText)) {
                    return null;
                }
                line = last;
                column = 0;
                rawFile = text.substring(0, lastColon);
            }
        } else if (previous != null && isDecimal(lastText)) {
            line = previous;
            column = 0;
            rawFile = text.substring(0, previousColon);
        } else {
            return null;
        }
        final String file = removePrefix ? removeToolPrefix(rawFile) : rawFile;
        return file.isEmpty() ? null : ToolLocation.of(file, line, column, kind);
    }

    /**
     * Removes an outer tool prefix while preserving drive-letter and presumed-name colons.
     *
     * @param file file-or-prefixed text
     * @return text after the final {@code : } separator
     */
    @NotNull
    private static String removeToolPrefix(@NotNull final String file) {
        final int separator = file.lastIndexOf(": ");
        return separator < 0 ? file : file.substring(separator + 2);
    }

    /**
     * Reports whether text contains one or more ASCII decimal digits.
     *
     * @param text candidate coordinate field
     * @return {@code true} when every character is an ASCII decimal digit
     */
    private static boolean isDecimal(@NotNull final String text) {
        return !text.isEmpty() && allDigits(text, 0);
    }

    /**
     * Parses one to nine positive ASCII digits within the signed integer range.
     *
     * @param text candidate digits
     * @return positive value, or {@code null}
     */
    @Nullable
    private static Integer parsePositive(@NotNull final String text) {
        if (text.isEmpty() || text.length() > 9) {
            return null;
        }
        int value = 0;
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (!isAsciiDigit(character)) {
                return null;
            }
            value = value * 10 + character - '0';
        }
        return value == 0 ? null : value;
    }

    /**
     * Reports whether a character begins the selected embedded JSON root shape.
     *
     * @param character first non-blank character
     * @return {@code true} when the character matches the selected mode
     */
    private boolean isStructuredStart(final char character) {
        return this.embedded == Embedded.GCC_JSON && character == '['
                || this.embedded == Embedded.SARIF && character == '{';
    }

    /**
     * Reports whether only spaces, tabs, or line terminators follow a JSON value on its ending line.
     *
     * @param text complete scanned text
     * @param lines line index
     * @param end exclusive JSON end
     * @param lineHint line on which the JSON value begins
     * @return {@code true} when the remainder of the ending line is horizontal whitespace
     */
    private static boolean onlyHorizontalSpaceToLineEnd(@NotNull final String text,
            @NotNull final List<Line> lines,
            final int end,
            final int lineHint) {
        final int lineIndex = lineContaining(lines, Math.max(0, end - 1), lineHint);
        if (lineIndex >= lines.size()) {
            return false;
        }
        final Line line = lines.get(lineIndex);
        for (int index = end; index < line.end(); index++) {
            final char character = text.charAt(index);
            if (character != ' ' && character != '\t') {
                return false;
            }
        }
        return true;
    }

    /**
     * Finds the indexed line containing one absolute character offset.
     *
     * @param lines ordered line ranges
     * @param offset absolute offset
     * @param hint known lower-bound line index
     * @return containing line index, or {@code lines.size()} when absent
     */
    private static int lineContaining(@NotNull final List<Line> lines, final int offset, final int hint) {
        for (int index = hint; index < lines.size(); index++) {
            final Line line = lines.get(index);
            if (offset >= line.start() && offset <= line.end()) {
                return index;
            }
        }
        return lines.size();
    }

    /**
     * Reports whether a line starts with space or tab.
     *
     * @param line candidate line
     * @return {@code true} for an indented non-empty line
     */
    private static boolean startsWithWhitespace(@NotNull final String line) {
        return !line.isEmpty() && (line.charAt(0) == ' ' || line.charAt(0) == '\t');
    }

    /**
     * Removes only leading spaces and tabs.
     *
     * @param text candidate text
     * @return suffix beginning at the first other character
     */
    @NotNull
    private static String stripLeadingSpaceAndTab(@NotNull final String text) {
        final int first = firstNonBlank(text);
        return first < 0 ? "" : text.substring(first);
    }

    /**
     * Reports whether a linker line is informational rather than a rejected operation.
     *
     * <p>GNU ld emits both forms after a successful link. Severity-prefixed warnings have already become headers before
     * this rule runs, while these note and compatibility lines must not manufacture an error diagnostic.
     *
     * @param message text after a recognised linker-program prefix
     * @return {@code true} when the linker did not report a rejected operation
     */
    private static boolean isLinkerInformation(@NotNull final String message) {
        return message.startsWith("NOTE: ") || message.startsWith("skipping incompatible ");
    }

    /**
     * Reports whether a prefix names a supported GNU or LLVM linker program.
     *
     * @param prefix text before the first {@code : } separator
     * @return {@code true} for a recognised linker driver spelling
     */
    private static boolean isLinkerProgram(@NotNull final String prefix) {
        final int slash = Math.max(prefix.lastIndexOf('/'), prefix.lastIndexOf('\\'));
        String name = prefix.substring(slash + 1);
        if (name.endsWith(".exe")) {
            name = name.substring(0, name.length() - 4);
        }
        if (name.endsWith("-ld")) {
            return true;
        }
        final List<String> names = List.of(
                "ld", "ld.bfd", "ld.gold", "ld.lld", "ld64.lld", "lld-link", "wasm-ld", "collect2");
        for (final String base : names) {
            if (name.equals(base)) {
                return true;
            }
            if (name.startsWith(base + "-") && allDigits(name, base.length() + 1)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a suffix contains one or more ASCII digits.
     *
     * @param text complete text
     * @param start suffix start
     * @return {@code true} for a non-empty digit suffix
     */
    private static boolean allDigits(@NotNull final String text, final int start) {
        if (start >= text.length()) {
            return false;
        }
        for (int index = start; index < text.length(); index++) {
            if (!isAsciiDigit(text.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a character is an ASCII decimal digit.
     *
     * @param character candidate character
     * @return {@code true} for {@code 0} through {@code 9}
     */
    private static boolean isAsciiDigit(final char character) {
        return character >= '0' && character <= '9';
    }

    /**
     * Selects whether free text can contain one supported structured format.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Embedded {

        /**
         * Parses text only.
         */
        NONE,

        /**
         * Recognises GCC JSON arrays.
         */
        GCC_JSON,

        /**
         * Recognises SARIF object logs.
         */
        SARIF
    }

    /**
     * Associates a literal marker with its normalised severity.
     *
     * @param text complete marker including separators
     * @param severity normalised severity
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Marker(@NotNull String text, @NotNull ToolSeverity severity) {
    }

    /**
     * Stores a decoded line header before mutable child attachment.
     *
     * @param severity normalised severity
     * @param message message without marker or option suffix
     * @param option named warning option, or {@code null}
     * @param location parsed position, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Header(@NotNull ToolSeverity severity,
            @NotNull String message,
            @Nullable String option,
            @Nullable ToolLocation location) {
    }

    /**
     * Identifies one line's content range in the original text.
     *
     * @param start inclusive start
     * @param end exclusive end
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Line(int start, int end) {
    }

    /**
     * Retains one top-level diagnostic until all following notes are known.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Draft {

        /**
         * Normalised severity.
         */
        @NotNull
        private final ToolSeverity severity;

        /**
         * Message without marker or option suffix.
         */
        @NotNull
        private final String message;

        /**
         * Named option, when present.
         */
        @Nullable
        private final String option;

        /**
         * Parsed source position, when present.
         */
        @Nullable
        private final ToolLocation location;

        /**
         * Mutable children owned by one parse call.
         */
        @NotNull
        private final List<ToolDiagnostic> children;

        /**
         * Creates a pending top-level value and snapshots initial children.
         *
         * @param severity normalised severity
         * @param message parsed message
         * @param option optional tool option
         * @param location optional source position
         * @param children initial children
         */
        private Draft(@NotNull final ToolSeverity severity,
                @NotNull final String message,
                @Nullable final String option,
                @Nullable final ToolLocation location,
                @NotNull final List<ToolDiagnostic> children) {
            this.severity = severity;
            this.message = message;
            this.option = option;
            this.location = location;
            this.children = new ArrayList<>(children);
        }

        /**
         * Freezes the accumulated value.
         *
         * @return one immutable parsed diagnostic
         */
        @NotNull
        private ToolDiagnostic build() {
            return new ToolDiagnostic(this.severity, this.message, this.option, this.location, this.children);
        }
    }

    /**
     * Owns mutable state for exactly one parse call.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ParseState {

        /**
         * Completed top-level diagnostics.
         */
        @NotNull
        private final List<ToolDiagnostic> diagnostics = new ArrayList<>();

        /**
         * Include-chain notes waiting for the next top-level header.
         */
        @NotNull
        private final List<ToolDiagnostic> pendingIncludes = new ArrayList<>();

        /**
         * Last top-level diagnostic still accepting note children.
         */
        @Nullable
        private Draft last;

        /**
         * Count of lines not interpreted by any rule.
         */
        private int unparsedLines;

        /**
         * Whether an internal-error banner makes remaining free text a crash dump.
         */
        private boolean crashDump;

        /**
         * Accepts a parsed header, attaching notes to the current top-level diagnostic.
         *
         * @param header parsed header
         */
        private void acceptHeader(@NotNull final Header header) {
            if (header.severity() == ToolSeverity.NOTE && this.last != null) {
                this.last.children.add(new ToolDiagnostic(
                        ToolSeverity.NOTE,
                        header.message(),
                        header.option(),
                        header.location(),
                        this.pendingIncludes));
                this.pendingIncludes.clear();
                return;
            }
            this.startTopLevel(new Draft(
                    header.severity(),
                    header.message(),
                    header.option(),
                    header.location(),
                    this.pendingIncludes));
            this.pendingIncludes.clear();
        }

        /**
         * Closes the prior top-level diagnostic and starts another.
         *
         * @param draft new pending value
         */
        private void startTopLevel(@NotNull final Draft draft) {
            this.closeLast();
            this.last = draft;
        }

        /**
         * Closes the pending top-level diagnostic when one exists.
         */
        private void closeLast() {
            if (this.last != null) {
                this.diagnostics.add(this.last.build());
                this.last = null;
            }
        }

        /**
         * Adds a bounded number of unparsed lines.
         *
         * @param count non-negative increment
         */
        private void addUnparsed(final int count) {
            if (count > Integer.MAX_VALUE - this.unparsedLines) {
                this.unparsedLines = Integer.MAX_VALUE;
            } else {
                this.unparsedLines += count;
            }
        }
    }
}
