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

import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Carries an artifact through an immutable typed chain of named phases.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=pipelineRun :
 * final Pipeline<String, Integer> pipeline = Pipeline
 *         .<String, String>start("trim", (context, input) -> input.trim())
 *         .then("length", (context, input) -> input.length());
 * final PipelineResult<Integer> result = pipeline.run("  source  ");
 * return result.isCompleted() ? result.output() : -1;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Phase names are unique within a chain. Appending a duplicate fails without changing the receiver. A run never throws
 * for malformed program input: phases report diagnostics, and unexpected phase throwables become
 * {@link PipelineStatus#FAILED}. Null arguments, invalid dump requests, unusable supplied collectors and
 * {@link VirtualMachineError} are API or process failures and may escape.
 *
 * <p>A phase may transform its complete input once or apply a {@link Phase#forEach(String, PhaseFunction)} callback to
 * every list element. Per-unit results and diagnostics retain element order even when a caller-owned executor runs the
 * callbacks concurrently. Every phase can read typed seeds supplied through {@link RunOptions#withSeed(ArtifactKey,
 * Object)}, but a linear chain never produces keyed artifacts.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and may be run concurrently. Concurrent runs use independent options and collectors unless
 * the caller deliberately supplies shared mutable collaborators. Phase functions, dumpers and listeners satisfy their
 * own thread-safety contracts.
 *
 * <h2>Performance</h2>
 * Each {@code then} call copies the phase array, name list and name set, taking O(n) time in the existing phase count;
 * building an n-phase chain therefore takes O(n²) time and O(n) live storage. Pipelines are intended to be built once
 * and run repeatedly. A run is O(n) plus phase work, with one constant-time error-count read around each phase and no
 * diagnostic snapshot per phase.
 *
 * @param <I> pipeline input type
 * @param <O> pipeline output type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Phase
 */
public final class Pipeline<I, O> {

    /**
     * Erased phase chain in execution order.
     */
    @NotNull
    private final Phase<?, ?>[] phases;

    /**
     * Immutable phase names in execution order.
     */
    @NotNull
    private final List<String> names;

    /**
     * Name membership used for append and dump validation.
     */
    @NotNull
    private final Set<String> nameSet;

    /**
     * Stores pre-copied immutable chain state.
     *
     * @param phases the independent phase array
     * @param names the immutable name list
     * @param nameSet the independent name set
     */
    private Pipeline(@NotNull final Phase<?, ?>[] phases, @NotNull final List<String> names,
                     @NotNull final Set<String> nameSet) {
        this.phases = phases;
        this.names = names;
        this.nameSet = nameSet;
    }

    /**
     * Starts a chain with one existing phase descriptor.
     *
     * @param <I> pipeline input type
     * @param <O> first phase output type
     * @param first the first phase
     * @return a new one-phase pipeline
     * @throws NullPointerException if {@code first} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static <I, O> Pipeline<I, O> start(@NotNull final Phase<I, O> first) {
        Objects.requireNonNull(first, "first");
        return new Pipeline<>(new Phase<?, ?>[]{first}, List.of(first.name()), Set.of(first.name()));
    }

    /**
     * Starts a chain with one whole-input phase using the stop-on-error default.
     *
     * @param <I> pipeline input type
     * @param <O> first phase output type
     * @param name the non-blank first phase name
     * @param function the first transformation
     * @return a new one-phase pipeline
     * @throws NullPointerException if {@code name} or {@code function} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static <I, O> Pipeline<I, O> start(@NotNull final String name,
                                              @NotNull final PhaseFunction<? super I, ? extends O> function) {
        return start(Phase.of(name, function));
    }

    /**
     * Appends an existing descriptor whose input accepts the current output type.
     *
     * @param <N> new pipeline output type
     * @param next the phase to append
     * @return a new pipeline with {@code next} last
     * @throws NullPointerException if {@code next} is {@code null}
     * @throws IllegalArgumentException if its name already exists in the chain
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public <N> Pipeline<I, N> then(@NotNull final Phase<? super O, ? extends N> next) {
        Objects.requireNonNull(next, "next");
        if (this.nameSet.contains(next.name())) {
            throw duplicateName(next.name());
        }
        final Phase<?, ?>[] copiedPhases = Arrays.copyOf(this.phases, this.phases.length + 1);
        copiedPhases[this.phases.length] = next;
        final List<String> copiedNames = new java.util.ArrayList<>(this.names.size() + 1);
        copiedNames.addAll(this.names);
        copiedNames.add(next.name());
        final Set<String> copiedNameSet = new HashSet<>(this.nameSet);
        copiedNameSet.add(next.name());
        return new Pipeline<>(copiedPhases, List.copyOf(copiedNames), Set.copyOf(copiedNameSet));
    }

    /**
     * Appends a whole-input phase using the stop-on-error default.
     *
     * @param <N> new pipeline output type
     * @param name the non-blank unique phase name
     * @param function the transformation accepting the current output
     * @return a new pipeline with the phase last
     * @throws NullPointerException if {@code name} or {@code function} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank or already present
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public <N> Pipeline<I, N> then(@NotNull final String name,
                                   @NotNull final PhaseFunction<? super O, ? extends N> function) {
        return this.then(Phase.of(name, function));
    }

    /**
     * Appends a whole-input phase with an explicit successful-phase error policy.
     *
     * @param <N> new pipeline output type
     * @param name the non-blank unique phase name
     * @param policy the phase's error policy
     * @param function the transformation accepting the current output
     * @return a new pipeline with the phase last
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank or already present
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public <N> Pipeline<I, N> then(@NotNull final String name, @NotNull final ErrorPolicy policy,
                                   @NotNull final PhaseFunction<? super O, ? extends N> function) {
        Objects.requireNonNull(policy, "policy");
        return this.then(Phase.of(name, function).withErrorPolicy(policy));
    }

    /**
     * Returns phase names in execution order without allocation.
     *
     * @return the pre-built unmodifiable name list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> phaseNames() {
        return this.names;
    }

    /**
     * Runs the chain with owned diagnostics and no cancellation, listeners or dumps.
     *
     * @param input the non-null first phase input
     * @return the immutable terminal result
     * @throws NullPointerException if {@code input} is {@code null}
     * @throws VirtualMachineError if a phase, dumper or listener raises one
     */
    @NotNull
    @Blocking
    public PipelineResult<O> run(@NotNull final I input) {
        return this.run(input, RunOptions.defaults());
    }

    /**
     * Runs the chain synchronously with explicit immutable options.
     *
     * <p>Dump requests are validated in their registration order before a collector is created or any callback runs.
     * A supplied collector must be an open root collector. Unexpected phase failures are represented in the result;
     * collector sink failures propagate because a throwing sink violates the collector contract.
     *
     * @param input the non-null first phase input
     * @param options the immutable run settings
     * @return the immutable terminal result
     * @throws NullPointerException if {@code input} or {@code options} is {@code null}
     * @throws IllegalArgumentException if a requested dump names no phase
     * @throws IllegalStateException if a requested phase has no dumper or a supplied collector is finished or joined
     * @throws VirtualMachineError if a phase, dumper or listener raises one
     */
    @NotNull
    @Blocking
    public PipelineResult<O> run(@NotNull final I input, @NotNull final RunOptions options) {
        return PipelineRunner.run(this.phases, this.names, this.nameSet, input, options);
    }

    /**
     * Returns a bounded ordered summary without rendering phase callbacks.
     *
     * @return a string in the form {@code Pipeline[phases=[lex, parse, check]]}
     */
    @NotNull
    @Override
    public String toString() {
        return "Pipeline[phases=" + this.names + "]";
    }

    /**
     * Creates the stable duplicate-name exception used by every append overload.
     *
     * @param name the duplicate name
     * @return a new actionable argument exception
     */
    @NotNull
    private static IllegalArgumentException duplicateName(@NotNull final String name) {
        return new IllegalArgumentException("a phase named \"" + name + "\" already exists in this pipeline");
    }
}
