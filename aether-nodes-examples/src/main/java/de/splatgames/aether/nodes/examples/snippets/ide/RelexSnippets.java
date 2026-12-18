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

package de.splatgames.aether.nodes.examples.snippets.ide;

import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.relex.IncrementalRelexer;
import de.splatgames.aether.nodes.ide.relex.RelexResult;
import de.splatgames.aether.nodes.ide.relex.RelexVerifier;
import de.splatgames.aether.nodes.ide.relex.TextDelta;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies complete source-edit and incremental-relex examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RelexSnippets {

    /**
     * Enum mapping and vocabulary for the relex example.
     */
    @NotNull
    private static final EnumKinds<TinyKind> KINDS = EnumKinds.of(TinyKind.class);

    /**
     * Stateless lexer for identifiers, spaces, addition and malformed characters.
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
    private RelexSnippets() {
    }

    /**
     * Applies one replacement to the current text.
     *
     * @return the literal edited text
     */
    @NotNull
    public static String applyReplacement() {
        // @formatter:off
        // @start region="applyReplacement"
        final TextReplacement replacement = new TextReplacement(TextRange.of(4, 5), "cd");
        return replacement.applyTo("a + b");
        // @end
        // @formatter:on
    }

    /**
     * Covers two sequential replacements with one delta.
     *
     * @return the delta covering offsets zero through six
     */
    @NotNull
    public static TextDelta coveringDelta() {
        // @formatter:off
        // @start region="coveringDelta"
        final List<TextReplacement> replacements = List.of(
                new TextReplacement(TextRange.of(0, 1), "x"),
                new TextReplacement(TextRange.of(5, 6), "y"));
        return TextDelta.covering(replacements);
        // @end
        // @formatter:on
    }

    /**
     * Relexes one edited unit and verifies it against full tokenization.
     *
     * @return {@code true} when incremental and full tokenization agree
     */
    public static boolean relexAfterEdit() {
        // @formatter:off
        // @start region="relexAfterEdit"
        final ModeTable states = ModeTable.create(LexOptions.defaults().initialModes());
        final IncrementalRelexer relexer = IncrementalRelexer.of(LEXER, KINDS.vocabulary(),
                LexOptions.defaults().withStates(states).withLookahead(true));
        final TokenBuffer before = relexer.tokenize(SourceUnit.standalone(SourceText.of("demo", "a + b")));
        final TextReplacement edit = new TextReplacement(TextRange.of(4, 5), "cd");
        final SourceUnit after = SourceUnit.standalone(SourceText.of("demo", edit.applyTo("a + b")));
        final RelexResult result = relexer.relex(before, after, TextDelta.of(edit));
        return RelexVerifier.firstDifference(result.tokens(), relexer.tokenize(after)) == null;
        // @end
        // @formatter:on
    }

    /**
     * Declares the token vocabulary used by the relex example.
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
         * Addition operator.
         */
        PLUS(KindSpec.fixed("+")),

        /**
         * Horizontal whitespace trivia.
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
         * Root node.
         */
        ROOT(KindSpec.node()),

        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Immutable declaration properties.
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
