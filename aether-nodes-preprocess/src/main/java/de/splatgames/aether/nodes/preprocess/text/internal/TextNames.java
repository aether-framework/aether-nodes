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

package de.splatgames.aether.nodes.preprocess.text.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Defines the ASCII name grammars, horizontal spacing, and delimiter validation shared by the text engine.
 *
 * <p>Centralizing these predicates prevents handlers, scanners, and builders from accepting subtly different names.
 * Syntax strings reject unpaired surrogates so every match begins and ends at a code-point boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TextNames {

    /**
     * Prevents construction of the stateless grammar utility.
     */
    private TextNames() {
    }

    /**
     * Reports whether the complete value is a text macro name.
     *
     * @param value the candidate value
     * @return {@code true} for {@code [A-Za-z_][A-Za-z0-9_.-]*}
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isMacroName(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        if (value.isEmpty() || !isMacroNameStart(value.charAt(0))) {
            return false;
        }
        for (int index = 1; index < value.length(); index++) {
            if (!isMacroNamePart(value.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether the complete value is a directive name.
     *
     * @param value the candidate value
     * @return {@code true} for {@code [A-Za-z_][A-Za-z0-9_]*}
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isDirectiveName(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        if (value.isEmpty() || !isMacroNameStart(value.charAt(0))) {
            return false;
        }
        for (int index = 1; index < value.length(); index++) {
            if (!isDirectiveNamePart(value.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a UTF-16 code unit can start an ASCII macro or directive name.
     *
     * @param value the code unit to classify
     * @return {@code true} for an ASCII letter or underscore
     */
    @Contract(pure = true)
    public static boolean isMacroNameStart(final char value) {
        return value >= 'A' && value <= 'Z' || value >= 'a' && value <= 'z' || value == '_';
    }

    /**
     * Reports whether a UTF-16 code unit can continue a macro name.
     *
     * @param value the code unit to classify
     * @return {@code true} for an ASCII letter, digit, underscore, dot, or hyphen
     */
    @Contract(pure = true)
    public static boolean isMacroNamePart(final char value) {
        return isDirectiveNamePart(value) || value == '.' || value == '-';
    }

    /**
     * Reports whether a UTF-16 code unit can continue a directive name.
     *
     * @param value the code unit to classify
     * @return {@code true} for an ASCII letter, digit, or underscore
     */
    @Contract(pure = true)
    public static boolean isDirectiveNamePart(final char value) {
        return isMacroNameStart(value) || value >= '0' && value <= '9';
    }

    /**
     * Reports whether a code unit is horizontal space in text preprocessing grammars.
     *
     * @param value the code unit to classify
     * @return {@code true} only for U+0020 or U+0009
     */
    @Contract(pure = true)
    public static boolean isHorizontalSpace(final char value) {
        return value == ' ' || value == '\t';
    }

    /**
     * Returns the first non-horizontal-space offset in a bounded range.
     *
     * @param text the scanned text
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @return an offset in {@code [start, end]}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if the range is invalid
     */
    public static int trimStart(@NotNull final String text, final int start, final int end) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        int result = start;
        while (result < end && isHorizontalSpace(text.charAt(result))) {
            result++;
        }
        return result;
    }

    /**
     * Returns the offset after the last non-horizontal-space code unit in a bounded range.
     *
     * @param text the scanned text
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @return an offset in {@code [start, end]}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if the range is invalid
     */
    public static int trimEnd(@NotNull final String text, final int start, final int end) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        int result = end;
        while (result > start && isHorizontalSpace(text.charAt(result - 1))) {
            result--;
        }
        return result;
    }

    /**
     * Validates a non-empty, single-line, code-point-aligned syntax string.
     *
     * @param name the configuration component name used in failures
     * @param value the syntax string to validate
     * @return the validated input value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code value} is empty, contains a line terminator or unpaired surrogate,
     *         starts with a low surrogate, or ends with a high surrogate
     */
    @NotNull
    public static String requireSyntaxString(@NotNull final String name, @NotNull final String value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, name);
        if (value.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be empty");
        }
        for (int index = 0; index < value.length(); index++) {
            final char current = value.charAt(index);
            if (current == '\n' || current == '\r') {
                throw new IllegalArgumentException(name + " must not contain a line terminator");
            }
            if (Character.isHighSurrogate(current)) {
                if (index + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(index + 1))) {
                    throw new IllegalArgumentException(name + " contains an unpaired high surrogate at " + index);
                }
                index++;
            } else if (Character.isLowSurrogate(current)) {
                throw new IllegalArgumentException(name + " contains an unpaired low surrogate at " + index);
            }
        }
        return value;
    }

    /**
     * Validates and returns a macro name.
     *
     * @param name the configuration component name used in failures
     * @param value the candidate name
     * @return the validated value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code value} is not a macro name
     */
    @NotNull
    public static String requireMacroName(@NotNull final String name, @NotNull final String value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, name);
        if (!isMacroName(value)) {
            throw new IllegalArgumentException(name + " is not a macro name: " + value);
        }
        return value;
    }

    /**
     * Validates and returns a directive name.
     *
     * @param name the configuration component name used in failures
     * @param value the candidate name
     * @return the validated value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code value} is not a directive name
     */
    @NotNull
    public static String requireDirectiveName(@NotNull final String name, @NotNull final String value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, name);
        if (!isDirectiveName(value)) {
            throw new IllegalArgumentException(name + " is not a directive name: " + value);
        }
        return value;
    }
}
