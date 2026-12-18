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

package de.splatgames.aether.nodes.preprocess.text.internal;

import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.UnknownDirectivePolicy;
import de.splatgames.aether.nodes.preprocess.directive.ConditionEvaluator;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.directive.Directive;
import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.preprocess.text.LineStructure;
import de.splatgames.aether.nodes.preprocess.text.SubstitutionSyntax;
import de.splatgames.aether.nodes.preprocess.text.TextDirectiveContext;
import de.splatgames.aether.nodes.preprocess.text.TextDirectiveSyntax;
import de.splatgames.aether.nodes.preprocess.text.UndefinedPolicy;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;

/**
 * Snapshots every immutable option used by one or more text preprocessing sessions.
 *
 * <p>The handler map is copied before construction and used only for lookup, never iteration into observable output.
 * Optional conditional components are either both absent or both present.
 *
 * @param directiveSyntax the configured directive syntax, or {@code null} when directives are disabled
 * @param directives the immutable exact-name handler map
 * @param conditionalKeywords the configured conditional names, or {@code null}
 * @param conditionEvaluator the matching evaluator, or {@code null}
 * @param substitutionSyntax the substitution grammar
 * @param undefinedPolicy the undefined-macro policy
 * @param unknownDirectivePolicy the unknown-directive policy
 * @param includeOptions the include policy
 * @param limits the finite run limits
 * @param detail the provenance detail mode
 * @param lineStructure the directive and skipped-line policy
 * @param overflowAction the supported expansion-overflow action
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record TextEngineConfig(@Nullable TextDirectiveSyntax directiveSyntax,
        @NotNull Map<String, Directive<? super TextDirectiveContext>> directives,
        @Nullable ConditionalKeywords conditionalKeywords,
        @Nullable ConditionEvaluator<? super TextDirectiveContext> conditionEvaluator,
        @NotNull SubstitutionSyntax substitutionSyntax,
        @NotNull UndefinedPolicy undefinedPolicy,
        @NotNull UnknownDirectivePolicy unknownDirectivePolicy,
        @NotNull IncludeOptions includeOptions,
        @NotNull PreprocessLimits limits,
        @NotNull ProvenanceDetail detail,
        @NotNull LineStructure lineStructure,
        @NotNull OverflowAction overflowAction) {

    /**
     * Validates and defensively copies the configuration.
     *
     * @param directiveSyntax the optional directive syntax
     * @param directives the handler map
     * @param conditionalKeywords the optional conditional names
     * @param conditionEvaluator the optional matching evaluator
     * @param substitutionSyntax the substitution grammar
     * @param undefinedPolicy the undefined-macro policy
     * @param unknownDirectivePolicy the unknown-directive policy
     * @param includeOptions the include policy
     * @param limits the finite run limits
     * @param detail the provenance detail mode
     * @param lineStructure the line policy
     * @param overflowAction the expansion-overflow action
     * @throws NullPointerException if a required argument or map entry is {@code null}
     * @throws IllegalArgumentException if exactly one conditional component is present
     */
    public TextEngineConfig(@Nullable final TextDirectiveSyntax directiveSyntax,
            @NotNull final Map<String, Directive<? super TextDirectiveContext>> directives,
            @Nullable final ConditionalKeywords conditionalKeywords,
            @Nullable final ConditionEvaluator<? super TextDirectiveContext> conditionEvaluator,
            @NotNull final SubstitutionSyntax substitutionSyntax,
            @NotNull final UndefinedPolicy undefinedPolicy,
            @NotNull final UnknownDirectivePolicy unknownDirectivePolicy,
            @NotNull final IncludeOptions includeOptions,
            @NotNull final PreprocessLimits limits,
            @NotNull final ProvenanceDetail detail,
            @NotNull final LineStructure lineStructure,
            @NotNull final OverflowAction overflowAction) {
        this.directiveSyntax = directiveSyntax;
        this.directives = Map.copyOf(Objects.requireNonNull(directives, "directives"));
        if ((conditionalKeywords == null) != (conditionEvaluator == null)) {
            throw new IllegalArgumentException("conditional keywords and evaluator must be configured together");
        }
        this.conditionalKeywords = conditionalKeywords;
        this.conditionEvaluator = conditionEvaluator;
        this.substitutionSyntax = Objects.requireNonNull(substitutionSyntax, "substitutionSyntax");
        this.undefinedPolicy = Objects.requireNonNull(undefinedPolicy, "undefinedPolicy");
        this.unknownDirectivePolicy = Objects.requireNonNull(unknownDirectivePolicy, "unknownDirectivePolicy");
        this.includeOptions = Objects.requireNonNull(includeOptions, "includeOptions");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.detail = Objects.requireNonNull(detail, "detail");
        this.lineStructure = Objects.requireNonNull(lineStructure, "lineStructure");
        this.overflowAction = Objects.requireNonNull(overflowAction, "overflowAction");
    }
}
