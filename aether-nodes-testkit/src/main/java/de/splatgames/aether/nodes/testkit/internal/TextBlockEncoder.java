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

package de.splatgames.aether.nodes.testkit.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Encodes normalized snapshot text as a Java string literal or text block.
 *
 * <p>The encoder defeats text-block incidental-indentation and trailing-whitespace processing explicitly. Non-empty
 * content is indented four columns beyond the call line. Quote runs cannot close the block, and backslashes after
 * unpaired high surrogates use fixed-width octal escapes. Characters that javac would strip at the end of a physical
 * line are protected by escapes or a line continuation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TextBlockEncoder {

    /**
     * Upper-case digits used for unpaired-surrogate escapes.
     */
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Indentation added inside the caller's own indentation.
     */
    private static final String CONTENT_INDENT = "    ";

    /**
     * Prevents utility-class instantiation.
     */
    private TextBlockEncoder() {
    }

    /**
     * Encodes text using the source file's indentation and physical line separator.
     *
     * <p>Empty text uses the ordinary literal {@code ""}. Every non-empty input must already have a final line feed;
     * that line feed is represented by the text block's final content-line terminator.
     *
     * @param text empty or final-line-feed-terminated snapshot text
     * @param indentation leading spaces and tabs of the source line containing the expectation
     * @param lineSeparator physical source separator, either {@code "\n"} or {@code "\r\n"}
     * @return one complete Java string literal
     * @throws NullPointerException if any argument is {@code null}
     * @throws IllegalArgumentException if the text, indentation or line separator violates its stated constraint
     * @see JavaLiteralLocator#decode(String)
     */
    @NotNull
    @Contract(pure = true)
    public static String encode(@NotNull final String text,
            @NotNull final String indentation,
            @NotNull final String lineSeparator) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(indentation, "indentation");
        Objects.requireNonNull(lineSeparator, "lineSeparator");
        if (!text.isEmpty() && !text.endsWith("\n")) {
            throw new IllegalArgumentException("text must be empty or end with a line feed");
        }
        if (!isIndentation(indentation)) {
            throw new IllegalArgumentException("indentation must contain only spaces and tabs");
        }
        if (!"\n".equals(lineSeparator) && !"\r\n".equals(lineSeparator)) {
            throw new IllegalArgumentException("lineSeparator must be LF or CRLF");
        }
        if (text.isEmpty()) {
            return "\"\"";
        }

        final StringBuilder result = new StringBuilder(text.length() + indentation.length() + 32);
        result.append("\"\"\"").append(lineSeparator);
        int start = 0;
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == '\n') {
                if (index != start) {
                    result.append(indentation).append(CONTENT_INDENT);
                    result.append(escapeLine(text.substring(start, index)));
                }
                result.append(lineSeparator);
                start = index + 1;
            }
        }
        result.append(indentation).append(CONTENT_INDENT).append("\"\"\"");
        return result.toString();
    }

    /**
     * Tests whether a source indentation contains only characters javac permits before a text-block line.
     *
     * @param indentation the indentation to inspect
     * @return {@code true} when every unit is an ordinary space or tab
     */
    private static boolean isIndentation(@NotNull final String indentation) {
        for (int index = 0; index < indentation.length(); index++) {
            final char unit = indentation.charAt(index);
            if (unit != ' ' && unit != '\t') {
                return false;
            }
        }
        return true;
    }

    /**
     * Encodes one logical content line without its terminating line feed.
     *
     * @param line the line to encode
     * @return escaped physical-line content
     */
    @NotNull
    private static String escapeLine(@NotNull final String line) {
        final StringBuilder result = new StringBuilder(line.length() + 8);
        int quoteRun = 0;
        boolean afterUnpairedHighSurrogate = false;
        for (int index = 0; index < line.length(); index++) {
            final char unit = line.charAt(index);
            if (unit == '"') {
                if (quoteRun == 2) {
                    result.append('\\').append('"');
                    quoteRun = 0;
                } else {
                    result.append('"');
                    quoteRun++;
                }
                afterUnpairedHighSurrogate = false;
            } else {
                quoteRun = 0;
                if (unit == '\\') {
                    if (afterUnpairedHighSurrogate) {
                        // Octal avoids Unicode-escape eligibility changes after an unpaired surrogate.
                        result.append("\\134");
                    } else {
                        result.append("\\\\");
                    }
                } else if (unit == '\t') {
                    result.append("\\t");
                    afterUnpairedHighSurrogate = false;
                } else if (unit == '\r') {
                    result.append("\\r");
                    afterUnpairedHighSurrogate = false;
                } else if (unit < 0x0020) {
                    appendOctal(result, unit);
                    afterUnpairedHighSurrogate = false;
                } else if (Character.isHighSurrogate(unit) && index + 1 < line.length()
                        && Character.isLowSurrogate(line.charAt(index + 1))) {
                    result.append(unit).append(line.charAt(index + 1));
                    index++;
                    afterUnpairedHighSurrogate = false;
                } else if (Character.isSurrogate(unit)) {
                    appendUnicode(result, unit);
                    afterUnpairedHighSurrogate = Character.isHighSurrogate(unit);
                } else {
                    result.append(unit);
                    afterUnpairedHighSurrogate = false;
                }
            }
        }
        if (!result.isEmpty() && result.charAt(result.length() - 1) == ' ') {
            result.setLength(result.length() - 1);
            result.append("\\s");
        }
        if (!result.isEmpty() && Character.isWhitespace(result.charAt(result.length() - 1))) {
            result.append("\\n\\");
        }
        return result.toString();
    }

    /**
     * Appends a three-digit octal escape, preventing following digits from extending it.
     *
     * @param destination the destination builder
     * @param unit a control unit from U+0000 through U+001F
     */
    private static void appendOctal(@NotNull final StringBuilder destination, final char unit) {
        destination.append('\\');
        destination.append((char) ('0' + ((unit >>> 6) & 0x07)));
        destination.append((char) ('0' + ((unit >>> 3) & 0x07)));
        destination.append((char) ('0' + (unit & 0x07)));
    }

    /**
     * Appends a four-digit Java Unicode escape for one unpaired surrogate.
     *
     * @param destination the destination builder
     * @param unit the unpaired surrogate unit
     */
    private static void appendUnicode(@NotNull final StringBuilder destination, final char unit) {
        destination.append("\\u");
        destination.append(HEX[(unit >>> 12) & 0x0F]);
        destination.append(HEX[(unit >>> 8) & 0x0F]);
        destination.append(HEX[(unit >>> 4) & 0x0F]);
        destination.append(HEX[unit & 0x0F]);
    }
}
