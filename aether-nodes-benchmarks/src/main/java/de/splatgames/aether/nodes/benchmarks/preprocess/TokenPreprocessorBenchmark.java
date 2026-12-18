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

package de.splatgames.aether.nodes.benchmarks.preprocess;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.preprocess.token.FunctionMacro;
import de.splatgames.aether.nodes.preprocess.token.MacroDefinition;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.preprocess.token.ObjectMacro;
import de.splatgames.aether.nodes.preprocess.token.StringizeRule;
import de.splatgames.aether.nodes.preprocess.token.TokenPreprocessor;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.ArrayList;
import java.util.List;

/**
 * Measures invocation-heavy and exponentially expanding token-preprocessor workloads.
 *
 * <p>The invocation workload uses six immutable definitions and 50,000 independent call lines. The bomb workload uses
 * a configurable doubling chain whose default twenty-six definitions terminate at a finite engine or source-map cap.
 * Every measured invocation creates an independent source lineage and diagnostics collector.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenPreprocessor
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class TokenPreprocessorBenchmark {

    /**
     * Complete minimal C-like benchmark vocabulary.
     */
    @NotNull
    private static final EnumKinds<Kind> KINDS = EnumKinds.of(Kind.class);
    /**
     * Stateless minimal C-like benchmark lexer.
     */
    @NotNull
    private static final Lexer LEXER = Lexer.of(KINDS, TokenPreprocessorBenchmark::next);

    /**
     * Selects the number of independent invocation lines.
     */
    @Param({"50000"})
    public int lines = 50_000;
    /**
     * Selects the last doubling macro, from {@code B0} through {@code B25}.
     */
    @Param({"25"})
    public int bombDepth = 25;
    /**
     * Selects retained provenance detail.
     */
    @NotNull
    @Param({"FULL", "FLATTENED", "NONE"})
    public String detail = "FULL";

    /**
     * Deterministic invocation-heavy root source.
     */
    @NotNull
    private String invocationInput = "";
    /**
     * Deterministic bomb root source.
     */
    @NotNull
    private String bombInput = "";
    /**
     * Six-definition invocation table.
     */
    @NotNull
    private MacroTable invocationMacros = MacroTable.empty();
    /**
     * Configured doubling table.
     */
    @NotNull
    private MacroTable bombMacros = MacroTable.empty();
    /**
     * Reusable immutable engine.
     */
    @NotNull
    private TokenPreprocessor engine = engine(ProvenanceDetail.FULL);

    /**
     * Creates state for the JMH harness.
     */
    public TokenPreprocessorBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds both deterministic workloads and the selected immutable engine.
     *
     * @throws IllegalArgumentException if the line count or bomb depth is outside the supported range
     */
    @Setup(Level.Trial)
    public void setUp() {
        if (this.lines < 1) {
            throw new IllegalArgumentException("lines must be positive: " + this.lines);
        }
        if (this.bombDepth < 0 || this.bombDepth > 25) {
            throw new IllegalArgumentException("bombDepth must be between 0 and 25: " + this.bombDepth);
        }
        this.invocationInput = "LINE ( value )\n".repeat(this.lines);
        this.bombInput = "B" + this.bombDepth;
        this.invocationMacros = invocationTable();
        this.bombMacros = doublingTable(this.bombDepth);
        this.engine = engine(ProvenanceDetail.valueOf(this.detail));
    }

    /**
     * Runs six definitions over the configured independent invocation lines.
     *
     * @return literal non-EOF output token count
     */
    @Benchmark
    public int invocations() {
        return run(this.invocationInput, this.invocationMacros).size() - 1;
    }

    /**
     * Runs the configured doubling chain until expansion finishes or a finite cap stops it.
     *
     * @return literal non-EOF output token count, including a terminal error token when stopped
     */
    @Benchmark
    public int doublingBomb() {
        return run(this.bombInput, this.bombMacros).size() - 1;
    }

    /**
     * Runs one complete token preprocessing session on a fresh source lineage.
     *
     * @param source root source text
     * @param macros immutable predefined macros
     * @return expanded token output
     */
    @NotNull
    private ExpandedTokens run(@NotNull final String source, @NotNull final MacroTable macros) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("benchmark.c", source));
        final Diagnostics diagnostics = Diagnostics.create();
        return this.engine.run(PreprocessRequest.of(root, diagnostics), macros);
    }

    /**
     * Creates the six-definition invocation workload.
     *
     * @return immutable macro table
     */
    @NotNull
    private static MacroTable invocationTable() {
        return MacroTable.of(List.of(
                ObjectMacro.of("A", body("1")),
                ObjectMacro.of("B", body("2")),
                FunctionMacro.of("ID", List.of("x"), false, body("x")),
                FunctionMacro.of("ADD", List.of("x", "y"), false, body("x + y")),
                FunctionMacro.of("TWICE", List.of("x"), false, body("ADD ( x , x )")),
                FunctionMacro.of("LINE", List.of("x"), false, body("TWICE ( ID ( x ) ) + A + B"))));
    }

    /**
     * Creates a doubling macro table ending at one selected depth.
     *
     * @param depth last macro suffix
     * @return immutable macro table
     */
    @NotNull
    private static MacroTable doublingTable(final int depth) {
        final ArrayList<MacroDefinition> definitions = new ArrayList<>(depth + 1);
        definitions.add(ObjectMacro.of("B0", body("x")));
        for (int index = 1; index <= depth; index++) {
            definitions.add(ObjectMacro.of(
                    "B" + index,
                    body("B" + (index - 1) + " B" + (index - 1))));
        }
        return MacroTable.of(definitions);
    }

    /**
     * Tokenizes a complete foreign replacement list.
     *
     * @param text replacement-list text
     * @return complete non-EOF token slice
     */
    @NotNull
    private static TokenSlice body(@NotNull final String text) {
        final TokenBuffer tokens = Tokenizer.tokenize(SourceText.of("<benchmark definition>", text),
                KINDS.vocabulary(), LEXER);
        return TokenSlice.of(tokens, 0, tokens.size() - 1);
    }

    /**
     * Creates one immutable engine for the selected provenance mode.
     *
     * @param detail provenance detail
     * @return configured engine
     */
    @NotNull
    private static TokenPreprocessor engine(@NotNull final ProvenanceDetail detail) {
        return TokenPreprocessor.builder(KINDS.vocabulary(), LEXER)
                .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
                .parentheses(new BracketPair(KINDS.kind(Kind.L_PAREN), KINDS.kind(Kind.R_PAREN)))
                .operators(KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
                .stringize(StringizeRule.cStyle(KindSet.of(KINDS.kind(Kind.STRING))))
                .variadicOptional("__VA_OPT__")
                .detail(detail)
                .build();
    }

    /**
     * Scans one token in the minimal benchmark language.
     *
     * @param context active lexical cursor
     * @return consumed token declaration
     */
    @NotNull
    private static Kind next(@NotNull final LexContext context) {
        final int first = context.peek();
        if (first == ' ' || first == '\t') {
            do {
                context.advance();
            } while (context.peek() == ' ' || context.peek() == '\t');
            return Kind.WHITESPACE;
        }
        if (first == '\r' || first == '\n') {
            context.advance();
            if (first == '\r' && context.peek() == '\n') {
                context.advance();
            }
            return Kind.NEWLINE;
        }
        if (isIdentifierStart(first)) {
            context.advance();
            while (isIdentifierPart(context.peek())) {
                context.advance();
            }
            return Kind.IDENT;
        }
        if (first >= '0' && first <= '9') {
            do {
                context.advance();
            } while (isIdentifierPart(context.peek()) || context.peek() == '.');
            return Kind.NUMBER;
        }
        if (first == '"') {
            context.advance();
            boolean escaped = false;
            while (!context.atEnd()) {
                final int current = context.advance();
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == '"') {
                    break;
                }
            }
            return Kind.STRING;
        }
        if (context.lookingAt("##")) {
            context.advance(2);
            return Kind.HASH_HASH;
        }
        context.advance();
        return switch (first) {
            case '#' -> Kind.HASH;
            case '(' -> Kind.L_PAREN;
            case ')' -> Kind.R_PAREN;
            case ',' -> Kind.COMMA;
            case '+' -> Kind.PLUS;
            default -> Kind.OTHER;
        };
    }

    /**
     * Reports whether one code unit begins an ASCII identifier.
     *
     * @param value unsigned UTF-16 unit or {@code -1}
     * @return whether the unit starts an identifier
     */
    private static boolean isIdentifierStart(final int value) {
        return value == '_' || value >= 'a' && value <= 'z' || value >= 'A' && value <= 'Z';
    }

    /**
     * Reports whether one code unit continues an ASCII identifier.
     *
     * @param value unsigned UTF-16 unit or {@code -1}
     * @return whether the unit continues an identifier
     */
    private static boolean isIdentifierPart(final int value) {
        return isIdentifierStart(value) || value >= '0' && value <= '9';
    }

    /**
     * Declares the minimal token-preprocessing benchmark vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum Kind implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),
        /**
         * Preprocessing-number token.
         */
        NUMBER(KindSpec.token()),
        /**
         * String-literal token.
         */
        STRING(KindSpec.token()),
        /**
         * Stringize operator.
         */
        HASH(KindSpec.fixed("#")),
        /**
         * Token-paste operator.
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
         * Argument separator.
         */
        COMMA(KindSpec.fixed(",")),
        /**
         * Plus operator.
         */
        PLUS(KindSpec.fixed("+")),
        /**
         * Unclassified token.
         */
        OTHER(KindSpec.token()),
        /**
         * Horizontal whitespace trivia.
         */
        WHITESPACE(KindSpec.trivia()),
        /**
         * Physical newline trivia.
         */
        NEWLINE(KindSpec.trivia()),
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
         * Creates one declaration.
         *
         * @param spec immutable kind properties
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
