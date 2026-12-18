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

package de.splatgames.aether.nodes.pipeline;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Describes one named immutable transformation in a linear pipeline.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=phaseDescriptor :
 * final Phase<String, Integer> parse = Phase
 *         .<String, Integer>of("parse", (context, input) -> Integer.parseInt(input))
 *         .withErrorPolicy(ErrorPolicy.CONTINUE)
 *         .withDumper((artifact, out) -> out.append(Integer.toString(artifact)));
 * final Pipeline<String, Integer> pipeline = Pipeline.start(parse);
 * return pipeline.phaseNames().get(0);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Execution modes</h2>
 * {@link #of(String, PhaseFunction)} invokes its function once for the whole input. {@link #forEach(String,
 * PhaseFunction)} accepts a list, invokes its function once per non-null element, and produces an unmodifiable list in
 * element order. Per-unit diagnostics and results are merged in element order. By default units run on the calling
 * thread; {@link RunOptions#withExecutor(java.util.concurrent.Executor)} enables structured fan-out.
 *
 * <h2>Contract</h2>
 * Names are non-blank and preserved verbatim. Both factories use {@link ErrorPolicy#STOP_ON_ERROR} and have no dumper.
 * Copy methods leave the receiver unchanged and preserve its execution mode. Equality is object identity: two
 * descriptors with the same name remain different phases, while their containing pipeline rejects duplicate names.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe when their callback and optional dumper satisfy their documented contracts.
 * A descriptor may be shared by several pipelines and concurrent runs.
 *
 * @param <I> phase input type
 * @param <O> phase output type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Pipeline#start(Phase)
 */
public final class Phase<I, O> {

    /**
     * Non-blank name preserved verbatim.
     */
    @NotNull
    private final String name;

    /**
     * Whole-input transformation, null exactly for per-unit descriptors.
     */
    @Nullable
    private final PhaseFunction<? super I, ? extends O> function;

    /**
     * Element transformation, non-null exactly for per-unit descriptors.
     */
    @Nullable
    private final PhaseFunction<?, ?> unitFunction;

    /**
     * Error-count policy applied after a successful transformation.
     */
    @NotNull
    private final ErrorPolicy errorPolicy;

    /**
     * Optional serializer for explicitly requested run dumps.
     */
    @Nullable
    private final ArtifactDumper<? super O> dumper;

    /**
     * Stores one fully resolved immutable phase descriptor.
     *
     * @param name the validated non-blank name
     * @param function the whole-input transformation, or {@code null}
     * @param unitFunction the per-element transformation, or {@code null}
     * @param errorPolicy the successful-phase error policy
     * @param dumper the optional artifact dumper
     * @throws IllegalStateException if both functions are null or both are non-null
     */
    private Phase(@NotNull final String name,
                  @Nullable final PhaseFunction<? super I, ? extends O> function,
                  @Nullable final PhaseFunction<?, ?> unitFunction,
                  @NotNull final ErrorPolicy errorPolicy,
                  @Nullable final ArtifactDumper<? super O> dumper) {
        if ((function == null) == (unitFunction == null)) {
            throw new IllegalStateException("exactly one whole-input or per-unit function is required");
        }
        this.name = name;
        this.function = function;
        this.unitFunction = unitFunction;
        this.errorPolicy = errorPolicy;
        this.dumper = dumper;
    }

    /**
     * Creates a whole-input phase using the stop-on-error default.
     *
     * @param <I> phase input type
     * @param <O> phase output type
     * @param name the non-blank name preserved verbatim
     * @param function the non-null transformation
     * @return a new descriptor with no dumper
     * @throws NullPointerException if {@code name} or {@code function} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank according to {@link String#isBlank()}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static <I, O> Phase<I, O> of(@NotNull final String name,
                                        @NotNull final PhaseFunction<? super I, ? extends O> function) {
        validateName(name);
        return new Phase<>(name, Objects.requireNonNull(function, "function"), null,
                ErrorPolicy.STOP_ON_ERROR, null);
    }

    /**
     * Creates a phase that transforms each element of an input list independently.
     *
     * <p>The function is invoked once per element. A null input element or null result fails the phase with
     * {@link PipelineCodes#PHASE_FAILED}. The output list is unmodifiable and preserves input element order regardless
     * of executor completion order. Without external cancellation, the lowest input index among callback failures is
     * selected independently of scheduling; a failure requests cancellation only from higher-index callbacks. With
     * external cancellation, a captured {@link VirtualMachineError} has highest precedence. Otherwise, cancellation
     * retains higher precedence. Error policy and an optional dumper apply to the complete list. Each run has
     * {@code O(n)} framework overhead for {@code n} already-materialized input elements, in addition to unit work.
     *
     * <!-- @formatter:off -->
     * <p>{@snippet lang=java id=pipelineForEach :
     * final Phase<List<String>, List<Integer>> measure =
     *         Phase.forEach("measure", (context, input) -> input.length());
     * try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
     *     final PipelineResult<List<Integer>> result = Pipeline.start(measure).run(
     *             List.of("a", "bbb", "cc"), RunOptions.defaults().withExecutor(executor));
     *     return result.status() + ":" + result.output();
     * }
     * }
     * <!-- @formatter:on -->
     *
     * @param <U> input element type
     * @param <R> result element type
     * @param name the non-blank name preserved verbatim
     * @param function the per-element transformation
     * @return a new per-unit descriptor using the stop-on-error default
     * @throws NullPointerException if {@code name} or {@code function} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank according to {@link String#isBlank()}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static <U, R> Phase<List<U>, List<R>> forEach(@NotNull final String name,
            @NotNull final PhaseFunction<? super U, ? extends R> function) {
        validateName(name);
        Objects.requireNonNull(function, "function");
        return new Phase<>(name, null, function, ErrorPolicy.STOP_ON_ERROR, null);
    }

    /**
     * Returns a descriptor differing only in its successful-phase error policy.
     *
     * @param policy the replacement policy
     * @return a new descriptor retaining name, execution mode and dumper
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Phase<I, O> withErrorPolicy(@NotNull final ErrorPolicy policy) {
        return new Phase<>(this.name, this.function, this.unitFunction,
                Objects.requireNonNull(policy, "policy"), this.dumper);
    }

    /**
     * Returns a descriptor with the supplied artifact dumper.
     *
     * <p>A later call replaces the previous dumper.
     *
     * @param dumper the replacement dumper
     * @return a new descriptor retaining name, execution mode and error policy
     * @throws NullPointerException if {@code dumper} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Phase<I, O> withDumper(@NotNull final ArtifactDumper<? super O> dumper) {
        return new Phase<>(this.name, this.function, this.unitFunction, this.errorPolicy,
                Objects.requireNonNull(dumper, "dumper"));
    }

    /**
     * Returns the name preserved at construction.
     *
     * @return the non-blank phase name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the policy applied to errors newly accepted during the phase function.
     *
     * @return the configured policy
     */
    @NotNull
    @Contract(pure = true)
    public ErrorPolicy errorPolicy() {
        return this.errorPolicy;
    }

    /**
     * Returns the optional serializer used by requested dumps.
     *
     * @return the configured dumper, or {@code null} when dumping is unsupported
     */
    @Nullable
    @Contract(pure = true)
    public ArtifactDumper<? super O> dumper() {
        return this.dumper;
    }

    /**
     * Reports whether the phase applies its function separately to list elements.
     *
     * @return {@code true} exactly for descriptors created by {@link #forEach(String, PhaseFunction)}
     */
    @Contract(pure = true)
    public boolean isPerUnit() {
        return this.unitFunction != null;
    }

    /**
     * Returns the whole-input transformation for package-local execution machinery.
     *
     * @return the configured whole-input function
     * @throws IllegalStateException if the descriptor is per-unit
     */
    @NotNull
    @Contract(pure = true)
    PhaseFunction<? super I, ? extends O> function() {
        if (this.function == null) {
            throw new IllegalStateException("phase \"" + this.name + "\" is per-unit");
        }
        return this.function;
    }

    /**
     * Returns the per-element transformation for package-local execution machinery.
     *
     * @return the configured per-element function
     * @throws IllegalStateException if the descriptor is whole-input
     */
    @NotNull
    @Contract(pure = true)
    PhaseFunction<?, ?> unitFunction() {
        if (this.unitFunction == null) {
            throw new IllegalStateException("phase \"" + this.name + "\" is whole-input");
        }
        return this.unitFunction;
    }

    /**
     * Returns a bounded summary without rendering callback or artifact values.
     *
     * @return the name, execution mode, error policy and dumper presence
     */
    @NotNull
    @Override
    public String toString() {
        return "Phase[name=" + this.name + ", perUnit=" + this.isPerUnit() + ", policy=" + this.errorPolicy
                + ", dumper=" + (this.dumper == null ? "none" : "present") + "]";
    }

    /**
     * Validates one public phase name consistently across factories.
     *
     * @param name the candidate name
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    private static void validateName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("phase name must not be blank");
        }
    }
}
