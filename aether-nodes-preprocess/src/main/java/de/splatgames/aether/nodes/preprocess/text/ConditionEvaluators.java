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

import de.splatgames.aether.nodes.preprocess.directive.ConditionEvaluator;
import de.splatgames.aether.nodes.preprocess.text.internal.BooleanCondition;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Provides reusable condition evaluators for textual preprocessing.
 *
 * <p>The boolean evaluator expands the directive argument, supports {@code true}, {@code false}, {@code 0}, {@code 1},
 * {@code defined}, unary {@code !}/{@code not}, conjunction, disjunction, and parentheses, and reads parameterless
 * template macros as boolean values. Bare undefined names and non-boolean values report {@code AN0426}. Empty expanded
 * input reports {@code AN0425}. Parentheses are capped at 64 levels; unary chains are iterative. Both symbolic and word
 * operators short-circuit value lookup while still parsing the skipped operand for syntax errors.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=definedAndBooleans :
 * final ConditionEvaluator<TextDirectiveContext> evaluator =
 *         ConditionEvaluators.definedAndBooleans();
 * return evaluator;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The returned evaluator is shared, stateless, and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextPreprocessor.Builder#conditionals(
 *         de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords, ConditionEvaluator)
 */
public final class ConditionEvaluators {

    /**
     * Stores the shared stateless evaluator.
     */
    @NotNull
    private static final ConditionEvaluator<TextDirectiveContext> DEFINED_AND_BOOLEANS = BooleanCondition::evaluate;

    /**
     * Prevents construction of the kit namespace.
     */
    private ConditionEvaluators() {
    }

    /**
     * Returns the shared macro-aware boolean evaluator.
     *
     * @return the stateless evaluator described by this type
     */
    @NotNull
    @Contract(pure = true)
    public static ConditionEvaluator<TextDirectiveContext> definedAndBooleans() {
        return DEFINED_AND_BOOLEANS;
    }
}
