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

package de.splatgames.aether.nodes.examples.snippets.preprocess;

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
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.preprocess.token.FunctionMacro;
import de.splatgames.aether.nodes.preprocess.token.InvocationShape;
import de.splatgames.aether.nodes.preprocess.token.MacroInvocation;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.preprocess.token.ObjectMacro;
import de.splatgames.aether.nodes.preprocess.token.PasteRule;
import de.splatgames.aether.nodes.preprocess.token.ProceduralMacro;
import de.splatgames.aether.nodes.preprocess.token.StringizeRule;
import de.splatgames.aether.nodes.preprocess.token.TokenDirectiveSyntax;
import de.splatgames.aether.nodes.preprocess.token.TokenEmitter;
import de.splatgames.aether.nodes.preprocess.token.TokenPreprocessor;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Supplies complete examples for token preprocessing values and execution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenSlice
 * @see TokenDirectiveSyntax
 */
public final class TokenSnippets {

    /**
     * Enum-to-kind binding shared by the examples.
     */
    @NotNull
    private static final EnumKinds<Kind> KINDS = EnumKinds.of(Kind.class);

    /**
     * Vocabulary with the configured parenthesis pair.
     */
    @NotNull
    private static final Vocabulary VOCABULARY = KINDS.vocabulary();

    /**
     * Stateless lexer shared by the examples.
     */
    @NotNull
    private static final Lexer LEXER = Lexer.of(KINDS, TokenSnippets::next);

    /**
     * Prevents construction of the snippet container.
     */
    private TokenSnippets() {
    }

    /**
     * Creates a slice over all non-EOF tokens and preserves its lossless text.
     *
     * @return the slice text
     */
    @NotNull
    public static String tokenSliceOf() {
        // @formatter:off
        // @start region="tokenSliceOf"
        final TokenBuffer tokens = Tokenizer.tokenize(
                SourceText.of("macro.c", "alpha + beta"), VOCABULARY, LEXER);
        final TokenSlice operands = TokenSlice.of(tokens, 0, tokens.size() - 1);
        return operands.text();
        // @end
        // @formatter:on
    }

    /**
     * Configures a hash introducer and backslash-newline splice trivia.
     *
     * @return the immutable directive syntax
     */
    @NotNull
    public static TokenDirectiveSyntax tokenDirectiveSyntax() {
        // @formatter:off
        // @start region="tokenDirectiveSyntax"
        final TokenDirectiveSyntax syntax = TokenDirectiveSyntax.lineStart(KINDS.kind(Kind.HASH))
                .withSpliceTrivia(KindSet.of(KINDS.kind(Kind.SPLICE)));
        return syntax;
        // @end
        // @formatter:on
    }

    /**
     * Builds a sorted table containing one object-like macro.
     *
     * @return the immutable macro table
     */
    @NotNull
    public static MacroTable macroTableOf() {
        // @formatter:off
        // @start region="macroTableOf"
        final TokenBuffer bodyTokens = Tokenizer.tokenize(
                SourceText.of("<macro>", "42"), VOCABULARY, LEXER);
        final ObjectMacro answer = ObjectMacro.of(
                "ANSWER", TokenSlice.of(bodyTokens, 0, bodyTokens.size() - 1));
        final MacroTable predefined = MacroTable.of(List.of(answer));
        return predefined;
        // @end
        // @formatter:on
    }

    /**
     * Builds a two-parameter function-like macro.
     *
     * @return the immutable function-like definition
     */
    @NotNull
    public static FunctionMacro functionMacroOf() {
        // @formatter:off
        // @start region="functionMacroOf"
        final TokenBuffer bodyTokens = Tokenizer.tokenize(
                SourceText.of("<macro>", "left + right"), VOCABULARY, LEXER);
        final FunctionMacro add = FunctionMacro.of(
                "ADD", List.of("left", "right"), false,
                TokenSlice.of(bodyTokens, 0, bodyTokens.size() - 1));
        return add;
        // @end
        // @formatter:on
    }

