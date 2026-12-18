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

package de.splatgames.aether.nodes.benchmarks.parse;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.RuleLexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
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

import java.util.List;

/**
 * Measures value-mode and event-mode parsing of one fixed Java-shaped signature.
 *
 * <p>Tokenization happens once per trial. Each invocation creates a fresh parser and grammar object over the immutable
 * token buffer, parses a return type and separated parameter list, and finalizes the result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class SignatureParseBenchmark {

    /**
     * Enum mapping and vocabulary used by the benchmark grammar.
     */
    @NotNull
    private static final EnumKinds<SignatureKind> KINDS = EnumKinds.of(SignatureKind.class);

    /**
     * Lexer used only during trial setup.
     */
    @NotNull
    private static final Lexer LEXER = RuleLexer.builder(KINDS.vocabulary())
            .whitespace(CharClass.HORIZONTAL_SPACE, kind(SignatureKind.WHITESPACE))
            .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, kind(SignatureKind.IDENT))
            .punctuation()
            .build();

    /**
     * Immutable fixed signature tokens retained across benchmark invocations.
     */
    @NotNull
    private TokenBuffer tokens = ParserEventsBenchmark.emptyTokens();

    /**
     * Creates state for the JMH harness.
     */
    public SignatureParseBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Recreates the immutable token fixture once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.tokens = tokens();
    }

    /**
     * Parses the fixed signature and returns its value-mode result.
     *
     * @return the completed value parse result
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(1)
    public Object parseSignature() {
        return Parsing.parse(this.tokens,
                parser -> new SignatureGrammar(parser, KINDS), SignatureGrammar::signature);
    }

    /**
     * Parses the fixed signature under a driver-owned event root.
     *
     * @return the completed event parse result
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(1)
    public Object parseSignatureTree() {
        return Parsing.parseTree(this.tokens, kind(SignatureKind.ROOT),
                parser -> new SignatureGrammar(parser, KINDS), SignatureGrammar::signatureTree);
    }

    /**
     * Tokenizes the fixed signature source for one trial.
     *
     * @return a new immutable token buffer
     */
    @NotNull
    private static TokenBuffer tokens() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of(
                "signature.benchmark", "void foo(java.lang.String s, int[] a)"));
        return Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER);
    }

    /**
     * Resolves one benchmark declaration through the shared registry.
     *
     * @param declaration the declaration constant
     * @return the interned syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final SignatureKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Parses the benchmark signature in value or event mode.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SignatureGrammar extends ParserBase<SignatureKind> {

        /**
         * Creates one benchmark grammar.
         *
         * @param parser the fresh parser
         * @param kinds the benchmark enum binding
         */
        private SignatureGrammar(@NotNull final Parser parser, @NotNull final EnumKinds<SignatureKind> kinds) {
            super(parser, kinds);
        }

        /**
         * Parses and returns one complete signature value.
         *
         * @return the parsed signature
         */
        @NotNull
        private Signature signature() {
            final String returnType = this.type();
            final String name = this.takeText(SignatureKind.IDENT);
            this.expect(SignatureKind.L_PAREN);
            final List<String> parameters = this.separated(
                    SignatureKind.COMMA, SignatureKind.R_PAREN,
                    this.set(SignatureKind.IDENT), this::parameter);
            this.expect(SignatureKind.R_PAREN);
            return new Signature(returnType, name, parameters);
        }

        /**
         * Parses one complete signature while retaining no value.
         */
        private void signatureTree() {
            this.signature();
        }

        /**
         * Parses one parameter spelling.
         *
         * @return the type and name spelling
         */
        @NotNull
        private String parameter() {
            return this.type() + " " + this.takeText(SignatureKind.IDENT);
        }

        /**
         * Parses one qualified type with an optional array suffix.
         *
         * @return the complete recovered type spelling
         */
        @NotNull
        private String type() {
            final StringBuilder name = new StringBuilder(this.takeText(SignatureKind.IDENT));
            while (this.eat(SignatureKind.DOT)) {
                name.append('.').append(this.takeText(SignatureKind.IDENT));
            }
            if (this.eat(SignatureKind.L_BRACKET)) {
                this.expect(SignatureKind.R_BRACKET);
                name.append("[]");
            }
            return name.toString();
        }
    }

    /**
     * Retains the benchmark grammar's value-mode result.
     *
     * @param returnType the return-type spelling
     * @param name the method name
     * @param parameters parameter spellings in source order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Signature(@NotNull String returnType, @NotNull String name,
                             @NotNull List<String> parameters) {
    }

    /**
     * Declares token and node kinds used by the benchmark grammar.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum SignatureKind implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),

        /**
         * Comma separator.
         */
        COMMA(KindSpec.fixed(",")),

        /**
         * Qualification dot.
         */
        DOT(KindSpec.fixed(".")),

        /**
         * Opening parenthesis.
         */
        L_PAREN(KindSpec.fixed("(")),

        /**
         * Closing parenthesis.
         */
        R_PAREN(KindSpec.fixed(")")),

        /**
         * Opening bracket.
         */
        L_BRACKET(KindSpec.fixed("[")),

        /**
         * Closing bracket.
         */
        R_BRACKET(KindSpec.fixed("]")),

        /**
         * Horizontal-space trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Required EOF token.
         */
        EOF(KindSpec.eof()),

        /**
         * Required error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * Complete event root.
         */
        ROOT(KindSpec.node()),

        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Immutable properties copied into the registry.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration constant.
         *
         * @param spec the immutable kind properties
         */
        SignatureKind(@NotNull final KindSpec spec) {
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
