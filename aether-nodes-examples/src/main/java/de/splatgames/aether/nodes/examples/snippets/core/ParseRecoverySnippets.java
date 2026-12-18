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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexMode;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.Checkpoint;
import de.splatgames.aether.nodes.parse.ExpectationScope;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.RecoveryScope;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Supplies complete resilient-parser examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ParseRecoverySnippets {

    /**
     * Enum mapping and vocabulary shared by every resilient-parser snippet.
     */
    @NotNull
    private static final EnumKinds<RecoveryKind> KINDS = EnumKinds.of(RecoveryKind.class);

    /**
     * Stateless base mode supplied when a parser requests suffix relexing.
     */
    @NotNull
    private static final ModeStack BASE_MODES = ModeStack.of(new BaseMode());

    /**
     * Lexer that treats a slash as ordinary punctuation.
     */
    @NotNull
    private static final Lexer STANDARD_LEXER = context -> lex(context, kind(RecoveryKind.STAR));

    /**
     * Lexer that treats a slash as a context-selected literal token.
     */
    @NotNull
    private static final Lexer CONTEXTUAL_LEXER = context -> lex(context, kind(RecoveryKind.NUMBER));

    /**
     * Prevents construction of the snippet container.
     */
    private ParseRecoverySnippets() {
    }

    /**
     * Runs the beginner value-parsing driver and retrieves its value.
     *
     * @return the number of consumed significant tokens
     */
    public static int parseValue() {
        final TokenBuffer tokens = tokens("one two");
        // @formatter:off
        // @start region="parseValue"
        final ParseResult<Integer> result = Parsing.parse(
                tokens, parser -> parser, parser -> {
                    while (!parser.atEof()) {
                        parser.bump();
                    }
                    return parser.position();
                });
        return result.valueOrThrow();
        // @end
        // @formatter:on
    }

    /**
     * Runs the beginner tree-parsing driver with a driver-owned root.
     *
     * @return the literal event dump
     */
    @NotNull
    public static String parseTree() {
        final TokenBuffer tokens = tokens("one,two");
        // @formatter:off
        // @start region="parseTree"
        final ParseResult<Void> result = Parsing.parseTree(
                tokens, kind(RecoveryKind.ROOT), parser -> parser, parser -> {
                    while (!parser.atEof()) {
                        parser.bump();
                    }
                });
        return Objects.requireNonNull(result.events()).dump();
        // @end
        // @formatter:on
    }

    /**
     * Requires a delimiter while retaining a useful value and completeness status.
     *
     * @return the status and literal diagnostic message
     */
    @NotNull
    public static String expectRecovery() {
        final TokenBuffer tokens = tokens("name");
        // @formatter:off
        // @start region="expectRecovery"
        final ParseResult<String> result = Parsing.parse(
                tokens, parser -> parser, parser -> {
                    parser.expect(kind(RecoveryKind.IDENT));
                    parser.expect(kind(RecoveryKind.SEMI));
                    return "declaration";
                });
        final Diagnostic diagnostic = result.diagnostics().getFirst();
        return result.status() + ": " + diagnostic.message().toPlainString();
        // @end
        // @formatter:on
    }

    /**
     * Replaces implementation-level token probes with one grammar label.
     *
     * @return the literal expected-token message
     */
    @NotNull
    public static String expectingLabel() {
        final TokenBuffer tokens = tokens(";");
        final Diagnostics diagnostics = Diagnostics.create();
        final Parser parser = Parser.create(tokens, ParseOptions.defaults(), diagnostics);
        // @formatter:off
        // @start region="expectingLabel"
        try (ExpectationScope ignored = parser.expecting("value")) {
            parser.at(kind(RecoveryKind.NUMBER));
            parser.at(kind(RecoveryKind.IDENT));
        }
        parser.errorExpected();
        return diagnostics.finish().get(0).message().toPlainString();
        // @end
        // @formatter:on
    }

    /**
     * Skips one malformed region while ignoring a recovery token inside balanced parentheses.
     *
     * @return the literal recovered tree dump
     */
    @NotNull
    public static String recoverySkip() {
        final TokenBuffer tokens = tokens("bad(;);ok");
        final KindSet statementEnd = KindSet.of(kind(RecoveryKind.SEMI));
        // @formatter:off
        // @start region="recoverySkip"
        final ParseResult<Void> result = Parsing.parseTree(
                tokens, kind(RecoveryKind.ROOT), parser -> parser, parser -> {
                    try (RecoveryScope ignored = parser.recoverAt(statementEnd)) {
                        parser.skipToRecovery("expected statement");
                        parser.expect(kind(RecoveryKind.SEMI));
                    }
                    parser.expect(kind(RecoveryKind.IDENT));
                });
        return Objects.requireNonNull(result.events()).dump();
        // @end
        // @formatter:on
    }

    /**
     * Tries one branch and restores the parser before selecting the surviving branch.
     *
     * @return whether the surviving identifier branch matched
     */
    public static boolean speculativeBranch() {
        final TokenBuffer tokens = tokens("name");
        // @formatter:off
        // @start region="speculativeBranch"
        final ParseResult<Boolean> result = Parsing.parse(
                tokens, parser -> parser, parser -> {
                    try (Checkpoint branch = parser.checkpoint()) {
                        if (parser.at(kind(RecoveryKind.NUMBER))) {
                            parser.bump();
                            return true;
                        }
                        parser.rewind(branch);
                    }
                    return parser.expect(kind(RecoveryKind.IDENT));
                });
        return result.valueOrThrow();
        // @end
        // @formatter:on
    }

    /**
     * Stops recursive descent when a guarded nesting request overflows.
     *
     * @return the overflow classification
     */
    @NotNull
    public static InputStatus nestingGuard() {
        final TokenBuffer tokens = tokens("((name))");
        final ParseOptions options = ParseOptions.defaults().withMaxNesting(1);
        // @formatter:off
        // @start region="nestingGuard"
        final ParseResult<String> result = Parsing.parse(
                tokens, options, Diagnostics.create(), parser -> parser, parser -> {
                    try (NestingScope outer = parser.nest()) {
                        parser.bump();
                        try (NestingScope nested = parser.nest()) {
                            if (!nested.overflowed()) {
                                parser.bump();
                            }
                        }
                    }
                    while (!parser.atEof()) {
                        parser.bump();
                    }
                    return "done";
                });
        return result.status();
        // @end
        // @formatter:on
    }

    /**
     * Selects read-eval-print-loop behavior from the closed input status.
     *
     * @return the action selected for a missing delimiter at EOF
     */
    @NotNull
    public static String inputStatusRepl() {
        final TokenBuffer tokens = tokens("name");
        final ParseResult<String> result = Parsing.parse(tokens, parser -> parser, parser -> {
            parser.bump();
            parser.expect(kind(RecoveryKind.SEMI));
            return "declaration";
        });
        // @formatter:off
        // @start region="inputStatusRepl"
        return switch (result.status()) {
            case COMPLETE -> "evaluate";
            case INCOMPLETE -> "read another line";
            case INVALID -> "show diagnostics";
            case EMPTY -> "show prompt";
        };
        // @end
        // @formatter:on
    }

    /**
     * Relexes an unconsumed slash after the grammar selects a context.
     *
     * @return the literal tree dump with the reclassified slash
     */
    @NotNull
    public static String relexContextSwitch() {
        final TokenBuffer tokens = tokens("a/b", STANDARD_LEXER);
        final ParseOptions options = ParseOptions.tree().withRelexing(true);
        // @formatter:off
        // @start region="relexContextSwitch"
        final ParseResult<Void> result = Parsing.parseTree(
                tokens, kind(RecoveryKind.ROOT), options, Diagnostics.create(),
                parser -> parser, parser -> {
                    parser.expect(kind(RecoveryKind.IDENT));
                    parser.relexFrom(BASE_MODES, CONTEXTUAL_LEXER);
                    while (!parser.atEof()) {
                        parser.bump();
                    }
                });
        return Objects.requireNonNull(result.events()).dump();
        // @end
        // @formatter:on
    }

    /**
     * Tokenizes one complete snippet input with the standard lexer.
     *
     * @param text the complete source text
     * @return a lossless token buffer
     */
    @NotNull
    private static TokenBuffer tokens(@NotNull final String text) {
        return tokens(text, STANDARD_LEXER);
    }

    /**
     * Tokenizes one complete snippet input with a selected lexer.
     *
     * @param text the complete source text
     * @param lexer the lexer callback
     * @return a lossless token buffer
     */
    @NotNull
    private static TokenBuffer tokens(@NotNull final String text, @NotNull final Lexer lexer) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("parse-recovery.example", text));
        return Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer);
    }

    /**
     * Lexes one token while allowing the caller to select the slash kind.
     *
     * @param context the active lexer context
     * @param slashKind the token kind returned for a slash
     * @return the recognized token kind
     */
    @NotNull
    private static SyntaxKind lex(@NotNull final de.splatgames.aether.nodes.lex.LexContext context,
                                  @NotNull final SyntaxKind slashKind) {
        if (context.eatIf(CharClass.ASCII_IDENT_START)) {
            context.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(RecoveryKind.IDENT);
        }
        if (context.eatIf(CharClass.HORIZONTAL_SPACE)) {
            context.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(RecoveryKind.WHITESPACE);
        }
        if (context.eat('(')) {
            return kind(RecoveryKind.L_PAREN);
        }
        if (context.eat(')')) {
            return kind(RecoveryKind.R_PAREN);
        }
        if (context.eat(',')) {
            return kind(RecoveryKind.COMMA);
        }
        if (context.eat(';')) {
            return kind(RecoveryKind.SEMI);
        }
        if (context.eat('/')) {
            return slashKind;
        }
        context.advanceCodePoint();
        return kind(RecoveryKind.ERROR_TOKEN);
    }

    /**
     * Resolves one snippet declaration to its interned kind.
     *
     * @param declaration the declaration
     * @return the registered syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final RecoveryKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Supplies the stateless mode used by suffix relexing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record BaseMode() implements LexMode {
    }

    /**
     * Declares the tiny language used by resilient-parser snippets.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum RecoveryKind implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),

        /**
         * Number-like token used by contextual relexing.
         */
        NUMBER(KindSpec.token()),

        /**
         * Slash punctuation before contextual relexing.
         */
        STAR(KindSpec.fixed("/")),

        /**
         * Opening parenthesis token.
         */
        L_PAREN(KindSpec.fixed("(")),

        /**
         * Closing parenthesis token.
         */
        R_PAREN(KindSpec.fixed(")")),

        /**
         * Comma token.
         */
        COMMA(KindSpec.fixed(",")),

        /**
         * Semicolon token.
         */
        SEMI(KindSpec.fixed(";")),

        /**
         * Horizontal-space trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Required error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * Required end-of-input token.
         */
        EOF(KindSpec.eof()),

        /**
         * Complete parse root node.
         */
        ROOT(KindSpec.node()),

        /**
         * Required parser error node.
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
         * @param spec the immutable kind properties
         */
        RecoveryKind(@NotNull final KindSpec spec) {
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
