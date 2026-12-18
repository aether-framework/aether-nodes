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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.EnumLexer;
import de.splatgames.aether.nodes.lex.LexMode;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenStream;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Supplies complete hand-written lexer-driver examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LexDriverSnippets {

    /**
     * Enum mapping and complete tiny-language vocabulary shared by every snippet.
     */
    @NotNull
    private static final EnumKinds<TinyKind> KINDS = EnumKinds.of(TinyKind.class);

    /**
     * Stateless tiny-language lexer used by option, stream and restart snippets.
     */
    @NotNull
    private static final Lexer LEXER = cx -> {
        if (cx.eatIf(CharClass.ASCII_IDENT_START)) {
            cx.eatWhile(CharClass.ASCII_IDENT_PART);
            return KINDS.kind(TinyKind.IDENT);
        }
        if (cx.eatIf(CharClass.HORIZONTAL_SPACE)) {
            cx.eatWhile(CharClass.HORIZONTAL_SPACE);
            return KINDS.kind(TinyKind.WHITESPACE);
        }
        if (cx.eat('+')) {
            return KINDS.kind(TinyKind.PLUS);
        }
        cx.advanceCodePoint();
        return KINDS.kind(TinyKind.ERROR_TOKEN);
    };

    /**
     * Prevents construction of the snippet container.
     */
    private LexDriverSnippets() {
    }

    /**
     * Tokenizes source with a direct syntax-kind lexer.
     *
     * @return the literal lossless token dump
     */
    @NotNull
    public static String handWrittenLexer() {
        final SourceUnit unit = unit("word?");
        // @formatter:off
        // @start region="handWrittenLexer"
        final Lexer lexer = cx -> {
            if (cx.eatIf(CharClass.ASCII_IDENT_START)) {
                cx.eatWhile(CharClass.ASCII_IDENT_PART);
                return KINDS.kind(TinyKind.IDENT);
            }
            cx.advanceCodePoint();
            return KINDS.kind(TinyKind.ERROR_TOKEN);
        };
        final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer);
        return tokens.dump();
        // @end
        // @formatter:on
    }

    /**
     * Adapts an enum-returning lexer to the registered kind vocabulary.
     *
     * @return the token count including EOF
     */
    public static int enumLexer() {
        final SourceUnit unit = unit("name");
        // @formatter:off
        // @start region="enumLexer"
        final EnumLexer<TinyKind> enumLexer = cx -> {
            cx.eatWhile(CharClass.ASCII_IDENT_PART);
            return TinyKind.IDENT;
        };
        final Lexer lexer = Lexer.of(KINDS, enumLexer);
        return Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer).size();
        // @end
        // @formatter:on
    }

    /**
     * Scans balanced interpolation delimiters with a structural mode stack.
     *
     * @return the token count including EOF
     */
    public static int lexerModes() {
        final SourceUnit unit = unit("{}a");
        // @formatter:off
        // @start region="lexerModes"
        final ModeStack initial = ModeStack.of(new Interpolation(0));
        final Lexer lexer = cx -> {
            if (cx.eat('{')) {
                cx.push(new Interpolation(1));
                return KINDS.kind(TinyKind.PLUS);
            }
            if (cx.eat('}')) {
                cx.pop();
                return KINDS.kind(TinyKind.PLUS);
            }
            cx.advanceCodePoint();
            return KINDS.kind(TinyKind.IDENT);
        };
        return Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer,
                LexOptions.defaults().withInitialModes(initial)).size();
        // @end
        // @formatter:on
    }

    /**
     * Applies a sub-range and explicit token budget.
     *
     * @return selected start, selected end and token budget
     */
    @NotNull
    public static List<Integer> lexOptionsRange() {
        final SourceUnit unit = unit("__abc__");
        // @formatter:off
        // @start region="lexOptionsRange"
        final LexOptions options = LexOptions.defaults()
                .withRange(2, 7)
                .withMaxTokens(32);
        final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER, options);
        return List.of(tokens.startOffset(), tokens.endOffset(), options.maxTokens());
        // @end
        // @formatter:on
    }

    /**
     * Pulls every token name through the streaming cursor.
     *
     * @return token names ending in EOF
     */
    @NotNull
    public static List<String> pullTokens() {
        final SourceUnit unit = unit("a+b");
        // @formatter:off
        // @start region="pullTokens"
        final TokenStream stream = Tokenizer.stream(unit, KINDS.vocabulary(), LEXER, LexOptions.defaults());
        final List<String> names = new ArrayList<>();
        while (stream.advance()) {
            names.add(stream.kind().name());
        }
        return names;
        // @end
        // @formatter:on
    }

    /**
     * Restarts a stream from a recorded mode state.
     *
     * @return whether the restarted stream has a first token
     */
    public static boolean restartFromState() {
        final SourceUnit unit = unit("a+b");
        // @formatter:off
        // @start region="restartFromState"
        final ModeStack base = ModeStack.of(new Interpolation(0));
        final ModeTable states = ModeTable.create(base);
        final LexOptions options = LexOptions.defaults()
                .withInitialModes(base)
                .withStates(states)
                .withLookahead(true);
        final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER, options);
        final int state = tokens.state(0);
        final TokenStream suffix = Tokenizer.stream(unit, KINDS.vocabulary(), LEXER,
                options.withRange(tokens.start(0), tokens.endOffset())
                        .withInitialModes(states.stack(state)));
        return suffix.advance();
        // @end
        // @formatter:on
    }

    /**
     * Preserves a prefix boundary while relexing a recorded suffix.
     *
     * @return the literal dump of the equivalent relexed buffer
     */
    @NotNull
    public static String relexSuffix() {
        final SourceUnit unit = unit("a+b");
        // @formatter:off
        // @start region="relexSuffix"
        final ModeStack base = ModeStack.of(new Interpolation(0));
        final ModeTable states = ModeTable.create(base);
        final LexOptions options = LexOptions.defaults().withInitialModes(base).withStates(states);
        final TokenBuffer original = Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER, options);
        final TokenBuffer relexed = Tokenizer.relexFrom(original, 0, states.stack(original.state(0)),
                LEXER, options);
        return relexed.dump();
        // @end
        // @formatter:on
    }

    /**
     * Creates a standalone source unit for one snippet.
     *
     * @param text the complete source contents
     * @return a new standalone unit
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("tiny.lex", text));
    }

    /**
     * Declares the tiny language used by lexer-driver snippets.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum TinyKind implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),

        /**
         * Addition or delimiter token.
         */
        PLUS(KindSpec.fixed("+")),

        /**
         * Horizontal-space trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Required error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * Required EOF token.
         */
        EOF(KindSpec.eof()),

        /**
         * Ordinary root node.
         */
        ROOT(KindSpec.node()),

        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Immutable kind properties copied during registration.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec the immutable properties
         */
        TinyKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the declaration properties.
         *
         * @return the immutable kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Captures interpolation depth as immutable lexer state.
     *
     * @param braceDepth the nesting depth
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Interpolation(int braceDepth) implements LexMode {
    }
}
