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

package de.splatgames.aether.nodes.examples.conf;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.EnumLexer;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.LexMode;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Scans the configuration language with an immutable value-mode frame.
 *
 * <p>The base mode recognizes names, punctuation, directives and comments. An equals sign enters value mode until the
 * next CR, LF or CRLF sequence. A value keeps inner blanks and {@code #} characters but excludes surrounding horizontal
 * blanks. Every branch consumes at least one UTF-16 unit, and scanning is linear in source length.
 *
 * <h2>Thread safety</h2>
 * The lexer is stateless and safe for concurrent use. All source-dependent state resides in the supplied context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConfLexer implements EnumLexer<ConfKind> {

    /**
     * Name characters accepted after the first ASCII identifier character.
     */
    @NotNull
    private static final CharClass KEY_PART = CharClass.ASCII_IDENT_PART.or(CharClass.of(".-"));

    /**
     * Creates a stateless lexer callback.
     */
    ConfLexer() {
    }

    // @formatter:off
    // @start region="confLexer"
    /**
     * Scans one token in the active mode.
     *
     * @param cx the active lexer context
     * @return the declaration of the consumed token
     * @throws NullPointerException if {@code cx} is {@code null}
     */
    @NotNull
    @Override
    public ConfKind next(@NotNull final LexContext cx) {
        Objects.requireNonNull(cx, "cx");
        if (newline(cx)) {
            if (cx.mode() instanceof ValueMode) {
                cx.pop();
            }
            return ConfKind.NEWLINE;
        }
        if (cx.eatWhile(CharClass.HORIZONTAL_SPACE) > 0) {
            return ConfKind.WHITESPACE;
        }
        if (cx.mode() instanceof ValueMode) {
            value(cx);
            cx.checkTextFlowControl("value");
            return ConfKind.VALUE_TEXT;
        }
        if (cx.eat('#')) {
            restOfLine(cx);
            cx.checkTextFlowControl("comment");
            return ConfKind.COMMENT;
        }
        if (cx.eat('@')) {
            restOfLine(cx);
            return ConfKind.DIRECTIVE;
        }
        if (cx.eat('[')) {
            return ConfKind.L_BRACKET;
        }
        if (cx.eat(']')) {
            return ConfKind.R_BRACKET;
        }
        if (cx.eat('=')) {
            cx.push(new ValueMode());
            return ConfKind.EQ;
        }
        if (cx.eatIf(CharClass.ASCII_IDENT_START)) {
            cx.eatWhile(KEY_PART);
            return ConfKind.KEY;
        }
        cx.advanceCodePoint();
        cx.error(
                LexCodes.UNEXPECTED_CHARACTER,
                LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", cx.lexeme())));
        return ConfKind.UNKNOWN;
    }
    // @end
    // @formatter:on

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
     * Consumes text up to but excluding a physical line terminator.
     *
     * @param cx the active lexer context
     */
    private static void restOfLine(@NotNull final LexContext cx) {
        while (!cx.atEnd() && cx.peek() != '\r' && cx.peek() != '\n') {
            cx.advanceCodePoint();
        }
    }

    /**
     * Consumes free-form value text while leaving line-ending horizontal blanks as trivia.
     *
     * <p>Each run of looked-ahead blanks is either consumed once as interior text or left for the next token, so the
     * method remains linear even for alternating text and blank runs.
     *
     * @param cx the active lexer context positioned at a non-blank value character
     */
    private static void value(@NotNull final LexContext cx) {
        while (!cx.atEnd()) {
            while (!cx.atEnd()) {
                final int next = cx.peek();
                if (next == '\r' || next == '\n' || next == ' ' || next == '\t') {
                    break;
                }
                cx.advanceCodePoint();
            }
            int blanks = 0;
            while (cx.peek(blanks) == ' ' || cx.peek(blanks) == '\t') {
                blanks++;
            }
            final int after = cx.peek(blanks);
            if (after < 0 || after == '\r' || after == '\n') {
                return;
            }
            cx.advance(blanks);
        }
    }

    /**
     * Marks scanning after an equals sign until the next physical line terminator.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ValueMode() implements LexMode {
    }
}
