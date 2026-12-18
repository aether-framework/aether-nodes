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

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Describes one immutable node in an artifact-key graph.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=graphRun :
 * final ArtifactKey<String> source = ArtifactKey.of("source");
 * final ArtifactKey<List<String>> words = ArtifactKey.of("words");
 * final ArtifactKey<Integer> count = ArtifactKey.of("count");
 * final GraphPhase tokenize = GraphPhase.builder("tokenize")
 *         .requires(source)
 *         .produces(words)
 *         .action(context -> context.produce(words, List.of(context.require(source).split("\\s+"))))
 *         .build();
 * final GraphPhase measure = GraphPhase.builder("measure")
 *         .requires(words)
 *         .produces(count)
 *         .action(context -> context.produce(count, context.require(words).size()))
 *         .build();
 * final PhaseGraph graph = PhaseGraph.builder()
 *         .seed(source)
 *         .add(measure)
 *         .add(tokenize)
 *         .build();
 * final PipelineResult<ArtifactSet> result = graph.run(
 *         RunOptions.defaults().withSeed(source, "alpha beta gamma"));
 * final ArtifactSet artifacts = result.outputOrThrow();
 * return artifacts.get(count) + ":"
 *         + artifacts.keys().stream().map(ArtifactKey::name).toList();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * A whole-input phase declares every key it reads and every key it publishes. Its action runs once and must publish
 * each declared product exactly once. A per-unit phase created by {@link #forEach(String, ArtifactKey, ArtifactKey,
 * PhaseFunction)} reads one list artifact and publishes one unmodifiable result list in element order. Requirements,
 * products and dumpers preserve declaration order.
 *
 * <p>Builders default to {@link ErrorPolicy#STOP_ON_ERROR}. A phase cannot require and produce the same key identity,
 * must produce at least one artifact, and may register dumpers only for products. Equality remains object identity.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe when actions, unit functions and dumpers honour their own contracts. A
 * builder is mutable, reusable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PhaseGraph
 * @see Builder
 */
public final class GraphPhase {

    /**
     * Non-blank phase name preserved verbatim.
     */
    @NotNull
    private final String name;

    /**
     * Whole-input action, non-null exactly for whole-input phases.
     */
    @Nullable
    private final PhaseAction action;

    /**
     * Element function, non-null exactly for per-unit phases.
     */
    @Nullable
    private final PhaseFunction<?, ?> unitFunction;

    /**
     * Input list key for a per-unit phase.
     */
    @Nullable
    private final ArtifactKey<?> unitInput;

    /**
     * Output list key for a per-unit phase.
     */
    @Nullable
    private final ArtifactKey<?> unitOutput;

    /**
     * Immutable requirements in declaration order.
     */
    @NotNull
    private final Set<ArtifactKey<?>> requires;

    /**
     * Immutable products in declaration order.
     */
    @NotNull
    private final Set<ArtifactKey<?>> produces;

    /**
     * Immutable product dumpers in registration order.
     */
    @NotNull
    private final Map<ArtifactKey<?>, ArtifactDumper<?>> dumpers;

    /**
     * Error-count policy applied after successful execution.
     */
    @NotNull
    private final ErrorPolicy errorPolicy;

    /**
     * Stores one validated immutable graph-phase descriptor.
     *
     * @param name the validated phase name
     * @param action the whole-input action, or {@code null}
     * @param unitFunction the per-unit function, or {@code null}
     * @param unitInput the per-unit input key, or {@code null}
     * @param unitOutput the per-unit output key, or {@code null}
     * @param requires the ordered requirements
     * @param produces the ordered products
     * @param dumpers the ordered product dumpers
     * @param errorPolicy the successful-phase error policy
     * @throws IllegalStateException if the execution-mode fields are inconsistent
     */
    private GraphPhase(@NotNull final String name,
                       @Nullable final PhaseAction action,
                       @Nullable final PhaseFunction<?, ?> unitFunction,
                       @Nullable final ArtifactKey<?> unitInput,
                       @Nullable final ArtifactKey<?> unitOutput,
                       @NotNull final Set<ArtifactKey<?>> requires,
                       @NotNull final Set<ArtifactKey<?>> produces,
                       @NotNull final Map<ArtifactKey<?>, ArtifactDumper<?>> dumpers,
                       @NotNull final ErrorPolicy errorPolicy) {
        final boolean wholeInput = action != null && unitFunction == null && unitInput == null && unitOutput == null;
        final boolean perUnit = action == null && unitFunction != null && unitInput != null && unitOutput != null;
        if (!wholeInput && !perUnit) {
            throw new IllegalStateException("graph phase execution mode is inconsistent");
        }
        this.name = name;
        this.action = action;
        this.unitFunction = unitFunction;
        this.unitInput = unitInput;
        this.unitOutput = unitOutput;
        this.requires = Collections.unmodifiableSet(new LinkedHashSet<>(requires));
        this.produces = Collections.unmodifiableSet(new LinkedHashSet<>(produces));
        this.dumpers = Collections.unmodifiableMap(new LinkedHashMap<>(dumpers));
        this.errorPolicy = errorPolicy;
    }

    /**
     * Creates a reusable builder for one whole-input phase.
     *
     * @param name the non-blank name preserved verbatim
     * @return a new builder using the stop-on-error default
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Builder builder(@NotNull final String name) {
        validateName(name);
        return new Builder(name);
    }

    /**
     * Creates a phase that transforms each element of one list artifact into another list artifact.
     *
     * <p>The input and output keys are declared as the sole requirement and product. The function uses the
     * stop-on-error default, has no dumper, and produces an unmodifiable list in input element order. Without external
     * cancellation, the lowest input index among callback failures is selected independently of scheduling. A failure
     * requests cancellation only from higher-index callbacks. With external cancellation, a captured
     * {@link VirtualMachineError} has highest precedence. Otherwise, cancellation retains higher precedence. Each run
     * has {@code O(n)} framework
     * overhead for {@code n} already-materialized input elements, in addition to unit work.
     *
     * @param <U> input element type
     * @param <R> result element type
     * @param name the non-blank phase name
     * @param in the required input-list key
     * @param out the produced output-list key
     * @param function the per-element transformation
     * @return a new immutable per-unit descriptor
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank or {@code in} and {@code out} are the same key
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    @SuppressWarnings("ReferenceEquality") // ArtifactKey equality is deliberately identity-based.
    public static <U, R> GraphPhase forEach(@NotNull final String name,
            @NotNull final ArtifactKey<List<U>> in,
            @NotNull final ArtifactKey<List<R>> out,
            @NotNull final PhaseFunction<? super U, ? extends R> function) {
        validateName(name);
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(function, "function");
        if ((Object) in == out) {
            throw new IllegalArgumentException("phase \"" + name + "\" both requires and produces artifact \""
                    + in.name() + "\"");
        }
        return new GraphPhase(name, null, function, in, out,
                Set.of(in), Set.of(out), Map.of(), ErrorPolicy.STOP_ON_ERROR);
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
     * Returns required artifact identities in declaration order.
     *
     * @return the pre-built unmodifiable requirement set
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable Set<ArtifactKey<?>> requires() {
        return this.requires;
    }

    /**
     * Returns produced artifact identities in declaration order.
     *
     * @return the pre-built unmodifiable product set
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable Set<ArtifactKey<?>> produces() {
        return this.produces;
    }

    /**
     * Returns the policy applied after successful phase execution.
     *
     * @return the configured policy
     */
    @NotNull
    @Contract(pure = true)
    public ErrorPolicy errorPolicy() {
        return this.errorPolicy;
    }

    /**
     * Reports whether execution applies a function separately to list elements.
     *
     * @return {@code true} exactly for descriptors created by {@link #forEach(String, ArtifactKey, ArtifactKey,
     *         PhaseFunction)}
     */
    @Contract(pure = true)
    public boolean isPerUnit() {
        return this.unitFunction != null;
    }

    /**
     * Returns the whole-input action for the graph runner.
     *
     * @return the action, or {@code null} for a per-unit phase
     */
    @Nullable
    @Contract(pure = true)
    PhaseAction action() {
        return this.action;
    }

    /**
     * Returns the per-unit function for the graph runner.
     *
     * @return the function, or {@code null} for a whole-input phase
     */
    @Nullable
    @Contract(pure = true)
    PhaseFunction<?, ?> unitFunction() {
        return this.unitFunction;
    }

    /**
     * Returns the per-unit input key for the graph runner.
     *
     * @return the input key, or {@code null} for a whole-input phase
     */
    @Nullable
    @Contract(pure = true)
    ArtifactKey<?> unitInput() {
        return this.unitInput;
    }

    /**
     * Returns the per-unit output key for the graph runner.
     *
     * @return the output key, or {@code null} for a whole-input phase
     */
    @Nullable
    @Contract(pure = true)
    ArtifactKey<?> unitOutput() {
        return this.unitOutput;
    }

    /**
     * Returns product dumpers in registration order for the graph runner.
     *
     * @return the immutable dumper map
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    Map<ArtifactKey<?>, ArtifactDumper<?>> dumpers() {
        return this.dumpers;
    }

    /**
     * Returns a bounded summary containing artifact names but no callback or value rendering.
     *
     * @return the name, requirements, products and error policy
     */
    @NotNull
    @Override
    public String toString() {
        return "GraphPhase[name=" + this.name + ", requires=" + namesOf(this.requires)
                + ", produces=" + namesOf(this.produces) + ", policy=" + this.errorPolicy + "]";
    }

    /**
     * Validates a phase name shared by both construction paths.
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

    /**
     * Renders ordered artifact names without exposing key implementation details.
     *
     * @param keys the ordered keys
     * @return the list-style name rendering
     */
    @NotNull
    private static String namesOf(@NotNull final Iterable<ArtifactKey<?>> keys) {
        final StringBuilder rendered = new StringBuilder("[");
        boolean first = true;
        for (final ArtifactKey<?> key : keys) {
            if (!first) {
                rendered.append(", ");
            }
            rendered.append(key.name());
            first = false;
        }
        return rendered.append(']').toString();
    }

    /**
     * Builds independent whole-input graph-phase descriptors.
     *
     * <p>Requirements, products and dumpers preserve first registration order. Repeating a key is idempotent; replacing
     * a dumper or action retains its registration position. Each {@link #build()} call snapshots current state, so the
     * builder remains reusable. Instances are mutable, confined to one thread and not thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see GraphPhase#builder(String)
     */
    public static final class Builder {

        /**
         * Validated phase name fixed for the builder lifetime.
         */
        @NotNull
        private final String name;

        /**
         * Mutable ordered requirement identities.
         */
        @NotNull
        private final Set<ArtifactKey<?>> requires = new LinkedHashSet<>();

        /**
         * Mutable ordered product identities.
         */
        @NotNull
        private final Set<ArtifactKey<?>> produces = new LinkedHashSet<>();

        /**
         * Mutable ordered dumper registrations.
         */
        @NotNull
        private final Map<ArtifactKey<?>, ArtifactDumper<?>> dumpers = new LinkedHashMap<>();

        /**
         * Successful-phase policy, initially stop-on-error.
         */
        @NotNull
        private ErrorPolicy errorPolicy = ErrorPolicy.STOP_ON_ERROR;

        /**
         * Replaceable whole-input action.
         */
        @Nullable
        private PhaseAction action;

        /**
         * Creates one builder after public name validation.
         *
         * @param name the validated name
         */
        private Builder(@NotNull final String name) {
            this.name = name;
        }

        /**
         * Adds requirement identities in argument order.
         *
         * <p>A call takes O(k) expected time for k supplied keys.
         *
         * @param keys the keys to add; repeated identities are ignored
         * @return this builder
         * @throws NullPointerException if {@code keys} or an indexed element is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder requires(@NotNull final ArtifactKey<?>... keys) {
            addKeys(this.requires, keys);
            return this;
        }

        /**
         * Adds product identities in argument order.
         *
         * <p>A call takes O(k) expected time for k supplied keys.
         *
         * @param keys the keys to add; repeated identities are ignored
         * @return this builder
         * @throws NullPointerException if {@code keys} or an indexed element is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder produces(@NotNull final ArtifactKey<?>... keys) {
            addKeys(this.produces, keys);
            return this;
        }

        /**
         * Replaces the policy applied after successful execution.
         *
         * @param policy the replacement policy
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder errorPolicy(@NotNull final ErrorPolicy policy) {
            this.errorPolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Registers or replaces the dumper for one produced key.
         *
         * @param <T> artifact type
         * @param key the produced key
         * @param dumper the serializer for that artifact
         * @return this builder
         * @throws NullPointerException if {@code key} or {@code dumper} is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public <T> Builder dumper(@NotNull final ArtifactKey<T> key,
                                  @NotNull final ArtifactDumper<? super T> dumper) {
            this.dumpers.put(Objects.requireNonNull(key, "key"), Objects.requireNonNull(dumper, "dumper"));
            return this;
        }

        /**
         * Sets or replaces the whole-input action.
         *
         * @param action the action to invoke
         * @return this builder
         * @throws NullPointerException if {@code action} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder action(@NotNull final PhaseAction action) {
            this.action = Objects.requireNonNull(action, "action");
            return this;
        }

        /**
         * Validates and snapshots one independent phase descriptor.
         *
         * <p>Validation and copying take O(R + P + D) time for requirements, products and dumpers.
         *
         * @return a new immutable descriptor
         * @throws IllegalStateException if no action is set, no product is declared, a key is both required and
         *         produced, or a dumper belongs to no product
         */
        @NotNull
        @CheckReturnValue
        public GraphPhase build() {
            if (this.action == null) {
                throw new IllegalStateException("phase \"" + this.name
                        + "\" has no action; call action(...) or use GraphPhase.forEach");
            }
            if (this.produces.isEmpty()) {
                throw new IllegalStateException("phase \"" + this.name
                        + "\" produces nothing; declare at least one artifact with produces(...)");
            }
            for (final ArtifactKey<?> key : this.requires) {
                if (this.produces.contains(key)) {
                    throw new IllegalStateException("phase \"" + this.name
                            + "\" both requires and produces artifact \"" + key.name() + "\"");
                }
            }
            for (final ArtifactKey<?> key : this.dumpers.keySet()) {
                if (!this.produces.contains(key)) {
                    throw new IllegalStateException("phase \"" + this.name + "\" has a dumper for artifact \""
                            + key.name() + "\", which it does not produce");
                }
            }
            return new GraphPhase(this.name, this.action, null, null, null,
                    this.requires, this.produces, this.dumpers, this.errorPolicy);
        }

        /**
         * Adds a null-checked key array to one ordered identity set.
         *
         * @param target the mutable target set
         * @param keys the candidate key array
         * @throws NullPointerException if {@code keys} or an indexed element is {@code null}
         */
        private static void addKeys(@NotNull final Set<ArtifactKey<?>> target,
                                    @NotNull final ArtifactKey<?>[] keys) {
            Objects.requireNonNull(keys, "keys");
            for (int index = 0; index < keys.length; index++) {
                target.add(Objects.requireNonNull(keys[index], "keys[" + index + "]"));
            }
        }
    }
}
