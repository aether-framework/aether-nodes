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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.preprocess.pattern.internal.Checks;
import de.splatgames.aether.nodes.preprocess.pattern.internal.CompiledRule;
import de.splatgames.aether.nodes.preprocess.pattern.internal.Matcher;
import de.splatgames.aether.nodes.preprocess.pattern.internal.PatternExpansion;
import de.splatgames.aether.nodes.preprocess.pattern.internal.TreeIndex;
import de.splatgames.aether.nodes.preprocess.token.InvocationShape;
import de.splatgames.aether.nodes.preprocess.token.ProceduralMacro;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Matches ordered macro-rules-style patterns and adapts their transcribers to the token preprocessing engine.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=patternMacroRule :
 * final TokenBuffer definition = tokens("[ , ]");
 * final MatcherNode.Repeat elements = MatcherNode.Repeat.of(
 *         List.of(MatcherNode.Bind.of("element", Fragment.tokenTree())),
 *         MatcherNode.Exact.of(KINDS.kind(Kind.COMMA), ","),
 *         RepeatKind.ZERO_OR_MORE);
 * final TranscriberNode.RepeatOut outputElements = new TranscriberNode.RepeatOut(
 *         List.of(new TranscriberNode.Var("element", null)),
 *         new TranscriberNode.Copy(2, 3), null);
 * final MacroRule rule = new MacroRule(
 *         List.of(elements),
 *         List.of(new TranscriberNode.DelimitedOut(0, 4, List.of(outputElements))),
 *         definition, null);
 * final Diagnostics diagnostics = Diagnostics.create();
 * final PatternMacro vector = Objects.requireNonNull(PatternMacro.builder("vec")
 *         .shape(InvocationShape.DELIMITED)
 *         .introducer(KINDS.kind(Kind.BANG))
 *         .rule(rule)
 *         .build(diagnostics));
 * final TokenPreprocessor preprocessor = TokenPreprocessor.builder(VOCABULARY, LEXER)
 *         .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
 *         .parentheses(PARENTHESES)
 *         .operators(KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
 *         .stringize(StringizeRule.cStyle(KindSet.of(KINDS.kind(Kind.STRING))))
 *         .build();
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit root = sources.addRoot(SourceText.of("main.pattern", "vec!(a, b, c)"));
 * final ExpandedTokens expanded = preprocessor.run(
 *         PreprocessRequest.of(root, diagnostics),
 *         MacroTable.of(List.of(vector.asProceduralMacro())));
 * return IntStream.range(0, expanded.size() - 1)
 *         .mapToObj(expanded::text)
 *         .toList();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Definition</h2>
 * Languages create matcher and transcriber records from Java or from their own macro-definition syntax, append rules to
 * a {@link Builder}, and call {@link Builder#build(Diagnostics)}. Build reports all semantic definition errors:
 * {@code AN0462}, {@code AN0464}-{@code AN0467}, and {@code AN0469}. It returns {@code null} exactly when this build
 * call reports at least one error. Rule order is significant.
 *
 * <h2>Matching</h2>
 * {@link #match(TokenInput, int, int, Cancellation)} rejects unbalanced invocation contents as ordinary rule failures.
 * Its failure position is the first unbalanced delimiter in input order. This differs from
 * {@link TokenTrees#unbalanced()}, which presents unmatched closers before unclosed openers for tree reporting. A rule
 * failure advances to the next rule; local ambiguity or the state limit stops selection. Positions in results
 * are raw token indices. Matching is iterative, bounded by {@link #maxMatchStates()} per input position, and checks
 * cancellation after each 1,024 thread operations and before every fragment callback.
 *
 * <h2>Expansion</h2>
 * {@link #asProceduralMacro()} returns one stable adapter for registration in a token {@code MacroTable}. The adapter
 * emits definition copies and argument captures with distinct provenance, requests {@link HygieneMode#MIXED_SITE} by
 * default, and permits recursive rescanning. Rescanning stays within the emitted replacement sequence, so a trailing
 * macro name never combines with invocation punctuation from following source tokens. The token engine bounds recursion
 * and output using its configured limits. Parenthesized invocation shape is rejected because that engine shape splits
 * the contents into separate arguments.
 *
 * <h2>Thread safety</h2>
 * Built macros are immutable and thread-safe when their rules, token inputs, and user fragments are thread-safe. Each
 * match allocates independent state. Builders are reusable but confined to one thread; each build snapshots their
 * state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MacroRule
 * @see Fragment
 */
@ApiStatus.Experimental
public final class PatternMacro {

    /**
     * Stores the exact lookup name.
     */
    @NotNull
    private final String name;

    /**
     * Stores rules in selection order.
     */
    @NotNull
    private final @Unmodifiable List<MacroRule> rules;

    /**
     * Stores flat matcher programs parallel to {@link #rules}.
     */
    @NotNull
    private final List<CompiledRule> compiled;

    /**
     * Stores the requested expansion hygiene.
     */
    @NotNull
    private final HygieneMode hygiene;

    /**
     * Stores the engine invocation shape.
     */
    @NotNull
    private final InvocationShape shape;

    /**
     * Stores the optional introducer token.
     */
    @Nullable
    private final SyntaxKind introducer;

    /**
     * Stores optional definition provenance.
     */
    @Nullable
    private final Span definition;

    /**
     * Stores configured follow sets in builder order.
     */
    @NotNull
    private final @Unmodifiable List<FollowSet> followSets;

    /**
     * Stores the inclusive per-position NFA-state limit.
     */
    private final int maxMatchStates;

    /**
     * Stores the stable token-engine adapter.
     */
    @NotNull
    private final ProceduralMacro procedural;

    /**
     * Freezes one successfully validated builder snapshot.
     *
     * @param name the macro name
     * @param rules the ordered rules
     * @param hygiene the hygiene mode
     * @param shape the invocation shape
     * @param introducer the optional introducer
     * @param definition the optional definition site
     * @param followSets the follow-set declarations
     * @param maxMatchStates the per-position matcher-state limit
     */
    private PatternMacro(@NotNull final String name,
            @NotNull final List<MacroRule> rules,
            @NotNull final HygieneMode hygiene,
            @NotNull final InvocationShape shape,
            @Nullable final SyntaxKind introducer,
            @Nullable final Span definition,
            @NotNull final List<FollowSet> followSets,
            final int maxMatchStates) {
        this.name = name;
        this.rules = List.copyOf(rules);
        final List<CompiledRule> programs = new ArrayList<>(rules.size());
        for (final MacroRule rule : rules) {
            programs.add(new CompiledRule(rule));
        }
        this.compiled = List.copyOf(programs);
        this.hygiene = hygiene;
        this.shape = shape;
        this.introducer = introducer;
        this.definition = definition;
        this.followSets = List.copyOf(followSets);
        this.maxMatchStates = maxMatchStates;
        this.procedural = new PatternExpansion(this);
    }

    /**
     * Creates a reusable builder with documented defaults.
     *
     * @param name the non-empty exact macro lookup name
     * @return a new builder using mixed-site hygiene, delimited invocation, no introducer or definition, no follow
     *         sets, and a 4,096-state limit
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Builder builder(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("name must not be empty");
        }
        return new Builder(name);
    }

    /**
     * Returns the exact case-sensitive lookup name.
     *
     * @return the non-empty name
     */
    @NotNull
    public String name() {
        return this.name;
    }

    /**
     * Returns rules in deterministic selection order.
     *
     * @return the unmodifiable rule snapshot
     */
    @NotNull
    public @Unmodifiable List<MacroRule> rules() {
        return this.rules;
    }

    /**
     * Returns the requested expansion hygiene.
     *
     * @return the configured mode, mixed-site by default
     */
    @NotNull
    public HygieneMode hygiene() {
        return this.hygiene;
    }

    /**
     * Returns the invocation shape consumed by the token engine.
     *
     * @return delimited by default, or object-like
     */
    @NotNull
    public InvocationShape shape() {
        return this.shape;
    }

    /**
     * Returns the optional token required before a delimited invocation group.
     *
     * @return the introducer kind, or {@code null}
     */
    @Nullable
    public SyntaxKind introducer() {
        return this.introducer;
    }

    /**
     * Returns optional definition provenance used when live in an engine run.
     *
     * @return the definition span, or {@code null}
     */
    @Nullable
    public Span definition() {
        return this.definition;
    }

    /**
     * Returns configured fragment follow sets in builder order.
     *
     * @return the unmodifiable follow-set snapshot
     */
    @NotNull
    public @Unmodifiable List<FollowSet> followSets() {
        return this.followSets;
    }

    /**
     * Returns the inclusive number of NFA thread states allowed at one input position.
     *
     * @return a value in {@code [16, 1_048_576]}
     */
    @Range(from = 16, to = 1_048_576)
    public int maxMatchStates() {
        return this.maxMatchStates;
    }

    /**
     * Matches an invocation range without a cancellation source.
     *
     * @param tokens the invocation token input
     * @param from the inclusive raw token index
     * @param to the exclusive raw token index, no greater than the EOF index
     * @return the total deterministic match result
     * @throws NullPointerException if {@code tokens} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= from <= to <= tokens.size() - 1} does not hold
     * @throws IllegalStateException if a user fragment violates its return-index contract
     */
    @NotNull
    public MatchResult match(@NotNull final TokenInput tokens, final int from, final int to) {
        return this.match(tokens, from, to, Cancellation.NONE);
    }

    /**
     * Matches an invocation range with bounded cancellation polling.
     *
     * @param tokens the invocation token input
     * @param from the inclusive raw token index
     * @param to the exclusive raw token index, no greater than the EOF index
     * @param cancellation the cancellation token checked during indexing, matching, and fragment calls
     * @return the total deterministic match result
     * @throws NullPointerException if {@code tokens} or {@code cancellation} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= from <= to <= tokens.size() - 1} does not hold
     * @throws IllegalStateException if a user fragment violates its return-index contract
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested at a polling boundary
     *         or before a fragment call
     */
    @NotNull
    public MatchResult match(@NotNull final TokenInput tokens,
            final int from,
            final int to,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(cancellation, "cancellation");
        final TreeIndex tree = TreeIndex.build(tokens, from, to, cancellation);
        if (tree.unbalancedCount() > 0) {
            final int position = tree.firstUnbalanced();
            final List<MatchResult.RuleFailure> failures = new ArrayList<>(this.rules.size());
            for (int rule = 0; rule < this.rules.size(); rule++) {
                failures.add(new MatchResult.RuleFailure(rule, position, "balanced delimiters"));
            }
            return new MatchResult.NoMatch(failures);
        }
        final List<MatchResult.RuleFailure> failures = new ArrayList<>(this.rules.size());
        for (int rule = 0; rule < this.compiled.size(); rule++) {
            final MatchResult result = Matcher.match(
                    this.compiled.get(rule), rule, tree, this.maxMatchStates, cancellation);
            if (result instanceof MatchResult.NoMatch noMatch) {
                failures.add(noMatch.failures().getFirst());
            } else {
                return result;
            }
        }
        return new MatchResult.NoMatch(failures);
    }

    /**
     * Returns the stable adapter registered with the token preprocessing engine.
     *
     * @return the same immutable adapter instance on every call
     */
    @NotNull
    public ProceduralMacro asProceduralMacro() {
        return this.procedural;
    }

    /**
     * Returns a bounded name and rule-count summary.
     *
     * @return the macro name and rule count
     */
    @NotNull
    @Override
    public String toString() {
        return "PatternMacro[" + bounded(this.name) + ", " + this.rules.size() + " rules]";
    }

    /**
     * Bounds a displayed name without splitting a surrogate pair.
     *
     * @param value the complete name
     * @return the name or a 64-unit prefix with an ellipsis
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 64) {
            return value;
        }
        final int end = Character.isHighSurrogate(value.charAt(63)) ? 63 : 64;
        return value.substring(0, end) + "...";
    }

    /**
     * Collects ordered rules and expansion policy before immutable validation and compilation.
     *
     * <p>Setters return the same builder. {@link #build(Diagnostics)} snapshots state and leaves the builder reusable.
     * Instances are confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public static final class Builder {

        /**
         * Stores the exact lookup name.
         */
        @NotNull
        private final String name;

        /**
         * Stores rules in append order.
         */
        @NotNull
        private final List<MacroRule> rules = new ArrayList<>();

        /**
         * Stores requested hygiene.
         */
        @NotNull
        private HygieneMode hygiene = HygieneMode.MIXED_SITE;

        /**
         * Stores invocation shape.
         */
        @NotNull
        private InvocationShape shape = InvocationShape.DELIMITED;

        /**
         * Stores the optional introducer kind.
         */
        @Nullable
        private SyntaxKind introducer;

        /**
         * Stores optional definition provenance.
         */
        @Nullable
        private Span definition;

        /**
         * Stores follow sets by fragment name in replacement order.
         */
        @NotNull
        private List<FollowSet> followSets = List.of();

        /**
         * Stores the per-position matcher-state limit.
         */
        private int maxMatchStates = 4_096;

        /**
         * Creates a builder for one already-validated name.
         *
         * @param name the non-empty macro name
         */
        private Builder(@NotNull final String name) {
            this.name = name;
        }

        /**
         * Appends one rule in selection order.
         *
         * @param rule the immutable rule
         * @return this builder
         * @throws NullPointerException if {@code rule} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder rule(@NotNull final MacroRule rule) {
            this.rules.add(Objects.requireNonNull(rule, "rule"));
            return this;
        }

        /**
         * Selects expansion hygiene.
         *
         * @param hygiene the requested mode
         * @return this builder
         * @throws NullPointerException if {@code hygiene} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder hygiene(@NotNull final HygieneMode hygiene) {
            this.hygiene = Objects.requireNonNull(hygiene, "hygiene");
            return this;
        }

        /**
         * Selects object-like or delimited invocation collection.
         *
         * @param shape the requested engine shape
         * @return this builder
         * @throws NullPointerException if {@code shape} is {@code null}
         * @throws IllegalArgumentException if {@code shape} is {@link InvocationShape#PARENTHESIZED}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder shape(@NotNull final InvocationShape shape) {
            Objects.requireNonNull(shape, "shape");
            if (shape == InvocationShape.PARENTHESIZED) {
                throw new IllegalArgumentException("pattern macros do not support parenthesized invocation shape");
            }
            this.shape = shape;
            return this;
        }

        /**
         * Selects an optional introducer token for delimited invocation.
         *
         * @param introducer the required token kind, or {@code null}
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder introducer(@Nullable final SyntaxKind introducer) {
            this.introducer = introducer;
            return this;
        }

        /**
         * Selects optional definition provenance.
         *
         * @param definition the complete definition span, or {@code null}
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder definition(@Nullable final Span definition) {
            this.definition = definition;
            return this;
        }

        /**
         * Replaces all follow sets while preserving collection iteration order.
         *
         * @param followSets the replacement collection
         * @return this builder
         * @throws NullPointerException if the collection or an element is {@code null}
         * @throws IllegalArgumentException if two sets name the same fragment
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder followSets(@NotNull final Collection<FollowSet> followSets) {
            Objects.requireNonNull(followSets, "followSets");
            final List<FollowSet> snapshot = List.copyOf(followSets);
            final Map<String, FollowSet> unique = new LinkedHashMap<>();
            for (final FollowSet follow : snapshot) {
                if (unique.putIfAbsent(follow.fragment(), follow) != null) {
                    throw new IllegalArgumentException("duplicate follow set for fragment " + follow.fragment());
                }
            }
            this.followSets = snapshot;
            return this;
        }

        /**
         * Selects the inclusive per-position matcher-state limit.
         *
         * @param maxMatchStates a value in {@code [16, 1_048_576]}
         * @return this builder
         * @throws IllegalArgumentException if the value is outside the supported range
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder maxMatchStates(
                @Range(from = 16, to = 1_048_576) final int maxMatchStates) {
            if (maxMatchStates < 16 || maxMatchStates > 1_048_576) {
                throw new IllegalArgumentException(
                        "maxMatchStates must be in [16, 1048576]: " + maxMatchStates);
            }
            this.maxMatchStates = maxMatchStates;
            return this;
        }

        /**
         * Checks every rule and returns an immutable compiled macro when no error was reported by this call.
         *
         * @param diagnostics the destination for definition errors
         * @return a new immutable macro, or {@code null} when this call reports at least one error
         * @throws NullPointerException if {@code diagnostics} is {@code null}
         * @throws IllegalStateException if no rule was appended
         */
        @Nullable
        @CheckReturnValue
        public PatternMacro build(@NotNull final Diagnostics diagnostics) {
            Objects.requireNonNull(diagnostics, "diagnostics");
            if (this.rules.isEmpty()) {
                throw new IllegalStateException("a pattern macro needs at least one rule");
            }
            final List<MacroRule> ruleSnapshot = List.copyOf(this.rules);
            final List<FollowSet> followSnapshot = List.copyOf(this.followSets);
            if (Checks.validate(ruleSnapshot, followSnapshot, diagnostics)) {
                return null;
            }
            return new PatternMacro(
                    this.name,
                    ruleSnapshot,
                    this.hygiene,
                    this.shape,
                    this.introducer,
                    this.definition,
                    followSnapshot,
                    this.maxMatchStates);
        }
    }
}
