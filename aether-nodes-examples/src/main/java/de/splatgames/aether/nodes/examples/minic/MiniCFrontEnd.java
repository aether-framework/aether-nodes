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

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.directive.Directive;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveOutcome;
import de.splatgames.aether.nodes.preprocess.hygiene.HygienePolicy;
import de.splatgames.aether.nodes.preprocess.hygiene.HygieneTable;
import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.preprocess.token.IntegerConditionEvaluator;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.preprocess.token.ProceduralMacro;
import de.splatgames.aether.nodes.preprocess.token.StringizeRule;
import de.splatgames.aether.nodes.preprocess.token.TokenDirectiveContext;
import de.splatgames.aether.nodes.preprocess.token.TokenDirectiveSyntax;
import de.splatgames.aether.nodes.preprocess.token.TokenDirectives;
import de.splatgames.aether.nodes.preprocess.token.TokenPreprocessor;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.Objects;

/**
 * Preprocesses and parses the MiniC example language.
 *
 * <p>The configured token pipeline recognizes the common C directive family, textual includes, integer conditions,
 * {@code __LINE__}, variadic optional groups, token paste and stringization. {@link #c()} gives declarative
 * {@code #define} expansions C-style capture, while {@link #hygienic()} applies mixed-site marks. Unrecognized
 * {@code #pragma} lines are ignored; {@code #pragma once} retains its include-once effect. Pattern macros supplied
 * through {@link #withMacros(MacroTable)} retain their own hygiene modes independently.
 *
 * <h2>Parsing contract</h2>
 * {@link #parse(PreprocessRequest)} builds one preprocessed-output assembly and parses it losslessly. Preprocessing,
 * lexer and parser diagnostics enter the request collector in that order; the collector remains open so analysis can
 * append name-resolution diagnostics before the caller finishes it. Budget exhaustion reports {@code AN0600} through
 * {@code AN0603} and returns truncated output. Cancellation throws
 * {@link de.splatgames.aether.nodes.control.CancelledException} and leaves the collector open.
 *
 * <p>Every module later passed to {@link MiniScopeGraph} must be parsed from a root in the same {@link SourceMap}
 * lineage. Syntax-context ids are local to one hygiene table and cannot be mixed across maps.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. A parse run owns its request, source map and diagnostic collector; callers
 * do not share those mutable run objects between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MiniScopeGraph
 * @see PatternMacros
 */
public final class MiniCFrontEnd {

    // @formatter:off
    // @start region="miniCLanguage"
    /**
     * Lossless language facade shared by all MiniC front ends.
     */
    @NotNull
    static final Language LANGUAGE = Language.builder("minic", MiniCKind.KINDS, MiniCLexer.LEXER)
            .tree(MiniCKind.FILE, MiniCGrammar::new, MiniCGrammar::file)
            .build();
    // @end
    // @formatter:on

    /**
     * Operator mapping accepted by conditional directives.
     */
    @NotNull
    private static final IntegerConditionEvaluator.OperatorKinds OPERATOR_KINDS = operatorKinds();

    /**
     * Standard pragma handler whose copied unrecognized output MiniC suppresses.
     */
    @NotNull
    private static final Directive<TokenDirectiveContext> PRAGMA = TokenDirectives.pragma("once");

    /**
     * Hygiene mode applied to declarative definitions.
     */
    @NotNull
    private final HygieneMode defineHygiene;

    /**
     * Predefined procedural and pattern macros replacing the empty default table.
     */
    @NotNull
    private final MacroTable predefined;

    /**
     * Finite preprocessing limits for every run.
     */
    @NotNull
    private final PreprocessLimits limits;

    /**
     * Provenance retained by preprocessing output.
     */
    @NotNull
    private final ProvenanceDetail detail;

    /**
     * Fully configured immutable token engine.
     */
    @NotNull
    private final TokenPreprocessor preprocessor;

    /**
     * Creates an immutable front end from complete settings.
     *
     * @param defineHygiene hygiene mode for declarative definitions
     * @param predefined complete predefined macro table
     * @param limits finite preprocessing limits
     * @param detail retained provenance detail
     * @throws NullPointerException if an argument is {@code null}
     */
    private MiniCFrontEnd(@NotNull final HygieneMode defineHygiene,
            @NotNull final MacroTable predefined,
            @NotNull final PreprocessLimits limits,
            @NotNull final ProvenanceDetail detail) {
        this.defineHygiene = Objects.requireNonNull(defineHygiene, "defineHygiene");
        this.predefined = Objects.requireNonNull(predefined, "predefined");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.detail = Objects.requireNonNull(detail, "detail");
        this.preprocessor = configure(this.defineHygiene, this.limits, this.detail);
    }

