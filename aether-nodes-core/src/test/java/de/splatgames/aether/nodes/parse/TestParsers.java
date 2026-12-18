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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Creates literal token inputs and parser cursors shared by parser tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TestParsers {

    /**
     * Prevents construction of the fixture holder.
     */
    private TestParsers() {
        throw new AssertionError("no instances");
    }

    /**
     * Resolves one fixture declaration through the shared registry.
     *
     * @param declaration the declaration to resolve
     * @return the registered syntax kind
     */
    @NotNull
    static SyntaxKind kind(@NotNull final ParseKind declaration) {
        return ParseKind.KINDS.kind(declaration);
    }

    /**
     * Creates one literal token piece without lexer flags.
     *
     * @param kind the token declaration
     * @param text the exact token spelling
     * @return a new literal piece
     */
    @NotNull
    static Piece piece(@NotNull final ParseKind kind, @NotNull final String text) {
        return new Piece(kind, text, 0);
    }

    /**
     * Creates one literal token piece with lexer-settable flags.
     *
     * @param kind the token declaration
     * @param text the exact token spelling
     * @param flags lexer-settable flags
     * @return a new literal piece
     */
    @NotNull
    static Piece piece(@NotNull final ParseKind kind, @NotNull final String text, final int flags) {
        return new Piece(kind, text, flags);
    }

    /**
     * Builds a contiguous token buffer and appends EOF at the complete text end.
     *
     * @param pieces non-EOF literal tokens in raw order
     * @return a new immutable token buffer
     */
    @NotNull
    static TokenBuffer buffer(@NotNull final Piece... pieces) {
        final StringBuilder text = new StringBuilder();
        for (final Piece piece : pieces) {
            text.append(piece.text());
        }
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("parser.test", text.toString()));
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, ParseKind.KINDS.vocabulary());
        int offset = 0;
        for (final Piece piece : pieces) {
            builder.add(kind(piece.kind()), offset, piece.flags());
            offset += piece.text().length();
        }
        return builder.build(offset);
    }

    /**
     * Creates a parser with a fresh retaining diagnostics collector.
     *
     * @param tokens the literal token buffer
     * @param options the parser options
     * @return a fresh parser cursor
     */
    @NotNull
    static Parser parser(@NotNull final TokenBuffer tokens, @NotNull final ParseOptions options) {
        return Parser.create(tokens, options, Diagnostics.create());
    }

    /**
     * Runs one value parse with explicit options and a parser entry function.
     *
     * @param <T> the result value type
     * @param tokens the literal token buffer
     * @param options parser settings
     * @param entry the parser entry function
     * @return the immutable parse result
     */
    @NotNull
    static <T> ParseResult<T> result(@NotNull final TokenBuffer tokens, @NotNull final ParseOptions options,
                                     @NotNull final Function<? super Parser, ? extends T> entry) {
        return Parsing.parse(tokens, options, Diagnostics.create(), parser -> parser, entry);
    }

    /**
     * Runs one tree parse with a driver-owned fixture root.
     *
     * @param tokens the literal token buffer
     * @param options event-mode parser settings
     * @param entry the parser entry consumer
     * @return the immutable tree parse result
     */
    @NotNull
    static ParseResult<Void> treeResult(@NotNull final TokenBuffer tokens, @NotNull final ParseOptions options,
                                        @NotNull final Consumer<? super Parser> entry) {
        return Parsing.parseTree(tokens, kind(ParseKind.ROOT), options, Diagnostics.create(), parser -> parser, entry);
    }

    /**
     * Creates a complete flat root over every non-EOF significant token.
     *
     * @param tokens the literal token input
     * @return finalized event-mode parse events
     */
    @NotNull
    static ParseEvents flatEvents(@NotNull final TokenBuffer tokens) {
        final Parser parser = parser(tokens, ParseOptions.tree());
        final Marker root = parser.open();
        while (!parser.atEof()) {
            parser.bump();
        }
        root.complete(kind(ParseKind.ROOT));
        return parser.finish();
    }

    /**
     * Describes one literal raw token before the builder-owned EOF token.
     *
     * @param kind the fixture token declaration
     * @param text the exact spelling
     * @param flags lexer-settable flags
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Piece(@NotNull ParseKind kind, @NotNull String text, int flags) {
    }

    /**
     * Declares a second registry used to prove foreign-kind and foreign-set rejection.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum ForeignKind implements de.splatgames.aether.nodes.kind.KindDeclaration {

        /**
         * Foreign ordinary token.
         */
        TOKEN(de.splatgames.aether.nodes.kind.KindSpec.token()),

        /**
         * Foreign required error token.
         */
        ERROR_TOKEN(de.splatgames.aether.nodes.kind.KindSpec.errorToken()),

        /**
         * Foreign required EOF token.
         */
        EOF(de.splatgames.aether.nodes.kind.KindSpec.eof()),

        /**
         * Foreign ordinary node.
         */
        ROOT(de.splatgames.aether.nodes.kind.KindSpec.node()),

        /**
         * Foreign required error node.
         */
        ERROR_NODE(de.splatgames.aether.nodes.kind.KindSpec.errorNode());

        /**
         * Foreign enum mapping and vocabulary.
         */
        static final de.splatgames.aether.nodes.kind.EnumKinds<ForeignKind> KINDS =
                de.splatgames.aether.nodes.kind.EnumKinds.of(ForeignKind.class);

        /**
         * Immutable kind properties copied during registration.
         */
        @NotNull
        private final de.splatgames.aether.nodes.kind.KindSpec spec;

        /**
         * Creates one foreign declaration.
         *
         * @param spec the immutable kind properties
         */
        ForeignKind(@NotNull final de.splatgames.aether.nodes.kind.KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns properties copied into the foreign registry.
         *
         * @return the immutable specification
         */
        @NotNull
        @Override
        public de.splatgames.aether.nodes.kind.KindSpec spec() {
            return this.spec;
        }
    }

}
