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

package de.splatgames.aether.nodes.diagnostic.render.internal;

import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Applies deterministic sentence casing to already sanitized prose-renderer text.
 *
 * <p>Only ASCII spaces are treated as surrounding whitespace because message sanitization has already converted
 * terminal-breaking whitespace. Capitalization changes only the first non-space code point when it has a simple
 * one-code-point uppercase mapping. In particular, {@code ß} remains unchanged. Every operation is linear in the
 * UTF-16 length and uses no locale-dependent conversion.
 *
 * <p>The stateless operations are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextSanitizer
 */
@ApiStatus.Internal
public final class ProseText {

    /**
     * Prevents construction of the stateless sentence-rules holder.
     *
     * @throws AssertionError always
     */
    private ProseText() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns a capitalized, period-terminated sentence without trailing spaces.
     *
     * <p>An empty or all-space value becomes the empty string. Existing {@code .}, {@code ?}, {@code !} and
     * {@code :} terminators are retained.
     *
     * @param text already sanitized prose text
     * @return sentence-cased text, or the empty string
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String sentence(@NotNull final String text) {
        return sentence(text, '.');
    }

    /**
     * Returns a capitalized sentence with the selected fallback terminator and no trailing spaces.
     *
     * <p>An empty or all-space value becomes the empty string. A recognized existing terminator takes precedence over
     * {@code terminator}; the supplied character is appended only when the stripped text has no recognized terminator.
     *
     * @param text already sanitized prose text
     * @param terminator character appended when the text is not already terminated
     * @return sentence-cased text, or the empty string
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String sentence(@NotNull final String text, final char terminator) {
        Objects.requireNonNull(text, "text");
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == ' ') {
            end--;
        }
        if (end == 0) {
            return "";
        }
        final String stripped = end == text.length() ? text : text.substring(0, end);
        final String capitalized = capitalize(stripped);
        if (terminated(capitalized)) {
            return capitalized;
        }
        return capitalized + terminator;
    }

    /**
     * Uppercases the first non-space code point when it has a simple lower-to-upper mapping.
     *
     * <p>{@link Character#toUpperCase(int)} is locale-independent and maps one code point to one code point. Characters
     * requiring a multi-code-point uppercase expansion therefore stay unchanged. Leading spaces and all later text are
     * preserved verbatim.
     *
     * @param text text whose first non-space code point may be changed
     * @return the unchanged input or a string with one uppercase code point
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String capitalize(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        int index = 0;
        while (index < text.length() && text.charAt(index) == ' ') {
            index++;
        }
        if (index == text.length()) {
            return text;
        }
        final int codePoint = text.codePointAt(index);
        if (!Character.isLowerCase(codePoint)) {
            return text;
        }
        final int uppercase = Character.toUpperCase(codePoint);
        if (uppercase == codePoint) {
            return text;
        }
        final StringBuilder result = new StringBuilder(text.length()
                - Character.charCount(codePoint) + Character.charCount(uppercase));
        result.append(text, 0, index);
        result.appendCodePoint(uppercase);
        result.append(text, index + Character.charCount(codePoint), text.length());
        return result.toString();
    }

    /**
     * Reports whether the last non-space code point is a recognized sentence terminator.
     *
     * @param text already sanitized text to inspect
     * @return {@code true} exactly when the last non-space code point is {@code .}, {@code ?}, {@code !} or {@code :}
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    public static boolean terminated(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == ' ') {
            end--;
        }
        return end > 0 && terminates(text.codePointBefore(end));
    }

    /**
     * Reports whether one code point terminates prose without an added period.
     *
     * @param codePoint code point to classify
     * @return {@code true} exactly for {@code .}, {@code ?}, {@code !} and {@code :}
     */
    @Contract(pure = true)
    public static boolean terminates(final int codePoint) {
        return codePoint == '.' || codePoint == '?' || codePoint == '!' || codePoint == ':';
    }
}
