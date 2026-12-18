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

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Decodes the diagnostic subset of SARIF 2.1.0 logs emitted by compilers.
 *
 * <p>The first location is treated as the primary physical location, as required by SARIF. Clang 17 through 21 place
 * highlighted ranges before the caret, so explicit callers can observe the highlighted range instead. Malformed URI
 * escapes remain verbatim and never make parsing exceptional.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SarifDecoder {

    /**
     * Maximum related locations retained as note children.
     */
    private static final int MAX_RELATED = 64;

    /**
     * Prevents construction of the static decoder.
     */
    private SarifDecoder() {
    }

    /**
     * Decodes an accepted SARIF object shape.
     *
     * @param value parsed JSON root
     * @return decoded output, or {@code null} when the root has no runs array
     */
    @Nullable
    static ParsedToolOutput decode(@NotNull final JsonValue value) {
        if (!(value instanceof JsonObject log) || !(log.find("runs") instanceof JsonArray runs)) {
            return null;
        }
        final List<ToolDiagnostic> diagnostics = new ArrayList<>();
        boolean unparsed = false;
        for (final JsonValue runValue : runs.elements()) {
            if (!(runValue instanceof JsonObject run)) {
                continue;
            }
            final ToolLocation.ColumnKind columnKind = columnKind(string(run.find("columnKind")));
            final JsonArray results = array(run.find("results"));
            if (results == null) {
                continue;
            }
            for (final JsonValue resultValue : results.elements()) {
                if (!(resultValue instanceof JsonObject result)) {
                    unparsed = true;
                    continue;
                }
                final String message = message(result.find("message"));
                if (message == null) {
                    unparsed = true;
                    continue;
                }
                final String ruleId = string(result.find("ruleId"));
                final String option = ruleId != null && ruleId.startsWith("-") ? ruleId : null;
                diagnostics.add(new ToolDiagnostic(
                        severity(string(result.find("level"))),
                        message,
                        option,
                        firstLocation(result.find("locations"), columnKind),
                        related(result.find("relatedLocations"), columnKind)));
            }
        }
        return new ParsedToolOutput(diagnostics, unparsed ? 1 : 0);
    }

    /**
     * Maps SARIF result levels, including the schema's warning default.
     *
     * @param level optional level string
     * @return normalised tool severity
     */
    @NotNull
    private static ToolSeverity severity(@Nullable final String level) {
        if (level == null || level.equals("warning")) {
            return ToolSeverity.WARNING;
        }
        return switch (level) {
            case "error" -> ToolSeverity.ERROR;
            case "note", "none" -> ToolSeverity.NOTE;
            default -> ToolSeverity.WARNING;
        };
    }

    /**
     * Maps a run's declared column kind without inventing a default.
     *
     * @param value optional SARIF spelling
     * @return supported column unit or {@link ToolLocation.ColumnKind#UNKNOWN}
     */
    @NotNull
    private static ToolLocation.ColumnKind columnKind(@Nullable final String value) {
        if ("utf16CodeUnits".equals(value)) {
            return ToolLocation.ColumnKind.UTF16;
        }
        if ("unicodeCodePoints".equals(value)) {
            return ToolLocation.ColumnKind.CODE_POINT;
        }
        return ToolLocation.ColumnKind.UNKNOWN;
    }

    /**
     * Extracts required message text from a SARIF message object.
     *
     * @param value candidate message value
     * @return text member or {@code null}
     */
    @Nullable
    private static String message(@Nullable final JsonValue value) {
        return value instanceof JsonObject object ? string(object.find("text")) : null;
    }

    /**
     * Decodes the first location in an array.
     *
     * @param value candidate locations array
     * @param kind run column kind
     * @return decoded location or {@code null}
     */
    @Nullable
    private static ToolLocation firstLocation(@Nullable final JsonValue value,
            @NotNull final ToolLocation.ColumnKind kind) {
        final JsonArray locations = array(value);
        if (locations == null || locations.isEmpty() || !(locations.get(0) instanceof JsonObject location)) {
            return null;
        }
        return physicalLocation(location.find("physicalLocation"), kind);
    }

    /**
     * Decodes a physical location's artifact URI and region.
     *
     * @param value candidate physical-location object
     * @param kind run column kind
     * @return decoded position or {@code null}
     */
    @Nullable
    private static ToolLocation physicalLocation(@Nullable final JsonValue value,
            @NotNull final ToolLocation.ColumnKind kind) {
        if (!(value instanceof JsonObject physical)) {
            return null;
        }
        final JsonObject artifact = object(physical.find("artifactLocation"));
        final JsonObject region = object(physical.find("region"));
        if (artifact == null || region == null) {
            return null;
        }
        final String rawUri = string(artifact.find("uri"));
        final Integer line = positiveInt(region.find("startLine"));
        if (rawUri == null || rawUri.isEmpty() || line == null) {
            return null;
        }
        final String file = decodeUri(rawUri);
        if (file.isEmpty()) {
            return null;
        }
        final Integer startColumn = positiveInt(region.find("startColumn"));
        final Integer rawEndColumn = positiveInt(region.find("endColumn"));
        final Integer rawEndLine = positiveInt(region.find("endLine"));
        int endLine = 0;
        int endColumn = 0;
        if (rawEndLine != null && rawEndLine >= line) {
            endLine = rawEndLine;
        }
        if (rawEndColumn != null) {
            final int candidateEndLine = rawEndLine == null ? line : rawEndLine;
            if (candidateEndLine >= line) {
                endLine = candidateEndLine;
                endColumn = rawEndColumn;
            }
        }
        return new ToolLocation(
                file,
                line,
                startColumn == null ? 0 : startColumn,
                endLine,
                endColumn,
                kind);
    }

    /**
     * Decodes at most sixty-four related locations that carry message text.
     *
     * @param value candidate related-location array
     * @param kind run column kind
     * @return note children in source order
     */
    @NotNull
    private static List<ToolDiagnostic> related(@Nullable final JsonValue value,
            @NotNull final ToolLocation.ColumnKind kind) {
        final JsonArray array = array(value);
        if (array == null) {
            return List.of();
        }
        final List<ToolDiagnostic> children = new ArrayList<>();
        for (final JsonValue relatedValue : array.elements()) {
            if (children.size() == MAX_RELATED) {
                break;
            }
            if (!(relatedValue instanceof JsonObject related)) {
                continue;
            }
            final String message = message(related.find("message"));
            if (message == null) {
                continue;
            }
            children.add(new ToolDiagnostic(
                    ToolSeverity.NOTE,
                    message,
                    null,
                    physicalLocation(related.find("physicalLocation"), kind),
                    List.of()));
        }
        return children;
    }

    /**
     * Removes a file URI's scheme and authority and strictly decodes valid UTF-8 percent runs.
     *
     * @param uri artifact URI or relative path
     * @return path-like spelling with malformed escapes retained verbatim
     */
    @NotNull
    private static String decodeUri(@NotNull final String uri) {
        String path = uri;
        if (path.startsWith("file://")) {
            final int pathStart = path.indexOf('/', "file://".length());
            path = pathStart < 0 ? "" : path.substring(pathStart);
        }
        if (path.length() >= 4 && path.charAt(0) == '/' && isAsciiLetter(path.charAt(1))
                && path.charAt(2) == ':' && path.charAt(3) == '/') {
            path = path.substring(1);
        }
        final StringBuilder decoded = new StringBuilder(path.length());
        int index = 0;
        while (index < path.length()) {
            if (path.charAt(index) != '%' || index + 2 >= path.length()
                    || hex(path.charAt(index + 1)) < 0 || hex(path.charAt(index + 2)) < 0) {
                decoded.append(path.charAt(index++));
                continue;
            }
            final int runStart = index;
            final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            while (index + 2 < path.length() && path.charAt(index) == '%') {
                final int high = hex(path.charAt(index + 1));
                final int low = hex(path.charAt(index + 2));
                if (high < 0 || low < 0) {
                    break;
                }
                bytes.write(high * 16 + low);
                index += 3;
            }
            try {
                decoded.append(StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(bytes.toByteArray())));
            } catch (final CharacterCodingException exception) {
                decoded.append(path, runStart, index);
            }
        }
        return decoded.toString();
    }

    /**
     * Converts one hexadecimal digit.
     *
     * @param character candidate digit
     * @return value zero through fifteen, or {@code -1}
     */
    private static int hex(final char character) {
        if (character >= '0' && character <= '9') {
            return character - '0';
        }
        if (character >= 'a' && character <= 'f') {
            return character - 'a' + 10;
        }
        if (character >= 'A' && character <= 'F') {
            return character - 'A' + 10;
        }
        return -1;
    }

    /**
     * Reports whether a character is an ASCII letter.
     *
     * @param character candidate character
     * @return {@code true} for an upper- or lower-case ASCII letter
     */
    private static boolean isAsciiLetter(final char character) {
        return character >= 'A' && character <= 'Z' || character >= 'a' && character <= 'z';
    }

    /**
     * Extracts a JSON object.
     *
     * @param value candidate value
     * @return object or {@code null}
     */
    @Nullable
    private static JsonObject object(@Nullable final JsonValue value) {
        return value instanceof JsonObject object ? object : null;
    }

    /**
     * Extracts a JSON array.
     *
     * @param value candidate value
     * @return array or {@code null}
     */
    @Nullable
    private static JsonArray array(@Nullable final JsonValue value) {
        return value instanceof JsonArray array ? array : null;
    }

    /**
     * Extracts exact JSON string content.
     *
     * @param value candidate value
     * @return content or {@code null}
     */
    @Nullable
    private static String string(@Nullable final JsonValue value) {
        return value instanceof JsonString string ? string.value() : null;
    }

    /**
     * Converts an integral JSON number in the positive signed integer range.
     *
     * @param value candidate value
     * @return positive integer or {@code null}
     */
    @Nullable
    private static Integer positiveInt(@Nullable final JsonValue value) {
        if (!(value instanceof JsonNumber number)) {
            return null;
        }
        try {
            final int result = number.intValueExact();
            return result > 0 ? result : null;
        } catch (final ArithmeticException exception) {
            return null;
        }
    }
}
