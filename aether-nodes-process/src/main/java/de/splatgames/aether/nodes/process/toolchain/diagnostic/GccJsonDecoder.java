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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Decodes GCC's diagnostic JSON arrays into bounded immutable tool diagnostics.
 *
 * <p>Children are traversed with an explicit stack. Entries deeper than
 * {@link ToolDiagnostic#MAX_DEPTH} are dropped rather than made exceptional.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GccJsonDecoder {

    /**
     * Prevents construction of the static decoder.
     */
    private GccJsonDecoder() {
    }

    /**
     * Decodes an accepted GCC array shape.
     *
     * @param value parsed JSON root
     * @return decoded output, or {@code null} when {@code value} is not an array
     */
    @Nullable
    static ParsedToolOutput decode(@NotNull final JsonValue value) {
        if (!(value instanceof JsonArray array)) {
            return null;
        }
        final List<ToolDiagnostic> diagnostics = new ArrayList<>();
        final Counter unparsed = new Counter();
        for (final JsonValue element : array.elements()) {
            if (!(element instanceof JsonObject object)) {
                unparsed.increment();
                continue;
            }
            final ToolDiagnostic diagnostic = decodeDiagnostic(object, unparsed);
            if (diagnostic != null) {
                diagnostics.add(diagnostic);
            }
        }
        return new ParsedToolOutput(diagnostics, unparsed.value);
    }

    /**
     * Decodes one diagnostic and all accepted descendants without recursion.
     *
     * @param object root diagnostic object
     * @param unparsed shared rejected-entry counter
     * @return decoded root, or {@code null} when required root members are absent
     */
    @Nullable
    private static ToolDiagnostic decodeDiagnostic(@NotNull final JsonObject object, @NotNull final Counter unparsed) {
        final Base root = decodeBase(object);
        if (root == null) {
            unparsed.increment();
            return null;
        }
        final ArrayDeque<Frame> stack = new ArrayDeque<>();
        stack.addLast(new Frame(root, children(object), 1));
        ToolDiagnostic completed = null;
        while (!stack.isEmpty()) {
            final Frame frame = stack.getLast();
            if (frame.depth < ToolDiagnostic.MAX_DEPTH && frame.index < frame.children.size()) {
                final JsonValue childValue = frame.children.get(frame.index++);
                if (!(childValue instanceof JsonObject childObject)) {
                    unparsed.increment();
                    continue;
                }
                final Base child = decodeBase(childObject);
                if (child == null) {
                    unparsed.increment();
                    continue;
                }
                stack.addLast(new Frame(child, children(childObject), frame.depth + 1));
                continue;
            }
            frame.index = frame.children.size();
            completed = new ToolDiagnostic(
                    frame.base.severity(),
                    frame.base.message(),
                    frame.base.option(),
                    frame.base.location(),
                    frame.decodedChildren);
            stack.removeLast();
            if (!stack.isEmpty()) {
                stack.getLast().decodedChildren.add(completed);
            }
        }
        return completed;
    }

    /**
     * Decodes required scalar fields and an optional GCC source location.
     *
     * @param object diagnostic object
     * @return decoded base, or {@code null} for an unknown or malformed shape
     */
    @Nullable
    private static Base decodeBase(@NotNull final JsonObject object) {
        final String kind = string(object.find("kind"));
        final String message = string(object.find("message"));
        if (kind == null || message == null) {
            return null;
        }
        final ToolSeverity severity = switch (kind) {
            case "fatal error" -> ToolSeverity.FATAL;
            case "internal compiler error" -> ToolSeverity.ICE;
            case "error", "sorry, unimplemented", "permerror" -> ToolSeverity.ERROR;
            case "warning", "anachronism", "pedwarn" -> ToolSeverity.WARNING;
            case "note", "debug", "path" -> ToolSeverity.NOTE;
            default -> null;
        };
        if (severity == null) {
            return null;
        }
        return new Base(severity, message, string(object.find("option")), location(object));
    }

    /**
     * Decodes the first GCC caret and its optional inclusive finish position.
     *
     * @param diagnostic diagnostic object
     * @return source location, or {@code null} when no valid caret exists
     */
    @Nullable
    private static ToolLocation location(@NotNull final JsonObject diagnostic) {
        final JsonArray locations = array(diagnostic.find("locations"));
        if (locations == null || locations.isEmpty() || !(locations.get(0) instanceof JsonObject entry)) {
            return null;
        }
        final JsonObject caret = object(entry.find("caret"));
        if (caret == null) {
            return null;
        }
        final String file = string(caret.find("file"));
        final Integer line = positiveInt(caret.find("line"));
        if (file == null || file.isEmpty() || line == null) {
            return null;
        }
        final Integer byteColumn = positiveInt(caret.find("byte-column"));
        final Integer genericColumn = positiveInt(caret.find("column"));
        final int column = byteColumn != null ? byteColumn : genericColumn == null ? 0 : genericColumn;
        final ToolLocation.ColumnKind kind = byteColumn != null
                ? ToolLocation.ColumnKind.BYTE
                : ToolLocation.ColumnKind.UNKNOWN;
        int endLine = 0;
        int endColumn = 0;
        final JsonObject finish = object(entry.find("finish"));
        if (finish != null) {
            final Integer finishLine = positiveInt(finish.find("line"));
            final Integer finishByte = positiveInt(finish.find("byte-column"));
            if (finishLine != null && finishLine >= line && finishByte != null && finishByte < Integer.MAX_VALUE) {
                endLine = finishLine;
                endColumn = finishByte + 1;
            }
        }
        return new ToolLocation(file, line, column, endLine, endColumn, kind);
    }

    /**
     * Returns the child array or an empty sequence for an absent or ill-typed member.
     *
     * @param object diagnostic object
     * @return child JSON values in source order
     */
    @NotNull
    private static List<JsonValue> children(@NotNull final JsonObject object) {
        final JsonArray children = array(object.find("children"));
        return children == null ? List.of() : children.elements();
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
     * @return string content or {@code null}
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

    /**
     * Stores scalar fields decoded before descendants are traversed.
     *
     * @param severity normalised severity
     * @param message exact message
     * @param option optional warning option
     * @param location optional caret location
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Base(@NotNull ToolSeverity severity,
            @NotNull String message,
            @Nullable String option,
            @Nullable ToolLocation location) {
    }

    /**
     * Holds one active child traversal frame.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {

        /**
         * Scalar data for the value being built.
         */
        @NotNull
        private final Base base;

        /**
         * Raw child sequence.
         */
        @NotNull
        private final List<JsonValue> children;

        /**
         * One-based nesting depth.
         */
        private final int depth;

        /**
         * Successfully decoded children.
         */
        @NotNull
        private final List<ToolDiagnostic> decodedChildren = new ArrayList<>();

        /**
         * Next raw child index.
         */
        private int index;

        /**
         * Creates an active traversal frame.
         *
         * @param base decoded scalar data
         * @param children raw children
         * @param depth one-based depth
         */
        private Frame(@NotNull final Base base, @NotNull final List<JsonValue> children, final int depth) {
            this.base = base;
            this.children = children;
            this.depth = depth;
        }
    }

    /**
     * Marks whether one structured output value contained any rejected entry.
     *
     * <p>A GCC JSON array occupies one physical output line, so several malformed entries still contribute one
     * unparsed line to the enclosing parser result.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Counter {

        /**
         * One when an entry was rejected, otherwise zero.
         */
        private int value;

        /**
         * Marks the current physical structured-output line as not fully interpreted.
         */
        private void increment() {
            this.value = 1;
        }
    }
}
