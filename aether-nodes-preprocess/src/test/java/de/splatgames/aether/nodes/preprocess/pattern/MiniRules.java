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

package de.splatgames.aether.nodes.preprocess.pattern;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.preprocess.token.StringizeRule;
import de.splatgames.aether.nodes.preprocess.token.TokenPreprocessor;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Supplies a compact pattern-definition syntax, token vocabulary, and token-engine fixture.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MiniRules {

    /**
     * Binds fixture declarations to syntax kinds.
     */
    @NotNull
    static final EnumKinds<Kind> KINDS = EnumKinds.of(Kind.class);

    /**
     * Provides all three delimiter families.
     */
    @NotNull
    static final Vocabulary VOCABULARY = KINDS.vocabulary();

    /**
     * Tokenizes fixture definitions and invocations.
     */
    @NotNull
    static final Lexer LEXER = Lexer.of(KINDS, MiniRules::next);

    /**
     * Identifies the parenthesis family used for conventional macro calls.
     */
    @NotNull
    static final BracketPair PARENS = pair(Kind.L_PAREN, Kind.R_PAREN);

    /**
     * Identifies the square-bracket family.
     */
    @NotNull
    static final BracketPair BRACKETS = pair(Kind.L_BRACKET, Kind.R_BRACKET);

    /**
     * Identifies the brace family.
     */
    @NotNull
    static final BracketPair BRACES = pair(Kind.L_BRACE, Kind.R_BRACE);

    /**
     * Prevents construction of the fixture holder.
     */
    private MiniRules() {
    }

    /**
     * Returns one registered fixture kind.
     *
     * @param declaration the enum declaration
     * @return the registered syntax kind
     */
    @NotNull
    static SyntaxKind kind(@NotNull final Kind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Tokenizes standalone fixture text.
     *
     * @param text the complete text
     * @return the lossless token buffer
     */
    @NotNull
    static TokenBuffer tokens(@NotNull final String text) {
        return Tokenizer.tokenize(SourceText.of("<test>", text), VOCABULARY, LEXER);
    }

    /**
     * Tokenizes one live source unit.
     *
     * @param unit the source unit
     * @return the lossless token buffer
     */
    @NotNull
    static TokenBuffer tokens(@NotNull final SourceUnit unit) {
        return Tokenizer.tokenize(unit, VOCABULARY, LEXER);
    }

    /**
     * Returns the identifier fragment used by compact definitions.
     *
     * @return a value fragment named {@code ident}
     */
    @NotNull
    static Fragment ident() {
        return Fragment.kinds("ident", KindSet.of(kind(Kind.IDENT)));
    }

    /**
     * Parses one matcher and transcriber pair from the fixture's dollar syntax.
     *
     * <p>Matchers accept {@code $name:tt}, {@code $name:ident}, delimiter groups, and
     * {@code $(...)[separator]*|+|?}. Transcribers accept {@code $name}, delimiter groups, and the same repetition
     * shape.
     * Literal matcher spellings are exact.
     *
     * @param matcher the matcher text
     * @param transcriber the transcriber text
     * @return the immutable rule
     */
    @NotNull
    static MacroRule rule(@NotNull final String matcher, @NotNull final String transcriber) {
        final TokenBuffer matcherTokens = tokens(matcher);
        final Cursor matcherCursor = new Cursor(matcherTokens);
        final List<MatcherNode> matcherNodes = parseMatcherSequence(matcherCursor, null);
        matcherCursor.requireEnd();

        final TokenBuffer definitionTokens = tokens(transcriber);
        final Cursor outputCursor = new Cursor(definitionTokens);
        final List<TranscriberNode> outputNodes = parseTranscriberSequence(outputCursor, null);
        outputCursor.requireEnd();
        return new MacroRule(matcherNodes, outputNodes, definitionTokens, null);
    }

    /**
     * Builds one macro or fails the fixture when its definition is invalid.
     *
     * @param name the macro name
     * @param rules ordered rules
     * @return the built macro
     */
    @NotNull
    static PatternMacro macro(@NotNull final String name, @NotNull final MacroRule... rules) {
        final Diagnostics diagnostics = Diagnostics.create();
        final PatternMacro.Builder builder = PatternMacro.builder(name);
        for (final MacroRule rule : rules) {
            builder.rule(rule);
        }
        final PatternMacro macro = builder.build(diagnostics);
        if (macro == null) {
            throw new IllegalArgumentException("invalid fixture macro: " + messages(diagnostics));
        }
        return macro;
    }

    /**
     * Creates a token preprocessor containing the supplied pattern macros.
     *
     * @param macros macros in registration order
     * @return the configured engine
     */
    @NotNull
    static TokenPreprocessor engine(@NotNull final PatternMacro... macros) {
        return engine(PreprocessLimits.defaults(), OverflowAction.ABORT, ProvenanceDetail.FULL, macros);
    }

    /**
     * Creates a token preprocessor with explicit limits and provenance.
     *
     * @param limits finite preprocessing limits
     * @param overflow overflow policy
     * @param detail provenance detail
     * @param macros macros in registration order
     * @return the configured engine
     */
    @NotNull
    static TokenPreprocessor engine(@NotNull final PreprocessLimits limits,
            @NotNull final OverflowAction overflow,
            @NotNull final ProvenanceDetail detail,
            @NotNull final PatternMacro... macros) {
        final TokenPreprocessor.Builder builder = TokenPreprocessor.builder(VOCABULARY, LEXER)
                .identifiers(KindSet.of(kind(Kind.IDENT)))
                .parentheses(PARENS)
                .operators(kind(Kind.HASH), kind(Kind.HASH_HASH), kind(Kind.COMMA))
                .stringize(StringizeRule.cStyle(KindSet.of(kind(Kind.STRING))))
                .limits(limits)
                .overflow(overflow)
                .detail(detail);
        for (final PatternMacro macro : macros) {
            builder.macro(macro.asProceduralMacro());
        }
        return builder.build();
    }

    /**
     * Runs one engine over a fresh source-map lineage.
     *
     * @param engine the configured engine
     * @param source the root text
     * @return root, diagnostics, and expanded output
     */
    @NotNull
    static Run run(@NotNull final TokenPreprocessor engine, @NotNull final String source) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.rules", source));
        final Diagnostics diagnostics = Diagnostics.create();
        final ExpandedTokens output = engine.run(
                PreprocessRequest.of(root, diagnostics), MacroTable.empty());
        return new Run(root, diagnostics, output);
    }

    /**
     * Joins non-EOF output spellings with one space.
     *
     * @param tokens expanded output
     * @return normalized spellings
     */
    @NotNull
    static String spellings(@NotNull final ExpandedTokens tokens) {
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < tokens.size() - 1; index++) {
            if (index > 0) {
                result.append(' ');
            }
            result.append(tokens.text(index));
        }
        return result.toString();
    }

    /**
     * Returns diagnostic identifiers in emission order.
     *
     * @param diagnostics the collector
     * @return immutable identifier list
     */
    @NotNull
    static List<String> codes(@NotNull final Diagnostics diagnostics) {
        return diagnostics.snapshot().all().stream()
                .map(Diagnostic::code)
                .map(code -> code == null ? "" : code.id())
                .toList();
    }

    /**
     * Returns plain diagnostic messages in emission order.
     *
     * @param diagnostics the collector
     * @return immutable message list
     */
    @NotNull
    static List<String> messages(@NotNull final Diagnostics diagnostics) {
        return diagnostics.snapshot().all().stream()
                .map(diagnostic -> diagnostic.message().toPlainString())
                .toList();
    }

    /**
     * Parses a matcher sequence up to an optional closing kind.
     *
     * @param cursor significant-token cursor
     * @param closing optional closing kind
     * @return parsed nodes
     */
    @NotNull
    private static List<MatcherNode> parseMatcherSequence(@NotNull final Cursor cursor,
            @Nullable final SyntaxKind closing) {
        final List<MatcherNode> result = new ArrayList<>();
        while (!cursor.atEnd() && (closing == null || !cursor.at(closing))) {
            if (cursor.at(Kind.DOLLAR)) {
                cursor.advance();
                if (cursor.at(Kind.L_PAREN)) {
                    cursor.advance();
                    final List<MatcherNode> body = parseMatcherSequence(cursor, kind(Kind.R_PAREN));
                    cursor.require(Kind.R_PAREN);
                    final SeparatorAndKind repetition = cursor.repetition();
                    result.add(new MatcherNode.Repeat(
                            body, repetition.matcherSeparator(), repetition.kind(), null));
                } else {
                    final String name = cursor.requireText(Kind.IDENT);
                    cursor.require(Kind.COLON);
                    final String fragmentName = cursor.requireText(Kind.IDENT);
                    result.add(MatcherNode.Bind.of(name, fragment(fragmentName)));
                }
            } else if (cursor.isOpener()) {
                final int opening = cursor.raw();
                final BracketPair pair = cursor.pair();
                cursor.advance();
                final List<MatcherNode> body = parseMatcherSequence(cursor, pair.close());
                cursor.require(pair.close());
                result.add(MatcherNode.Delimited.of(pair, body));
                if (opening < 0) {
                    throw new IllegalStateException("negative fixture token index");
                }
            } else {
                result.add(MatcherNode.Exact.of(cursor.kind(), cursor.text()));
                cursor.advance();
            }
        }
        if (closing != null && cursor.atEnd()) {
            throw new IllegalArgumentException("missing matcher delimiter " + closing.name());
        }
        return List.copyOf(result);
    }

    /**
     * Parses a transcriber sequence up to an optional closing kind.
     *
     * @param cursor significant-token cursor
     * @param closing optional closing kind
     * @return parsed nodes
     */
    @NotNull
    private static List<TranscriberNode> parseTranscriberSequence(@NotNull final Cursor cursor,
            @Nullable final SyntaxKind closing) {
        final List<TranscriberNode> result = new ArrayList<>();
        while (!cursor.atEnd() && (closing == null || !cursor.at(closing))) {
            if (cursor.at(Kind.DOLLAR)) {
                cursor.advance();
                if (cursor.at(Kind.L_PAREN)) {
                    cursor.advance();
                    final List<TranscriberNode> body = parseTranscriberSequence(cursor, kind(Kind.R_PAREN));
                    cursor.require(Kind.R_PAREN);
                    final SeparatorAndKind repetition = cursor.repetition();
                    result.add(new TranscriberNode.RepeatOut(body, repetition.outputSeparator(), null));
                } else {
                    result.add(new TranscriberNode.Var(cursor.requireText(Kind.IDENT), null));
                }
            } else if (cursor.isOpener()) {
                final int open = cursor.raw();
                final BracketPair pair = cursor.pair();
                cursor.advance();
                final List<TranscriberNode> body = parseTranscriberSequence(cursor, pair.close());
                final int close = cursor.raw();
                cursor.require(pair.close());
                result.add(new TranscriberNode.DelimitedOut(open, close, body));
            } else {
                final int raw = cursor.raw();
                cursor.advance();
                result.add(new TranscriberNode.Copy(raw, raw + 1));
            }
        }
        if (closing != null && cursor.atEnd()) {
            throw new IllegalArgumentException("missing transcriber delimiter " + closing.name());
        }
        return List.copyOf(result);
    }

    /**
     * Resolves one compact fragment name.
     *
     * @param name the parsed name
     * @return the fixture fragment
     */
    @NotNull
    private static Fragment fragment(@NotNull final String name) {
        return switch (name) {
            case "tt" -> Fragment.tokenTree();
            case "ident" -> ident();
            case "expr" -> Fragment.of("expr", MiniRules::parseExpression);
            default -> throw new IllegalArgumentException("unknown fixture fragment " + name);
        };
    }

    /**
     * Consumes a tiny expression grammar {@code ident (('+'|'-') ident)*}.
     *
     * @param window bounded parser window
     * @param cancellation cancellation token
     * @return consumed significant-token count or no match
     */
    private static int parseExpression(@NotNull final TokenInput window,
            @NotNull final de.splatgames.aether.nodes.control.Cancellation cancellation) {
        cancellation.checkCancelled();
        int index = nextSignificant(window, 0);
        if (index >= window.size() - 1 || window.kind(index) != kind(Kind.IDENT)) {
            return Fragment.NO_MATCH;
        }
        int consumed = 1;
        index = nextSignificant(window, index + 1);
        while (index < window.size() - 1
                && (window.kind(index) == kind(Kind.PLUS) || window.kind(index) == kind(Kind.MINUS))) {
            final int operand = nextSignificant(window, index + 1);
            if (operand >= window.size() - 1 || window.kind(operand) != kind(Kind.IDENT)) {
                break;
            }
            consumed += 2;
            index = nextSignificant(window, operand + 1);
        }
        return consumed;
    }

    /**
     * Finds the next significant token in a window.
     *
     * @param input token input
     * @param from inclusive raw index
     * @return a raw index, possibly the EOF index
     */
    private static int nextSignificant(@NotNull final TokenInput input, final int from) {
        int index = from;
        while (index < input.size() - 1 && input.kind(index).isTrivia()) {
            index++;
        }
        return index;
    }

    /**
     * Scans one fixture token.
     *
     * @param context lexer cursor
     * @return consumed kind declaration
     */
    @NotNull
    private static Kind next(@NotNull final LexContext context) {
        final int current = context.peek();
        if (Character.isWhitespace(current)) {
            do {
                context.advance();
            } while (Character.isWhitespace(context.peek()));
            return Kind.WHITESPACE;
        }
        if (isIdentifierStart(current)) {
            do {
                context.advance();
            } while (isIdentifierStart(context.peek()) || Character.isDigit(context.peek()));
            return Kind.IDENT;
        }
        if (Character.isDigit(current)) {
            do {
                context.advance();
            } while (Character.isDigit(context.peek()));
            return Kind.NUMBER;
        }
        if (context.lookingAt("##")) {
            context.advance(2);
            return Kind.HASH_HASH;
        }
        if (current == '"') {
            context.advance();
            while (context.peek() >= 0 && context.peek() != '"') {
                context.advance();
            }
            if (context.peek() == '"') {
                context.advance();
            }
            return Kind.STRING;
        }
        context.advance();
        return switch (current) {
            case '$' -> Kind.DOLLAR;
            case '!' -> Kind.BANG;
            case ':' -> Kind.COLON;
            case ',' -> Kind.COMMA;
            case '+' -> Kind.PLUS;
            case '-' -> Kind.MINUS;
            case '*' -> Kind.STAR;
            case '?' -> Kind.QUESTION;
            case ';' -> Kind.SEMICOLON;
            case '#' -> Kind.HASH;
            case '(' -> Kind.L_PAREN;
            case ')' -> Kind.R_PAREN;
            case '[' -> Kind.L_BRACKET;
            case ']' -> Kind.R_BRACKET;
            case '{' -> Kind.L_BRACE;
            case '}' -> Kind.R_BRACE;
            default -> Kind.UNKNOWN;
        };
    }

    /**
     * Reports whether a code unit starts or continues the fixture's ASCII identifiers.
     *
     * @param value code unit or {@code -1}
     * @return whether it is a letter or underscore
     */
    private static boolean isIdentifierStart(final int value) {
        return value == '_' || value >= 'a' && value <= 'z' || value >= 'A' && value <= 'Z';
    }

    /**
     * Finds a configured bracket pair.
     *
     * @param open opening declaration
     * @param close closing declaration
     * @return matching vocabulary pair
     */
    @NotNull
    private static BracketPair pair(@NotNull final Kind open, @NotNull final Kind close) {
        final SyntaxKind opening = kind(open);
        final SyntaxKind closing = kind(close);
        for (final BracketPair pair : VOCABULARY.brackets()) {
            if (pair.open() == opening && pair.close() == closing) {
                return pair;
            }
        }
        throw new IllegalStateException("fixture vocabulary lacks " + opening.name() + ".." + closing.name());
    }

    /**
     * Holds significant raw indices and parses compact fixture syntax.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Cursor {

        /**
         * Source token buffer.
         */
        @NotNull
        private final TokenBuffer tokens;

        /**
         * Significant raw indices.
         */
        private final int @NotNull [] significant;

        /**
         * Current significant ordinal.
         */
        private int position;

        /**
         * Indexes significant tokens.
         *
         * @param tokens source buffer
         */
        private Cursor(@NotNull final TokenBuffer tokens) {
            this.tokens = Objects.requireNonNull(tokens, "tokens");
            final List<Integer> indices = new ArrayList<>();
            for (int index = 0; index < tokens.size() - 1; index++) {
                if (!tokens.kind(index).isTrivia()) {
                    indices.add(index);
                }
            }
            this.significant = indices.stream().mapToInt(Integer::intValue).toArray();
        }

        /**
         * Reports whether no significant token remains.
         *
         * @return whether the cursor reached definition EOF
         */
        private boolean atEnd() {
            return this.position == this.significant.length;
        }

        /**
         * Tests the current declaration.
         *
         * @param declaration expected declaration
         * @return whether it matches
         */
        private boolean at(@NotNull final Kind declaration) {
            return !this.atEnd() && this.kind() == MiniRules.kind(declaration);
        }

        /**
         * Tests the current syntax kind.
         *
         * @param expected expected kind
         * @return whether it matches by identity
         */
        private boolean at(@NotNull final SyntaxKind expected) {
            return !this.atEnd() && this.kind() == expected;
        }

        /**
         * Returns the current raw token index.
         *
         * @return raw token index
         */
        private int raw() {
            this.requireAvailable();
            return this.significant[this.position];
        }

        /**
         * Returns the current kind.
         *
         * @return current syntax kind
         */
        @NotNull
        private SyntaxKind kind() {
            return this.tokens.kind(this.raw());
        }

        /**
         * Returns the current complete spelling.
         *
         * @return current token spelling
         */
        @NotNull
        private String text() {
            return this.tokens.text(this.raw());
        }

        /**
         * Advances over one significant token.
         */
        private void advance() {
            this.requireAvailable();
            this.position++;
        }

        /**
         * Requires and consumes one declaration.
         *
         * @param declaration expected declaration
         */
        private void require(@NotNull final Kind declaration) {
            if (!this.at(declaration)) {
                throw new IllegalArgumentException("expected " + declaration + " in fixture definition");
            }
            this.advance();
        }

        /**
         * Requires and consumes one syntax kind.
         *
         * @param expected expected syntax kind
         */
        private void require(@NotNull final SyntaxKind expected) {
            if (!this.at(expected)) {
                throw new IllegalArgumentException("expected " + expected.name() + " in fixture definition");
            }
            this.advance();
        }

        /**
         * Requires one declaration and returns its spelling.
         *
         * @param declaration expected declaration
         * @return consumed spelling
         */
        @NotNull
        private String requireText(@NotNull final Kind declaration) {
            if (!this.at(declaration)) {
                throw new IllegalArgumentException("expected " + declaration + " in fixture definition");
            }
            final String result = this.text();
            this.advance();
            return result;
        }

        /**
         * Reports whether the current token opens a configured group.
         *
         * @return whether it is an opener
         */
        private boolean isOpener() {
            return !this.atEnd() && VOCABULARY.isOpenBracket(this.kind().id());
        }

        /**
         * Returns the pair for the current opener.
         *
         * @return configured pair
         */
        @NotNull
        private BracketPair pair() {
            final SyntaxKind opening = this.kind();
            for (final BracketPair candidate : VOCABULARY.brackets()) {
                if (candidate.open() == opening) {
                    return candidate;
                }
            }
            throw new IllegalArgumentException("expected delimiter opener in fixture definition");
        }

        /**
         * Parses an optional separator and required repetition operator.
         *
         * @return separator metadata and cardinality
         */
        @NotNull
        private SeparatorAndKind repetition() {
            if (this.atEnd()) {
                throw new IllegalArgumentException("missing repetition operator in fixture definition");
            }
            final int first = this.raw();
            if (this.at(Kind.STAR) || this.at(Kind.PLUS) || this.at(Kind.QUESTION)) {
                final RepeatKind repeatKind = this.repeatKind();
                return new SeparatorAndKind(null, null, repeatKind);
            }
            final MatcherNode.Exact matcherSeparator = MatcherNode.Exact.of(this.kind(), this.text());
            final TranscriberNode.Copy outputSeparator = new TranscriberNode.Copy(first, first + 1);
            this.advance();
            final RepeatKind repeatKind = this.repeatKind();
            return new SeparatorAndKind(matcherSeparator, outputSeparator, repeatKind);
        }

        /**
         * Consumes one cardinality operator.
         *
         * @return parsed cardinality
         */
        @NotNull
        private RepeatKind repeatKind() {
            if (this.at(Kind.STAR)) {
                this.advance();
                return RepeatKind.ZERO_OR_MORE;
            }
            if (this.at(Kind.PLUS)) {
                this.advance();
                return RepeatKind.ONE_OR_MORE;
            }
            if (this.at(Kind.QUESTION)) {
                this.advance();
                return RepeatKind.ZERO_OR_ONE;
            }
            throw new IllegalArgumentException("expected repetition operator in fixture definition");
        }

        /**
         * Requires the cursor to be at definition EOF.
         */
        private void requireEnd() {
            if (!this.atEnd()) {
                throw new IllegalArgumentException("unexpected fixture token " + this.text());
            }
        }

        /**
         * Rejects access after definition EOF.
         */
        private void requireAvailable() {
            if (this.atEnd()) {
                throw new IllegalArgumentException("unexpected end of fixture definition");
            }
        }
    }

    /**
     * Couples matcher and output separator representations with one repetition cardinality.
     *
     * @param matcherSeparator matcher separator, or {@code null}
     * @param outputSeparator output-copy separator, or {@code null}
     * @param kind repetition cardinality
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SeparatorAndKind(@Nullable MatcherNode.Exact matcherSeparator,
            @Nullable TranscriberNode.Copy outputSeparator,
            @NotNull RepeatKind kind) {

        /**
         * Validates the cardinality.
         */
        private SeparatorAndKind {
            Objects.requireNonNull(kind, "kind");
        }
    }

    /**
     * Holds one pattern-engine run.
     *
     * @param root root source unit
     * @param diagnostics run diagnostics
     * @param output expanded tokens
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Run(@NotNull SourceUnit root, @NotNull Diagnostics diagnostics, @NotNull ExpandedTokens output) {

        /**
         * Validates fixture results.
         */
        Run {
            Objects.requireNonNull(root, "root");
            Objects.requireNonNull(diagnostics, "diagnostics");
            Objects.requireNonNull(output, "output");
        }
    }

    /**
     * Declares the compact fixture vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum Kind implements KindDeclaration {

        /**
         * Identifier.
         */
        IDENT(KindSpec.token()),
        /**
         * Number.
         */
        NUMBER(KindSpec.token()),
        /**
         * String literal.
         */
        STRING(KindSpec.token()),
        /**
         * Dollar marker.
         */
        DOLLAR(KindSpec.fixed("$")),
        /**
         * Invocation introducer.
         */
        BANG(KindSpec.fixed("!")),
        /**
         * Metavariable separator.
         */
        COLON(KindSpec.fixed(":")),
        /**
         * Comma.
         */
        COMMA(KindSpec.fixed(",")),
        /**
         * Plus or one-or-more operator.
         */
        PLUS(KindSpec.fixed("+")),
        /**
         * Minus.
         */
        MINUS(KindSpec.fixed("-")),
        /**
         * Zero-or-more operator.
         */
        STAR(KindSpec.fixed("*")),
        /**
         * Zero-or-one operator.
         */
        QUESTION(KindSpec.fixed("?")),
        /**
         * Semicolon.
         */
        SEMICOLON(KindSpec.fixed(";")),
        /**
         * Stringize operator.
         */
        HASH(KindSpec.fixed("#")),
        /**
         * Paste operator.
         */
        HASH_HASH(KindSpec.fixed("##")),
        /**
         * Opening parenthesis.
         */
        L_PAREN(KindSpec.fixed("(")),
        /**
         * Closing parenthesis.
         */
        R_PAREN(KindSpec.fixed(")")),
        /**
         * Opening square bracket.
         */
        L_BRACKET(KindSpec.fixed("[")),
        /**
         * Closing square bracket.
         */
        R_BRACKET(KindSpec.fixed("]")),
        /**
         * Opening brace.
         */
        L_BRACE(KindSpec.fixed("{")),
        /**
         * Closing brace.
         */
        R_BRACE(KindSpec.fixed("}")),
        /**
         * Horizontal or vertical whitespace.
         */
        WHITESPACE(KindSpec.trivia()),
        /**
         * Unrecognized code unit.
         */
        UNKNOWN(KindSpec.errorToken()),
        /**
         * End of input.
         */
        EOF(KindSpec.eof()),
        /**
         * Error node.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Immutable kind properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec immutable registration properties
         */
        Kind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns registration properties.
         *
         * @return immutable specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
