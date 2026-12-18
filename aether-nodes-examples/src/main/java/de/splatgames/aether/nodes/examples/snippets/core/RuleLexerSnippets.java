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
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.NumberShape;
import de.splatgames.aether.nodes.lex.RuleLexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies complete rule-lexer examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RuleLexerSnippets {

    /**
     * Enum mapping and complete tiny-language vocabulary shared by every snippet.
     */
    @NotNull
    private static final EnumKinds<TinyKind> KINDS = EnumKinds.of(TinyKind.class);

    /**
     * Prevents construction of the snippet container.
     */
    private RuleLexerSnippets() {
    }

    /**
     * Builds a lexer for identifiers, numbers, punctuation and horizontal space.
     *
     * @return the literal token dump
     */
    @NotNull
    public static String ruleLexerBasics() {
        final SourceUnit unit = unit("let + 42");
        // @formatter:off
        // @start region="ruleLexerBasics"
        final Lexer lexer = RuleLexer.builder(KINDS.vocabulary())
                .whitespace(CharClass.HORIZONTAL_SPACE, KINDS.kind(TinyKind.WHITESPACE))
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                        KINDS.kind(TinyKind.IDENT))
                .number(NumberShape.decimalInteger(), KINDS.kind(TinyKind.NUMBER))
                .punctuation()
                .build();
        final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer);
        return tokens.dump();
        // @end
        // @formatter:on
    }

    /**
     * Builds the same basic lexer through enum declaration constants.
     *
     * @return the literal token dump
     */
    @NotNull
    public static String ruleLexerEnum() {
        final SourceUnit unit = unit("let + 42");
        // @formatter:off
        // @start region="ruleLexerEnum"
        final Lexer lexer = RuleLexer.builder(KINDS)
                .whitespace(CharClass.HORIZONTAL_SPACE, TinyKind.WHITESPACE)
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, TinyKind.IDENT)
                .number(NumberShape.decimalInteger(), TinyKind.NUMBER)
                .punctuation()
                .build();
        final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer);
        return tokens.dump();
        // @end
        // @formatter:on
    }

    /**
     * Combines line, nesting block and quoted-literal rules.
     *
     * @return the literal token dump
     */
    @NotNull
    public static String ruleLexerComments() {
        final SourceUnit unit = unit("(* outer (* inner *) done *) \"ok\"");
        // @formatter:off
        // @start region="ruleLexerComments"
        final Lexer lexer = RuleLexer.builder(KINDS.vocabulary())
                .whitespace(CharClass.HORIZONTAL_SPACE, KINDS.kind(TinyKind.WHITESPACE))
                .lineComment("//", KINDS.kind(TinyKind.COMMENT))
                .blockComment("(*", "*)", true, KINDS.kind(TinyKind.COMMENT))
                .quoted('"', '\\', false, KINDS.kind(TinyKind.STRING))
                .build();
        return Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer).dump();
        // @end
        // @formatter:on
    }

    /**
     * Configures a prefixed integer shape with a separator and longest-first suffixes.
     *
     * @return the literal shape description
     */
    @NotNull
    public static String numberShapes() {
        // @formatter:off
        // @start region="numberShapes"
        final NumberShape shape = NumberShape.decimalInteger()
                .withSeparator('_')
                .withRadixPrefixes()
                .withSuffixes("L", "u8");
        return shape.toString();
        // @end
        // @formatter:on
    }

    /**
     * Creates one standalone source unit for a snippet.
     *
     * @param text the complete source
     * @return a new standalone source unit
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("rule.lex", text));
    }

    /**
     * Declares the tiny language used by rule-lexer snippets.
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
         * Number token.
         */
        NUMBER(KindSpec.token()),

        /**
         * Quoted-string token.
         */
        STRING(KindSpec.token()),

        /**
         * Reserved {@code let} keyword.
         */
        LET(KindSpec.keyword("let")),

        /**
         * Plus-sign punctuation.
         */
        PLUS(KindSpec.fixed("+")),

        /**
         * Horizontal-space trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Comment trivia.
         */
        COMMENT(KindSpec.comment()),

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
}