    /**
     * Creates a C-compatible front end whose declarative macros carry no hygiene marks.
     *
     * @return immutable front end with default limits, full provenance and no predefined macros
     */
    @NotNull
    @Contract("-> new")
    public static MiniCFrontEnd c() {
        return of(HygieneMode.NONE);
    }

    /**
     * Creates a mixed-site hygienic front end.
     *
     * <p>Macro-body locals receive semi-opaque marks while item names retain call-site lookup. Arguments remain at
     * their call-site contexts.
     *
     * @return immutable front end with default limits, full provenance and no predefined macros
     */
    @NotNull
    @Contract("-> new")
    public static MiniCFrontEnd hygienic() {
        return of(HygieneMode.MIXED_SITE);
    }

    /**
     * Creates a front end with one declarative-macro hygiene mode.
     *
     * @param defineHygiene hygiene mode applied to {@code #define} expansions
     * @return immutable front end with default limits, full provenance and no predefined macros
     * @throws NullPointerException if {@code defineHygiene} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static MiniCFrontEnd of(@NotNull final HygieneMode defineHygiene) {
        return new MiniCFrontEnd(
                Objects.requireNonNull(defineHygiene, "defineHygiene"),
                MacroTable.empty(),
                PreprocessLimits.defaults(),
                ProvenanceDetail.FULL);
    }

    /**
     * Returns a copy using the complete supplied predefined macro table.
     *
     * <p>The table replaces rather than merges with the existing table. Directive-defined macros remain run-local and
     * begin from the replacement table.
     *
     * @param predefined replacement predefined macro table
     * @return new immutable front end
     * @throws NullPointerException if {@code predefined} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public MiniCFrontEnd withMacros(@NotNull final MacroTable predefined) {
        return new MiniCFrontEnd(
                this.defineHygiene,
                Objects.requireNonNull(predefined, "predefined"),
                this.limits,
                this.detail);
    }

    /**
     * Returns a copy using the supplied finite preprocessing limits.
     *
     * @param limits replacement preprocessing limits
     * @return new immutable front end
     * @throws NullPointerException if {@code limits} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public MiniCFrontEnd withLimits(@NotNull final PreprocessLimits limits) {
        return new MiniCFrontEnd(
                this.defineHygiene,
                this.predefined,
                Objects.requireNonNull(limits, "limits"),
                this.detail);
    }

    /**
     * Returns a copy retaining the selected provenance detail.
     *
     * <p>{@link ProvenanceDetail#FULL} is required for hygiene. Reduced detail reports {@code AN0471} once for each
     * hygienic macro and gives affected tokens the root syntax context.
     *
     * @param detail replacement provenance detail
     * @return new immutable front end
     * @throws NullPointerException if {@code detail} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public MiniCFrontEnd withDetail(@NotNull final ProvenanceDetail detail) {
        return new MiniCFrontEnd(
                this.defineHygiene,
                this.predefined,
                this.limits,
                Objects.requireNonNull(detail, "detail"));
    }

    /**
     * Returns the hygiene mode applied to declarative definitions.
     *
     * @return configured mode
     */
    @NotNull
    @Contract(pure = true)
    public HygieneMode defineHygiene() {
        return this.defineHygiene;
    }

    /**
     * Returns the complete predefined macro table.
     *
     * @return immutable configured table
     */
    @NotNull
    @Contract(pure = true)
    public MacroTable macros() {
        return this.predefined;
    }

    /**
     * Returns the finite preprocessing limits.
     *
     * @return immutable configured limits
     */
    @NotNull
    @Contract(pure = true)
    public PreprocessLimits limits() {
        return this.limits;
    }

    /**
     * Returns the retained provenance detail.
     *
     * @return configured detail
     */
    @NotNull
    @Contract(pure = true)
    public ProvenanceDetail detail() {
        return this.detail;
    }

