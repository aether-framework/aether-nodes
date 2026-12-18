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

package de.splatgames.aether.nodes.benchmarks.language;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenTreeSink;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures one level-one tree call against the equivalent direct composition on a tiny self-contained language.
 *
 * <p>Both variants create a source lineage, tokenize, parse, replay a green tree, finish diagnostics and produce the
 * same deterministic tree dump. The reusable language definition and callbacks are prepared outside measured methods.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class FacadeOverheadBenchmark {

    /**
     * Complete enum mapping and vocabulary for both variants.
     */
    @NotNull
    private static final EnumKinds<TinyKind> KINDS = EnumKinds.of(TinyKind.class);

    /**
     * Shared stateless scanner for identifiers, plus signs and trivia.
     */
    @NotNull
    private static final Lexer LEXER = context -> {
        if (context.eatIf(CharClass.ASCII_IDENT_START)) {
            context.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(TinyKind.IDENT);
        }
        if (context.eatIf(CharClass.PATTERN_WHITE_SPACE)) {
            context.eatWhile(CharClass.PATTERN_WHITE_SPACE);
            return kind(TinyKind.WHITESPACE);
        }
        if (context.eat('+')) {
            return kind(TinyKind.PLUS);
        }
        context.advanceCodePoint();
        return kind(TinyKind.UNKNOWN);
    };

    /**
     * Reusable facade definition built outside measured methods.
     */
    @NotNull
    private Language language = createLanguage();

    /**
     * Tiny complete input retained outside measured methods.
     */
    @NotNull
    private String source = "a + b + c";

    /**
     * Creates state for the JMH harness.
     */
    public FacadeOverheadBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Rebuilds deterministic trial state before measurements.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.language = createLanguage();
        this.source = "a + b + c";
    }

    /**
     * Parses through the reusable facade and dumps the resulting tree.
     *
     * @return the deterministic non-empty tree dump
     */
    @NotNull
    @Benchmark
    public String facade() {
        final LanguageResult<SyntaxTree> result = this.language.parse(this.source);
        return SyntaxDump.indented(result.valueOrThrow().root());
    }

    /**
     * Parses through the same public building blocks directly and dumps the resulting tree.
     *
     * @return the deterministic non-empty tree dump
     */
    @NotNull
    @Benchmark
    public String handComposed() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("<input>", this.source));
        final Diagnostics diagnostics = Diagnostics.create();
        final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER);
        final ParseResult<Void> parsed = Parsing.parseTree(
                tokens, kind(TinyKind.ROOT), ParseOptions.tree(), diagnostics,
                TinyGrammar::new, TinyGrammar::file);
        final SyntaxTree tree = parsed.replay(GreenTreeSink.builder(tokens).build());
        diagnostics.finish();
        return SyntaxDump.indented(tree.root());
    }

    /**
     * Creates the reusable facade definition measured by {@link #facade()}.
     *
     * @return a new immutable tiny language
     */
    @NotNull
    private static Language createLanguage() {
        return Language.builder("benchmark", KINDS, LEXER)
                .tree(kind(TinyKind.ROOT), TinyGrammar::new, TinyGrammar::file)
                .build();
    }

    /**
     * Resolves one benchmark declaration to its interned kind.
     *
     * @param declaration the declaration to resolve
     * @return the registered kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final TinyKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Declares the complete tiny benchmark vocabulary.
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
         * Whitespace trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Required malformed-input token.
         */
        UNKNOWN(KindSpec.errorToken()),

        /**
         * Required EOF token.
         */
        EOF(KindSpec.eof()),

        /**
         * Document root node.
         */
        ROOT(KindSpec.node()),

        /**
         * Required parser fallback node.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Immutable kind properties copied during registration.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one benchmark kind declaration.
         *
         * @param spec the immutable kind properties
         */
        TinyKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns immutable kind properties.
         *
         * @return the declaration specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Consumes all significant tokens under the driver-owned root.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TinyGrammar {

        /**
         * Active parser cursor.
         */
        @NotNull
        private final Parser parser;

        /**
         * Captures one active parser.
         *
         * @param parser the active parser
         */
        private TinyGrammar(@NotNull final Parser parser) {
            this.parser = parser;
        }

        /**
         * Consumes every significant token.
         */
        private void file() {
            while (!this.parser.atEof()) {
                this.parser.bump();
            }
        }
    }
}
