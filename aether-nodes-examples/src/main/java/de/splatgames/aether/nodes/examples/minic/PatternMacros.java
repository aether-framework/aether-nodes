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

package de.splatgames.aether.nodes.examples.minic;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.preprocess.pattern.Fragment;
import de.splatgames.aether.nodes.preprocess.pattern.MacroRule;
import de.splatgames.aether.nodes.preprocess.pattern.MatcherNode;
import de.splatgames.aether.nodes.preprocess.pattern.PatternMacro;
import de.splatgames.aether.nodes.preprocess.pattern.RepeatKind;
import de.splatgames.aether.nodes.preprocess.pattern.TranscriberNode;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies the hygienic {@code swap!} and recursive {@code sum!} pattern macros used by MiniC.
 *
 * <p>{@code swap!} accepts two identifiers and introduces a mixed-site local temporary. {@code sum!} accepts zero or
 * more MiniC expressions, preserves each expression in parentheses and recursively expands the remaining list. The
 * definitions are ordinary Java values built once; MiniC has no source-level pattern-definition syntax.
 *
 * <h2>Thread safety</h2>
 * The fixed macro definitions and returned table are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MiniCFrontEnd#withMacros(MacroTable)
 */
public final class PatternMacros {

    /**
     * Identifier fragment accepted by {@code swap!}.
     */
    @NotNull
    private static final Fragment IDENTIFIER = Fragment.kinds(
            "ident", MiniCKind.KINDS.setOf(MiniCKind.IDENT));

    /**
     * Parser-backed expression fragment accepted by {@code sum!}.
     */
    @NotNull
    private static final Fragment EXPRESSION = expression();

    /**
     * Built {@code swap!} definition.
     */
    @NotNull
    private static final PatternMacro SWAP = createSwap();

    /**
     * Built recursive {@code sum!} definition.
     */
    @NotNull
    private static final PatternMacro SUM = createSum();

    /**
     * Table containing both fixed pattern macros.
     */
    @NotNull
    private static final MacroTable TABLE = MacroTable.of(List.of(
            SWAP.asProceduralMacro(), SUM.asProceduralMacro()));

    /**
     * Prevents construction of the static definition holder.
     */
    private PatternMacros() {
    }

    /**
     * Returns the hygienic {@code swap!(a, b)} definition.
     *
     * @return immutable shared pattern macro
     */
    @NotNull
    public static PatternMacro swap() {
        return SWAP;
    }

    /**
     * Returns the recursive {@code sum!(expression, ...)} definition.
     *
     * @return immutable shared pattern macro
     */
    @NotNull
    public static PatternMacro sum() {
        return SUM;
    }

    /**
     * Returns both pattern macros as a predefined token-macro table.
     *
     * @return immutable shared table whose sorted names are {@code sum} and {@code swap}
     */
    @NotNull
    public static MacroTable table() {
        return TABLE;
    }

