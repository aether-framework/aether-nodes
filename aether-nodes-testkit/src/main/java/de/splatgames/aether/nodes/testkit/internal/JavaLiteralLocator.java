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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Locates and decodes the literal argument of an {@code expect(...)} call on a reported source line.
 *
 * <p>The lexer recognizes only the Java token distinctions needed for safe source rewriting. It still scans from the
 * beginning of the file so comments, strings and text blocks that cross the reported line cannot create false calls.
 * Unicode escapes are intentionally not translated while locating; decoding the chosen token performs that translation
 * and the updater verifies its value against the running test before writing.
 *
 * <h2>Limits and thread safety</h2>
 * Instances are immutable and thread-safe. Work and storage are linear in source length; the source updater imposes the
 * external file-size limit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class JavaLiteralLocator {

    /**
     * Original source whose UTF-16 offsets define every token.
     */
    private final String source;

    /**
     * Significant tokens in source order.
     */
    private final List<Token> tokens;

    /**
     * UTF-16 offset of each one-based line's first unit.
     */
    private final int[] lineStarts;

    /**
     * Stores one completed lexical scan.
     *
     * @param source original source text
     * @param tokens significant tokens in source order
     * @param lineStarts offsets of line starts
     */
    private JavaLiteralLocator(@NotNull final String source,
            @NotNull final List<Token> tokens,
            @NotNull final int[] lineStarts) {
        this.source = source;
        this.tokens = List.copyOf(tokens);
        this.lineStarts = lineStarts;
    }

    /**
     * Scans a complete Java source string once for significant tokens and source lines.
     *
     * <p>An unterminated block comment, ordinary string or text block ends tokenization. This makes malformed source
     * simply hide later candidates rather than surfacing an unrelated parser exception.
     *
     * @param source complete Java source text
     * @return an immutable locator over {@code source}
     * @throws NullPointerException if {@code source} is {@code null}
     */
    @NotNull
    public static JavaLiteralLocator of(@NotNull final String source) {
        Objects.requireNonNull(source, "source");
        return new JavaLiteralLocator(source, lex(source), findLineStarts(source));
    }

    /**
     * Locates the sole direct literal argument of {@code expect(} whose opening parenthesis starts on a source line.
     *
     * <p>The identifier may be qualified, comments may surround the literal, and the identifier and parenthesis may be
     * on different lines. There must be exactly one candidate parenthesis on the selected line and exactly one string
     * literal or text block between it and its closing parenthesis.
     *
     * @param line one-based line reported by the call-site frame
     * @return UTF-16 replacement offsets, source indentation and decoded literal value
     * @throws IllegalArgumentException if {@code line} is less than one
     * @throws IllegalStateException if the line does not exist or does not contain one safely rewritable expectation
     */
    @NotNull
    public Location locate(@Range(from = 1, to = Integer.MAX_VALUE) final int line) {
        if (line < 1) {
            throw new IllegalArgumentException("line must be positive: " + line);
        }
        if (line > this.lineStarts.length) {
            throw new IllegalStateException("line " + line + " does not exist");
        }
        int candidateIndex = -1;
        for (int index = 1; index < this.tokens.size(); index++) {
            final Token token = this.tokens.get(index);
            final Token previous = this.tokens.get(index - 1);
            if (token.kind() == TokenKind.LPAREN
                    && lineOf(token.start()) == line
                    && previous.kind() == TokenKind.IDENT
                    && "expect".equals(this.source.substring(previous.start(), previous.end()))) {
                if (candidateIndex >= 0) {
                    throw new IllegalStateException("two expectations on one line cannot be updated");
                }
                candidateIndex = index;
            }
        }
        if (candidateIndex < 0) {
            throw new IllegalStateException("no call to expect( found on line " + line);
        }
        if (candidateIndex + 1 >= this.tokens.size()) {
            throw new IllegalStateException("the expected value is not a string literal or text block");
        }
        final Token literal = this.tokens.get(candidateIndex + 1);
        if (literal.kind() != TokenKind.STRING && literal.kind() != TokenKind.TEXT_BLOCK) {
            throw new IllegalStateException("the expected value is not a string literal or text block");
        }
        if (candidateIndex + 2 >= this.tokens.size()
                || this.tokens.get(candidateIndex + 2).kind() != TokenKind.RPAREN) {
            throw new IllegalStateException("the expected value is not a single literal");
        }
        final String value;
        try {
            value = decode(this.source.substring(literal.start(), literal.end()));
        } catch (final IllegalArgumentException exception) {
            throw new IllegalStateException("the literal cannot be decoded: " + exception.getMessage(), exception);
        }
        final int lineStart = this.lineStarts[line - 1];
        int indentationEnd = lineStart;
        while (indentationEnd < this.source.length()) {
            final char unit = this.source.charAt(indentationEnd);
            if (unit != ' ' && unit != '\t') {
                break;
            }
            indentationEnd++;
        }
        return new Location(
                literal.start(),
                literal.end(),
                this.source.substring(lineStart, indentationEnd),
                value);
    }

    /**
     * Decodes exactly one Java ordinary string literal or text block using javac-compatible preprocessing.
     *
     * <p>Unicode escapes are translated before literal recognition. Text blocks normalize raw line endings, apply
     * {@link String#stripIndent()}, and then apply {@link String#translateEscapes()}; ordinary strings reject raw line
     * terminators and apply escape translation directly.
     *
     * @param literal complete source spelling of one string literal or text block
     * @return the Java string value represented by {@code literal}
     * @throws NullPointerException if {@code literal} is {@code null}
     * @throws IllegalArgumentException if the input is not exactly one decodable literal
     */
    @NotNull
    public static String decode(@NotNull final String literal) {
        Objects.requireNonNull(literal, "literal");
        final String translated = translateUnicodeEscapes(literal);
        if (translated.startsWith("\"\"\"")) {
            return decodeTextBlock(translated);
        }
        return decodeOrdinaryString(translated);
    }

    /**
     * Finds a token's one-based line by binary search over immutable line starts.
     *
     * @param offset token start offset
     * @return one-based source line
     */
    private int lineOf(final int offset) {
        final int found = Arrays.binarySearch(this.lineStarts, offset);
        return found >= 0 ? found + 1 : -found - 1;
    }

    /**
     * Lexes only token distinctions relevant to locating an expectation.
     *
     * @param source complete source text
     * @return significant tokens in source order
     */
    @NotNull
    private static List<Token> lex(@NotNull final String source) {
        final List<Token> result = new ArrayList<>();
        int index = 0;
        while (index < source.length()) {
            final int codePoint = source.codePointAt(index);
            if (Character.isWhitespace(codePoint)) {
                index += Character.charCount(codePoint);
                continue;
            }
            if (source.charAt(index) == '/' && index + 1 < source.length()) {
                final char next = source.charAt(index + 1);
                if (next == '/') {
                    index += 2;
                    while (index < source.length() && !isLineTerminator(source.charAt(index))) {
                        index++;
                    }
                    continue;
                }
                if (next == '*') {
                    final int end = source.indexOf("*/", index + 2);
                    if (end < 0) {
                        return result;
                    }
                    index = end + 2;
                    continue;
                }
            }
            if (Character.isJavaIdentifierStart(codePoint)) {
                final int start = index;
                index += Character.charCount(codePoint);
                while (index < source.length()) {
                    final int part = source.codePointAt(index);
                    if (!Character.isJavaIdentifierPart(part)) {
                        break;
                    }
                    index += Character.charCount(part);
                }
                result.add(new Token(TokenKind.IDENT, start, index));
                continue;
            }
            final char unit = source.charAt(index);
            if (unit == '(') {
                result.add(new Token(TokenKind.LPAREN, index, index + 1));
                index++;
            } else if (unit == ')') {
                result.add(new Token(TokenKind.RPAREN, index, index + 1));
                index++;
            } else if (unit == '\'') {
                final int end = scanCharacterLiteral(source, index);
                result.add(new Token(TokenKind.OTHER, index, end));
                index = end;
            } else if (unit == '"') {
                final boolean textBlock = index + 2 < source.length()
                        && source.charAt(index + 1) == '"'
                        && source.charAt(index + 2) == '"';
                final int end = textBlock
                        ? scanTextBlock(source, index)
                        : scanOrdinaryString(source, index);
                if (end < 0) {
                    return result;
                }
                result.add(new Token(textBlock ? TokenKind.TEXT_BLOCK : TokenKind.STRING, index, end));
                index = end;
            } else {
                final int end = index + Character.charCount(codePoint);
                result.add(new Token(TokenKind.OTHER, index, end));
                index = end;
            }
        }
        return result;
    }

    /**
     * Scans a character literal or its malformed prefix without hiding tokens on later lines.
     *
     * @param source complete source text
     * @param start opening apostrophe offset
     * @return offset immediately after the token prefix
     */
    private static int scanCharacterLiteral(@NotNull final String source, final int start) {
        int index = start + 1;
        while (index < source.length()) {
            final char unit = source.charAt(index);
            if (isLineTerminator(unit)) {
                return index;
            }
            if (unit == '\\') {
                if (index + 1 < source.length() && isLineTerminator(source.charAt(index + 1))) {
                    return index + 1;
                }
                index = skipEscapedUnit(source, index);
            } else if (unit == '\'') {
                return index + 1;
            } else {
                index++;
            }
        }
        return index;
    }

    /**
     * Scans an ordinary literal and returns failure for a raw line ending or missing delimiter.
     *
     * @param source complete source text
     * @param start opening quote offset
     * @return exclusive token end, or {@code -1} when tokenization must stop
     */
    private static int scanOrdinaryString(@NotNull final String source, final int start) {
        int index = start + 1;
        while (index < source.length()) {
            final char unit = source.charAt(index);
            if (isLineTerminator(unit)) {
                return -1;
            }
            if (unit == '\\') {
                if (index + 1 < source.length() && isLineTerminator(source.charAt(index + 1))) {
                    return -1;
                }
                index = skipEscapedUnit(source, index);
            } else if (unit == '"') {
                return index + 1;
            } else {
                index++;
            }
        }
        return -1;
    }

    /**
     * Scans a text block after validating the mandatory opening line terminator.
     *
     * @param source complete source text
     * @param start opening delimiter offset
     * @return exclusive token end, or {@code -1} when tokenization must stop
     */
    private static int scanTextBlock(@NotNull final String source, final int start) {
        int index = start + 3;
        while (index < source.length()) {
            final char unit = source.charAt(index);
            if (unit != ' ' && unit != '\t' && unit != '\f') {
                break;
            }
            index++;
        }
        index = skipRequiredLineTerminator(source, index);
        if (index < 0) {
            return -1;
        }
        while (index < source.length()) {
            if (source.charAt(index) == '\\') {
                index = skipEscapedUnit(source, index);
            } else if (index + 2 < source.length()
                    && source.charAt(index) == '"'
                    && source.charAt(index + 1) == '"'
                    && source.charAt(index + 2) == '"') {
                return index + 3;
            } else {
                index++;
            }
        }
        return -1;
    }

    /**
     * Skips a backslash and the following unit, treating CRLF as one escaped line terminator.
     *
     * @param source complete source text
     * @param slash backslash offset
     * @return the first offset after the escaped unit
     */
    private static int skipEscapedUnit(@NotNull final String source, final int slash) {
        if (slash + 1 >= source.length()) {
            return source.length();
        }
        if (source.charAt(slash + 1) == '\r' && slash + 2 < source.length()
                && source.charAt(slash + 2) == '\n') {
            return slash + 3;
        }
        return slash + 2;
    }

    /**
     * Computes line starts for LF, CR and CRLF without treating other Unicode separators as source lines.
     *
     * @param source complete source text
     * @return an array containing at least offset zero
     */
    @NotNull
    private static int[] findLineStarts(@NotNull final String source) {
        final List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int index = 0; index < source.length(); index++) {
            final char unit = source.charAt(index);
            if (unit == '\r') {
                if (index + 1 < source.length() && source.charAt(index + 1) == '\n') {
                    index++;
                }
                starts.add(index + 1);
            } else if (unit == '\n') {
                starts.add(index + 1);
            }
        }
        final int[] result = new int[starts.size()];
        for (int index = 0; index < starts.size(); index++) {
            result[index] = starts.get(index);
        }
        return result;
    }

    /**
     * Applies Java Unicode-escape eligibility before literal token interpretation.
     *
     * @param text raw source spelling
     * @return translated source spelling
     * @throws IllegalArgumentException if an eligible Unicode escape is incomplete or malformed
     */
    @NotNull
    private static String translateUnicodeEscapes(@NotNull final String text) {
        final StringBuilder result = new StringBuilder(text.length());
        boolean wasBackslash = false;
        boolean wasUnicodeEscape = false;
        int index = 0;
        while (index < text.length()) {
            final UnicodeInput input = nextUnicodeInput(text, index, wasBackslash, wasUnicodeEscape);
            result.append(input.unit());
            index = input.nextIndex();
            wasBackslash = input.wasBackslash();
            wasUnicodeEscape = input.wasUnicodeEscape();
            if (Character.isHighSurrogate(input.unit())) {
                final UnicodeInput lookahead = nextUnicodeInput(text, index, wasBackslash, wasUnicodeEscape);
                if (Character.isLowSurrogate(lookahead.unit())) {
                    result.append(lookahead.unit());
                    index = lookahead.nextIndex();
                }
                // javac restores the input position after a failed surrogate-pair lookahead but retains this state.
                wasBackslash = lookahead.wasBackslash();
                wasUnicodeEscape = lookahead.wasUnicodeEscape();
            }
        }
        return result.toString();
    }

    /**
     * Translates one Unicode input character and retains javac's escape-eligibility state.
     *
     * @param text raw source spelling
     * @param index UTF-16 offset of the raw input character
     * @param wasBackslash whether the preceding input character was a backslash
     * @param wasUnicodeEscape whether the preceding input character came from a Unicode escape
     * @return one translated input character and the state after reading it
     * @throws IllegalArgumentException if an eligible Unicode escape is incomplete or malformed
     */
    @NotNull
    private static UnicodeInput nextUnicodeInput(@NotNull final String text,
            final int index,
            final boolean wasBackslash,
            final boolean wasUnicodeEscape) {
        if (index == text.length()) {
            return new UnicodeInput(index, ' ', false, false);
        }
        final char unit = text.charAt(index);
        final boolean eligible = unit == '\\' && (!wasBackslash || wasUnicodeEscape);
        if (!eligible || index + 1 == text.length() || text.charAt(index + 1) != 'u') {
            return eligible
                    ? new UnicodeInput(index + 1, unit, !wasBackslash, false)
                    : new UnicodeInput(index + 1, unit, false, false);
        }
        int digits = index + 1;
        while (digits < text.length() && text.charAt(digits) == 'u') {
            digits++;
        }
        if (digits + 4 > text.length()) {
            throw new IllegalArgumentException("incomplete Unicode escape");
        }
        int value = 0;
        for (int digit = 0; digit < 4; digit++) {
            final int hex = Character.digit(text.charAt(digits + digit), 16);
            if (hex < 0) {
                throw new IllegalArgumentException("invalid Unicode escape");
            }
            value = (value << 4) | hex;
        }
        final char produced = (char) value;
        return new UnicodeInput(digits + 4, produced, produced == '\\' && !wasBackslash, true);
    }

    /**
     * Holds one translated Unicode input character and javac's eligibility state.
     *
     * @param nextIndex UTF-16 offset after the consumed raw input
     * @param unit translated UTF-16 unit
     * @param wasBackslash whether the unit is an eligible backslash predecessor
     * @param wasUnicodeEscape whether the unit came from a Unicode escape
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record UnicodeInput(int nextIndex, char unit, boolean wasBackslash, boolean wasUnicodeEscape) {
    }

    /**
     * Decodes an ordinary string after Unicode translation and exact-token validation.
     *
     * @param literal translated literal spelling
     * @return decoded string value
     * @throws IllegalArgumentException if the spelling is not exactly one ordinary string literal
     */
    @NotNull
    private static String decodeOrdinaryString(@NotNull final String literal) {
        if (literal.length() < 2 || literal.charAt(0) != '"') {
            throw new IllegalArgumentException("not a string literal");
        }
        int index = 1;
        while (index < literal.length()) {
            final char unit = literal.charAt(index);
            if (isLineTerminator(unit)) {
                throw new IllegalArgumentException("ordinary string literal contains a line terminator");
            }
            if (unit == '\\') {
                if (index + 1 < literal.length() && isLineTerminator(literal.charAt(index + 1))) {
                    throw new IllegalArgumentException("ordinary string literal contains a line terminator");
                }
                index = skipEscapedUnit(literal, index);
            } else if (unit == '"') {
                if (index != literal.length() - 1) {
                    throw new IllegalArgumentException("characters follow the string literal");
                }
                return literal.substring(1, index).translateEscapes();
            } else {
                index++;
            }
        }
        throw new IllegalArgumentException("unterminated string literal");
    }

    /**
     * Decodes a text block after Unicode translation and exact-token validation.
     *
     * @param literal translated literal spelling
     * @return decoded text-block value
     * @throws IllegalArgumentException if the spelling is not exactly one text block
     */
    @NotNull
    private static String decodeTextBlock(@NotNull final String literal) {
        int contentStart = 3;
        while (contentStart < literal.length()) {
            final char unit = literal.charAt(contentStart);
            if (unit != ' ' && unit != '\t' && unit != '\f') {
                break;
            }
            contentStart++;
        }
        contentStart = skipRequiredLineTerminator(literal, contentStart);
        if (contentStart < 0) {
            throw new IllegalArgumentException("text block opening delimiter has no line terminator");
        }
        int index = contentStart;
        while (index < literal.length()) {
            if (literal.charAt(index) == '\\') {
                index = skipEscapedUnit(literal, index);
            } else if (index + 2 < literal.length()
                    && literal.charAt(index) == '"'
                    && literal.charAt(index + 1) == '"'
                    && literal.charAt(index + 2) == '"') {
                if (index + 3 != literal.length()) {
                    throw new IllegalArgumentException("characters follow the text block");
                }
                final String content = literal.substring(contentStart, index)
                        .replace("\r\n", "\n")
                        .replace('\r', '\n');
                return content.stripIndent().translateEscapes();
            } else {
                index++;
            }
        }
        throw new IllegalArgumentException("unterminated text block");
    }

    /**
     * Consumes one LF, CR or CRLF line terminator.
     *
     * @param text source text
     * @param offset candidate terminator offset
     * @return first offset after the terminator, or {@code -1} when absent
     */
    private static int skipRequiredLineTerminator(@NotNull final String text, final int offset) {
        if (offset >= text.length()) {
            return -1;
        }
        if (text.charAt(offset) == '\n') {
            return offset + 1;
        }
        if (text.charAt(offset) == '\r') {
            return offset + 1 < text.length() && text.charAt(offset + 1) == '\n' ? offset + 2 : offset + 1;
        }
        return -1;
    }

    /**
     * Tests the Java source line terminators recognized by the locator.
     *
     * @param unit UTF-16 unit to classify
     * @return {@code true} for carriage return or line feed
     */
    private static boolean isLineTerminator(final char unit) {
        return unit == '\r' || unit == '\n';
    }

    /**
     * Describes the source span and decoded value of a rewritable literal.
     *
     * @param start inclusive UTF-16 source offset
     * @param end exclusive UTF-16 source offset
     * @param indentation leading spaces and tabs of the call line
     * @param value decoded value of the source literal
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Location(int start, int end, @NotNull String indentation, @NotNull String value) {

        /**
         * Validates the reference components.
         *
         * @throws NullPointerException if {@code indentation} or {@code value} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Location {
            Objects.requireNonNull(indentation, "indentation");
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Token distinctions needed by the expectation recognizer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum TokenKind {

        /**
         * Java identifier token.
         */
        IDENT,

        /**
         * Opening parenthesis.
         */
        LPAREN,

        /**
         * Closing parenthesis.
         */
        RPAREN,

        /**
         * Ordinary string literal.
         */
        STRING,

        /**
         * Text-block literal.
         */
        TEXT_BLOCK,

        /**
         * Any other single token or character-literal prefix.
         */
        OTHER
    }

    /**
     * Stores one significant token by immutable UTF-16 bounds.
     *
     * @param kind token distinction
     * @param start inclusive source offset
     * @param end exclusive source offset
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Token(@NotNull TokenKind kind, int start, int end) {

        /**
         * Validates the required token kind.
         *
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Token {
            Objects.requireNonNull(kind, "kind");
        }
    }
}
