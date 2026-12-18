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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.NodeFactory;
import de.splatgames.aether.nodes.parse.ParseEvents;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseTracer;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.SyntaxSink;
import de.splatgames.aether.nodes.parse.TreeMode;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Supplies complete event-parser examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ParserSnippets {

    /**
     * Enum mapping and complete tiny-language vocabulary shared by every snippet.
     */
    @NotNull
    private static final EnumKinds<TinyKind> KINDS = EnumKinds.of(TinyKind.class);

    /**
     * Stateless scanner for identifiers, plus signs and whitespace.
     */
    @NotNull
    private static final Lexer LEXER = cx -> {
        if (cx.eatIf(CharClass.ASCII_IDENT_START)) {
            cx.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(TinyKind.IDENT);
        }
        if (cx.eatIf(CharClass.HORIZONTAL_SPACE)) {
            cx.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(TinyKind.WHITESPACE);
        }
        if (cx.eat('+')) {
            return kind(TinyKind.PLUS);
        }
        cx.advanceCodePoint();
        return kind(TinyKind.ERROR_TOKEN);
    };

    /**
     * Prevents construction of the snippet container.
     */
    private ParserSnippets() {
    }

    /**
     * Records a flat root and renders its immutable event stream.
     *
     * @return the literal event dump
     */
    @NotNull
    public static String eventParse() {
        final TokenBuffer tokens = tokens("a+b");
        // @formatter:off
        // @start region="eventParse"
        final Parser parser = Parser.create(tokens, ParseOptions.tree(), Diagnostics.create());
        final Marker root = parser.open();
        while (!parser.atEof()) {
            parser.bump();
        }
        root.complete(kind(TinyKind.ROOT));
        final ParseEvents events = parser.finish();
        return events.dump();
        // @end
        // @formatter:on
    }

    /**
     * Wraps each completed left operand to form a left-associative binary tree.
     *
     * @return the literal nested event dump
     */
    @NotNull
    public static String precedeBinary() {
        final TokenBuffer tokens = tokens("a + b + c");
        // @formatter:off
        // @start region="precedeBinary"
        final Parser parser = Parser.create(tokens, ParseOptions.tree(), Diagnostics.create());
        final Marker root = parser.open();
        final Marker first = parser.open();
        parser.bump();
        CompletedMarker left = first.complete(kind(TinyKind.EXPR));
        while (parser.eat(kind(TinyKind.PLUS))) {
            final Marker binary = left.precede();
            final Marker right = parser.open();
            parser.bump();
            right.complete(kind(TinyKind.EXPR));
            left = binary.complete(kind(TinyKind.BINARY));
        }
        root.complete(kind(TinyKind.ROOT));
        return parser.finish().dump();
        // @end
        // @formatter:on
    }

    /**
     * Replays parser events into a record-style tree while dropping punctuation.
     *
     * @return the literal compact record-tree rendering
     */
    @NotNull
    public static String buildRecordTree() {
        final TokenBuffer tokens = tokens("a + b + c");
        final ParseEvents events = binaryEvents(tokens);
        // @formatter:off
        // @start region="buildRecordTree"
        final NodeFactory<TinyAst> factory = new TinyNodeFactory();
        final SyntaxSink<TinyAst> sink = SyntaxSink.building(tokens, factory);
        return events.replay(sink).rendering();
        // @end
        // @formatter:on
    }

    /**
     * Replays an event stream into an application-defined counting sink.
     *
     * @return the number of significant tokens including EOF
     */
    public static int countingSink() {
        final ParseEvents events = flatEvents(tokens("a+b"), ParseOptions.tree());
        // @formatter:off
        // @start region="countingSink"
        final SyntaxSink<Integer> sink = new CountingSink();
        return events.replay(sink);
        // @end
        // @formatter:on
    }

    /**
     * Traces marker and token activity without changing the parse result.
     *
     * @return one literal line per observed parser operation
     */
    @NotNull
    public static String traceParse() {
        final TokenBuffer tokens = tokens("a");
        // @formatter:off
        // @start region="traceParse"
        final StringBuilder trace = new StringBuilder();
        final ParseTracer tracer = new TextTracer(trace);
        final ParseOptions options = ParseOptions.tree().withTracer(tracer);
        final Parser parser = Parser.create(tokens, options, Diagnostics.create());
        final Marker root = parser.open();
        parser.bump();
        root.complete(kind(TinyKind.ROOT));
        parser.finish();
        return trace.toString();
        // @end
        // @formatter:on
    }

    /**
     * Evaluates a token sequence while recording no syntax-tree events.
     *
     * @return the number of identifier values
     */
    public static int valueModeParse() {
        final TokenBuffer tokens = tokens("a+b+c");
        // @formatter:off
        // @start region="valueModeParse"
        final ParseOptions options = ParseOptions.defaults().withTreeMode(TreeMode.NONE);
        final Parser parser = Parser.create(tokens, options, Diagnostics.create());
        int identifiers = 0;
        while (!parser.atEof()) {
            if (parser.at(kind(TinyKind.IDENT))) {
                identifiers++;
                parser.bump();
            } else if (!parser.eat(kind(TinyKind.PLUS))) {
                parser.bump();
            }
        }
        parser.finish();
        return identifiers;
        // @end
        // @formatter:on
    }

    /**
     * Records one flat root over the complete token input.
     *
     * @param tokens the token input
     * @param options the parser settings
     * @return finalized parser events
     */
    @NotNull
    private static ParseEvents flatEvents(@NotNull final TokenBuffer tokens, @NotNull final ParseOptions options) {
        final Parser parser = Parser.create(tokens, options, Diagnostics.create());
        final Marker root = parser.open();
        while (!parser.atEof()) {
            parser.bump();
        }
        root.complete(kind(TinyKind.ROOT));
        return parser.finish();
    }

    /**
     * Records the tiny left-associative expression grammar used by tree-building snippets.
     *
     * @param tokens the expression token input
     * @return finalized parser events
     */
    @NotNull
    private static ParseEvents binaryEvents(@NotNull final TokenBuffer tokens) {
        final Parser parser = Parser.create(tokens, ParseOptions.tree(), Diagnostics.create());
        final Marker root = parser.open();
        final Marker first = parser.open();
        parser.bump();
        CompletedMarker left = first.complete(kind(TinyKind.EXPR));
        while (parser.eat(kind(TinyKind.PLUS))) {
            final Marker binary = left.precede();
            final Marker right = parser.open();
            parser.bump();
            right.complete(kind(TinyKind.EXPR));
            left = binary.complete(kind(TinyKind.BINARY));
        }
        root.complete(kind(TinyKind.ROOT));
        return parser.finish();
    }

    /**
     * Tokenizes one complete tiny-language input.
     *
     * @param text the complete source contents
     * @return a lossless token buffer
     */
    @NotNull
    private static TokenBuffer tokens(@NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("parser.example", text));
        return Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER);
    }

    /**
     * Resolves one tiny declaration to its interned kind.
     *
     * @param declaration the declaration
     * @return the registered syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final TinyKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Declares the tiny language used by parser snippets.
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
         * Plus-sign token.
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
         * Complete parse root.
         */
        ROOT(KindSpec.node()),

        /**
         * Atomic expression node.
         */
        EXPR(KindSpec.node()),

        /**
         * Binary expression node.
         */
        BINARY(KindSpec.node()),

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
         * @param spec the immutable kind properties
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
     * Drops punctuation and joins retained children into a compact node rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TinyNodeFactory implements NodeFactory<TinyAst> {

        /**
         * Creates a stateless tiny-node factory.
         */
        private TinyNodeFactory() {
        }

        /**
         * Retains identifier text and drops punctuation and EOF.
         *
         * @param tokens the complete token input
         * @param kind the recorded token kind
         * @param firstIndex the first raw token index
         * @param count the represented raw-token count
         * @return an identifier record leaf, or {@code null} for a dropped token
         */
        @Nullable
        @Override
        public TinyAst token(@NotNull final TokenInput tokens, @NotNull final SyntaxKind kind,
                             final int firstIndex, final int count) {
            if (kind != KINDS.kind(TinyKind.IDENT)) {
                return null;
            }
            return new TinyAst(tokens.text(firstIndex), List.of());
        }

        /**
         * Joins child renderings inside the node kind.
         *
         * @param kind the completed node kind
         * @param children the immutable retained child AST values
         * @param start the inclusive source offset
         * @param end the exclusive source offset
         * @return the compact record node
         */
        @NotNull
        @Override
        public TinyAst node(@NotNull final SyntaxKind kind, @NotNull final List<TinyAst> children,
                            final int start, final int end) {
            final String rendering = kind.name() + "(" + children.stream()
                    .map(TinyAst::rendering).collect(java.util.stream.Collectors.joining(",")) + ")";
            return new TinyAst(rendering, children);
        }
    }

    /**
     * Retains one tiny record-AST value and its precomputed display form.
     *
     * @param rendering the deterministic subtree rendering
     * @param children the immutable direct child values
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TinyAst(@NotNull String rendering, @NotNull List<TinyAst> children) {

        /**
         * Snapshots direct children for immutable record-tree retention.
         */
        private TinyAst {
            children = List.copyOf(children);
        }
    }

    /**
     * Counts token callbacks while accepting structural callbacks as no-ops.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingSink implements SyntaxSink<Integer> {

        /**
         * Number of token callbacks observed.
         */
        private int tokens;

        /**
         * Creates an empty token counter.
         */
        private CountingSink() {
        }

        /**
         * Accepts a structural start.
         *
         * @param kind the started node kind
         */
        @Override
        public void startNode(@NotNull final SyntaxKind kind) {
        }

        /**
         * Counts one token callback.
         *
         * @param kind the recorded token kind
         * @param firstIndex the first raw token index
         * @param count the represented raw-token count
         */
        @Override
        public void token(@NotNull final SyntaxKind kind, final int firstIndex, final int count) {
            this.tokens++;
        }

        /**
         * Accepts a structural finish.
         */
        @Override
        public void finishNode() {
        }

        /**
         * Returns the token callback count.
         *
         * @return the number of token callbacks
         */
        @NotNull
        @Override
        public Integer finish() {
            return this.tokens;
        }
    }

    /**
     * Renders selected parser tracer hooks as deterministic lines.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TextTracer implements ParseTracer {

        /**
         * Destination receiving one line per selected hook.
         */
        @NotNull
        private final StringBuilder destination;

        /**
         * Creates a tracer writing to one caller-owned builder.
         *
         * @param destination the trace destination
         */
        private TextTracer(@NotNull final StringBuilder destination) {
            this.destination = destination;
        }

        /**
         * Records one marker opening.
         *
         * @param eventIndex the START event index
         */
        @Override
        public void open(final int eventIndex) {
            this.destination.append("open ").append(eventIndex).append('\n');
        }

        /**
         * Records one token consumption.
         *
         * @param position the position before consumption
         * @param kind the recorded token kind
         * @param count the significant-token count
         */
        @Override
        public void consume(final int position, @NotNull final SyntaxKind kind, final int count) {
            this.destination.append("consume ").append(position).append(' ')
                    .append(kind.name()).append(' ').append(count).append('\n');
        }

        /**
         * Records one marker completion.
         *
         * @param eventIndex the START event index
         * @param kind the completed node kind
         */
        @Override
        public void complete(final int eventIndex, @NotNull final SyntaxKind kind) {
            this.destination.append("complete ").append(eventIndex).append(' ')
                    .append(kind.name()).append('\n');
        }
    }
}
