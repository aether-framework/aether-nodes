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

package de.splatgames.aether.nodes.parse.grammar;

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.NumberShape;
import de.splatgames.aether.nodes.lex.RuleLexer;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.RecoveryScope;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Creates token inputs and exposes protected grammar operations to tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GrammarParsers {

    /**
     * Rule lexer for identifiers, decimal numbers, punctuation and horizontal space.
     */
    @NotNull
    private static final Lexer LEXER = RuleLexer.builder(GrammarKind.VOCABULARY)
            .whitespace(CharClass.HORIZONTAL_SPACE, kind(GrammarKind.WHITESPACE))
            .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, kind(GrammarKind.IDENT))
            .number(NumberShape.decimalInteger(), kind(GrammarKind.NUMBER))
            .punctuation()
            .build();

    /**
     * Prevents construction of the fixture holder.
     */
    private GrammarParsers() {
        throw new AssertionError("no instances");
    }

    /**
     * Resolves one declaration through the shared registry.
     *
     * @param declaration the declaration constant
     * @return the interned syntax kind
     */
    @NotNull
    static SyntaxKind kind(@NotNull final GrammarKind declaration) {
        return GrammarKind.KINDS.kind(declaration);
    }

    /**
     * Creates one literal token piece.
     *
     * @param kind the declared token kind
     * @param text the exact token spelling
     * @return a new fixture piece without flags
     */
    @NotNull
    static Piece piece(@NotNull final GrammarKind kind, @NotNull final String text) {
        return new Piece(kind, text);
    }

    /**
     * Builds a contiguous token buffer from literal pieces and appends EOF.
     *
     * @param pieces non-EOF pieces in raw order
     * @return an immutable token buffer
     */
    @NotNull
    static TokenBuffer buffer(@NotNull final Piece... pieces) {
        final StringBuilder text = new StringBuilder();
        for (final Piece piece : pieces) {
            text.append(piece.text());
        }
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("grammar.test", text.toString()));
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, GrammarKind.VOCABULARY);
        int offset = 0;
        for (final Piece piece : pieces) {
            builder.add(kind(piece.kind()), offset, 0);
            offset += piece.text().length();
        }
        return builder.build(offset);
    }

    /**
     * Tokenizes source text with the shared rule lexer.
     *
     * @param text the complete source text
     * @return a lossless token buffer
     */
    @NotNull
    static TokenBuffer tokens(@NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("grammar.test", text));
        return Tokenizer.tokenize(unit, GrammarKind.VOCABULARY, LEXER);
    }

    /**
     * Creates a parser with a fresh retaining collector.
     *
     * @param tokens the token input
     * @param options parser settings
     * @return a fresh parser
     */
    @NotNull
    static Parser parser(@NotNull final TokenBuffer tokens, @NotNull final ParseOptions options) {
        return Parser.create(tokens, options, Diagnostics.create());
    }

    /**
     * Creates the exposed grammar wrapper with ordinary test options.
     *
     * @param tokens the token input
     * @return a fresh grammar wrapper
     */
    @NotNull
    static TestGrammar grammar(@NotNull final TokenBuffer tokens) {
        return new TestGrammar(parser(tokens, ParseOptions.forTests()), GrammarKind.KINDS);
    }

    /**
     * Runs one value parse through the exposed grammar wrapper.
     *
     * @param <T> the entry result type
     * @param tokens the token input
     * @param options parser settings
     * @param entry the grammar entry method
     * @return the immutable parse result
     */
    @NotNull
    static <T> ParseResult<T> result(@NotNull final TokenBuffer tokens, @NotNull final ParseOptions options,
                                     @NotNull final Function<? super TestGrammar, ? extends T> entry) {
        return Parsing.parse(tokens, options, Diagnostics.create(),
                parser -> new TestGrammar(parser, GrammarKind.KINDS), entry);
    }

    /**
     * Describes one literal token before builder-owned EOF.
     *
     * @param kind the token declaration
     * @param text the exact spelling
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Piece(@NotNull GrammarKind kind, @NotNull String text) {
    }

    /**
     * Exposes protected {@link ParserBase} operations without changing their behaviour.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class TestGrammar extends ParserBase<GrammarKind> {

        /**
         * Creates a test grammar around one parser and binding.
         *
         * @param parser the parser to wrap
         * @param kinds the enum binding
         */
        TestGrammar(@NotNull final Parser parser, @NotNull final EnumKinds<GrammarKind> kinds) {
            super(parser, kinds);
        }

        /**
         * Returns the wrapped parser.
         *
         * @return the construction parser
         */
        @NotNull
        Parser exposedParser() {
            return this.parser();
        }

        /**
         * Returns the wrapped enum binding.
         *
         * @return the construction binding
         */
        @NotNull
        EnumKinds<GrammarKind> exposedKinds() {
            return this.kinds();
        }

        /**
         * Maps one declaration constant.
         *
         * @param constant the constant to map
         * @return its syntax kind
         */
        @NotNull
        SyntaxKind exposedKind(@NotNull final GrammarKind constant) {
            return this.kind(constant);
        }

        /**
         * Creates a set from declarations.
         *
         * @param first the first constant
         * @param rest additional constants
         * @return the new kind set
         */
        @NotNull
        KindSet exposedSet(@NotNull final GrammarKind first, @NotNull final GrammarKind... rest) {
            return this.set(first, rest);
        }

        /**
         * Returns the current enum constant when representable.
         *
         * @return the declaration constant or {@code null}
         */
        @Nullable
        GrammarKind exposedCurrent() {
            return this.current();
        }

        /**
         * Delegates a typed current-kind test.
         *
         * @param kind the declaration kind
         * @return whether it matches
         */
        boolean exposedAt(@NotNull final GrammarKind kind) {
            return this.at(kind);
        }

        /**
         * Delegates an open-kind current-kind test.
         *
         * @param kind the syntax kind
         * @return whether it matches
         */
        boolean exposedAt(@NotNull final SyntaxKind kind) {
            return this.at(kind);
        }

        /**
         * Delegates a set membership test.
         *
         * @param kinds the set to test
         * @return whether the current kind is a member
         */
        boolean exposedAtAny(@NotNull final KindSet kinds) {
            return this.atAny(kinds);
        }

        /**
         * Reports whether EOF is current.
         *
         * @return whether the cursor is at EOF
         */
        boolean exposedAtEof() {
            return this.atEof();
        }

        /**
         * Delegates typed optional consumption.
         *
         * @param kind the declaration kind
         * @return whether it was consumed
         */
        boolean exposedEat(@NotNull final GrammarKind kind) {
            return this.eat(kind);
        }

        /**
         * Delegates open-kind optional consumption.
         *
         * @param kind the syntax kind
         * @return whether it was consumed
         */
        boolean exposedEat(@NotNull final SyntaxKind kind) {
            return this.eat(kind);
        }

        /**
         * Delegates typed required consumption.
         *
         * @param kind the declaration kind
         * @return whether it was consumed
         */
        boolean exposedExpect(@NotNull final GrammarKind kind) {
            return this.expect(kind);
        }

        /**
         * Delegates open-kind required consumption.
         *
         * @param kind the syntax kind
         * @return whether it was consumed
         */
        boolean exposedExpect(@NotNull final SyntaxKind kind) {
            return this.expect(kind);
        }

        /**
         * Consumes the current significant token.
         */
        void exposedBump() {
            this.bump();
        }

        /**
         * Takes one required token.
         *
         * @param kind the declaration kind
         * @return the matched or missing token
         */
        @NotNull
        Token exposedTake(@NotNull final GrammarKind kind) {
            return this.take(kind);
        }

        /**
         * Takes one required token spelling.
         *
         * @param kind the declaration kind
         * @return the spelling or empty missing sentinel
         */
        @NotNull
        String exposedTakeText(@NotNull final GrammarKind kind) {
            return this.takeText(kind);
        }

        /**
         * Returns the current significant token span.
         *
         * @return the current span
         */
        @NotNull
        Span exposedCurrentSpan() {
            return this.currentSpan();
        }

        /**
         * Resolves one matched or missing token to its source span.
         *
         * @param token the token to resolve
         * @return the exact token or insertion span
         */
        @NotNull
        Span exposedSpan(@NotNull final Token token) {
            return this.span(token);
        }

        /**
         * Takes and decodes one decimal token.
         *
         * @param kind the declaration kind
         * @return the value or zero failure sentinel
         */
        long exposedTakeLong(@NotNull final GrammarKind kind) {
            return this.takeLong(kind);
        }

        /**
         * Opens one marker.
         *
         * @return the marker
         */
        @NotNull
        Marker exposedOpen() {
            return this.open();
        }

        /**
         * Completes one marker.
         *
         * @param marker the marker to complete
         * @param kind the node declaration
         * @return the completed marker
         */
        @NotNull
        CompletedMarker exposedComplete(@NotNull final Marker marker, @NotNull final GrammarKind kind) {
            return this.complete(marker, kind);
        }

        /**
         * Records one parser error.
         *
         * @param message the diagnostic message
         */
        void exposedError(@NotNull final String message) {
            this.error(message);
        }

        /**
         * Records one parser error and consumes.
         *
         * @param message the diagnostic message
         */
        void exposedBumpError(@NotNull final String message) {
            this.bumpError(message);
        }

        /**
         * Records one diagnostic with a caller-chosen code.
         *
         * @param code the diagnostic code
         * @param message the bound message
         * @param span the primary label span
         */
        void exposedReport(@NotNull final DiagnosticCode code, @NotNull final Message message,
                           @NotNull final Span span) {
            this.report(code, message, span);
        }

        /**
         * Records one diagnostic at a matched or missing token.
         *
         * @param code the diagnostic code
         * @param message the bound message
         * @param token the primary-label token
         */
        void exposedReportAt(@NotNull final DiagnosticCode code, @NotNull final Message message,
                             @NotNull final Token token) {
            this.reportAt(code, message, token);
        }

        /**
         * Opens one recovery scope.
         *
         * @param kinds the recovery boundaries
         * @return the new scope
         */
        @NotNull
        RecoveryScope exposedRecoverAt(@NotNull final KindSet kinds) {
            return this.recoverAt(kinds);
        }

        /**
         * Opens one nesting scope.
         *
         * @return the new scope
         */
        @NotNull
        NestingScope exposedNest() {
            return this.nest();
        }

        /**
         * Parses one separated sequence.
         *
         * @param <T> the value type
         * @param separator the separator declaration
         * @param close the closer declaration
         * @param first the element FIRST set
         * @param element the element callback
         * @return the unmodifiable retained values
         */
        @NotNull
        <T> @Unmodifiable List<T> exposedSeparated(@NotNull final GrammarKind separator,
                @NotNull final GrammarKind close,
                @NotNull final KindSet first, @NotNull final Supplier<? extends @Nullable T> element) {
            return this.separated(separator, close, first, element);
        }

        /**
         * Repeats elements to one of the supplied terminators.
         *
         * @param terminators the stopping set
         * @param first the element FIRST set
         * @param element the element callback
         * @param message the unexpected-token message
         */
        void exposedRepeatUntil(@NotNull final KindSet terminators, @NotNull final KindSet first,
                                @NotNull final Runnable element, @NotNull final String message) {
            this.repeatUntil(terminators, first, element, message);
        }

        /**
         * Parses one guarded delimited sequence.
         *
         * @param open the opening declaration
         * @param close the closing declaration
         * @param first the element FIRST set
         * @param element the element callback
         * @param message the unexpected-token message
         * @return whether the nesting guard allowed recursion
         */
        boolean exposedDelimited(@NotNull final GrammarKind open, @NotNull final GrammarKind close,
                                 @NotNull final KindSet first, @NotNull final Runnable element,
                                 @NotNull final String message) {
            return this.delimited(open, close, first, element, message);
        }
    }

    /**
     * Declares a second registry for construction and set-rejection tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum ForeignKind implements KindDeclaration {

        /**
         * Ordinary foreign token.
         */
        TOKEN(KindSpec.token()),

        /**
         * Required foreign EOF token.
         */
        EOF(KindSpec.eof()),

        /**
         * Required foreign error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * Foreign root node.
         */
        ROOT(KindSpec.node()),

        /**
         * Required foreign error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Foreign enum mapping and vocabulary.
         */
        @NotNull
        static final EnumKinds<ForeignKind> KINDS = EnumKinds.of(ForeignKind.class);

        /**
         * Immutable kind properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one foreign declaration.
         *
         * @param spec the immutable properties
         */
        ForeignKind(@NotNull final KindSpec spec) {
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
