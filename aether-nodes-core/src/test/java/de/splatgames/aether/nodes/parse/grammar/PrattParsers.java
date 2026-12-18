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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Creates literal token inputs, atoms and parse results shared by Pratt tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PrattParsers {

    /**
     * Vocabulary with balanced groups used by nesting-overflow scans.
     */
    @NotNull
    private static final Vocabulary VOCABULARY = PrattKind.KINDS.vocabulary();

    /**
     * Prevents construction of the fixture holder.
     */
    private PrattParsers() {
        throw new AssertionError("no instances");
    }

    /**
     * Resolves one fixture declaration through the shared registry.
     *
     * @param declaration the declaration to resolve
     * @return the registered syntax kind
     */
    @NotNull
    static SyntaxKind kind(@NotNull final PrattKind declaration) {
        return PrattKind.KINDS.kind(declaration);
    }

    /**
     * Creates one literal token piece without lexer flags.
     *
     * @param kind the token declaration
     * @param text the exact token spelling
     * @return a new literal piece
     */
    @NotNull
    static Piece piece(@NotNull final PrattKind kind, @NotNull final String text) {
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
    static Piece piece(@NotNull final PrattKind kind, @NotNull final String text, final int flags) {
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
        Objects.requireNonNull(pieces, "pieces");
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < pieces.length; index++) {
            text.append(Objects.requireNonNull(pieces[index], "pieces[" + index + "]").text());
        }
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("pratt.test", text.toString()));
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, VOCABULARY);
        int offset = 0;
        for (final Piece piece : pieces) {
            builder.add(kind(piece.kind()), offset, piece.flags());
            offset += piece.text().length();
        }
        return builder.build(offset);
    }

    /**
     * Creates a fresh parser with an independent retaining diagnostic collector.
     *
     * @param tokens the literal token buffer
     * @param options the parser options
     * @return a new parser cursor
     */
    @NotNull
    static Parser parser(@NotNull final TokenBuffer tokens, @NotNull final ParseOptions options) {
        return Parser.create(tokens, options, Diagnostics.create());
    }

    /**
     * Runs a tree parse with a driver-owned root.
     *
     * @param tokens the literal token input
     * @param options event-mode parser settings
     * @param entry the parser operation inside the root
     * @return the immutable tree parse result
     */
    @NotNull
    static ParseResult<Void> treeResult(@NotNull final TokenBuffer tokens, @NotNull final ParseOptions options,
                                        @NotNull final Consumer<? super Parser> entry) {
        return Parsing.parseTree(tokens, kind(PrattKind.ROOT), options, Diagnostics.create(),
                parser -> parser, entry);
    }

    /**
     * Runs a value parse with explicit parser settings.
     *
     * @param <V> the result value type
     * @param tokens the literal token input
     * @param options parser settings
     * @param entry the parser entry function
     * @return the immutable value parse result
     */
    @NotNull
    static <V> ParseResult<V> valueResult(@NotNull final TokenBuffer tokens,
                                          @NotNull final ParseOptions options,
                                          @NotNull final Function<? super Parser, ? extends V> entry) {
        return Parsing.parse(tokens, options, Diagnostics.create(), parser -> parser, entry);
    }

    /**
     * Parses a number or identifier atom while recording both alternatives as expectations.
     *
     * @param parser the active parser
     * @return the completed literal node, or {@code null} when no atom starts
     */
    @Nullable
    static CompletedMarker recordingAtom(@NotNull final Parser parser) {
        final boolean number = parser.at(kind(PrattKind.NUMBER));
        final SyntaxKind current = number ? kind(PrattKind.NUMBER) : parser.current();
        if (!number && current.id() != kind(PrattKind.IDENT).id()) {
            return null;
        }
        final Marker marker = parser.open();
        parser.bump();
        return marker.complete(kind(PrattKind.LITERAL));
    }

    /**
     * Parses a number or identifier atom without adding kind expectations.
     *
     * @param parser the active parser
     * @return the completed literal node, or {@code null} when no atom starts
     */
    @Nullable
    static CompletedMarker nonRecordingAtom(@NotNull final Parser parser) {
        final SyntaxKind current = parser.current();
        if (current.id() != kind(PrattKind.NUMBER).id()
                && current.id() != kind(PrattKind.IDENT).id()) {
            return null;
        }
        final Marker marker = parser.open();
        parser.bump();
        return marker.complete(kind(PrattKind.LITERAL));
    }

    /**
     * Parses one numeric value atom.
     *
     * @param parser the active parser
     * @return the literal value, or {@code null} when no number starts
     */
    @Nullable
    static Long numberValue(@NotNull final Parser parser) {
        if (!parser.at(kind(PrattKind.NUMBER))) {
            return null;
        }
        final long value = Long.parseLong(parser.currentText());
        parser.bump();
        return value;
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
    record Piece(@NotNull PrattKind kind, @NotNull String text, int flags) {
    }

    /**
     * Declares a second registry used to prove foreign-kind and foreign-table rejection.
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
         * Foreign operator token.
         */
        OP(de.splatgames.aether.nodes.kind.KindSpec.fixed("@")),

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
         * @return the immutable kind specification
         */
        @NotNull
        @Override
        public de.splatgames.aether.nodes.kind.KindSpec spec() {
            return this.spec;
        }
    }
}