    /**
     * Runs a two-parameter function-like macro over literal arguments.
     *
     * <p>Uses the same preprocessor builder shape as {@link #tokenPreprocessorRun()}.
     *
     * @return the lossless expanded text
     */
    @NotNull
    public static String functionMacroRun() {
        // @formatter:off
        // @start region="functionMacroRun"
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "ADD(1,2)"));
        final Diagnostics diagnostics = Diagnostics.create();
        final TokenPreprocessor cpp = TokenPreprocessor.builder(VOCABULARY, LEXER)
                .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
                .parentheses(new BracketPair(KINDS.kind(Kind.L_PAREN), KINDS.kind(Kind.R_PAREN)))
                .operators(KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
                .stringize(StringizeRule.cStyle(KindSet.of(KINDS.kind(Kind.STRING))))
                .build();
        final ExpandedTokens out = cpp.run(
                PreprocessRequest.of(root, diagnostics), MacroTable.of(List.of(functionMacroOf())));
        return out.toTokenBuffer(KINDS.kind(Kind.WHITESPACE)).unit().text().asString();
        // @end
        // @formatter:on
    }

    /**
     * Creates a relexing paste rule and combines an arrow token.
     *
     * @return the arrow spelling
     */
    @NotNull
    public static String pasteRuleRelex() {
        // @formatter:off
        // @start region="pasteRuleRelex"
        final PasteRule paste = PasteRule.relex(LEXER, VOCABULARY);
        final SyntaxKind arrow = paste.glue("-", ">");
        return arrow == null ? "invalid" : arrow.fixedText();
        // @end
        // @formatter:on
    }

    /**
     * Creates a C-style stringize rule and applies it to one argument.
     *
     * @return the quoted argument spelling
     */
    @NotNull
    public static String stringizeRuleCStyle() {
        // @formatter:off
        // @start region="stringizeRuleCStyle"
        final StringizeRule strings = StringizeRule.cStyle(
                KindSet.of(KINDS.kind(Kind.STRING)));
        final String spelling = strings.stringize(TokenSlice.of(
                Tokenizer.tokenize(SourceText.of("<arg>", "a b"), VOCABULARY, LEXER), 0, 3));
        return spelling;
        // @end
        // @formatter:on
    }

    /**
     * Builds and runs a token preprocessor over one predefined object macro.
     *
     * @return the expanded first-token spelling
     */
    @NotNull
    public static String tokenPreprocessorRun() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "ANSWER"));
        final Diagnostics diagnostics = Diagnostics.create();
        final MacroTable table = macroTableOf();
        // @formatter:off
        // @start region="tokenPreprocessorRun"
        final TokenPreprocessor cpp = TokenPreprocessor.builder(KINDS.vocabulary(), LEXER)
                .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
                .parentheses(new BracketPair(KINDS.kind(Kind.L_PAREN), KINDS.kind(Kind.R_PAREN)))
                .operators(KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
                .stringize(StringizeRule.cStyle(KindSet.of(KINDS.kind(Kind.STRING))))
                .build();
        final ExpandedTokens out = cpp.run(PreprocessRequest.of(root, diagnostics), table);
        // @end
        // @formatter:on
        return out.text(0);
    }

    /**
     * Registers an object-like procedural macro that emits its presumed source line.
     *
     * @return the emitted line spelling
     */
    @NotNull
    public static String proceduralMacroObjectLike() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "first\nLINE"));
        final Diagnostics diagnostics = Diagnostics.create();
        // @formatter:off
        // @start region="proceduralMacroObjectLike"
        final ProceduralMacro line = ProceduralMacro.objectLike("LINE", (invocation, out) -> {
            out.synthesized(
                    KINDS.kind(Kind.NUMBER), Integer.toString(invocation.presumedLine()));
            return MacroResult.expanded();
        });
        final TokenPreprocessor cpp = TokenPreprocessor.builder(VOCABULARY, LEXER)
                .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
                .parentheses(new BracketPair(KINDS.kind(Kind.L_PAREN), KINDS.kind(Kind.R_PAREN)))
                .operators(KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
                .stringize(StringizeRule.cStyle(KindSet.of(KINDS.kind(Kind.STRING))))
                .macro(line)
                .build();
        final ExpandedTokens out = cpp.run(PreprocessRequest.of(root, diagnostics));
        // @end
        // @formatter:on
        return out.text(1);
    }

    /**
     * Runs a parenthesized procedural macro that emits its first argument.
     *
     * @return the emitted argument spelling
     */
    @NotNull
    public static String proceduralMacroParenthesized() {
        // @formatter:off
        // @start region="proceduralMacroParenthesized"
        final ProceduralMacro first = new ProceduralMacro() {
            @NotNull
            @Override
            public String name() {
                return "FIRST";
            }

            @NotNull
            @Override
            public InvocationShape shape() {
                return InvocationShape.PARENTHESIZED;
            }

            @NotNull
            @Override
            public MacroResult expand(@NotNull final MacroInvocation invocation,
                    @NotNull final TokenEmitter output) {
                output.copy(invocation.expandedArgument(0), SegmentRole.ARGUMENT);
                return MacroResult.expanded();
            }
        };
        return runProcedural("FIRST(a,b)", first);
        // @end
        // @formatter:on
    }

    /**
     * Materializes expanded output as a conventional lossless token buffer.
     *
     * @return the preprocessed assembly text
     */
    @NotNull
    public static String expandedTokensToBuffer() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "ANSWER"));
        final Diagnostics diagnostics = Diagnostics.create();
        final TokenPreprocessor cpp = TokenPreprocessor.builder(VOCABULARY, LEXER)
                .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
                .parentheses(new BracketPair(KINDS.kind(Kind.L_PAREN), KINDS.kind(Kind.R_PAREN)))
                .operators(KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
                .stringize(StringizeRule.cStyle(KindSet.of(KINDS.kind(Kind.STRING))))
                .build();
        final ExpandedTokens out = cpp.run(
                PreprocessRequest.of(root, diagnostics), macroTableOf());
        // @formatter:off
        // @start region="expandedTokensToBuffer"
        final TokenBuffer tokens = out.toTokenBuffer(KINDS.kind(Kind.WHITESPACE));
        // @end
        // @formatter:on
        return tokens.unit().text().asString();
    }

    /**
     * Runs one procedural macro over fixed source text.
     *
     * <p>Shares the object-like procedural setup of {@link #proceduralMacroObjectLike()}.
     *
     * @param text the complete source text
     * @param macro the macro to register
     * @return the lossless expanded text
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    private static String runProcedural(@NotNull final String text,
            @NotNull final ProceduralMacro macro) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(macro, "macro");
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", text));
        final TokenPreprocessor cpp = TokenPreprocessor.builder(VOCABULARY, LEXER)
                .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
                .parentheses(new BracketPair(KINDS.kind(Kind.L_PAREN), KINDS.kind(Kind.R_PAREN)))
                .operators(KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
                .stringize(StringizeRule.cStyle(KindSet.of(KINDS.kind(Kind.STRING))))
                .macro(macro)
                .build();
        final ExpandedTokens out = cpp.run(PreprocessRequest.of(root, Diagnostics.create()));
        return out.toTokenBuffer(KINDS.kind(Kind.WHITESPACE)).unit().text().asString();
    }

    /**
     * Scans one token for the examples.
     *
     * @param cx the callback-scoped cursor
     * @return the consumed declaration
     */
    @NotNull
    private static Kind next(@NotNull final LexContext cx) {
        final int current = cx.peek();
        if (current == ' ' || current == '\t') {
            do {
                cx.advance();
            } while (cx.peek() == ' ' || cx.peek() == '\t');
            return Kind.WHITESPACE;
        }
        if (current == '\\' && (cx.peek(1) == '\n' || cx.peek(1) == '\r')) {
            cx.advance();
            if (cx.peek() == '\r') {
                cx.advance();
            }
            if (cx.peek() == '\n') {
                cx.advance();
            }
            return Kind.SPLICE;
        }
        if (current == '\r' || current == '\n') {
            cx.advance();
            if (current == '\r' && cx.peek() == '\n') {
                cx.advance();
            }
            return Kind.NEWLINE;
        }
        if (isIdentifier(current)) {
            do {
                cx.advance();
            } while (isIdentifier(cx.peek()) || Character.isDigit(cx.peek()));
            return Kind.IDENT;
        }
        if (Character.isDigit(current)) {
            do {
                cx.advance();
            } while (Character.isDigit(cx.peek()));
            return Kind.NUMBER;
        }
        if (cx.lookingAt("##")) {
            cx.advance(2);
            return Kind.HASH_HASH;
        }
        if (cx.lookingAt("->")) {
            cx.advance(2);
            return Kind.ARROW;
        }
        cx.advance();
        return switch (current) {
            case '#' -> Kind.HASH;
            case '(' -> Kind.L_PAREN;
            case ')' -> Kind.R_PAREN;
            case ',' -> Kind.COMMA;
            case '+' -> Kind.PLUS;
            case '-' -> Kind.MINUS;
            case '>' -> Kind.GREATER;
            case '*' -> Kind.STAR;
            case '.' -> Kind.DOT;
            case '"' -> Kind.STRING;
            default -> Kind.UNKNOWN;
        };
    }

    /**
     * Reports whether one UTF-16 unit belongs to the compact identifier grammar.
     *
     * @param value the unsigned unit or {@code -1}
     * @return {@code true} for ASCII letters or underscore
     */
    private static boolean isIdentifier(final int value) {
        return value == '_' || value >= 'a' && value <= 'z' || value >= 'A' && value <= 'Z';
    }

    /**
     * Declares the small C-like vocabulary used by all token snippets.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum Kind implements KindDeclaration {

        /**
         * Identifier.
         */
        IDENT(KindSpec.token()),
        /**
         * Preprocessing number.
         */
        NUMBER(KindSpec.token()),
        /**
         * String literal.
         */
        STRING(KindSpec.token()),
        /**
         * Hash operator.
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
         * Comma.
         */
        COMMA(KindSpec.fixed(",")),
        /**
         * Plus.
         */
        PLUS(KindSpec.fixed("+")),
        /**
         * Minus.
         */
        MINUS(KindSpec.fixed("-")),
        /**
         * Greater-than.
         */
        GREATER(KindSpec.fixed(">")),
        /**
         * Arrow.
         */
        ARROW(KindSpec.fixed("->")),
        /**
         * Star.
         */
        STAR(KindSpec.fixed("*")),
        /**
         * Dot.
         */
        DOT(KindSpec.fixed(".")),
        /**
         * Horizontal whitespace.
         */
        WHITESPACE(KindSpec.trivia()),
        /**
         * Physical newline.
         */
        NEWLINE(KindSpec.trivia()),
        /**
         * Backslash-newline splice trivia.
         */
        SPLICE(KindSpec.trivia()),
        /**
         * Error token.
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
         * Immutable registration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec the immutable registration properties
         */
        Kind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns properties copied into the registry.
         *
         * @return the immutable specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
