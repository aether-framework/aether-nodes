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

package de.splatgames.aether.nodes.examples.signatures;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.RuleLexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares the token kinds and lexer used by both Java-like signature example parsers.
 *
 * <p>Identifiers use ASCII letters, digits and underscores, with {@code $} accepted in both the first and following
 * positions. Other characters, including non-ASCII letters, non-breaking spaces and a byte-order mark, become error
 * tokens carrying {@code AN0100}. The angle brackets form a declared bracket pair so nesting recovery can skip one
 * complete generic argument group after the parser's depth limit is reached.
 *
 * <p>The enum, its vocabulary and its lexer are immutable and thread-safe. Each call to {@link #tokenize(String)}
 * creates an independent source unit named {@value #UNIT_NAME}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SigParser
 * @see SigGrammar
 */
// @formatter:off
// @start region="sigKindVocabulary"
@SuppressWarnings("ImmutableEnumChecker")
public enum SigKind implements KindDeclaration {

    /**
     * Opening parenthesis.
     */
    L_PAREN(KindSpec.fixed("(")),

    /**
     * Closing parenthesis.
     */
    R_PAREN(KindSpec.fixed(")")),

    /**
     * Opening array bracket.
     */
    L_BRACKET(KindSpec.fixed("[")),

    /**
     * Closing array bracket.
     */
    R_BRACKET(KindSpec.fixed("]")),

    /**
     * Opening generic-argument bracket.
     */
    LT(KindSpec.fixed("<")),

    /**
     * Closing generic-argument bracket.
     */
    GT(KindSpec.fixed(">")),

    /**
     * List separator.
     */
    COMMA(KindSpec.fixed(",")),

    /**
     * Qualified-name separator.
     */
    DOT(KindSpec.fixed(".")),

    /**
     * Java-like identifier.
     */
    IDENT(KindSpec.token().withDisplay("identifier")),

    /**
     * Pattern white space ignored by the parser.
     */
    WHITESPACE(KindSpec.trivia()),

    /**
     * Character rejected by the lexer.
     */
    UNKNOWN(KindSpec.errorToken()),

    /**
     * End of the token stream.
     */
    EOF(KindSpec.eof()),

    /**
     * Parser recovery node.
     */
    ERROR(KindSpec.errorNode());

    /**
     * Registered kinds for the signature vocabulary.
     */
    @NotNull
    public static final EnumKinds<SigKind> KINDS = EnumKinds.of(SigKind.class);

    /**
     * Vocabulary with parentheses, square brackets and angle brackets declared as balanced pairs.
     */
    @NotNull
    public static final Vocabulary VOCABULARY = KINDS.vocabulary().toBuilder()
            .bracket(KINDS.kind(LT), KINDS.kind(GT))
            .build();

    /**
     * Lexer shared by the hand-written and combinator parsers.
     */
    @NotNull
    public static final Lexer LEXER = RuleLexer.builder(VOCABULARY)
            .whitespace(CharClass.PATTERN_WHITE_SPACE, KINDS.kind(WHITESPACE))
            .identifiers(CharClass.ASCII_IDENT_START.or(CharClass.of("$")),
                    CharClass.ASCII_IDENT_PART.or(CharClass.of("$")), KINDS.kind(IDENT))
            .punctuation()
            .build();
    // @end
    // @formatter:on

    /**
     * Name assigned to the standalone source unit created for one signature.
     */
    @NotNull
    public static final String UNIT_NAME = "<signature>";

    /**
     * Declaration used to register the enum constant.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Creates one declared signature kind.
     *
     * @param spec declaration used to register the kind
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    SigKind(@NotNull final KindSpec spec) {
        this.spec = Objects.requireNonNull(spec, "spec");
    }

    /**
     * Tokenizes one standalone Java-like signature without throwing for malformed text.
     *
     * <p>The returned buffer owns a fresh source unit named {@value #UNIT_NAME}. Offsets are UTF-16 offsets into
     * {@code text}. Lexical errors are represented by diagnostics and error tokens in the buffer.
     *
     * @param text signature text to tokenize
     * @return the complete token buffer, including its end-of-file token
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    public static TokenBuffer tokenize(@NotNull final String text) {
        return Tokenizer.tokenize(SourceText.of(UNIT_NAME, Objects.requireNonNull(text, "text")), VOCABULARY, LEXER);
    }

    /**
     * Returns the declaration used by {@link #KINDS}.
     *
     * @return this constant's declaration
     */
    @Override
    @NotNull
    public KindSpec spec() {
        return this.spec;
    }
}
