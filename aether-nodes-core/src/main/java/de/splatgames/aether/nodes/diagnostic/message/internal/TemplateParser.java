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

package de.splatgames.aether.nodes.diagnostic.message.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Parses bounded message patterns into unescaped literal segments and placeholder indices.
 *
 * <p>The parser performs one left-to-right pass. It does not interpret apostrophes, number markers or locale syntax.
 * The arrays in {@link Parsed} remain internal and are copied by the public value that consumes them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TemplateParser {

    /**
     * Maximum accepted pattern length in UTF-16 units.
     */
    private static final int MAX_PATTERN_LENGTH = 4_096;

    /**
     * Maximum number of distinct placeholder names.
     */
    private static final int MAX_NAMES = 16;

    /**
     * Maximum placeholder-name length in UTF-16 units.
     */
    private static final int MAX_NAME_LENGTH = 32;

    /**
     * Prevents construction of the stateless parser.
     */
    private TemplateParser() {
        throw new AssertionError("no instances");
    }

    /**
     * Parses and validates a message pattern.
     *
     * @param pattern the English pattern to parse
     * @return parsed literal segments, placeholder occurrences and distinct names
     * @throws NullPointerException if {@code pattern} is {@code null}
     * @throws IllegalArgumentException if the pattern violates the grammar or a bound
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Parsed parse(@NotNull final String pattern) {
        Objects.requireNonNull(pattern, "pattern");
        final Parsed parsed = parseInternal(pattern);
        if (parsed == null) {
            throw invalidPattern(pattern);
        }
        return parsed;
    }

    /**
     * Attempts to parse a pattern without using exceptions for malformed input.
     *
     * @param pattern the pattern to validate
     * @return parsed state, or {@code null} when the pattern violates the grammar or a bound
     * @throws NullPointerException if {@code pattern} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static Parsed tryParse(@NotNull final String pattern) {
        Objects.requireNonNull(pattern, "pattern");
        return parseInternal(pattern);
    }

    /**
     * Performs the non-throwing parse used by both public entry points.
     *
     * @param pattern the non-null pattern
     * @return parsed state, or {@code null} after the first invalid construct
     */
    @Nullable
    private static Parsed parseInternal(@NotNull final String pattern) {
        if (pattern.length() > MAX_PATTERN_LENGTH) {
            return null;
        }
        final List<String> literals = new ArrayList<>();
        final List<Integer> placeholderIndices = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        final StringBuilder literal = new StringBuilder();
        int index = 0;
        while (index < pattern.length()) {
            final char character = pattern.charAt(index);
            if (character == '{') {
                if (index + 1 < pattern.length() && pattern.charAt(index + 1) == '{') {
                    literal.append('{');
                    index += 2;
                    continue;
                }
                literals.add(literal.toString());
                literal.setLength(0);
                final int nameStart = index + 1;
                int nameEnd = nameStart;
                while (nameEnd < pattern.length() && pattern.charAt(nameEnd) != '}') {
                    final char nameCharacter = pattern.charAt(nameEnd);
                    if (!isNameCharacter(nameCharacter, nameEnd == nameStart)
                            || nameEnd - nameStart >= MAX_NAME_LENGTH) {
                        return null;
                    }
                    nameEnd++;
                }
                if (nameEnd == nameStart || nameEnd == pattern.length()) {
                    return null;
                }
                final String name = pattern.substring(nameStart, nameEnd);
                int nameIndex = names.indexOf(name);
                if (nameIndex < 0) {
                    if (names.size() == MAX_NAMES) {
                        return null;
                    }
                    names.add(name);
                    nameIndex = names.size() - 1;
                }
                placeholderIndices.add(nameIndex);
                index = nameEnd + 1;
            } else if (character == '}') {
                if (index + 1 < pattern.length() && pattern.charAt(index + 1) == '}') {
                    literal.append('}');
                    index += 2;
                } else {
                    return null;
                }
            } else {
                literal.append(character);
                index++;
            }
        }
        literals.add(literal.toString());
        final int[] indices = new int[placeholderIndices.size()];
        for (int occurrence = 0; occurrence < placeholderIndices.size(); occurrence++) {
            indices[occurrence] = placeholderIndices.get(occurrence);
        }
        return new Parsed(pattern, literals.toArray(String[]::new), indices, names.toArray(String[]::new));
    }

    /**
     * Builds a bounded exception message identifying the first invalid position where possible.
     *
     * @param pattern the invalid pattern
     * @return an actionable grammar exception
     */
    @NotNull
    private static IllegalArgumentException invalidPattern(@NotNull final String pattern) {
        if (pattern.length() > MAX_PATTERN_LENGTH) {
            return new IllegalArgumentException(
                    "message pattern length " + pattern.length() + " exceeds " + MAX_PATTERN_LENGTH);
        }
        int index = 0;
        int distinctNames = 0;
        final List<String> names = new ArrayList<>();
        while (index < pattern.length()) {
            final char character = pattern.charAt(index);
            if (character == '{') {
                if (index + 1 < pattern.length() && pattern.charAt(index + 1) == '{') {
                    index += 2;
                    continue;
                }
                final int opening = index;
                index++;
                final int nameStart = index;
                while (index < pattern.length() && pattern.charAt(index) != '}') {
                    final char nameCharacter = pattern.charAt(index);
                    if (!isNameCharacter(nameCharacter, index == nameStart)) {
                        return new IllegalArgumentException(
                                "invalid placeholder character at index " + index + ": " + describe(nameCharacter));
                    }
                    if (index - nameStart >= MAX_NAME_LENGTH) {
                        return new IllegalArgumentException(
                                "placeholder name at index " + nameStart + " exceeds " + MAX_NAME_LENGTH);
                    }
                    index++;
                }
                if (index == nameStart) {
                    return new IllegalArgumentException("empty placeholder at index " + opening);
                }
                if (index == pattern.length()) {
                    return new IllegalArgumentException("unterminated placeholder at index " + opening);
                }
                final String name = pattern.substring(nameStart, index);
                if (!names.contains(name)) {
                    names.add(name);
                    distinctNames++;
                    if (distinctNames > MAX_NAMES) {
                        return new IllegalArgumentException(
                                "message pattern has more than " + MAX_NAMES + " distinct placeholders");
                    }
                }
                index++;
            } else if (character == '}') {
                if (index + 1 < pattern.length() && pattern.charAt(index + 1) == '}') {
                    index += 2;
                } else {
                    return new IllegalArgumentException("unmatched '}' at index " + index);
                }
            } else {
                index++;
            }
        }
        return new IllegalArgumentException("invalid message pattern");
    }

    /**
     * Reports whether a character is legal at one position of a placeholder name.
     *
     * @param character the UTF-16 unit to test
     * @param first whether the unit begins the name
     * @return {@code true} for an ASCII letter initially and an ASCII letter, digit or underscore afterwards
     */
    @Contract(pure = true)
    private static boolean isNameCharacter(final char character, final boolean first) {
        final boolean letter = (character >= 'A' && character <= 'Z')
                || (character >= 'a' && character <= 'z');
        return letter || (!first && ((character >= '0' && character <= '9') || character == '_'));
    }

    /**
     * Formats one invalid UTF-16 unit without introducing control characters into an exception message.
     *
     * @param character the invalid unit
     * @return a quoted printable unit or an upper-case Unicode escape
     */
    @NotNull
    private static String describe(final char character) {
        if (character >= 0x20 && character < 0x7f) {
            return "'" + character + "'";
        }
        return String.format("U+%04X", (int) character);
    }

    /**
     * Carries one internal parse result whose arrays are consumed without escaping to public API.
     *
     * <p>The parser creates every array and does not expose the result outside the diagnostic implementation. The
     * public template value copies all arrays before retaining them.
     *
     * @param pattern the original pattern with escapes intact
     * @param literals the unescaped literal segments
     * @param placeholderIndex indices into {@code names} for placeholder occurrences
     * @param names distinct placeholder names in first-appearance order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ArrayRecordComponent")
    public record Parsed(@NotNull String pattern, @NotNull String[] literals, @NotNull int[] placeholderIndex,
                         @NotNull String[] names) {

        /**
         * Checks the parser's internal construction contract.
         *
         * @throws NullPointerException if any component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Parsed {
            Objects.requireNonNull(pattern, "pattern");
            Objects.requireNonNull(literals, "literals");
            Objects.requireNonNull(placeholderIndex, "placeholderIndex");
            Objects.requireNonNull(names, "names");
        }
    }
}