    /**
     * Returns the parser-backed MiniC expression fragment.
     *
     * @return new immutable parser fragment
     */
    // @formatter:off
    // @start region="miniCExpressionFragment"
    @NotNull
    static Fragment expression() {
        return Fragment.of("expr", (window, cancellation) -> {
            final ParseResult<Boolean> parsed = Parsing.parse(
                    window,
                    ParseOptions.defaults().withPartialInput(true).withCancellation(cancellation),
                    Diagnostics.create(),
                    MiniCGrammar::new,
                    MiniCGrammar::expressionFragment);
            return parsed.hasErrors() || !parsed.value() ? Fragment.NO_MATCH : parsed.endPosition();
        });
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="miniCSwapPattern"
    /**
     * Builds the fixed swap definition.
     *
     * <p>Raw definition indices are {@code 0:{ 1:ws 2:int 3:ws 4:tmp 5:ws 6:= 7:ws 8:; 9:ws 10:= 11:ws 12:;
     * 13:ws 14:= 15:ws 16:tmp 17:ws 18:; 19:ws 20:} 21:EOF}. Copy ranges intentionally include trivia.
     *
     * @return immutable validated definition
     */
    @NotNull
    private static PatternMacro createSwap() {
        // Raw indices: 0:{ 2:int 4:tmp 6:= 8:; 10:= 12:; 14:= 16:tmp 18:; 20:}
        final TokenBuffer definition = definition("<swap definition>", "{ int tmp = ; = ; = tmp ; }");
        final MacroRule rule = new MacroRule(
                List.of(
                        MatcherNode.Bind.of("a", IDENTIFIER),
                        MatcherNode.Exact.of(MiniCKind.KINDS.kind(MiniCKind.COMMA), ","),
                        MatcherNode.Bind.of("b", IDENTIFIER)),
                List.of(new TranscriberNode.DelimitedOut(0, 20, List.of(
                        new TranscriberNode.Copy(2, 7),
                        new TranscriberNode.Var("a", null),
                        new TranscriberNode.Copy(8, 9),
                        new TranscriberNode.Var("a", null),
                        new TranscriberNode.Copy(10, 11),
                        new TranscriberNode.Var("b", null),
                        new TranscriberNode.Copy(12, 13),
                        new TranscriberNode.Var("b", null),
                        new TranscriberNode.Copy(14, 19)))),
                definition,
                null);
        return build(PatternMacro.builder("swap")
                .introducer(MiniCKind.KINDS.kind(MiniCKind.BANG))
                .rule(rule));
    }
    // @end
    // @formatter:on

    /**
     * Builds the fixed recursive sum definition.
     *
     * <p>Raw definition indices are {@code 0:0 1:ws 2:( 3:ws 4:) 5:ws 6:+ 7:ws 8:sum 9:! 10:( 11:, 12:)
     * 13:EOF}. Copy ranges intentionally include trivia.
     *
     * @return immutable validated definition
     */
    // @formatter:off
    // @start region="miniCSumPattern"
    @NotNull
    private static PatternMacro createSum() {
        final TokenBuffer definition = definition("<sum definition>", "0 ( ) + sum!(,)");
        final MatcherNode.Exact comma = MatcherNode.Exact.of(
                MiniCKind.KINDS.kind(MiniCKind.COMMA), ",");
        final MacroRule empty = new MacroRule(
                List.of(),
                List.of(new TranscriberNode.Copy(0, 1)),
                definition,
                null);
        final MacroRule one = new MacroRule(
                List.of(MatcherNode.Bind.of("x", EXPRESSION)),
                List.of(new TranscriberNode.DelimitedOut(
                        2, 4, List.of(new TranscriberNode.Var("x", null)))),
                definition,
                null);
        final MacroRule many = new MacroRule(
                List.of(
                        MatcherNode.Bind.of("x", EXPRESSION),
                        comma,
                        MatcherNode.Repeat.of(
                                List.of(MatcherNode.Bind.of("rest", EXPRESSION)),
                                comma,
                                RepeatKind.ONE_OR_MORE)),
                List.of(
                        new TranscriberNode.DelimitedOut(
                                2, 4, List.of(new TranscriberNode.Var("x", null))),
                        new TranscriberNode.Copy(6, 10),
                        new TranscriberNode.DelimitedOut(10, 12, List.of(
                                new TranscriberNode.RepeatOut(
                                        List.of(new TranscriberNode.Var("rest", null)),
                                        new TranscriberNode.Copy(11, 12),
                                        null)))),
                definition,
                null);
        return build(PatternMacro.builder("sum")
                .introducer(MiniCKind.KINDS.kind(MiniCKind.BANG))
                .rule(empty)
                .rule(one)
                .rule(many));
    }
    // @end
    // @formatter:on

    /**
     * Tokenizes one fixed definition source.
     *
     * @param name diagnostic display name
     * @param text exact lossless definition text
     * @return immutable definition token buffer
     */
    @NotNull
    private static TokenBuffer definition(@NotNull final String name, @NotNull final String text) {
        return Tokenizer.tokenize(SourceText.of(name, text), MiniCKind.KINDS.vocabulary(), MiniCLexer.LEXER);
    }

    /**
     * Builds one fixed definition and converts an impossible validation failure into an initialization error.
     *
     * @param builder fully populated pattern-macro builder
     * @return immutable validated pattern macro
     * @throws IllegalStateException if the fixed definition reports a validation diagnostic
     */
    @NotNull
    private static PatternMacro build(@NotNull final PatternMacro.Builder builder) {
        final Diagnostics diagnostics = Diagnostics.create();
        final PatternMacro macro = builder.build(diagnostics);
        if (macro != null) {
            return macro;
        }
        final DiagnosticList list = diagnostics.finish();
        throw new IllegalStateException("invalid fixed MiniC pattern macro: " + list.codeIds());
    }
}
