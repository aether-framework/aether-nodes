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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.UnknownDirectivePolicy;
import de.splatgames.aether.nodes.preprocess.directive.ConditionEvaluator;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.directive.Directive;
import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.preprocess.token.ArgumentDirectivePolicy;
import de.splatgames.aether.nodes.preprocess.token.PasteRule;
import de.splatgames.aether.nodes.preprocess.token.ProceduralMacro;
import de.splatgames.aether.nodes.preprocess.token.StringizeRule;
import de.splatgames.aether.nodes.preprocess.token.TokenDirectiveContext;
import de.splatgames.aether.nodes.preprocess.token.TokenDirectiveSyntax;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Stores one immutable snapshot of every token-engine builder option.
 *
 * <p>The type crosses from the public facade package into the internal session package without exposing mutable builder
 * state. Builtins are copied in builder order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TokenEngineConfig {

    /**
     * Governing vocabulary.
     */
    @NotNull private final Vocabulary vocabulary;
    /**
     * Stateless lexer.
     */
    @NotNull private final Lexer lexer;
    /**
     * Kinds accepted as macro names.
     */
    @NotNull private final KindSet identifiers;
    /**
     * Function-like argument delimiters.
     */
    @NotNull private final BracketPair parentheses;
    /**
     * Active stringize operator, or {@code null}.
     */
    @Nullable private final SyntaxKind stringizeKind;
    /**
     * Active paste operator, or {@code null}.
     */
    @Nullable private final SyntaxKind pasteKind;
    /**
     * Argument separator kind.
     */
    @NotNull private final SyntaxKind commaKind;
    /**
     * Token paste rule.
     */
    @NotNull private final PasteRule pasteRule;
    /**
     * Active stringize rule, or {@code null}.
     */
    @Nullable private final StringizeRule stringizeRule;
    /**
     * Variadic argument replacement name.
     */
    @NotNull private final String variadicName;
    /**
     * Optional variadic group name, or {@code null}.
     */
    @Nullable private final String optionalName;
    /**
     * Protected defined-operator name, or {@code null}.
     */
    @Nullable private final String definedName;
    /**
     * Procedural builtins in declaration order.
     */
    @NotNull private final List<ProceduralMacro> builtins;
    /**
     * Whole-root lexer options.
     */
    @NotNull private final LexOptions lexOptions;
    /**
     * Preprocessing limits.
     */
    @NotNull private final PreprocessLimits limits;
    /**
     * Provenance detail.
     */
    @NotNull private final ProvenanceDetail detail;
    /**
     * Overflow policy.
     */
    @NotNull private final OverflowAction overflow;
    /**
     * Directive syntax, or {@code null} when recognition is disabled.
     */
    @Nullable private final TokenDirectiveSyntax directiveSyntax;
    /**
     * Registered directive handlers by exact name.
     */
    @NotNull private final Map<String, Directive<? super TokenDirectiveContext>> directives;
    /**
     * Conditional keyword set, or {@code null} when disabled.
     */
    @Nullable private final ConditionalKeywords conditionalKeywords;
    /**
     * Conditional evaluator, or {@code null} when disabled.
     */
    @Nullable private final ConditionEvaluator<? super TokenDirectiveContext> conditionEvaluator;
    /**
     * Include policy.
     */
    @NotNull private final IncludeOptions includeOptions;
    /**
     * Unknown-directive policy.
     */
    @NotNull private final UnknownDirectivePolicy unknownDirectivePolicy;
    /**
     * Directive-in-arguments policy.
     */
    @NotNull private final ArgumentDirectivePolicy argumentDirectivePolicy;

    /**
     * Creates a directive-free configuration snapshot for low-level compiler tests.
     *
     * <p>The omitted directive settings use the public builder defaults: recognition and conditionals are disabled,
     * textual includes are configured, unknown directives are errors, and directives in arguments are processed.
     *
     * @param vocabulary the governing vocabulary
     * @param lexer the stateless lexer
     * @param identifiers macro-name token kinds
     * @param parentheses configured argument delimiters
     * @param stringizeKind active stringize operator, or {@code null}
     * @param pasteKind active paste operator, or {@code null}
     * @param commaKind argument separator kind
     * @param pasteRule token concatenation rule
     * @param stringizeRule active stringize rule, or {@code null}
     * @param variadicName variadic argument name
     * @param optionalName optional variadic group name, or {@code null}
     * @param definedName protected defined-operator name, or {@code null}
     * @param builtins procedural builtins in builder order
     * @param lexOptions whole-root lexer options
     * @param limits preprocessing limits
     * @param detail provenance detail
     * @param overflow overflow policy
     * @throws NullPointerException if a required argument or builtin is {@code null}
     */
    public TokenEngineConfig(@NotNull final Vocabulary vocabulary,
            @NotNull final Lexer lexer,
            @NotNull final KindSet identifiers,
            @NotNull final BracketPair parentheses,
            @Nullable final SyntaxKind stringizeKind,
            @Nullable final SyntaxKind pasteKind,
            @NotNull final SyntaxKind commaKind,
            @NotNull final PasteRule pasteRule,
            @Nullable final StringizeRule stringizeRule,
            @NotNull final String variadicName,
            @Nullable final String optionalName,
            @Nullable final String definedName,
            @NotNull final List<ProceduralMacro> builtins,
            @NotNull final LexOptions lexOptions,
            @NotNull final PreprocessLimits limits,
            @NotNull final ProvenanceDetail detail,
            @NotNull final OverflowAction overflow) {
        this(vocabulary, lexer, identifiers, parentheses, stringizeKind, pasteKind, commaKind, pasteRule,
                stringizeRule, variadicName, optionalName, definedName, builtins, lexOptions, limits, detail, overflow,
                null, Map.of(), null, null, IncludeOptions.textual(), UnknownDirectivePolicy.ERROR,
                ArgumentDirectivePolicy.PROCESS);
    }

    /**
     * Creates one immutable configuration snapshot.
     *
     * @param vocabulary the governing vocabulary
     * @param lexer the stateless lexer
     * @param identifiers macro-name token kinds
     * @param parentheses configured argument delimiters
     * @param stringizeKind active stringize operator, or {@code null}
     * @param pasteKind active paste operator, or {@code null}
     * @param commaKind argument separator kind
     * @param pasteRule token concatenation rule
     * @param stringizeRule active stringize rule, or {@code null}
     * @param variadicName variadic argument name
     * @param optionalName optional variadic group name, or {@code null}
     * @param definedName protected defined-operator name, or {@code null}
     * @param builtins procedural builtins in builder order
     * @param lexOptions whole-root lexer options
     * @param limits preprocessing limits
     * @param detail provenance detail
     * @param overflow overflow policy
     * @param directiveSyntax directive syntax, or {@code null} when disabled
     * @param directives registered directive handlers
     * @param conditionalKeywords conditional keywords, or {@code null} when disabled
     * @param conditionEvaluator conditional evaluator, or {@code null} when disabled
     * @param includeOptions include policy
     * @param unknownDirectivePolicy unknown-directive policy
     * @param argumentDirectivePolicy directive-in-arguments policy
     * @throws NullPointerException if a required argument or builtin is {@code null}
     */
    public TokenEngineConfig(@NotNull final Vocabulary vocabulary,
            @NotNull final Lexer lexer,
            @NotNull final KindSet identifiers,
            @NotNull final BracketPair parentheses,
            @Nullable final SyntaxKind stringizeKind,
            @Nullable final SyntaxKind pasteKind,
            @NotNull final SyntaxKind commaKind,
            @NotNull final PasteRule pasteRule,
            @Nullable final StringizeRule stringizeRule,
            @NotNull final String variadicName,
            @Nullable final String optionalName,
            @Nullable final String definedName,
            @NotNull final List<ProceduralMacro> builtins,
            @NotNull final LexOptions lexOptions,
            @NotNull final PreprocessLimits limits,
            @NotNull final ProvenanceDetail detail,
            @NotNull final OverflowAction overflow,
            @Nullable final TokenDirectiveSyntax directiveSyntax,
            @NotNull final Map<String, Directive<? super TokenDirectiveContext>> directives,
            @Nullable final ConditionalKeywords conditionalKeywords,
            @Nullable final ConditionEvaluator<? super TokenDirectiveContext> conditionEvaluator,
            @NotNull final IncludeOptions includeOptions,
            @NotNull final UnknownDirectivePolicy unknownDirectivePolicy,
            @NotNull final ArgumentDirectivePolicy argumentDirectivePolicy) {
        this.vocabulary = Objects.requireNonNull(vocabulary, "vocabulary");
        this.lexer = Objects.requireNonNull(lexer, "lexer");
        this.identifiers = Objects.requireNonNull(identifiers, "identifiers");
        this.parentheses = Objects.requireNonNull(parentheses, "parentheses");
        this.stringizeKind = stringizeKind;
        this.pasteKind = pasteKind;
        this.commaKind = Objects.requireNonNull(commaKind, "commaKind");
        this.pasteRule = Objects.requireNonNull(pasteRule, "pasteRule");
        this.stringizeRule = stringizeRule;
        this.variadicName = Objects.requireNonNull(variadicName, "variadicName");
        this.optionalName = optionalName;
        this.definedName = definedName;
        this.builtins = List.copyOf(Objects.requireNonNull(builtins, "builtins"));
        this.lexOptions = Objects.requireNonNull(lexOptions, "lexOptions");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.detail = Objects.requireNonNull(detail, "detail");
        this.overflow = Objects.requireNonNull(overflow, "overflow");
        this.directiveSyntax = directiveSyntax;
        this.directives = Map.copyOf(Objects.requireNonNull(directives, "directives"));
        this.conditionalKeywords = conditionalKeywords;
        this.conditionEvaluator = conditionEvaluator;
        this.includeOptions = Objects.requireNonNull(includeOptions, "includeOptions");
        this.unknownDirectivePolicy = Objects.requireNonNull(unknownDirectivePolicy, "unknownDirectivePolicy");
        this.argumentDirectivePolicy = Objects.requireNonNull(argumentDirectivePolicy, "argumentDirectivePolicy");
    }

    /**
     * Returns the governing vocabulary.
     *
     * @return the governing vocabulary
     */
    @NotNull
    public Vocabulary vocabulary() {
        return this.vocabulary;
    }

    /**
     * Returns the stateless lexer.
     *
     * @return the stateless lexer
     */
    @NotNull
    public Lexer lexer() {
        return this.lexer;
    }

    /**
     * Returns macro-name token kinds.
     *
     * @return macro-name token kinds
     */
    @NotNull
    public KindSet identifiers() {
        return this.identifiers;
    }

    /**
     * Returns configured argument parentheses.
     *
     * @return configured argument parentheses
     */
    @NotNull
    public BracketPair parentheses() {
        return this.parentheses;
    }

    /**
     * Returns active stringize kind, or {@code null}.
     *
     * @return active stringize kind, or {@code null}
     */
    @Nullable
    public SyntaxKind stringizeKind() {
        return this.stringizeKind;
    }

    /**
     * Returns active paste kind, or {@code null}.
     *
     * @return active paste kind, or {@code null}
     */
    @Nullable
    public SyntaxKind pasteKind() {
        return this.pasteKind;
    }

    /**
     * Returns argument separator kind.
     *
     * @return argument separator kind
     */
    @NotNull
    public SyntaxKind commaKind() {
        return this.commaKind;
    }

    /**
     * Returns token concatenation rule.
     *
     * @return token concatenation rule
     */
    @NotNull
    public PasteRule pasteRule() {
        return this.pasteRule;
    }

    /**
     * Returns active stringize rule, or {@code null}.
     *
     * @return active stringize rule, or {@code null}
     */
    @Nullable
    public StringizeRule stringizeRule() {
        return this.stringizeRule;
    }

    /**
     * Returns variadic argument name.
     *
     * @return variadic argument name
     */
    @NotNull
    public String variadicName() {
        return this.variadicName;
    }

    /**
     * Returns optional variadic group name, or {@code null}.
     *
     * @return optional variadic group name, or {@code null}
     */
    @Nullable
    public String optionalName() {
        return this.optionalName;
    }

    /**
     * Returns protected defined-operator name, or {@code null}.
     *
     * @return protected defined-operator name, or {@code null}
     */
    @Nullable
    public String definedName() {
        return this.definedName;
    }

    /**
     * Returns immutable procedural builtins in declaration order.
     *
     * @return immutable procedural builtins in declaration order
     */
    @NotNull
    public @Unmodifiable List<ProceduralMacro> builtins() {
        return this.builtins;
    }

    /**
     * Returns whole-root lexer options.
     *
     * @return whole-root lexer options
     */
    @NotNull
    public LexOptions lexOptions() {
        return this.lexOptions;
    }

    /**
     * Returns preprocessing limits.
     *
     * @return preprocessing limits
     */
    @NotNull
    public PreprocessLimits limits() {
        return this.limits;
    }

    /**
     * Returns provenance detail.
     *
     * @return provenance detail
     */
    @NotNull
    public ProvenanceDetail detail() {
        return this.detail;
    }

    /**
     * Returns overflow policy.
     *
     * @return overflow policy
     */
    @NotNull
    public OverflowAction overflow() {
        return this.overflow;
    }

    /**
     * Returns configured directive syntax.
     *
     * @return directive syntax, or {@code null} when recognition is disabled
     */
    @Nullable
    public TokenDirectiveSyntax directiveSyntax() {
        return this.directiveSyntax;
    }

    /**
     * Returns immutable directive handlers indexed by exact name.
     *
     * @return unmodifiable handler map
     */
    @NotNull
    public @Unmodifiable Map<String, Directive<? super TokenDirectiveContext>> directives() {
        return this.directives;
    }

    /**
     * Returns configured conditional keywords.
     *
     * @return keyword set, or {@code null} when conditionals are disabled
     */
    @Nullable
    public ConditionalKeywords conditionalKeywords() {
        return this.conditionalKeywords;
    }

    /**
     * Returns configured conditional evaluator.
     *
     * @return evaluator, or {@code null} when conditionals are disabled
     */
    @Nullable
    public ConditionEvaluator<? super TokenDirectiveContext> conditionEvaluator() {
        return this.conditionEvaluator;
    }

    /**
     * Returns configured include policy.
     *
     * @return immutable include options
     */
    @NotNull
    public IncludeOptions includeOptions() {
        return this.includeOptions;
    }

    /**
     * Returns unknown-directive policy.
     *
     * @return configured policy
     */
    @NotNull
    public UnknownDirectivePolicy unknownDirectivePolicy() {
        return this.unknownDirectivePolicy;
    }

    /**
     * Returns directive-in-arguments policy.
     *
     * @return configured policy
     */
    @NotNull
    public ArgumentDirectivePolicy argumentDirectivePolicy() {
        return this.argumentDirectivePolicy;
    }
}
