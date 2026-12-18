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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.UnknownDirectivePolicy;
import de.splatgames.aether.nodes.preprocess.directive.ConditionEvaluator;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.directive.Directive;
import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.preprocess.text.internal.TextEngineConfig;
import de.splatgames.aether.nodes.preprocess.text.internal.TextNames;
import de.splatgames.aether.nodes.preprocess.text.internal.TextSession;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Preprocesses source text with line directives, substitutions, conditionals, and includes.
 *
 * <p>An instance is an immutable configuration. Each {@link #run(PreprocessRequest)} call creates a
 * caller-thread-confined session and returns one
 * {@link de.splatgames.aether.nodes.source.ExpansionKind#PREPROCESSED_OUTPUT} unit with text layout. The root unit is
 * the expansion call site, copied text retains argument provenance, and computed text is synthesized. The configured
 * provenance detail controls intermediate substitution units; {@link ProvenanceDetail#FULL} is the default.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=textPreprocessor :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit root = sources.addRoot(
 *         SourceText.of("main.cfg", "@define NAME world\n@include \"greeting.cfg\"\n${GREETING}, ${NAME}!\n"),
 *         ResourceId.parse("mem:/main.cfg"));
 * final Diagnostics diagnostics = Diagnostics.create();
 * final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
 *         .withResolver(ResourceResolvers.inMemory(Map.of(
 *                 "/greeting.cfg", "@define GREETING Hello\n")));
 * final TextPreprocessor processor = TextPreprocessor.builder()
 *         .directives(TextDirectiveSyntax.lineStart("@"))
 *         .directive("define", TextDirectives.define())
 *         .directive("include", TextDirectives.include())
 *         .substitution(SubstitutionSyntax.delimited("${", "}"))
 *         .build();
 * final TextPreprocessResult result = processor.run(request);
 * return result.text().asString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Processing contract</h2>
 * Directives are recognized only at physical line starts according to {@link TextDirectiveSyntax}. Conditional keywords
 * remain structural in skipped regions; other skipped text is not evaluated, expanded, included, or diagnosed.
 * Directive lines never reach output, although {@link LineStructure#PRESERVE_LINE_BREAKS} retains their terminators.
 * Substitution results are rescanned without joining across physical lines or expansion-frame boundaries. A macro
 * already being expanded remains verbatim, and {@code AN0449} is reported only when its lint is enabled.
 *
 * <p>Each active recognized directive, include request, and macro expansion charges one step. {@code AN0480} and
 * {@code AN0481} always stop a run. {@code AN0482} and {@code AN0483} either stop or retain the invocation according to
 * {@link OverflowAction}. A stopped run returns its accepted output prefix and marks its report budget-exhausted,
 * except when a source-map limit caused the stop. Cancellation propagates as
 * {@link de.splatgames.aether.nodes.control.CancelledException}; exceptions from user callbacks propagate unchanged.
 *
 * <h2>Includes</h2>
 * Textual includes share the current macro environment and honor once marks, detected guards, the selected active-stack
 * cycle policy, and the include-depth limit. Structural includes use a fresh environment seeded from predefined macros,
 * reject cycles, and cache completed output by canonical resource identity for one run. Relative requests resolve
 * against the including unit through the request's resource snapshot.
 *
 * <h2>Performance</h2>
 * Unit and substitution traversal is iterative. Work is bounded by {@link PreprocessLimits}; scans poll cancellation at
 * bounded intervals. Deep argument nesting does not consume the Java stack. Callback-driven calls to
 * {@link TextDirectiveContext#expand(de.splatgames.aether.nodes.source.Span, java.util.Set)} are capped at 64 nested
 * calls. Nested argument-list rescanning is bounded by the step and per-invocation output limits but is not guaranteed
 * linear in total input length.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Builders are mutable and confined to one thread. Runs share no mutable
 * session state and may execute concurrently when their requests, collectors, budgets, and predefined callbacks permit
 * it. The engine creates no threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Builder
 * @see TextPreprocessResult
 */
public final class TextPreprocessor {

    /**
     * Stores the immutable engine configuration.
     */
    @NotNull
    private final TextEngineConfig config;

    /**
     * Creates one immutable processor snapshot.
     *
     * @param config the validated immutable configuration
     */
    private TextPreprocessor(@NotNull final TextEngineConfig config) {
        this.config = config;
    }

    /**
     * Creates a reusable builder with conservative finite defaults.
     *
     * <p>Directives are disabled until {@link Builder#directives(TextDirectiveSyntax)} is called. Substitution is
     * disabled, undefined and unknown names are errors, includes are textual, provenance is full, line breaks are
     * preserved, and
     * expansion overflow aborts the run.
     *
     * @return a new mutable builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Runs preprocessing with no predefined macros.
     *
     * @param request the root, diagnostics, resolver, cancellation, and optional budget
     * @return the output unit, report, and final root macro table
     * @throws NullPointerException if {@code request} is {@code null}
     * @throws IllegalArgumentException if the request root is not live in its source map
     * @throws IllegalStateException if the diagnostics collector is already finished or a callback breaks its contract
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    @CheckReturnValue
    public TextPreprocessResult run(@NotNull final PreprocessRequest request) {
        return this.run(request, TextMacroTable.empty());
    }

    /**
     * Runs preprocessing with an immutable predefined macro environment.
     *
     * <p>The table is copied into the session environment. Textual definitions may replace or remove entries and are
     * returned in the result. Structural includes begin with only these predefined entries and cannot leak their
     * changes into the includer. A table can be reused across source maps; body spans are used only when live and
     * text-identical.
     *
     * @param request the root, diagnostics, resolver, cancellation, and optional budget
     * @param predefined the initial macro table
     * @return the output unit, report, and final root macro table
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the request root is not live in its source map
     * @throws IllegalStateException if the diagnostics collector is already finished or a callback breaks its contract
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    @CheckReturnValue
    public TextPreprocessResult run(@NotNull final PreprocessRequest request,
            @NotNull final TextMacroTable predefined) {
        return new TextSession(
                this.config,
                Objects.requireNonNull(request, "request"),
                Objects.requireNonNull(predefined, "predefined")).run();
    }

    /**
     * Returns a bounded configuration summary.
     *
     * @return directive prefix length, handler count, and selected processing modes
     */
    @NotNull
    @Override
    public String toString() {
        final TextDirectiveSyntax syntax = this.config.directiveSyntax();
        final String prefix = syntax == null ? "disabled" : syntax.prefix().length() + " chars";
        return "TextPreprocessor[prefix=" + prefix
                + ", directives=" + this.config.directives().size()
                + ", substitution=" + (this.config.substitutionSyntax().isNone() ? "none" : "delimited")
                + ", includeMode=" + this.config.includeOptions().mode()
                + ", detail=" + this.config.detail()
                + ", lineStructure=" + this.config.lineStructure()
                + ", overflow=" + this.config.overflowAction() + ']';
    }

    /**
     * Builds immutable textual preprocessor configurations.
     *
     * <p>A builder is reusable: {@link #build()} snapshots handlers and all options, so later mutations do not affect
     * processors already built. Handler names and conditional keywords must match
     * {@code [A-Za-z_][A-Za-z0-9_]*} and must not collide.
     *
     * <h2>Thread safety</h2>
     * Instances are mutable and confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see TextPreprocessor#builder()
     */
    public static final class Builder {

        /**
         * Stores optional directive syntax.
         */
        @Nullable
        private TextDirectiveSyntax directiveSyntax;

        /**
         * Stores registered handlers by exact name.
         */
        @NotNull
        private final Map<String, Directive<? super TextDirectiveContext>> directives = new HashMap<>();

        /**
         * Stores optional conditional keywords.
         */
        @Nullable
        private ConditionalKeywords conditionalKeywords;

        /**
         * Stores the evaluator matching configured conditional keywords.
         */
        @Nullable
        private ConditionEvaluator<? super TextDirectiveContext> conditionEvaluator;

        /**
         * Stores substitution syntax.
         */
        @NotNull
        private SubstitutionSyntax substitutionSyntax = SubstitutionSyntax.none();

        /**
         * Stores the undefined-name policy.
         */
        @NotNull
        private UndefinedPolicy undefinedPolicy = UndefinedPolicy.ERROR;

        /**
         * Stores the unknown-directive policy.
         */
        @NotNull
        private UnknownDirectivePolicy unknownDirectivePolicy = UnknownDirectivePolicy.ERROR;

        /**
         * Stores include behavior.
         */
        @NotNull
        private IncludeOptions includeOptions = IncludeOptions.textual();

        /**
         * Stores finite limits.
         */
        @NotNull
        private PreprocessLimits limits = PreprocessLimits.defaults();

        /**
         * Stores provenance detail.
         */
        @NotNull
        private ProvenanceDetail detail = ProvenanceDetail.FULL;

        /**
         * Stores line-retention behavior.
         */
        @NotNull
        private LineStructure lineStructure = LineStructure.PRESERVE_LINE_BREAKS;

        /**
         * Stores expansion overflow behavior.
         */
        @NotNull
        private OverflowAction overflowAction = OverflowAction.ABORT;

        /**
         * Creates a builder with documented defaults.
         */
        private Builder() {
        }

        /**
         * Enables line directive recognition with the supplied syntax.
         *
         * @param syntax the immutable recognition syntax
         * @return this builder
         * @throws NullPointerException if {@code syntax} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder directives(@NotNull final TextDirectiveSyntax syntax) {
            this.directiveSyntax = Objects.requireNonNull(syntax, "syntax");
            return this;
        }

        /**
         * Registers one exact active-directive handler.
         *
         * @param name the directive name
         * @param handler the callback invoked for active occurrences
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the name is not a directive name, is already registered, or collides with
         *         a configured conditional keyword
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder directive(@NotNull final String name,
                @NotNull final Directive<? super TextDirectiveContext> handler) {
            requireDirectiveName("name", name);
            Objects.requireNonNull(handler, "handler");
            if (this.directives.containsKey(name)) {
                throw new IllegalArgumentException("duplicate directive handler: " + name);
            }
            if (this.conditionalKeywords != null && this.conditionalKeywords.names().contains(name)) {
                throw new IllegalArgumentException("directive handler collides with conditional keyword: " + name);
            }
            this.directives.put(name, handler);
            return this;
        }

        /**
         * Configures the structural conditional keyword set and evaluator.
         *
         * <p>A later call replaces both values. The proposed keyword set is validated before the builder changes.
         *
         * @param keywords the exact conditional names
         * @param evaluator the callback for expression-condition forms
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if a keyword is not a directive name or collides with a registered handler
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder conditionals(@NotNull final ConditionalKeywords keywords,
                @NotNull final ConditionEvaluator<? super TextDirectiveContext> evaluator) {
            Objects.requireNonNull(keywords, "keywords");
            Objects.requireNonNull(evaluator, "evaluator");
            for (final String name : keywords.names()) {
                requireDirectiveName("conditional keyword", name);
                if (this.directives.containsKey(name)) {
                    throw new IllegalArgumentException(
                            "conditional keyword collides with directive handler: " + name);
                }
            }
            this.conditionalKeywords = keywords;
            this.conditionEvaluator = evaluator;
            return this;
        }

        /**
         * Selects substitution recognition.
         *
         * @param syntax the immutable syntax, including {@link SubstitutionSyntax#none()}
         * @return this builder
         * @throws NullPointerException if {@code syntax} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder substitution(@NotNull final SubstitutionSyntax syntax) {
            this.substitutionSyntax = Objects.requireNonNull(syntax, "syntax");
            return this;
        }

        /**
         * Selects handling for invocations without definitions.
         *
         * @param policy the undefined-name policy
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder undefined(@NotNull final UndefinedPolicy policy) {
            this.undefinedPolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Selects handling for active unregistered directives.
         *
         * @param policy the unknown-directive policy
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
         * Selects textual or structural include behavior.
         *
         * @param options the immutable include options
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
         * Replaces every finite preprocessing limit.
         *
         * @param value the immutable limits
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
         * Selects provenance detail for substitution and output units.
         *
         * @param value full, flattened, or absent intermediate provenance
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
         * Selects whether directive and skipped-line terminators remain in output.
         *
         * @param structure the line-retention policy
         * @return this builder
         * @throws NullPointerException if {@code structure} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder lineStructure(@NotNull final LineStructure structure) {
            this.lineStructure = Objects.requireNonNull(structure, "structure");
            return this;
        }

        /**
         * Selects handling for expansion-depth and per-invocation output overflow.
         *
         * @param action abort or continue behavior
         * @return this builder
         * @throws NullPointerException if {@code action} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder overflow(@NotNull final OverflowAction action) {
            this.overflowAction = Objects.requireNonNull(action, "action");
            return this;
        }

        /**
         * Snapshots all current options as an immutable preprocessor.
         *
         * @return a new independent processor
         * @throws IllegalStateException if handlers or conditionals are configured without directive syntax
         */
        @NotNull
        @Contract("-> new")
        @CheckReturnValue
        public TextPreprocessor build() {
            if (this.directiveSyntax == null
                    && (!this.directives.isEmpty() || this.conditionalKeywords != null)) {
                throw new IllegalStateException("directive handlers require a directive syntax");
            }
            return new TextPreprocessor(new TextEngineConfig(
                    this.directiveSyntax,
                    Map.copyOf(this.directives),
                    this.conditionalKeywords,
                    this.conditionEvaluator,
                    this.substitutionSyntax,
                    this.undefinedPolicy,
                    this.unknownDirectivePolicy,
                    this.includeOptions,
                    this.limits,
                    this.detail,
                    this.lineStructure,
                    this.overflowAction));
        }

        /**
         * Validates one exact directive name.
         *
         * @param component the configuration component for an actionable message
         * @param name the proposed name
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if the name does not match the directive grammar
         */
        private static void requireDirectiveName(@NotNull final String component,
                @NotNull final String name) {
            Objects.requireNonNull(component, "component");
            Objects.requireNonNull(name, "name");
            if (!TextNames.isDirectiveName(name)) {
                throw new IllegalArgumentException(
                        component + " must match [A-Za-z_][A-Za-z0-9_]*: " + name);
            }
        }
    }
}
