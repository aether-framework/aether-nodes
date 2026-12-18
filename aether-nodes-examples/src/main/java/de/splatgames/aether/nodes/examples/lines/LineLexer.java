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

package de.splatgames.aether.nodes.examples.lines;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.EnumLexer;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeStack;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Scans the line-oriented language with immutable record mode frames.
 *
 * <p>Line mode recognizes headers and entry keys, value mode preserves arbitrary text, and interpolation mode
 * recognizes arithmetic tokens. Every scan consumes at least one UTF-16 unit. Long runs use
 * {@link LexContext#eatWhile(CharClass)}, which performs bounded cancellation checks. CRLF is retained as one
 * newline token in every mode.
 *
 * <h2>Thread safety</h2>
 * The lexer is stateless and shared safely. All source-dependent state resides in the callback's context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LineLexer implements EnumLexer<LineKind> {

    /**
     * Code points retained after a comment introducer, excluding line terminators.
     */
    @NotNull
    private static final CharClass COMMENT_CONTENT = CharClass.matching(
            "LINE_COMMENT_CONTENT", codePoint -> codePoint >= 0 && codePoint != '\r' && codePoint != '\n');

    /**
     * Value code points that cannot begin whitespace, a newline or an interpolation.
     */
    @NotNull
    private static final CharClass VALUE_TEXT = CharClass.matching(
            "LINE_VALUE_TEXT",
            codePoint -> codePoint >= 0 && codePoint != '\r' && codePoint != '\n'
                    && codePoint != ' ' && codePoint != '\t' && codePoint != '$');

    // @formatter:off
    // @start region="lineLexerDispatch"
    /**
     * Adapted lexer callback used by the facade and direct tokenizer examples.
     */
    @NotNull
    static final Lexer LEXER = Lexer.of(LineKind.KINDS, new LineLexer());

    /**
     * Canonical restartable base mode stack.
     */
    @NotNull
    static final ModeStack BASE = ModeStack.of(new LineMode.Line());

    /**
     * Lexer defaults with the line mode installed as the base frame.
     */
    @NotNull
    static final LexOptions OPTIONS = LexOptions.defaults().withInitialModes(BASE);

    /**
     * Creates a stateless lexer; production code reuses {@link #LEXER}.
     */
    LineLexer() {
    }

    /**
     * Dispatches one token scan according to the active record mode.
     *
     * @param cx the active lexer context
     * @return the declaration of the consumed token
     * @throws NullPointerException if {@code cx} is {@code null}
     */
    @NotNull
    @Override
    public LineKind next(@NotNull final LexContext cx) {
        Objects.requireNonNull(cx, "cx");
        return switch ((LineMode) cx.mode()) {
            case LineMode.Line _ -> line(cx);
            case LineMode.Value _ -> value(cx);
            case LineMode.Interpolation _ -> interpolation(cx);
        };
    }

    /**
     * Accepts restart only at tokens whose starting stack is the base line mode.
     *
     * @param modes the token's starting mode stack
     * @return {@code true} exactly for a base stack
     * @throws NullPointerException if {@code modes} is {@code null}
     */
    @Override
    public boolean isRestartable(@NotNull final ModeStack modes) {
        return Objects.requireNonNull(modes, "modes").isBase();
    }
    // @end
    // @formatter:on

    /**
     * Scans one line-level token.
     *
     * @param cx the active lexer context
     * @return the declaration of the consumed token
     */
    @NotNull
    private static LineKind line(@NotNull final LexContext cx) {
        if (cx.eatIf(CharClass.HORIZONTAL_SPACE)) {
            cx.eatWhile(CharClass.HORIZONTAL_SPACE);
            return LineKind.WHITESPACE;
        }
        if (newline(cx)) {
            return LineKind.NEWLINE;
        }
        // @formatter:off
        // @start region="lineLexerComment"
        if (cx.eat('#')) {
            cx.eatWhile(COMMENT_CONTENT);
            cx.checkTextFlowControl("comment");
            return LineKind.COMMENT;
        }
        // @end
        // @formatter:on
        if (cx.eat('[')) {
            return LineKind.L_BRACKET;
        }
        if (cx.eat(']')) {
            return LineKind.R_BRACKET;
        }
        if (cx.eat('=')) {
            cx.push(new LineMode.Value());
            return LineKind.EQ;
        }
        if (cx.eatIf(CharClass.ASCII_IDENT_START)) {
            cx.eatWhile(CharClass.ASCII_IDENT_PART);
            return LineKind.KEY;
        }
        return unknown(cx);
    }

    // @formatter:off
    // @start region="lineLexerValueMode"
    /**
     * Scans one free-form value token while retaining interpolation boundaries.
     *
     * @param cx the active lexer context
     * @return the declaration of the consumed token
     */
    @NotNull
    private static LineKind value(@NotNull final LexContext cx) {
        if (newline(cx)) {
            cx.pop();
            return LineKind.NEWLINE;
        }
        if (cx.eatIf(CharClass.HORIZONTAL_SPACE)) {
            cx.eatWhile(CharClass.HORIZONTAL_SPACE);
            return LineKind.WHITESPACE;
        }
        if (cx.eat("${")) {
            cx.push(new LineMode.Interpolation());
            return LineKind.DOLLAR_BRACE;
        }
        if (cx.eat('$')) {
            cx.eatWhile(VALUE_TEXT);
            return LineKind.TEXT;
        }
        cx.eatWhile(VALUE_TEXT);
        return LineKind.TEXT;
    }
    // @end
    // @formatter:on

    /**
     * Scans one arithmetic interpolation token and restores line mode on a newline.
     *
     * @param cx the active lexer context
     * @return the declaration of the consumed token
     */
    @NotNull
    private static LineKind interpolation(@NotNull final LexContext cx) {
        if (cx.eatIf(CharClass.HORIZONTAL_SPACE)) {
            cx.eatWhile(CharClass.HORIZONTAL_SPACE);
            return LineKind.WHITESPACE;
        }
        if (cx.eat('}')) {
            cx.pop();
            return LineKind.R_BRACE;
        }
        if (cx.eat('(')) {
            return LineKind.L_PAREN;
        }
        if (cx.eat(')')) {
            return LineKind.R_PAREN;
        }
        if (cx.eat('+')) {
            return LineKind.PLUS;
        }
        if (cx.eat('-')) {
            return LineKind.MINUS;
        }
        if (cx.eat('*')) {
            return LineKind.STAR;
        }
        if (cx.eat('>')) {
            return LineKind.GT;
        }
        if (cx.eatIf(CharClass.ASCII_DIGIT)) {
            cx.eatWhile(CharClass.ASCII_DIGIT);
            return LineKind.NUMBER;
        }
        if (cx.eatIf(CharClass.ASCII_IDENT_START)) {
            cx.eatWhile(CharClass.ASCII_IDENT_PART);
            return LineKind.KEY;
        }
        if (cx.peek() == '\r' || cx.peek() == '\n') {
            final int start = cx.tokenStart();
            cx.pop();
            cx.pop();
            newline(cx);
            cx.error(
                    LexCodes.UNTERMINATED,
                    LexCodes.UNTERMINATED.template().bind(Arg.text("construct", "interpolation")),
                    start,
                    start);
            return LineKind.NEWLINE;
        }
        return unknown(cx);
    }

    /**
     * Consumes one CR, LF or CRLF sequence.
     *
     * @param cx the active lexer context
     * @return whether a line terminator was consumed
     */
    @SuppressWarnings("ShortCircuitBoolean")
    private static boolean newline(@NotNull final LexContext cx) {
        return cx.eat('\r') | cx.eat('\n');
    }

    /**
     * Retains one unexpected code point and reports {@code AN0100} over it.
     *
     * @param cx the active lexer context
     * @return the required error-token declaration
     */
    @NotNull
    private static LineKind unknown(@NotNull final LexContext cx) {
        cx.advanceCodePoint();
        cx.error(
                LexCodes.UNEXPECTED_CHARACTER,
                LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", cx.lexeme())));
        return LineKind.UNKNOWN;
    }
}
