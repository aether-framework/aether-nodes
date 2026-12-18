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

package de.splatgames.aether.nodes.preprocess.directive;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Exposes the engine services available while handling or evaluating one directive.
 *
 * <p>The current unit is the exact unit containing the callback's {@link DirectiveLine}. Diagnostics, cancellation,
 * limits, definitions, conditional state, include access, and presentation-only line remapping all belong to the same
 * preprocessing run. The text and token engines extend the context with their own macro and expansion operations.
 *
 * <h2>Lifecycle and thread safety</h2>
 * A context is valid only during the single handler or evaluator call that receives it. Using it afterwards is
 * undefined, and an engine may throw {@link IllegalStateException}. Contexts are confined to their run's session thread
 * and must not be retained or accessed concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Directive
 * @see ConditionEvaluator
 */
@ApiStatus.NonExtendable
public interface DirectiveContext {

    /**
     * Returns the source-map snapshot of the current preprocessing run.
     *
     * @return the map containing {@link #currentUnit()}
     */
    @NotNull
    SourceMap sources();

    /**
     * Returns the collector to which callback diagnostics are reported.
     *
     * @return the run's open diagnostics collector
     */
    @NotNull
    Diagnostics diagnostics();

    /**
     * Returns the source unit containing the directive being processed.
     *
     * <p>During a callback this value is identical by reference to the callback line's
     * {@link DirectiveLine#unit()}.
     *
     * @return the current directive's exact source-unit instance
     */
    @NotNull
    SourceUnit currentUnit();

    /**
     * Returns the immutable resource limits of the current run.
     *
     * @return the run's preprocessing limits
     */
    @NotNull
    PreprocessLimits limits();

    /**
     * Returns the cooperative cancellation signal for work performed by the callback.
     *
     * @return the run's cancellation signal, possibly {@link Cancellation#NONE}
     */
    @NotNull
    Cancellation cancellation();

    /**
     * Reports whether the engine's current environment defines a name.
     *
     * <p>The query observes definitions visible at the directive position. Matching rules, including case sensitivity,
     * belong to the engine and language. A non-null spelling that cannot name a definition in the engine's grammar is
     * not defined.
     *
     * @param name the non-null name to query
     * @return {@code true} when the current environment defines {@code name}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    boolean isDefined(@NotNull final String name);

    /**
     * Returns the live conditional state at the callback position.
     *
     * @return the callback-scoped conditional state view
     */
    @NotNull
    ConditionalState conditionals();

    /**
     * Returns controlled textual include access for the current run.
     *
     * @return the callback-scoped include service
     */
    @NotNull
    IncludeService includes();

    /**
     * Records a presentation-only line remap after a directive.
     *
     * <p>The physical line following {@code line} is presented as {@code nextLine}; when {@code presentedName} is
     * non-null, later locations also use that display name. The engine stores the resulting
     * {@link de.splatgames.aether.nodes.source.LineRemap} entries
     * in the current unit through {@link SourceMap#setLineRemaps}. Physical spans and source text do not change.
     *
     * @param line the current directive whose following physical line is remapped
     * @param nextLine the positive presented line number for the following physical line
     * @param presentedName the replacement displayed source name, or {@code null} to retain the current name
     * @throws NullPointerException if {@code line} is {@code null}
     * @throws IllegalArgumentException if {@code nextLine} is less than one or {@code line} is not the current
     *         directive
     */
    void remapLines(@NotNull final DirectiveLine line,
            @Range(from = 1, to = Integer.MAX_VALUE) final int nextLine,
            @Nullable final String presentedName);

    /**
     * Returns the one-based presented line of a directive's first physical line.
     *
     * <p>The result includes every earlier presentation remap in the current unit.
     *
     * @param line the current directive to locate
     * @return the positive presented line number of {@code line.line().start()}
     * @throws NullPointerException if {@code line} is {@code null}
     * @throws IllegalArgumentException if {@code line} is not in the current unit
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    int presumedLine(@NotNull final DirectiveLine line);
}
