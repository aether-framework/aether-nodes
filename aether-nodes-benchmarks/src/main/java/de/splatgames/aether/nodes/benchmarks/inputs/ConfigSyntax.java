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

package de.splatgames.aether.nodes.benchmarks.inputs;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseEvents;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenTreeSink;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Builds the shared configuration-language input used by syntax-tree and formatter benchmarks.
 *
 * <p>The lexer covers every UTF-16 code unit, and the iterative grammar recovers malformed input into error events.
 * Each call to {@link #tree(String)} creates an attached lossless tree with a fresh green cache and the default
 * same-line trivia policy. The utility is stateless and thread-safe. Returned token buffers, event streams and trees
 * are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConfigSyntax {

    /**
     * Registered declaration mapping and complete fixture vocabulary.
     */
    @NotNull
    public static final EnumKinds<ConfigKind> KINDS = EnumKinds.of(ConfigKind.class);

    /**
     * Registered identifier token kind.
     */
    @NotNull
    private static final SyntaxKind IDENT = kind(ConfigKind.IDENT);

    /**
     * Registered decimal-number token kind.
     */
    @NotNull
    private static final SyntaxKind NUMBER = kind(ConfigKind.NUMBER);

    /**
     * Registered quoted-string token kind.
     */
    @NotNull
    private static final SyntaxKind STRING = kind(ConfigKind.STRING);

    /**
     * Registered opening-bracket token kind.
     */
    @NotNull
    private static final SyntaxKind L_BRACKET = kind(ConfigKind.L_BRACKET);

    /**
     * Registered closing-bracket token kind.
     */
    @NotNull
    private static final SyntaxKind R_BRACKET = kind(ConfigKind.R_BRACKET);

    /**
     * Registered assignment token kind.
     */
    @NotNull
    private static final SyntaxKind EQ = kind(ConfigKind.EQ);

    /**
     * Registered horizontal-space trivia kind.
     */
    @NotNull
    private static final SyntaxKind WHITESPACE = kind(ConfigKind.WHITESPACE);

    /**
     * Registered line-terminator trivia kind.
     */
    @NotNull
    private static final SyntaxKind NEWLINE = kind(ConfigKind.NEWLINE);

    /**
     * Registered line-comment trivia kind.
     */
    @NotNull
    private static final SyntaxKind COMMENT = kind(ConfigKind.COMMENT);

    /**
     * Registered unrecognized-token kind.
     */
    @NotNull
    private static final SyntaxKind ERROR_TOKEN = kind(ConfigKind.ERROR_TOKEN);

    /**
     * Registered file node kind.
     */
    @NotNull
    private static final SyntaxKind FILE = kind(ConfigKind.FILE);

    /**
     * Registered section node kind.
     */
    @NotNull
    private static final SyntaxKind SECTION = kind(ConfigKind.SECTION);

    /**
     * Registered section-header node kind.
     */
    @NotNull
    private static final SyntaxKind HEADER = kind(ConfigKind.HEADER);

    /**
     * Registered entry node kind.
     */
    @NotNull
    private static final SyntaxKind ENTRY = kind(ConfigKind.ENTRY);

    /**
     * Registered entry-value node kind.
     */
    @NotNull
    private static final SyntaxKind VALUE = kind(ConfigKind.VALUE);

    /**
     * Character class for comment contents that excludes both supported line terminators.
     */
    @NotNull
    private static final CharClass COMMENT_CONTENT = CharClass.matching(
            "COMMENT_CONTENT", codePoint -> codePoint >= 0 && codePoint != '\r' && codePoint != '\n');

    /**
     * Stateless lexer callback shared by tokenization calls.
     */
    @NotNull
    private static final Lexer LEXER = ConfigSyntax::scan;

    /**
     * Detached empty file used as a cheap benchmark-field stand-in.
     */
    @NotNull
    private static final SyntaxTree EMPTY_TREE = SyntaxTree.detached(GreenNode.of(FILE, List.of()));

    /**
     * Largest request whose initial repeated-corpus capacity remains a non-negative {@code int}.
     */
    private static final int MAXIMUM_REPEATED_CHARS = Integer.MAX_VALUE - 1_037;

    /**
     * Prevents construction of the stateless fixture utility.
     *
     * @throws AssertionError always
     */
    private ConfigSyntax() {
        throw new AssertionError("no instances");
    }

    /**
     * Resolves one declaration through the fixture's registered enum mapping.
     *
     * @param declaration the declaration to resolve
     * @return the corresponding registered syntax kind
     * @throws NullPointerException if {@code declaration} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static SyntaxKind kind(@NotNull final ConfigKind declaration) {
        return KINDS.kind(Objects.requireNonNull(declaration, "declaration"));
    }

    /**
     * Tokenizes complete source text into a lossless buffer owned by a fresh standalone source unit.
     *
     * <p>Unrecognized code points become {@link ConfigKind#ERROR_TOKEN} tokens rather than causing an exception.
     * CR, LF and CRLF are each represented by one newline token.
     *
     * @param text the complete source text
     * @return a new immutable token buffer including EOF
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static TokenBuffer tokenize(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("benchmark.cfg", text));
        return Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER);
    }

    /**
     * Parses a token buffer into lossless tree events with resilient missing-token and unexpected-token recovery.
     *
     * <p>The grammar is iterative. Malformed input produces syntax errors in the returned event stream and never causes
     * parsing to throw.
     *
     * @param tokens the complete fixture token buffer
     * @return a new finalized tree-mode event stream
     * @throws NullPointerException if {@code tokens} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ParseEvents parse(@NotNull final TokenBuffer tokens) {
        Objects.requireNonNull(tokens, "tokens");
        final Parser parser = Parser.create(tokens, ParseOptions.tree(), Diagnostics.create());
        final Marker file = parser.open();
        while (!parser.atEof()) {
            if (parser.at(L_BRACKET)) {
                parseSection(parser);
            } else if (parser.at(IDENT)) {
                parseEntry(parser);
            } else {
                parser.bumpError("unexpected token");
            }
        }
        file.complete(FILE);
        return parser.finish();
    }

    /**
     * Builds an attached lossless syntax tree with a fresh green cache.
     *
     * @param text the complete source text
     * @return a new immutable syntax tree whose text equals {@code text}
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static SyntaxTree tree(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final TokenBuffer tokens = tokenize(text);
        return parse(tokens).replay(GreenTreeSink.builder(tokens).build());
    }

    /**
     * Returns the shared detached empty-file tree used to initialize benchmark state cheaply.
     *
     * @return an immutable empty file tree
     */
    @NotNull
    @Contract(pure = true)
    public static SyntaxTree emptyTree() {
        return EMPTY_TREE;
    }

    /**
     * Repeats one deterministic configuration corpus until the requested minimum length is reached.
     *
     * <p>A zero request returns the empty string. A positive result consists of whole copies of the corpus generated
     * for a target of 1,024 characters. The result may therefore be longer than the requested minimum. The largest
     * accepted request is {@value #MAXIMUM_REPEATED_CHARS}, which leaves room for one complete corpus copy.
     *
     * @param targetChars the requested minimum number of UTF-16 code units
     * @return deterministic repeated configuration text
     * @throws IllegalArgumentException if {@code targetChars} is negative or too large for the corpus capacity
     */
    @NotNull
    @Contract(pure = true)
    public static String repeated(@Range(from = 0, to = MAXIMUM_REPEATED_CHARS) final int targetChars) {
        if (targetChars < 0) {
            throw new IllegalArgumentException("targetChars must not be negative: " + targetChars);
        }
        if (targetChars == 0) {
            return "";
        }
        final String block = BenchmarkInputs.config(1024);
        if (targetChars > Integer.MAX_VALUE - block.length()) {
            throw new IllegalArgumentException("targetChars is too large for the corpus capacity: " + targetChars);
        }
        final StringBuilder result = new StringBuilder(targetChars + block.length());
        while (result.length() < targetChars) {
            result.append(block);
        }
        return result.toString();
    }

    /**
     * Collects all configuration-entry nodes in document order.
     *
     * @param tree the tree to inspect
     * @return an unmodifiable list of entry cursors
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static @Unmodifiable List<SyntaxNode> entries(@NotNull final SyntaxTree tree) {
        Objects.requireNonNull(tree, "tree");
        final List<SyntaxNode> result = new ArrayList<>();
        for (final SyntaxNode node : tree.root().descendants()) {
            if (node.kind().equals(ENTRY)) {
                result.add(node);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Parses one section beginning at an opening bracket and all immediately following entries.
     *
     * @param parser the active parser positioned at an opening bracket
     */
    private static void parseSection(@NotNull final Parser parser) {
        final Marker section = parser.open();
        final Marker header = parser.open();
        parser.bump();
        parser.expect(IDENT);
        parser.expect(R_BRACKET);
        header.complete(HEADER);
        while (parser.at(IDENT)) {
            parseEntry(parser);
        }
        section.complete(SECTION);
    }

    /**
     * Parses one key, assignment token and optional value without recursing.
     *
     * @param parser the active parser positioned at an identifier
     */
    private static void parseEntry(@NotNull final Parser parser) {
        final Marker entry = parser.open();
        parser.bump();
        parser.expect(EQ);
        final Marker value = parser.open();
        if (parser.at(IDENT) || parser.at(NUMBER) || parser.at(STRING)) {
            parser.bump();
        }
        value.complete(VALUE);
        entry.complete(ENTRY);
    }

    /**
     * Scans one token while guaranteeing progress on every non-EOF input.
     *
     * @param cx the active lexer cursor
     * @return the registered token kind
     */
    @NotNull
    private static SyntaxKind scan(@NotNull final LexContext cx) {
        final int current = cx.peek();
        if (CharClass.ASCII_IDENT_START.contains(current)) {
            cx.eatWhile(CharClass.ASCII_IDENT_PART);
            return IDENT;
        }
        if (CharClass.ASCII_DIGIT.contains(current)) {
            cx.eatWhile(CharClass.ASCII_DIGIT);
            return NUMBER;
        }
        if (current == ' ' || current == '\t') {
            cx.eatWhile(CharClass.HORIZONTAL_SPACE);
            return WHITESPACE;
        }
        if (current == '\n') {
            cx.advance();
            return NEWLINE;
        }
        if (current == '\r') {
            cx.advance();
            cx.eat('\n');
            return NEWLINE;
        }
        if (current == '#') {
            cx.advance();
            cx.eatWhile(COMMENT_CONTENT);
            return COMMENT;
        }
        if (current == '[') {
            cx.advance();
            return L_BRACKET;
        }
        if (current == ']') {
            cx.advance();
            return R_BRACKET;
        }
        if (current == '=') {
            cx.advance();
            return EQ;
        }
        if (current == '"') {
            cx.advance();
            while (!cx.atEnd() && cx.peek() != '"' && cx.peek() != '\n') {
                cx.advance();
            }
            cx.eat('"');
            return STRING;
        }
        cx.advanceCodePoint();
        return ERROR_TOKEN;
    }
}
