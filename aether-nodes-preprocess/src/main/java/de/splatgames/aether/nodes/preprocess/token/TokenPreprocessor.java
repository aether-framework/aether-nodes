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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.UnknownDirectivePolicy;
import de.splatgames.aether.nodes.preprocess.directive.ConditionEvaluator;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.directive.Directive;
import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.preprocess.token.internal.TokenEngineConfig;
import de.splatgames.aether.nodes.preprocess.token.internal.TokenSession;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Expands object-like, function-like, and procedural token macros with Prosser hide sets.
 *
 * <h2>Configuration</h2>
 * A builder requires macro-name kinds, a parenthesis pair, and operator kinds. Paste defaults to standalone relexing;
 * stringizing is disabled until both a kind and rule are configured. Every built engine snapshots mutable builder
 * state, so the builder may be reused safely.
 *
 * <h2>Directives</h2>
 * Directive recognition is disabled until {@link Builder#directives(TokenDirectiveSyntax)} is called. An introducer is
 * recognized only at a logical input-unit line start; macro-produced tokens are never reinterpreted as directives.
 * Registered handlers are callback-scoped, own diagnostics they report, and may expand their argument tokens, mutate
 * the macro environment, request includes, remap following lines, or return validated output. Conditional directives
 * share the same unit stack and skip inactive source without expanding it. Each active directive execution and include
 * request charges one preprocessing step.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=tokenDirectivesKit :
 * final TokenPreprocessor cpp = TokenPreprocessor.builder(VOCABULARY, LEXER)
 *         .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
 *         .parentheses(new BracketPair(
 *                 KINDS.kind(Kind.L_PAREN), KINDS.kind(Kind.R_PAREN)))
 *         .operators(
 *                 KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
 *         .stringize(StringizeRule.cStyle(KindSet.of(
 *                 KINDS.kind(Kind.STRING), KINDS.kind(Kind.CHAR))))
 *         .definedOperator("defined")
 *         .directives(TokenDirectiveSyntax.lineStart(KINDS.kind(Kind.HASH))
 *                 .withSpliceTrivia(KindSet.of(
 *                         KINDS.kind(Kind.SPLICE), KINDS.kind(Kind.BLOCK_COMMENT))))
 *         .directive("define", TokenDirectives.define(HygieneMode.NONE))
 *         .directive("undef", TokenDirectives.undefine())
 *         .directive("include", TokenDirectives.include(
 *                 KINDS.kind(Kind.STRING), KINDS.kind(Kind.LESS), KINDS.kind(Kind.GREATER)))
 *         .directive("line", TokenDirectives.line(
 *                 KINDS.kind(Kind.NUMBER), KINDS.kind(Kind.STRING)))
 *         .directive("error", TokenDirectives.error())
 *         .directive("warning", TokenDirectives.warning())
 *         .directive("pragma", TokenDirectives.pragma("once"))
 *         .conditionals(ConditionalKeywords.c(), integerConditionEvaluator())
 *         .includes(IncludeOptions.textual())
 *         .build();
 * return cpp;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=tokenPreprocessorRun :
 * final TokenPreprocessor cpp = TokenPreprocessor.builder(KINDS.vocabulary(), LEXER)
 *         .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
 *         .parentheses(new BracketPair(KINDS.kind(Kind.L_PAREN), KINDS.kind(Kind.R_PAREN)))
 *         .operators(KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
 *         .stringize(StringizeRule.cStyle(KindSet.of(KINDS.kind(Kind.STRING))))
 *         .build();
 * final ExpandedTokens out = cpp.run(PreprocessRequest.of(root, diagnostics), table);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Run contract</h2>
 * Each run lexes the root and every entered unit once and owns all mutable expansion state. The request root must be
 * its map's current live instance, diagnostics must be open, and cancellation is observed before work begins.
 * Malformed invocations are reported as diagnostics and represented by error tokens rather than exceptions. User
 * callback and lexer-contract exceptions propagate unchanged.
 *
 * <h2>Thread safety</h2>
 * Engines are immutable and thread-safe. Each request, diagnostics collector, budget, and returned source-map lineage
 * remains confined according to those collaborators' contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExpandedTokens
 * @see MacroTable
 */
public final class TokenPreprocessor {

    /**
     * Immutable engine configuration.
     */
    @NotNull
    private final TokenEngineConfig config;

    /**
     * Stores one validated builder snapshot.
     *
     * @param config immutable engine configuration
     */
    private TokenPreprocessor(@NotNull final TokenEngineConfig config) {
        this.config = config;
    }

    /**
     * Creates a mutable builder for one vocabulary and stateless lexer.
     *
     * @param vocabulary governing token vocabulary
     * @param lexer stateless lexer callback
     * @return a new builder with finite framework defaults
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Builder builder(@NotNull final Vocabulary vocabulary, @NotNull final Lexer lexer) {
        return new Builder(
                Objects.requireNonNull(vocabulary, "vocabulary"),
                Objects.requireNonNull(lexer, "lexer"));
    }

    /**
     * Expands a root with no predefined declarative macros.
     *
     * @param request run collaborators and root source
     * @return immutable expanded tokens including EOF
     * @throws NullPointerException if {@code request} is {@code null}
     * @throws IllegalArgumentException if the request root is not live in its map
     * @throws IllegalStateException if request diagnostics are finished
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public ExpandedTokens run(@NotNull final PreprocessRequest request) {
        return this.run(request, MacroTable.empty());
    }

    /**
     * Expands a root with one immutable predefined macro environment.
     *
     * @param request run collaborators and root source
     * @param predefined predefined declarative or procedural macros
     * @return immutable expanded tokens including EOF
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the request root is not live in its map
     * @throws IllegalStateException if request diagnostics are finished
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public ExpandedTokens run(@NotNull final PreprocessRequest request,
            @NotNull final MacroTable predefined) {
        final TokenSession session = new TokenSession(
                this.config,
                Objects.requireNonNull(request, "request"),
                Objects.requireNonNull(predefined, "predefined"));
        return new ExpandedTokens(session.run());
    }

    /**
     * Returns a bounded configuration summary without callback identities.
     *
     * @return stable builder-option summary
     */
    @NotNull
    @Override
    public String toString() {
        return "TokenPreprocessor[identifiers=" + this.config.identifiers().size()
                + ", builtins=" + this.config.builtins().size()
                + ", directives=" + this.config.directives().size()
                + ", includeMode=" + this.config.includeOptions().mode()
                + ", detail=" + this.config.detail()
                + ", overflow=" + this.config.overflow() + ']';
    }

    /**
     * Configures one immutable token preprocessor.
     *
     * <p>Instances are mutable, reusable, and confined to one thread. Validation that depends on option combinations is
     * performed by {@link #build()}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Governing vocabulary.
         */
        @NotNull private final Vocabulary vocabulary;
        /**
         * Stateless lexer.
         */
        @NotNull private final Lexer lexer;
        /**
         * Macro-name token kinds, or {@code null} until configured.
         */
        @Nullable private KindSet identifiers;
        /**
         * Invocation parentheses, or {@code null} until configured.
         */
        @Nullable private BracketPair parentheses;
        /**
         * Stringize operator kind.
         */
        @Nullable private SyntaxKind stringizeKind;
        /**
         * Paste operator kind.
         */
        @Nullable private SyntaxKind pasteKind;
        /**
         * Argument comma kind, or {@code null} until configured.
         */
        @Nullable private SyntaxKind commaKind;
        /**
         * Whether {@link #operators} was called.
         */
        private boolean operators;
        /**
         * Token-paste rule.
         */
        @NotNull private PasteRule pasteRule;
        /**
         * Optional stringize rule.
         */
        @Nullable private StringizeRule stringizeRule;
        /**
         * Variadic replacement name.
         */
        @NotNull private String variadicName = "__VA_ARGS__";
        /**
         * Optional variadic-group name.
         */
        @Nullable private String optionalName;
        /**
         * Protected defined-operator name.
         */
        @Nullable private String definedName;
        /**
         * Procedural builtins in declaration order.
         */
        @NotNull private final List<ProceduralMacro> builtins = new ArrayList<>();
        /**
         * Builtin names for duplicate rejection.
         */
        @NotNull private final Set<String> builtinNames = new HashSet<>();
        /**
         * Whole-root lexer options.
         */
        @NotNull private LexOptions lexOptions = LexOptions.defaults();
        /**
         * Finite preprocessing limits.
         */
        @NotNull private PreprocessLimits limits = PreprocessLimits.defaults();
        /**
         * Provenance detail.
         */
        @NotNull private ProvenanceDetail detail = ProvenanceDetail.FULL;
        /**
         * Overflow policy.
         */
        @NotNull private OverflowAction overflow = OverflowAction.ABORT;
        /**
         * Directive syntax, or {@code null} when recognition is disabled.
         */
        @Nullable private TokenDirectiveSyntax directiveSyntax;
        /**
         * Directive handlers indexed by exact name.
         */
        @NotNull private final Map<String, Directive<? super TokenDirectiveContext>> directives = new HashMap<>();
        /**
         * Conditional keywords, or {@code null} when conditionals are disabled.
         */
        @Nullable private ConditionalKeywords conditionalKeywords;
        /**
         * Conditional evaluator, or {@code null} when conditionals are disabled.
         */
        @Nullable private ConditionEvaluator<? super TokenDirectiveContext> conditionEvaluator;
        /**
         * Include policy.
         */
        @NotNull private IncludeOptions includeOptions = IncludeOptions.textual();
        /**
         * Unknown-directive policy.
         */
        @NotNull private UnknownDirectivePolicy unknownDirectivePolicy = UnknownDirectivePolicy.ERROR;
        /**
         * Directive-in-arguments policy.
         */
        @NotNull private ArgumentDirectivePolicy argumentDirectivePolicy = ArgumentDirectivePolicy.PROCESS;

        /**
         * Creates one builder with defaults.
         *
         * @param vocabulary governing vocabulary
         * @param lexer stateless lexer
         */
        private Builder(@NotNull final Vocabulary vocabulary, @NotNull final Lexer lexer) {
            this.vocabulary = vocabulary;
            this.lexer = lexer;
            this.pasteRule = PasteRule.relex(lexer, vocabulary);
        }

        /**
         * Selects token kinds that may spell macro names.
         *
         * <p>Languages whose lexer assigns keywords separate kinds include those kinds when keywords may name macros.
         *
         * @param kinds non-empty token-kind set from the engine registry
         * @return this builder
         * @throws NullPointerException if {@code kinds} is {@code null}
         * @throws IllegalArgumentException if the set is empty, belongs to another registry, or contains trivia or EOF
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder identifiers(@NotNull final KindSet kinds) {
            Objects.requireNonNull(kinds, "kinds");
            if (kinds.registry() != this.vocabulary.registry()) {
                throw new IllegalArgumentException("identifier kinds belong to another registry");
            }
            if (kinds.isEmpty()) {
                throw new IllegalArgumentException("identifier kinds must not be empty");
            }
            for (final SyntaxKind kind : kinds.toList()) {
                requireOrdinaryToken(this.vocabulary, kind, "identifier kind");
            }
            this.identifiers = kinds;
            return this;
        }

        /**
         * Selects the pair delimiting function-like macro arguments.
         *
         * @param pair opening and closing token kinds
         * @return this builder
         * @throws NullPointerException if {@code pair} is {@code null}
         * @throws IllegalArgumentException if the pair belongs to another registry
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder parentheses(@NotNull final BracketPair pair) {
            Objects.requireNonNull(pair, "pair");
            if (pair.open().registry() != this.vocabulary.registry()) {
                throw new IllegalArgumentException("parentheses belong to another registry");
            }
            this.parentheses = pair;
            return this;
        }

        /**
         * Selects optional stringize and paste operators and the required argument comma.
         *
         * @param stringize stringize operator kind, or {@code null}
         * @param paste paste operator kind, or {@code null}
         * @param comma argument separator kind
         * @return this builder
         * @throws NullPointerException if {@code comma} is {@code null}
         * @throws IllegalArgumentException if a kind is invalid, duplicated, or belongs to another registry
         */
        @NotNull
        @Contract(value = "_, _, _ -> this", mutates = "this")
        public Builder operators(@Nullable final SyntaxKind stringize,
                @Nullable final SyntaxKind paste,
                @NotNull final SyntaxKind comma) {
            requireNullableOrdinaryToken(this.vocabulary, stringize, "stringize operator");
            requireNullableOrdinaryToken(this.vocabulary, paste, "paste operator");
            requireOrdinaryToken(this.vocabulary, Objects.requireNonNull(comma, "comma"), "comma kind");
            if (stringize != null && stringize == paste
                    || stringize != null && stringize == comma
                    || paste != null && paste == comma) {
                throw new IllegalArgumentException("operator kinds must be pairwise distinct");
            }
            this.stringizeKind = stringize;
            this.pasteKind = paste;
            this.commaKind = comma;
            this.operators = true;
            return this;
        }

        /**
         * Replaces the token-paste rule.
         *
         * @param rule paste rule
         * @return this builder
         * @throws NullPointerException if {@code rule} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder paste(@NotNull final PasteRule rule) {
            this.pasteRule = Objects.requireNonNull(rule, "rule");
            return this;
        }

        /**
         * Selects or disables argument stringizing.
         *
         * @param rule stringize rule, or {@code null} to disable it
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder stringize(@Nullable final StringizeRule rule) {
            this.stringizeRule = rule;
            return this;
        }

        /**
         * Selects the variadic replacement name.
         *
         * @param name non-empty replacement name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is empty
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder variadicArguments(@NotNull final String name) {
            this.variadicName = requireName(name, "variadic argument name");
            return this;
        }

        /**
         * Selects or disables optional variadic groups.
         *
         * @param name non-empty optional-group name, or {@code null}
         * @return this builder
         * @throws IllegalArgumentException if a non-null name is empty
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder variadicOptional(@Nullable final String name) {
            this.optionalName = name == null ? null : requireName(name, "optional variadic name");
            return this;
        }

        /**
         * Selects or disables protected defined-operator expansion.
         *
         * @param name non-empty operator name, or {@code null}
         * @return this builder
         * @throws IllegalArgumentException if a non-null name is empty
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder definedOperator(@Nullable final String name) {
            this.definedName = name == null ? null : requireName(name, "defined operator name");
            return this;
        }

        /**
         * Enables directive recognition with one logical-line syntax.
         *
         * <p>A later call replaces the syntax without changing registered handlers or conditional configuration.
         *
         * @param syntax directive introducer and splice-trivia configuration
         * @return this builder
         * @throws NullPointerException if {@code syntax} is {@code null}
         * @throws IllegalArgumentException if its introducer belongs to another registry
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder directives(@NotNull final TokenDirectiveSyntax syntax) {
            Objects.requireNonNull(syntax, "syntax");
            if (syntax.introducer().registry() != this.vocabulary.registry()) {
                throw new IllegalArgumentException("directive introducer belongs to another registry");
            }
            this.directiveSyntax = syntax;
            return this;
        }

        /**
         * Registers one exact directive name and handler.
         *
         * @param name non-empty exact name spelling
         * @param handler callback invoked for active occurrences
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the name is empty, duplicated, or reserved by conditional keywords
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder directive(@NotNull final String name,
                @NotNull final Directive<? super TokenDirectiveContext> handler) {
            final String checked = requireName(name, "directive name");
            Objects.requireNonNull(handler, "handler");
            if (this.directives.containsKey(checked)) {
                throw new IllegalArgumentException("duplicate directive name: " + checked);
            }
            if (this.conditionalKeywords != null && this.conditionalKeywords.names().contains(checked)) {
                throw new IllegalArgumentException("directive name is a conditional keyword: " + checked);
            }
            this.directives.put(checked, handler);
            return this;
        }

        /**
         * Enables conditional directives with one keyword set and evaluator.
         *
         * <p>A later call replaces both values. Validation completes before either value changes.
         *
         * @param keywords exact conditional directive names
         * @param evaluator evaluator for expression forms
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if a keyword collides with a registered handler name
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder conditionals(@NotNull final ConditionalKeywords keywords,
                @NotNull final ConditionEvaluator<? super TokenDirectiveContext> evaluator) {
            Objects.requireNonNull(keywords, "keywords");
            Objects.requireNonNull(evaluator, "evaluator");
            for (final String name : keywords.names()) {
                if (this.directives.containsKey(name)) {
                    throw new IllegalArgumentException("conditional keyword is a directive name: " + name);
                }
            }
            this.conditionalKeywords = keywords;
            this.conditionEvaluator = evaluator;
            return this;
        }

        /**
         * Replaces the include policy used by directive handlers.
         *
         * @param options immutable include options
         * @return this builder
         * @throws NullPointerException if {@code options} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder includes(@NotNull final IncludeOptions options) {
            this.includeOptions = Objects.requireNonNull(options, "options");
            return this;
        }

        /**
         * Replaces handling of unregistered active directive names.
         *
         * @param policy unknown-directive policy
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder unknownDirectives(@NotNull final UnknownDirectivePolicy policy) {
            this.unknownDirectivePolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Replaces handling of directive lines encountered during macro argument collection.
         *
         * @param policy directive-in-arguments policy
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder directivesInArguments(@NotNull final ArgumentDirectivePolicy policy) {
            this.argumentDirectivePolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Adds one procedural builtin.
         *
         * @param builtin immutable callback definition
         * @return this builder
         * @throws NullPointerException if {@code builtin} or its name is {@code null}
         * @throws IllegalArgumentException if its name is empty or already configured
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder macro(@NotNull final ProceduralMacro builtin) {
            Objects.requireNonNull(builtin, "builtin");
            final String name = Objects.requireNonNull(builtin.name(), "builtin.name()");
            if (name.isEmpty()) {
                throw new IllegalArgumentException("builtin macro name must not be empty");
            }
            if (!this.builtinNames.add(name)) {
                throw new IllegalArgumentException("duplicate builtin macro name: " + name);
            }
            this.builtins.add(builtin);
            return this;
        }

        /**
         * Replaces whole-root lexer options.
         *
         * @param options lexer options without a range
         * @return this builder
         * @throws NullPointerException if {@code options} is {@code null}
         * @throws IllegalArgumentException if range tokenization is configured
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder lexOptions(@NotNull final LexOptions options) {
            Objects.requireNonNull(options, "options");
            if (options.hasRange()) {
                throw new IllegalArgumentException("token preprocessing requires whole-root lexer options");
            }
            this.lexOptions = options;
            return this;
        }

        /**
         * Replaces finite preprocessing limits.
         *
         * @param value limit snapshot
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder limits(@NotNull final PreprocessLimits value) {
            this.limits = Objects.requireNonNull(value, "limits");
            return this;
        }

        /**
         * Replaces provenance detail.
         *
         * @param value provenance detail
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder detail(@NotNull final ProvenanceDetail value) {
            this.detail = Objects.requireNonNull(value, "detail");
            return this;
        }

        /**
         * Replaces recoverable-overflow policy.
         *
         * @param action overflow action
         * @return this builder
         * @throws NullPointerException if {@code action} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder overflow(@NotNull final OverflowAction action) {
            this.overflow = Objects.requireNonNull(action, "overflow");
            return this;
        }

        /**
         * Validates cross-option invariants and snapshots an immutable engine.
         *
         * @return a new immutable token preprocessor
         * @throws IllegalStateException if a required option is absent or configured options conflict
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public TokenPreprocessor build() {
            final KindSet identifierKinds = this.identifiers;
            final BracketPair pair = this.parentheses;
            final SyntaxKind comma = this.commaKind;
            if (identifierKinds == null) {
                throw new IllegalStateException("identifier kinds were not configured");
            }
            if (pair == null) {
                throw new IllegalStateException("parentheses were not configured");
            }
            if (!this.operators || comma == null) {
                throw new IllegalStateException("operators were not configured");
            }
            if (this.stringizeKind != null && this.stringizeRule == null) {
                throw new IllegalStateException("a stringize operator requires a stringize rule");
            }
            if (this.stringizeKind == pair.open() || this.stringizeKind == pair.close()
                    || this.pasteKind == pair.open() || this.pasteKind == pair.close()
                    || comma == pair.open() || comma == pair.close()) {
                throw new IllegalStateException("operator kinds must differ from invocation parentheses");
            }
            requireDistinctNames(this.variadicName, this.optionalName, this.definedName);
            if (this.directiveSyntax == null
                    && (!this.directives.isEmpty() || this.conditionalKeywords != null)) {
                throw new IllegalStateException("directive handlers require a directive syntax");
            }
            if (this.directiveSyntax != null && identifierKinds.contains(this.directiveSyntax.introducer())) {
                throw new IllegalStateException("directive introducer must not be a macro-name kind");
            }
            final SyntaxKind activeStringize = this.stringizeRule == null ? null : this.stringizeKind;
            final StringizeRule activeStringizeRule = activeStringize == null ? null : this.stringizeRule;
            return new TokenPreprocessor(new TokenEngineConfig(
                    this.vocabulary, this.lexer, identifierKinds, pair,
                    activeStringize, this.pasteKind, comma, this.pasteRule, activeStringizeRule,
                    this.variadicName, this.optionalName, this.definedName, List.copyOf(this.builtins),
                    this.lexOptions, this.limits, this.detail, this.overflow, this.directiveSyntax,
                    Map.copyOf(this.directives), this.conditionalKeywords, this.conditionEvaluator,
                    this.includeOptions, this.unknownDirectivePolicy, this.argumentDirectivePolicy));
        }

        /**
         * Validates an ordinary non-trivia, non-EOF token kind.
         *
         * @param vocabulary governing vocabulary
         * @param kind candidate kind
         * @param role option name for failures
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalArgumentException if {@code kind} is foreign, trivia, EOF, or not a token
         */
        private static void requireOrdinaryToken(@NotNull final Vocabulary vocabulary,
                @NotNull final SyntaxKind kind,
                @NotNull final String role) {
            Objects.requireNonNull(kind, "kind");
            if (kind.registry() != vocabulary.registry()) {
                throw new IllegalArgumentException(role + " belongs to another registry");
            }
            if (!kind.isToken() || kind.isTrivia() || kind.isEof()) {
                throw new IllegalArgumentException(role + " must be a non-trivia, non-EOF token kind");
            }
        }

        /**
         * Validates an optional ordinary token kind.
         *
         * @param vocabulary governing vocabulary
         * @param kind candidate kind, or {@code null}
         * @param role option name for failures
         */
        private static void requireNullableOrdinaryToken(@NotNull final Vocabulary vocabulary,
                @Nullable final SyntaxKind kind,
                @NotNull final String role) {
            if (kind != null) {
                requireOrdinaryToken(vocabulary, kind, role);
            }
        }

        /**
         * Validates one non-empty configured name.
         *
         * @param name candidate name
         * @param role option name for failures
         * @return validated name
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is empty
         */
        @NotNull
        private static String requireName(@NotNull final String name, @NotNull final String role) {
            Objects.requireNonNull(name, "name");
            if (name.isEmpty()) {
                throw new IllegalArgumentException(role + " must not be empty");
            }
            return name;
        }

        /**
         * Validates pairwise distinct configured names.
         *
         * @param variadic variadic replacement name
         * @param optional optional-group name, or {@code null}
         * @param defined defined-operator name, or {@code null}
         * @throws IllegalStateException if two configured names are equal
         */
        private static void requireDistinctNames(@NotNull final String variadic,
                @Nullable final String optional,
                @Nullable final String defined) {
            if (variadic.equals(optional) || variadic.equals(defined)
                    || (optional != null && optional.equals(defined))) {
                throw new IllegalStateException("configured macro names must be pairwise distinct");
            }
        }
    }
}
