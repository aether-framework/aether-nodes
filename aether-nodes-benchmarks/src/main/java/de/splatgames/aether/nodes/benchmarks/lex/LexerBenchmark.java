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

package de.splatgames.aether.nodes.benchmarks.lex;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.EnumLexer;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.LexMode;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.NumberShape;
import de.splatgames.aether.nodes.lex.RuleLexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures hand-written, enum-adapted and rule-based lexers over code and INI-like source.
 *
 * <p>Each prepared source contains exactly one mebibyte of ASCII text. Plain variants retain only token metadata;
 * recorded variants additionally retain pre-token mode states and lexer lookahead extents. The hand-written callback
 * forms share the same scanner so their measured distinction is kind mapping through
 * {@link Lexer#of(EnumKinds, EnumLexer)}. The rule-based variant expresses the same token language through
 * {@link RuleLexer}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Tokenizer
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class LexerBenchmark {

    /**
     * Number of ASCII source bytes processed by each benchmark invocation.
     */
    private static final int SOURCE_LENGTH = 1_048_576;

    /**
     * Generated code fragment repeated to the exact source length.
     */
    @NotNull
    private static final String CODE_FRAGMENT = "let value123 = value123 + 42;\n";

    /**
     * Generated INI-like fragment repeated to the exact source length.
     */
    @NotNull
    private static final String INI_FRAGMENT = "key=value\n[section]\n# comment\n";

    /**
     * Enum mapping and complete benchmark vocabulary.
     */
    @NotNull
    private static final EnumKinds<BenchmarkKind> KINDS = EnumKinds.of(BenchmarkKind.class);

    /**
     * Direct syntax-kind callback.
     */
    @NotNull
    private static final Lexer HAND_WRITTEN = cx -> kind(scan(cx));

    /**
     * Enum-returning callback before factory adaptation.
     */
    @NotNull
    private static final EnumLexer<BenchmarkKind> ENUM_CALLBACK = LexerBenchmark::scan;

    /**
     * Enum-returning callback adapted through the public factory.
     */
    @NotNull
    private static final Lexer ENUM_ADAPTED = Lexer.of(KINDS, ENUM_CALLBACK);

    /**
     * Closed rule-based lexer for the same generated source language.
     */
    @NotNull
    private static final Lexer RULE_LEXER = RuleLexer.builder(KINDS.vocabulary())
            .whitespace(CharClass.HORIZONTAL_SPACE, kind(BenchmarkKind.WHITESPACE))
            .newlines(kind(BenchmarkKind.NEWLINE))
            .lineComment("#", kind(BenchmarkKind.COMMENT))
            .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, kind(BenchmarkKind.IDENT))
            .number(NumberShape.decimalInteger(), kind(BenchmarkKind.NUMBER))
            .punctuation()
            .build();

    /**
     * Prepared generated-code source.
     */
    @NotNull
    private SourceUnit code = unit("empty-code.lex", "");

    /**
     * Prepared INI-like source.
     */
    @NotNull
    private SourceUnit ini = unit("empty-config.ini", "");

    /**
     * Plain immutable run settings.
     */
    @NotNull
    private LexOptions plain = LexOptions.defaults();

    /**
     * Run settings with both optional metadata columns.
     */
    @NotNull
    private LexOptions recorded = LexOptions.defaults();

    /**
     * Creates state for the JMH harness.
     */
    public LexerBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Generates both fixed-size sources and fresh recording state once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.code = unit("generated-code.lex", repeatToLength(CODE_FRAGMENT));
        this.ini = unit("generated-config.ini", repeatToLength(INI_FRAGMENT));
        this.plain = LexOptions.defaults();
        final ModeStack base = ModeStack.of(new BaseMode());
        this.recorded = LexOptions.defaults()
                .withInitialModes(base)
                .withStates(ModeTable.create(base))
                .withLookahead(true);
    }

    /**
     * Tokenizes generated code through a direct callback without optional columns.
     *
     * @return the completed token buffer
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(SOURCE_LENGTH)
    public TokenBuffer codeHandWritten() {
        return tokenize(this.code, HAND_WRITTEN, this.plain);
    }

    /**
     * Tokenizes generated code through an enum adapter without optional columns.
     *
     * @return the completed token buffer
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(SOURCE_LENGTH)
    public TokenBuffer codeEnumAdapted() {
        return tokenize(this.code, ENUM_ADAPTED, this.plain);
    }

    /**
     * Tokenizes generated code through the closed rule lexer without optional columns.
     *
     * @return the completed token buffer
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(SOURCE_LENGTH)
    public TokenBuffer codeRuleLexer() {
        return tokenize(this.code, RULE_LEXER, this.plain);
    }

    /**
     * Tokenizes generated code through a direct callback with states and lookahead.
     *
     * @return the completed token buffer
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(SOURCE_LENGTH)
    public TokenBuffer codeHandWrittenRecorded() {
        return tokenize(this.code, HAND_WRITTEN, this.recorded);
    }

    /**
     * Tokenizes generated code through an enum adapter with states and lookahead.
     *
     * @return the completed token buffer
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(SOURCE_LENGTH)
    public TokenBuffer codeEnumAdaptedRecorded() {
        return tokenize(this.code, ENUM_ADAPTED, this.recorded);
    }

    /**
     * Tokenizes INI-like text through a direct callback without optional columns.
     *
     * @return the completed token buffer
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(SOURCE_LENGTH)
    public TokenBuffer iniHandWritten() {
        return tokenize(this.ini, HAND_WRITTEN, this.plain);
    }

    /**
     * Tokenizes INI-like text through an enum adapter without optional columns.
     *
     * @return the completed token buffer
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(SOURCE_LENGTH)
    public TokenBuffer iniEnumAdapted() {
        return tokenize(this.ini, ENUM_ADAPTED, this.plain);
    }

    /**
     * Tokenizes INI-like text through the closed rule lexer without optional columns.
     *
     * @return the completed token buffer
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(SOURCE_LENGTH)
    public TokenBuffer iniRuleLexer() {
        return tokenize(this.ini, RULE_LEXER, this.plain);
    }

    /**
     * Tokenizes INI-like text through a direct callback with states and lookahead.
     *
     * @return the completed token buffer
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(SOURCE_LENGTH)
    public TokenBuffer iniHandWrittenRecorded() {
        return tokenize(this.ini, HAND_WRITTEN, this.recorded);
    }

    /**
     * Tokenizes INI-like text through an enum adapter with states and lookahead.
     *
     * @return the completed token buffer
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(SOURCE_LENGTH)
    public TokenBuffer iniEnumAdaptedRecorded() {
        return tokenize(this.ini, ENUM_ADAPTED, this.recorded);
    }

    /**
     * Runs one selected callback over one prepared unit.
     *
     * @param unit the prepared source unit
     * @param lexer the direct or adapted callback
     * @param options the plain or recorded settings
     * @return the completed immutable token buffer
     */
    @NotNull
    private static TokenBuffer tokenize(@NotNull final SourceUnit unit, @NotNull final Lexer lexer,
                                        @NotNull final LexOptions options) {
        return Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer, options);
    }

    /**
     * Scans one generated-code or INI-like token and returns its enum declaration.
     *
     * @param cx the active lexer context
     * @return the declaration of the consumed token
     */
    @NotNull
    private static BenchmarkKind scan(@NotNull final LexContext cx) {
        final int current = cx.peekCodePoint();
        if (CharClass.ASCII_IDENT_START.contains(current)) {
            cx.eatWhile(CharClass.ASCII_IDENT_PART);
            return BenchmarkKind.IDENT;
        }
        if (CharClass.ASCII_DIGIT.contains(current)) {
            cx.eatWhile(CharClass.ASCII_DIGIT);
            return BenchmarkKind.NUMBER;
        }
        if (CharClass.HORIZONTAL_SPACE.contains(current)) {
            cx.eatWhile(CharClass.HORIZONTAL_SPACE);
            return BenchmarkKind.WHITESPACE;
        }
        if (current == '\r' || current == '\n') {
            cx.advance();
            if (current == '\r') {
                cx.eat('\n');
            }
            return BenchmarkKind.NEWLINE;
        }
        if (current == '#') {
            cx.advance();
            cx.eatUntil('\n');
            return BenchmarkKind.COMMENT;
        }
        cx.advanceCodePoint();
        return switch (current) {
            case '=' -> BenchmarkKind.EQUALS;
            case '[' -> BenchmarkKind.LEFT_BRACKET;
            case ']' -> BenchmarkKind.RIGHT_BRACKET;
            case '+' -> BenchmarkKind.PLUS;
            case ';' -> BenchmarkKind.SEMICOLON;
            default -> BenchmarkKind.ERROR_TOKEN;
        };
    }

    /**
     * Resolves one declaration to its interned syntax kind.
     *
     * @param declaration the declaration to resolve
     * @return the interned benchmark kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final BenchmarkKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Repeats one non-empty ASCII fragment and truncates it to one mebibyte.
     *
     * @param fragment the deterministic source fragment
     * @return a string of exactly {@value #SOURCE_LENGTH} characters
     */
    @NotNull
    private static String repeatToLength(@NotNull final String fragment) {
        final StringBuilder result = new StringBuilder(SOURCE_LENGTH);
        while (result.length() < SOURCE_LENGTH) {
            final int remaining = SOURCE_LENGTH - result.length();
            result.append(fragment, 0, Math.min(fragment.length(), remaining));
        }
        return result.toString();
    }

    /**
     * Creates one standalone benchmark unit.
     *
     * @param name the source name
     * @param text the complete source contents
     * @return a standalone source unit
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String name, @NotNull final String text) {
        return SourceUnit.standalone(SourceText.of(name, text));
    }

    /**
     * Declares the complete benchmark language vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum BenchmarkKind implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),

        /**
         * Decimal number token.
         */
        NUMBER(KindSpec.token()),

        /**
         * Equals-sign token.
         */
        EQUALS(KindSpec.fixed("=")),

        /**
         * Left-bracket token.
         */
        LEFT_BRACKET(KindSpec.fixed("[")),

        /**
         * Right-bracket token.
         */
        RIGHT_BRACKET(KindSpec.fixed("]")),

        /**
         * Plus-sign token.
         */
        PLUS(KindSpec.fixed("+")),

        /**
         * Semicolon token.
         */
        SEMICOLON(KindSpec.fixed(";")),

        /**
         * Horizontal-space trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Newline trivia.
         */
        NEWLINE(KindSpec.trivia()),

        /**
         * Line-comment trivia.
         */
        COMMENT(KindSpec.trivia()),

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
        BenchmarkKind(@NotNull final KindSpec spec) {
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
     * Supplies the immutable base mode used by recorded variants.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record BaseMode() implements LexMode {
    }
}
