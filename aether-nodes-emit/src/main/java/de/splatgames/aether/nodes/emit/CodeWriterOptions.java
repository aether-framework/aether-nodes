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

package de.splatgames.aether.nodes.emit;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Configures indentation, line endings and output size for a {@link CodeWriter}.
 *
 * <h2>Defaults</h2>
 * The shared default uses four spaces per indentation level, LF line endings and a maximum generated length of
 * {@code 1073741824} UTF-16 code units. An empty indentation unit disables indentation. A configured unit may contain
 * only spaces and tabs and may contain at most {@link #MAX_INDENT_UNIT_LENGTH} code units. The line separator is either
 * LF or CRLF.
 *
 * <h2>Limits</h2>
 * The JVM's practical maximum array length is {@link Integer#MAX_VALUE} minus eight. A small heap can therefore report
 * {@link OutOfMemoryError} before a configured maximum is reached.
 *
 * <h2>Value semantics and thread safety</h2>
 * Every {@code with} method returns a new immutable instance, including when the requested value is unchanged. Equality
 * and hashing include all three options. Instances are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeWriter#create(CodeWriterOptions)
 */
public final class CodeWriterOptions {

    /**
     * Maximum number of UTF-16 code units in one indentation unit.
     */
    public static final int MAX_INDENT_UNIT_LENGTH = 256;

    /**
     * Default maximum generated text length in UTF-16 code units.
     */
    private static final int DEFAULT_MAX_LENGTH = 1_073_741_824;

    /**
     * Shared immutable option set.
     */
    @NotNull
    private static final CodeWriterOptions DEFAULTS = new CodeWriterOptions("    ", "\n", DEFAULT_MAX_LENGTH);

    /**
     * String emitted once for each indentation level.
     */
    @NotNull
    private final String indentUnit;

    /**
     * Normalized separator emitted for every input line ending.
     */
    @NotNull
    private final String lineSeparator;

    /**
     * Atomic upper bound for the generated text length.
     */
    private final int maxLength;

    /**
     * Creates one already validated immutable option value.
     *
     * @param indentUnit the spaces-and-tabs indentation unit
     * @param lineSeparator the LF or CRLF separator
     * @param maxLength the positive generated-text limit
     */
    private CodeWriterOptions(@NotNull final String indentUnit, @NotNull final String lineSeparator,
                              final int maxLength) {
        this.indentUnit = indentUnit;
        this.lineSeparator = lineSeparator;
        this.maxLength = maxLength;
    }

    /**
     * Returns the shared default option set.
     *
     * @return four spaces, LF and a limit of {@code 1073741824} code units
     */
    @NotNull
    @Contract(pure = true)
    public static CodeWriterOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns options with a new indentation unit.
     *
     * <p>An empty string disables indentation. Every non-empty unit contains only U+0020 SPACE and U+0009 TAB.
     *
     * @param unit the indentation text emitted once per level
     * @return a new immutable option value
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalArgumentException if {@code unit} exceeds {@link #MAX_INDENT_UNIT_LENGTH} code units or contains a
     *         character other than space or tab
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CodeWriterOptions withIndentUnit(@NotNull final String unit) {
        Objects.requireNonNull(unit, "unit");
        if (unit.length() > MAX_INDENT_UNIT_LENGTH) {
            throw new IllegalArgumentException(
                    "indentation unit length must not exceed " + MAX_INDENT_UNIT_LENGTH + ": " + unit.length());
        }
        for (int index = 0; index < unit.length(); index++) {
            final char character = unit.charAt(index);
            if (character != ' ' && character != '\t') {
                throw new IllegalArgumentException(
                        "indentation unit contains unsupported character U+" + hex4(character) + " at index " + index);
            }
        }
        return new CodeWriterOptions(unit, this.lineSeparator, this.maxLength);
    }

    /**
     * Returns options with a normalized output line separator.
     *
     * @param separator either LF ({@code "\n"}) or CRLF ({@code "\r\n"})
     * @return a new immutable option value
     * @throws NullPointerException if {@code separator} is {@code null}
     * @throws IllegalArgumentException if {@code separator} is neither LF nor CRLF
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CodeWriterOptions withLineSeparator(@NotNull final String separator) {
        Objects.requireNonNull(separator, "separator");
        if (!separator.equals("\n") && !separator.equals("\r\n")) {
            throw new IllegalArgumentException(
                    "line separator must be \\n or \\r\\n, not \"" + escape(separator) + "\"");
        }
        return new CodeWriterOptions(this.indentUnit, separator, this.maxLength);
    }

    /**
     * Returns options with an atomic maximum generated-text length.
     *
     * @param chars the positive maximum number of UTF-16 code units
     * @return a new immutable option value
     * @throws IllegalArgumentException if {@code chars} is less than one
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CodeWriterOptions withMaxLength(@Range(from = 1, to = Integer.MAX_VALUE) final int chars) {
        if (chars < 1) {
            throw new IllegalArgumentException("maximum length must be at least 1: " + chars);
        }
        return new CodeWriterOptions(this.indentUnit, this.lineSeparator, chars);
    }

    /**
     * Returns the spaces-and-tabs text emitted for one indentation level.
     *
     * @return the indentation unit, possibly empty
     */
    @NotNull
    @Contract(pure = true)
    public String indentUnit() {
        return this.indentUnit;
    }

    /**
     * Returns the normalized output line separator.
     *
     * @return LF or CRLF
     */
    @NotNull
    @Contract(pure = true)
    public String lineSeparator() {
        return this.lineSeparator;
    }

    /**
     * Returns the atomic generated-text length limit.
     *
     * @return the positive maximum number of UTF-16 code units
     */
    @Contract(pure = true)
    public @Range(from = 1, to = Integer.MAX_VALUE) int maxLength() {
        return this.maxLength;
    }

    /**
     * Compares all configured values.
     *
     * @param other the object to compare
     * @return {@code true} when {@code other} is an option value with equal fields
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final CodeWriterOptions options
                && this.maxLength == options.maxLength
                && this.indentUnit.equals(options.indentUnit)
                && this.lineSeparator.equals(options.lineSeparator));
    }

    /**
     * Returns a hash over all configured values.
     *
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return Objects.hash(this.indentUnit, this.lineSeparator, this.maxLength);
    }

    /**
     * Returns all values with tab, CR and LF escaped.
     *
     * @return a bounded value summary
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "CodeWriterOptions[indentUnit=\"" + escape(this.indentUnit)
                + "\", lineSeparator=\"" + escape(this.lineSeparator)
                + "\", maxLength=" + this.maxLength + "]";
    }

    /**
     * Escapes control characters used by the option grammar.
     *
     * @param text the validated option string
     * @return an escaped representation without surrounding quotes
     */
    @NotNull
    private static String escape(@NotNull final String text) {
        final StringBuilder result = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            switch (character) {
                case '\t' -> result.append("\\t");
                case '\r' -> result.append("\\r");
                case '\n' -> result.append("\\n");
                case '"' -> result.append("\\\"");
                case '\\' -> result.append("\\\\");
                default -> result.append(character);
            }
        }
        return result.toString();
    }

    /**
     * Formats one UTF-16 code unit as four upper-case hexadecimal digits.
     *
     * @param character the code unit to format
     * @return exactly four hexadecimal digits
     */
    @NotNull
    private static String hex4(final char character) {
        final String digits = "0123456789ABCDEF";
        return new String(new char[]{
                digits.charAt((character >>> 12) & 0xF),
                digits.charAt((character >>> 8) & 0xF),
                digits.charAt((character >>> 4) & 0xF),
                digits.charAt(character & 0xF)
        });
    }
}
