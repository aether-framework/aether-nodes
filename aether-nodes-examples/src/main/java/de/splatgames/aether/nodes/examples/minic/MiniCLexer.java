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

package de.splatgames.aether.nodes.examples.minic;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import org.jetbrains.annotations.NotNull;

/**
 * Scans lossless preprocessing tokens for the MiniC example.
 *
 * <p>The stateless scanner recognizes C-style directive punctuation, splice trivia, comments and preprocessing numbers.
 * Quoted tokens stop before a physical line ending when unterminated so a following directive remains recognizable.
 * Every other code point becomes one {@link MiniCKind#OTHER} token with {@code AN0100}; malformed input therefore stays
 * lossless and never throws.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MiniCLexer {

    /**
     * Stateless lexer instance shared by preprocessing and parsing.
     */
    @NotNull
    static final Lexer LEXER = Lexer.of(MiniCKind.KINDS, MiniCLexer::next);

    /**
     * Punctuators ordered longest first.
     */
    private static final String @NotNull [] PUNCTUATORS = {
        "...", "##", "<=", ">=", "==", "!=", "&&", "||",
        "#", "(", ")", "{", "}", ",", ";", "!", "+", "-", "*", "/", "%", "<", ">", "=", "."
    };

    /**
     * Declarations parallel to {@link #PUNCTUATORS}.
     */
    private static final MiniCKind @NotNull [] PUNCTUATOR_KINDS = {
        MiniCKind.ELLIPSIS, MiniCKind.HASH_HASH, MiniCKind.LESS_EQUAL, MiniCKind.GREATER_EQUAL,
        MiniCKind.EQUAL_EQUAL, MiniCKind.NOT_EQUAL, MiniCKind.AND_AND, MiniCKind.OR_OR,
        MiniCKind.HASH, MiniCKind.L_PAREN, MiniCKind.R_PAREN, MiniCKind.L_BRACE, MiniCKind.R_BRACE,
        MiniCKind.COMMA, MiniCKind.SEMICOLON, MiniCKind.BANG, MiniCKind.PLUS, MiniCKind.MINUS,
        MiniCKind.STAR, MiniCKind.SLASH, MiniCKind.PERCENT, MiniCKind.LESS, MiniCKind.GREATER,
        MiniCKind.EQUAL, MiniCKind.DOT
    };

    /**
     * Prevents construction of the stateless scanner holder.
     */
    private MiniCLexer() {
    }

    /**
     * Consumes one token from the callback-scoped lexical cursor.
     *
     * @param context active lexical cursor
     * @return declaration of the consumed token
     */
    @NotNull
    private static MiniCKind next(@NotNull final LexContext context) {
        final int first = context.peek();
        if (isHorizontalWhitespace(first)) {
            do {
                context.advance();
            } while (isHorizontalWhitespace(context.peek()));
            return MiniCKind.WHITESPACE;
        }
        // @formatter:off
        // @start region="miniCLexerSplice"
        if (first == '\\' && (context.peek(1) == '\r' || context.peek(1) == '\n')) {
            context.advance();
            final int terminator = context.advance();
            if (terminator == '\r' && context.peek() == '\n') {
                context.advance();
            }
            return MiniCKind.SPLICE;
        }
        if (first == '\r' || first == '\n') {
            context.advance();
            if (first == '\r' && context.peek() == '\n') {
                context.advance();
            }
            return MiniCKind.NEWLINE;
        }
        // @end
        // @formatter:on
        if (context.lookingAt("//")) {
            context.advance(2);
            while (!context.atEnd() && context.peek() != '\r' && context.peek() != '\n') {
                context.advance();
            }
            return MiniCKind.LINE_COMMENT;
        }
        if (context.lookingAt("/*")) {
            context.advance(2);
            if (!context.eatThrough("*/")) {
                reportUnterminated(context, "block comment");
            }
            return MiniCKind.BLOCK_COMMENT;
        }
        // @formatter:off
        // @start region="miniCLexerKeywords"
        if (isIdentifierStart(first)) {
            context.advance();
            while (isIdentifierPart(context.peek())) {
                context.advance();
            }
            return switch (context.lexeme()) {
                case "int" -> MiniCKind.KW_INT;
                case "return" -> MiniCKind.KW_RETURN;
                case "import" -> MiniCKind.KW_IMPORT;
                default -> MiniCKind.IDENT;
            };
        }
        // @end
        // @formatter:on
        if (isNumberStart(context)) {
            scanNumber(context);
            return MiniCKind.NUMBER;
        }
        if (first == '"' || first == '\'') {
            return scanQuoted(context, first == '"' ? MiniCKind.STRING : MiniCKind.CHAR);
        }
        for (int index = 0; index < PUNCTUATORS.length; index++) {
            final String spelling = PUNCTUATORS[index];
            if (context.lookingAt(spelling)) {
                context.advance(spelling.length());
                return PUNCTUATOR_KINDS[index];
            }
        }
        context.advanceCodePoint();
        context.error(
                LexCodes.UNEXPECTED_CHARACTER,
                LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", context.lexeme())));
        return MiniCKind.OTHER;
    }

    /**
     * Reports an unterminated lexical construct and marks its token.
     *
     * @param context active lexical cursor
     * @param construct construct name inserted into {@code AN0101}
     */
    private static void reportUnterminated(@NotNull final LexContext context, @NotNull final String construct) {
        context.flag(TokenFlags.UNTERMINATED);
        context.error(
                LexCodes.UNTERMINATED,
                LexCodes.UNTERMINATED.template().bind(Arg.text("construct", construct)));
    }

    /**
     * Consumes a quoted preprocessing token, including backslash escapes.
     *
     * @param context active lexical cursor
     * @param kind string or character declaration
     * @return {@code kind}
     */
    @NotNull
    private static MiniCKind scanQuoted(@NotNull final LexContext context,
            @NotNull final MiniCKind kind) {
        final int quote = context.advance();
        boolean escaped = false;
        while (!context.atEnd()) {
            final int current = context.peek();
            if (current == '\r' || current == '\n') {
                break;
            }
            context.advance();
            if (escaped) {
                escaped = false;
            } else if (current == '\\') {
                escaped = true;
            } else if (current == quote) {
                return kind;
            }
        }
        reportUnterminated(context, "quoted token");
        return kind;
    }

    /**
     * Reports whether the cursor starts a C preprocessing number.
     *
     * @param context active lexical cursor
     * @return {@code true} for an ASCII digit or a dot followed by one
     */
    private static boolean isNumberStart(@NotNull final LexContext context) {
        return isAsciiDigit(context.peek()) || context.peek() == '.' && isAsciiDigit(context.peek(1));
    }

    /**
     * Consumes a preprocessing number and any exponent-sign pair.
     *
     * @param context active lexical cursor
     */
    private static void scanNumber(@NotNull final LexContext context) {
        int previous = -1;
        while (!context.atEnd()) {
            final int current = context.peek();
            if (isIdentifierPart(current) || current == '.') {
                previous = current;
                context.advance();
            } else if ((current == '+' || current == '-')
                    && (previous == 'e' || previous == 'E' || previous == 'p' || previous == 'P')) {
                previous = current;
                context.advance();
            } else {
                return;
            }
        }
    }

    /**
     * Reports whether a code unit belongs to horizontal whitespace.
     *
     * @param value unsigned UTF-16 unit or {@code -1}
     * @return {@code true} for space, tab, form feed or vertical tab
     */
    private static boolean isHorizontalWhitespace(final int value) {
        return value == ' ' || value == '\t' || value == '\f' || value == '\u000B';
    }

    /**
     * Reports whether a code unit begins an ASCII identifier.
     *
     * @param value unsigned UTF-16 unit or {@code -1}
     * @return {@code true} for an ASCII letter or underscore
     */
    private static boolean isIdentifierStart(final int value) {
        return value == '_' || value >= 'a' && value <= 'z' || value >= 'A' && value <= 'Z';
    }

    /**
     * Reports whether a code unit continues an ASCII identifier.
     *
     * @param value unsigned UTF-16 unit or {@code -1}
     * @return {@code true} for an ASCII letter, digit or underscore
     */
    private static boolean isIdentifierPart(final int value) {
        return isIdentifierStart(value) || isAsciiDigit(value);
    }

    /**
     * Reports whether a code unit is an ASCII decimal digit.
     *
     * @param value unsigned UTF-16 unit or {@code -1}
     * @return {@code true} for {@code 0} through {@code 9}
     */
    private static boolean isAsciiDigit(final int value) {
        return value >= '0' && value <= '9';
    }
}