    // @formatter:off
    // @start region="miniCParse"
    /**
     * Preprocesses and losslessly parses one request without finishing its diagnostic collector.
     *
     * <p>The request root must remain live in its source map. Every module later analyzed together must use a root in
     * the same map. The returned tree spans the shared preprocessed-output assembly rather than expanded row locations;
     * those spans are therefore suitable for expansion navigation and rename feasibility checks at every detail level.
     *
     * @param request root, diagnostics, resolver, budget and cancellation for the run
     * @return expanded rows and their lossless syntax tree
     * @throws NullPointerException if {@code request} is {@code null}
     * @throws IllegalArgumentException if the request root is not live in its source map
     * @throws IllegalStateException if the diagnostic collector is already finished
     * @throws de.splatgames.aether.nodes.control.CancelledException if request or budget cancellation is observed
     */
    @NotNull
    public Parsed parse(@NotNull final PreprocessRequest request) {
        Objects.requireNonNull(request, "request");
        final ExpandedTokens expanded = this.preprocessor.run(request, this.predefined);
        final TokenBuffer buffer = expanded.toTokenBuffer(
                MiniCKind.KINDS.kind(MiniCKind.WHITESPACE), request.cancellation());
        final SyntaxTree tree = LANGUAGE.parse(buffer, request.diagnostics(), request.cancellation());
        return new Parsed(expanded, tree);
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="miniCHygiene"
    /**
     * Creates MiniC's mixed-site namespace policy for one source-map snapshot.
     *
     * <p>Local names normalize semi-opaquely; item and module names normalize opaquely. A front end from {@link #c()}
     * still uses this policy when predefined pattern macros contribute mixed-site marks. A language with no hygienic
     * macro at all can use {@link Hygiene#NONE} instead.
     *
     * @param table syntax contexts derived from preprocessing provenance
     * @return immutable thread-safe hygiene policy
     * @throws NullPointerException if {@code table} is {@code null}
     */
    @NotNull
    public static Hygiene hygiene(@NotNull final HygieneTable table) {
        return HygienePolicy.mixedSite(
                Objects.requireNonNull(table, "table"),
                namespace -> namespace == MiniScopeGraph.Ns.LOCAL);
    }
    // @end
    // @formatter:on

    /**
     * Returns a bounded configuration summary.
     *
     * @return mode, provenance detail and predefined macro count
     */
    @NotNull
    @Override
    public String toString() {
        return "MiniCFrontEnd[defineHygiene=" + this.defineHygiene
                + ", detail=" + this.detail
                + ", macros=" + this.predefined.names().size() + ']';
    }

    // @formatter:off
    // @start region="miniCPreprocessor"
    /**
     * Builds the common C-like token-preprocessor configuration.
     *
     * @param defineHygiene hygiene mode for declarative definitions
     * @param limits finite preprocessing limits
     * @param detail retained provenance detail
     * @return immutable configured token engine
     */
    @NotNull
    private static TokenPreprocessor configure(@NotNull final HygieneMode defineHygiene,
            @NotNull final PreprocessLimits limits,
            @NotNull final ProvenanceDetail detail) {
        return TokenPreprocessor.builder(MiniCKind.KINDS.vocabulary(), MiniCLexer.LEXER)
                .identifiers(MiniCKind.KINDS.setOf(
                        MiniCKind.IDENT, MiniCKind.KW_INT, MiniCKind.KW_RETURN, MiniCKind.KW_IMPORT))
                .parentheses(new BracketPair(
                        MiniCKind.KINDS.kind(MiniCKind.L_PAREN),
                        MiniCKind.KINDS.kind(MiniCKind.R_PAREN)))
                .operators(
                        MiniCKind.KINDS.kind(MiniCKind.HASH),
                        MiniCKind.KINDS.kind(MiniCKind.HASH_HASH),
                        MiniCKind.KINDS.kind(MiniCKind.COMMA))
                .stringize(StringizeRule.cStyle(
                        MiniCKind.KINDS.setOf(MiniCKind.STRING, MiniCKind.CHAR)))
                .variadicOptional("__VA_OPT__")
                .definedOperator("defined")
                .directives(TokenDirectiveSyntax.lineStart(MiniCKind.KINDS.kind(MiniCKind.HASH))
                        .withSpliceTrivia(
                                MiniCKind.KINDS.setOf(MiniCKind.SPLICE, MiniCKind.BLOCK_COMMENT)))
                .directive("define", TokenDirectives.define(defineHygiene))
                .directive("undef", TokenDirectives.undefine())
                .directive("include", TokenDirectives.include(
                        MiniCKind.KINDS.kind(MiniCKind.STRING),
                        MiniCKind.KINDS.kind(MiniCKind.LESS),
                        MiniCKind.KINDS.kind(MiniCKind.GREATER)))
                .directive("line", TokenDirectives.line(
                        MiniCKind.KINDS.kind(MiniCKind.NUMBER),
                        MiniCKind.KINDS.kind(MiniCKind.STRING)))
                .directive("error", TokenDirectives.error())
                .directive("warning", TokenDirectives.warning())
                .directive("pragma", MiniCFrontEnd::pragma)
                .conditionals(
                        ConditionalKeywords.c(),
                        IntegerConditionEvaluator.of(
                                IntegerConditionEvaluator.IdentifierPolicy.ZERO,
                                OPERATOR_KINDS))
                .macro(ProceduralMacro.objectLike("__LINE__", (invocation, output) -> {
                    output.synthesized(
                            MiniCKind.KINDS.kind(MiniCKind.NUMBER),
                            Integer.toString(invocation.presumedLine()));
                    return MacroResult.expanded();
                }))
                .includes(IncludeOptions.textual())
                .limits(limits)
                .detail(detail)
                .build();
    }
    // @end
    // @formatter:on

    /**
     * Applies the standard once pragma while discarding every unrecognized pragma line.
     *
     * <p>The shared directive handler validates {@code #pragma once}, including extra-token diagnostics, and forwards
     * every other form as an {@link DirectiveOutcome.EmitCopy}. MiniC has no pragma grammar production, so that form
     * is discarded rather than becoming a parse error.
     *
     * @param context active token-preprocessor directive context
     * @param line recognized pragma directive line
     * @return completion, failure, or the once-handler outcome without copied unknown pragma text
     */
    @NotNull
    private static DirectiveOutcome pragma(@NotNull final TokenDirectiveContext context,
            @NotNull final DirectiveLine line) {
        final DirectiveOutcome outcome = PRAGMA.handle(context, line);
        return outcome instanceof DirectiveOutcome.EmitCopy ? DirectiveOutcome.done() : outcome;
    }

    /**
     * Builds deterministic conditional-operator and literal classification.
     *
     * @return immutable conditional evaluator kinds
     */
    @NotNull
    private static IntegerConditionEvaluator.OperatorKinds operatorKinds() {
        final Map<String, de.splatgames.aether.nodes.kind.SyntaxKind> operators = Map.ofEntries(
                Map.entry("(", MiniCKind.KINDS.kind(MiniCKind.L_PAREN)),
                Map.entry(")", MiniCKind.KINDS.kind(MiniCKind.R_PAREN)),
                Map.entry("!", MiniCKind.KINDS.kind(MiniCKind.BANG)),
                Map.entry("+", MiniCKind.KINDS.kind(MiniCKind.PLUS)),
                Map.entry("-", MiniCKind.KINDS.kind(MiniCKind.MINUS)),
                Map.entry("*", MiniCKind.KINDS.kind(MiniCKind.STAR)),
                Map.entry("/", MiniCKind.KINDS.kind(MiniCKind.SLASH)),
                Map.entry("%", MiniCKind.KINDS.kind(MiniCKind.PERCENT)),
                Map.entry("<", MiniCKind.KINDS.kind(MiniCKind.LESS)),
                Map.entry(">", MiniCKind.KINDS.kind(MiniCKind.GREATER)),
                Map.entry("<=", MiniCKind.KINDS.kind(MiniCKind.LESS_EQUAL)),
                Map.entry(">=", MiniCKind.KINDS.kind(MiniCKind.GREATER_EQUAL)),
                Map.entry("==", MiniCKind.KINDS.kind(MiniCKind.EQUAL_EQUAL)),
                Map.entry("!=", MiniCKind.KINDS.kind(MiniCKind.NOT_EQUAL)),
                Map.entry("&&", MiniCKind.KINDS.kind(MiniCKind.AND_AND)),
                Map.entry("||", MiniCKind.KINDS.kind(MiniCKind.OR_OR)));
        return new IntegerConditionEvaluator.OperatorKinds(
                operators,
                MiniCKind.KINDS.setOf(MiniCKind.NUMBER),
                MiniCKind.KINDS.setOf(MiniCKind.CHAR));
    }

    /**
     * Holds expanded rows and the lossless tree parsed from their shared assembly.
     *
     * <p>Equality follows the identity-based equality of {@link ExpandedTokens}; separately executed equivalent
     * requests therefore produce distinct values. The immutable components make the value thread-safe.
     *
     * @param expanded immutable preprocessing result
     * @param tree immutable syntax tree over the result assembly
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Parsed(@NotNull ExpandedTokens expanded, @NotNull SyntaxTree tree) {

        /**
         * Rejects null components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Parsed {
            Objects.requireNonNull(expanded, "expanded");
            Objects.requireNonNull(tree, "tree");
        }

        /**
         * Returns the source-map lineage that owns every row and tree span.
         *
         * @return live source map for this run
         */
        @NotNull
        public SourceMap sources() {
            return this.expanded.sources();
        }

        /**
         * Returns the cached lossless token buffer parsed into {@link #tree()}.
         *
         * @return token buffer over the preprocessed-output assembly
         */
        @NotNull
        public TokenBuffer tokens() {
            return this.expanded.toTokenBuffer(MiniCKind.KINDS.kind(MiniCKind.WHITESPACE));
        }
    }
}
