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

package de.splatgames.aether.nodes.kit.jvmsig.syntax;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Tokenizes Java declaration syntax used as input to the JVM-signature kit.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=signatureTokens :
 * final TokenBuffer tokens = SignatureLexer.tokenize(
 *         SourceText.of("<signature>", "void foo(String s, int[] a)"));
 * final String firstLine = tokens.dump().lines().findFirst().orElseThrow();
 * // firstLine -> VOID@0..4 "void" [AT_LINE_START]
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <p>Identifiers use Java identifier classes with identifier-ignorable code points excluded. Java keywords and the
 * literal spellings {@code true}, {@code false}, and {@code null} have dedicated kinds or become
 * {@link SignatureKind#RESERVED}; restricted identifiers such as {@code record}, {@code sealed}, and {@code var}
 * remain identifiers. Unicode escapes and comments are not interpreted.
 *
 * <p>Malformed text never causes a lexical exception. An unsupported code point produces
 * {@link SignatureKind#ERROR_TOKEN} and {@code AN0100}; unclosed string and character literals produce their literal
 * token plus {@code AN0101}. Every callback consumes at least one UTF-16 unit.
 *
 * <h2>Thread safety and performance</h2>
 * <p>The shared instance is stateless, immutable, and safe for concurrent lexer runs. Scanning is linear in the input
 * length and allocates identifier strings only when the parser later requests them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureParser
 * @see SignatureKind
 */
public final class SignatureLexer implements Lexer {

    /**
     * Exact whitespace accepted by Java lexical grammar.
     */
    @NotNull
    private static final CharClass WHITESPACE = CharClass.of(" \t\f\n\r");

    /**
     * Broad number spelling used only while annotation arguments are skipped.
     */
    @NotNull
    private static final CharClass NUMBER = CharClass.ASCII_LETTER
            .or(CharClass.ASCII_DIGIT)
            .or(CharClass.of("._"));

    /**
     * Shared stateless lexer instance.
     */
    @NotNull
    private static final SignatureLexer INSTANCE = new SignatureLexer();

    /**
     * Prevents additional instances of the stateless lexer.
     */
    private SignatureLexer() {
    }

    /**
     * Returns the shared stateless lexer.
     *
     * @return the same immutable instance on every call
     */
    @NotNull
    @Contract(pure = true)
    public static SignatureLexer instance() {
        return INSTANCE;
    }

    /**
     * Tests whether text is tokenized as exactly one identifier.
     *
     * <p>The test uses the same Unicode start and part classes and the same keyword classification as
     * {@link #next(LexContext)}. Lone surrogate code units are rejected rather than treated as identifier characters.
     * The operation is linear in the number of UTF-16 code units.
     *
     * @param text the candidate identifier spelling
     * @return {@code true} exactly when the complete text is one {@link SignatureKind#IDENT} token
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isIdentifier(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            return false;
        }
        final String spelling = text.toString();
        int offset = 0;
        while (offset < spelling.length()) {
            final char first = spelling.charAt(offset);
            if (Character.isSurrogate(first)
                    && (Character.isLowSurrogate(first)
                    || offset + 1 >= spelling.length()
                    || !Character.isLowSurrogate(spelling.charAt(offset + 1)))) {
                return false;
            }
            final int codePoint = spelling.codePointAt(offset);
            final CharClass expected = offset == 0 ? CharClass.JAVA_IDENT_START : CharClass.JAVA_IDENT_PART;
            if (!expected.contains(codePoint)) {
                return false;
            }
            offset += Character.charCount(codePoint);
        }
        return SignatureKind.vocabulary().keyword(spelling, 0, spelling.length()) == null
                && SignatureWords.classify(spelling, 0, spelling.length()) == null;
    }

    /**
     * Scans one non-empty token from the current lexer range.
     *
     * @param cx the active thread-confined lexer cursor
     * @return the registered kind of the consumed token
     * @throws NullPointerException if {@code cx} is {@code null}
     */
    @NotNull
    @Override
    public SyntaxKind next(@NotNull final LexContext cx) {
        Objects.requireNonNull(cx, "cx");
        final int current = cx.peek();
        if (WHITESPACE.contains(current)) {
            cx.eatWhile(WHITESPACE);
            return kind(SignatureKind.WHITESPACE);
        }
        final SignatureKind fixed = switch (current) {
            case '@' -> SignatureKind.AT;
            case '<' -> SignatureKind.LT;
            case '>' -> SignatureKind.GT;
            case '[' -> SignatureKind.L_BRACKET;
            case ']' -> SignatureKind.R_BRACKET;
            case '(' -> SignatureKind.L_PAREN;
            case ')' -> SignatureKind.R_PAREN;
            case ',' -> SignatureKind.COMMA;
            case '?' -> SignatureKind.QUESTION;
            case '&' -> SignatureKind.AMP;
            case ';' -> SignatureKind.SEMI;
            default -> null;
        };
        if (fixed != null) {
            cx.advance();
            return kind(fixed);
        }
        if (current == '.') {
            if (cx.lookingAt("...")) {
                cx.advance(3);
                return kind(SignatureKind.ELLIPSIS);
            }
            cx.advance();
            return kind(SignatureKind.DOT);
        }
        if (current == '"') {
            return this.quoted(cx, '"', SignatureKind.STRING, "string literal");
        }
        if (current == '\'') {
            return this.quoted(cx, '\'', SignatureKind.CHAR_LITERAL, "character literal");
        }
        if (CharClass.ASCII_DIGIT.contains(current)) {
            cx.eatWhile(NUMBER);
            return kind(SignatureKind.NUMBER);
        }
        final int codePoint = cx.peekCodePoint();
        if (CharClass.JAVA_IDENT_START.contains(codePoint)) {
            cx.advanceCodePoint();
            cx.eatWhile(CharClass.JAVA_IDENT_PART);
            if (cx.lexemeEquals("non") && cx.lookingAt("-sealed")
                    && !CharClass.JAVA_IDENT_PART.contains(codePointAt(cx, 7))) {
                cx.advance(7);
                return kind(SignatureKind.MODIFIER);
            }
            final SyntaxKind identifier = kind(SignatureKind.IDENT);
            final SyntaxKind keyword = cx.keywordOr(identifier);
            if (keyword != identifier) {
                return keyword;
            }
            final SignatureKind word = SignatureWords.classify(cx.text(), cx.tokenStart(), cx.offset());
            return word == null ? identifier : kind(word);
        }
        if (isAnnotationPunctuation(current)) {
            cx.advance();
            return kind(SignatureKind.PUNCT);
        }
        final int unexpected = cx.advanceCodePoint();
        final String rendered = new String(Character.toChars(unexpected));
        cx.error(LexCodes.UNEXPECTED_CHARACTER,
                LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", rendered)));
        return kind(SignatureKind.ERROR_TOKEN);
    }

    /**
     * Tokenizes complete standalone text with default lexer limits and no cancellation.
     *
     * @param text the immutable signature text
     * @return a new immutable buffer ending in EOF
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new")
    public static TokenBuffer tokenize(@NotNull final SourceText text) {
        Objects.requireNonNull(text, "text");
        return Tokenizer.tokenize(text, SignatureKind.vocabulary(), INSTANCE);
    }

    /**
     * Tokenizes a source unit according to explicit lexer options.
     *
     * @param unit the source unit whose local UTF-16 offsets are retained
     * @param options the range, limit, cancellation, and contract settings
     * @return a new immutable lossless token buffer
     * @throws NullPointerException if {@code unit} or {@code options} is {@code null}
     * @throws IllegalArgumentException if the selected range is outside {@code unit}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Contract(value = "_, _ -> new")
    public static TokenBuffer tokenize(@NotNull final SourceUnit unit, @NotNull final LexOptions options) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(options, "options");
        return Tokenizer.tokenize(unit, SignatureKind.vocabulary(), INSTANCE, options);
    }

    /**
     * Returns the bounded lexer name.
     *
     * @return {@code SignatureLexer}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "SignatureLexer";
    }

    /**
     * Scans one string or character literal without interpreting escapes.
     *
     * @param cx the active cursor at the opening quote
     * @param quote the opening and closing delimiter
     * @param kind the result kind
     * @param construct the lexical diagnostic noun phrase
     * @return the registered literal kind
     */
    @NotNull
    private SyntaxKind quoted(@NotNull final LexContext cx, final char quote,
                              @NotNull final SignatureKind kind, @NotNull final String construct) {
        cx.advance();
        boolean closed = false;
        while (!cx.atEnd()) {
            final int current = cx.peek();
            if (current == '\n' || current == '\r') {
                break;
            }
            if (current == quote) {
                cx.advance();
                closed = true;
                break;
            }
            if (current == '\\') {
                cx.advance();
                if (cx.atEnd() || cx.peek() == '\n' || cx.peek() == '\r') {
                    break;
                }
            }
            cx.advanceCodePoint();
        }
        if (!closed) {
            cx.error(LexCodes.UNTERMINATED,
                    LexCodes.UNTERMINATED.template().bind(Arg.text("construct", construct)));
        }
        cx.checkTextFlowControl(construct);
        return kind(kind);
    }

    /**
     * Reads a bounded code point relative to the current cursor.
     *
     * @param cx the active cursor
     * @param ahead the UTF-16 distance to inspect
     * @return the code point, a lone surrogate value, or {@code -1} beyond the range
     */
    private static int codePointAt(@NotNull final LexContext cx, final int ahead) {
        final int first = cx.peek(ahead);
        if (first == -1 || !Character.isHighSurrogate((char) first)) {
            return first;
        }
        final int second = cx.peek(ahead + 1);
        if (second != -1 && Character.isLowSurrogate((char) second)) {
            return Character.toCodePoint((char) first, (char) second);
        }
        return first;
    }

    /**
     * Identifies punctuation retained only so annotation argument groups can be skipped losslessly.
     *
     * @param codeUnit the current UTF-16 unit
     * @return {@code true} for supported non-structural Java punctuation
     */
    @Contract(pure = true)
    private static boolean isAnnotationPunctuation(final int codeUnit) {
        return switch (codeUnit) {
            case '{', '}', '=', ':', '+', '%', '!', '~', '|', '^' -> true;
            default -> false;
        };
    }

    /**
     * Maps a declaration constant through the shared kit binding.
     *
     * @param declaration the declaration constant
     * @return the registered syntax kind
     */
    @NotNull
    @Contract(pure = true)
    private static SyntaxKind kind(@NotNull final SignatureKind declaration) {
        return SignatureKind.kinds().kind(declaration);
    }
}
