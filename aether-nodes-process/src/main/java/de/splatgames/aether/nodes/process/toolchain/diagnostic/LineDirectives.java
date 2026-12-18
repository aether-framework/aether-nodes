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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Indexes generated physical lines by the presumed names and line numbers established by C {@code #line} directives.
 *
 * <p>The scan is deliberately line-based: a directive spelling inside a comment or continued string is still accepted,
 * because framework backends do not emit arbitrary user text in those positions. Each presumed position retains at most
 * 65 physical lines so callers can distinguish at most 64 candidates from an ambiguous larger set.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LineDirectives {

    /**
     * One more than the mapper's refinement limit, retained as an overflow sentinel.
     */
    private static final int MAX_STORED_CANDIDATES = 65;

    /**
     * Immutable inverse index.
     */
    @NotNull
    private final Map<Key, List<Integer>> candidates;

    /**
     * Scans generated text once and builds the inverse index.
     *
     * @param text generated source text
     * @throws NullPointerException if {@code text} is {@code null}
     */
    LineDirectives(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final Map<Key, List<Integer>> mutable = new HashMap<>();
        String currentName = null;
        long currentLine = 0;
        final List<String> lines = splitLines(text);
        for (int physicalLine = 0; physicalLine < lines.size(); physicalLine++) {
            final Directive directive = directive(lines.get(physicalLine));
            if (directive != null) {
                if (!directive.valid()) {
                    currentName = null;
                    currentLine = 0;
                } else {
                    if (directive.name() != null) {
                        currentName = directive.name();
                    }
                    currentLine = directive.line();
                    if (currentName == null) {
                        currentLine = 0;
                    }
                }
                continue;
            }
            if (currentName != null && currentLine >= 1 && currentLine <= Integer.MAX_VALUE) {
                final Key key = new Key(currentName, (int) currentLine);
                final List<Integer> physicalLines = mutable.computeIfAbsent(key, _ -> new ArrayList<>());
                if (physicalLines.size() < MAX_STORED_CANDIDATES) {
                    physicalLines.add(physicalLine);
                }
            }
            if (currentName != null) {
                currentLine++;
                if (currentLine > Integer.MAX_VALUE) {
                    currentName = null;
                    currentLine = 0;
                }
            }
        }
        final Map<Key, List<Integer>> immutable = new HashMap<>(mutable.size());
        for (final Map.Entry<Key, List<Integer>> entry : mutable.entrySet()) {
            immutable.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        this.candidates = Map.copyOf(immutable);
    }

    /**
     * Returns candidate generated lines for one presumed position.
     *
     * @param name exact presumed name
     * @param line one-based presumed line
     * @return immutable zero-based physical lines in generated order, capped at 65
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    List<Integer> candidates(@NotNull final String name, final int line) {
        Objects.requireNonNull(name, "name");
        final List<Integer> result = this.candidates.get(new Key(name, line));
        return result == null ? List.of() : result;
    }

    /**
     * Parses one directive-like line, distinguishing invalid directives that reset mapping.
     *
     * @param line one physical line without its terminator
     * @return directive state, or {@code null} when the line is ordinary source text
     */
    @Nullable
    private static Directive directive(@NotNull final String line) {
        int index = skipHorizontal(line, 0);
        if (index >= line.length() || line.charAt(index) != '#') {
            return null;
        }
        index = skipHorizontal(line, index + 1);
        if (!line.startsWith("line", index)) {
            return null;
        }
        index += 4;
        if (index >= line.length() || !isHorizontal(line.charAt(index))) {
            return null;
        }
        index = skipHorizontal(line, index);
        final int digitsStart = index;
        while (index < line.length() && isDigit(line.charAt(index))) {
            index++;
        }
        if (digitsStart == index) {
            return null;
        }
        final int digits = index - digitsStart;
        long number = 0;
        for (int digit = digitsStart; digit < index && number <= Integer.MAX_VALUE; digit++) {
            number = number * 10L + line.charAt(digit) - '0';
        }
        final int afterDigits = index;
        index = skipHorizontal(line, index);
        String name = null;
        boolean validName = true;
        if (index < line.length()) {
            if (index == afterDigits || line.charAt(index) != '"') {
                return null;
            }
            final int nameStart = ++index;
            while (index < line.length() && line.charAt(index) != '"') {
                if (line.charAt(index) == '\\') {
                    validName = false;
                    index++;
                    if (index < line.length()) {
                        index++;
                    }
                } else {
                    index++;
                }
            }
            if (index >= line.length()) {
                return new Directive(false, null, 0);
            }
            name = line.substring(nameStart, index++);
            index = skipHorizontal(line, index);
            if (index != line.length()) {
                return null;
            }
        }
        final boolean validNumber = digits <= 10 && number >= 1 && number <= Integer.MAX_VALUE;
        if (!validNumber || !validName) {
            return new Directive(false, null, 0);
        }
        return new Directive(true, name, (int) number);
    }

    /**
     * Splits only LF, CRLF, and lone CR while preserving a final empty line.
     *
     * @param text generated text
     * @return physical line contents
     */
    @NotNull
    private static List<String> splitLines(@NotNull final String text) {
        final List<String> lines = new ArrayList<>();
        int start = 0;
        int index = 0;
        while (index < text.length()) {
            final char character = text.charAt(index);
            if (character == '\n' || character == '\r') {
                lines.add(text.substring(start, index));
                if (character == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
                start = index + 1;
            }
            index++;
        }
        lines.add(text.substring(start));
        return lines;
    }

    /**
     * Advances over spaces and tabs.
     *
     * @param text line text
     * @param start initial offset
     * @return first offset that is not horizontal whitespace
     */
    private static int skipHorizontal(@NotNull final String text, final int start) {
        int index = start;
        while (index < text.length() && isHorizontal(text.charAt(index))) {
            index++;
        }
        return index;
    }

    /**
     * Reports whether a character is a space or tab.
     *
     * @param character candidate character
     * @return {@code true} for horizontal directive whitespace
     */
    private static boolean isHorizontal(final char character) {
        return character == ' ' || character == '\t';
    }

    /**
     * Reports whether a character is an ASCII digit.
     *
     * @param character candidate character
     * @return {@code true} for {@code 0} through {@code 9}
     */
    private static boolean isDigit(final char character) {
        return character >= '0' && character <= '9';
    }

    /**
     * Keys the inverse index by exact presumed name and one-based line.
     *
     * @param name exact presumed name
     * @param line one-based presumed line
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Key(@NotNull String name, int line) {
    }

    /**
     * Describes a recognised directive and whether it starts a mapped region.
     *
     * @param valid whether the line number and name are usable
     * @param name replacement presumed name, or {@code null} to retain the current name
     * @param line first presumed line after the directive
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Directive(boolean valid, @Nullable String name, int line) {
    }
}
