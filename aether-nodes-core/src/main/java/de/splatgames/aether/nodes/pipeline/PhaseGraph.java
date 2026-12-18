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
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Represents an immutable validated graph of artifact-producing phases.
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
 * <p>Validation rejects an unresolved requirement before any run starts:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=graphValidation :
 * final ArtifactKey<String> missing = ArtifactKey.of("missing");
 * final ArtifactKey<Integer> output = ArtifactKey.of("output");
 * final GraphPhase consume = GraphPhase.builder("consume")
 *         .requires(missing)
 *         .produces(output)
 *         .action(context -> context.produce(output, context.require(missing).length()))
 *         .build();
 * try {
 *     final PhaseGraph graph = PhaseGraph.builder().add(consume).build();
 *     return graph.toString();
 * } catch (final IllegalStateException exception) {
 *     return exception.getMessage();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Execution</h2>
 * Build validation assigns every required artifact to one producer or declared seed and rejects cycles. Execution is
 * sequential in a precomputed topological order. When several phases are ready, their builder insertion order breaks
 * the tie. Per-unit phases may fan their elements out through the executor in {@link RunOptions}; graph phases
 * themselves never run concurrently.
 *
 * <p>A run validates dump requests and required seed values before creating diagnostics or invoking callbacks. On
 * completion, the output contains declared seeds followed by every product. Unsuccessful runs expose no partial
 * artifact set, and {@link PipelineResult#failedInput()} is always null.
 *
 * <h2>Validation and cost</h2>
 * A build rejects duplicate phase names, duplicate producers, keys that are both seeds and products, unresolved
 * requirements and cycles, in that order. For N phases, K keys and E requirement edges, validation takes
 * O(N + K + (N + E) log N) time and O(N + K + E) space. {@link #order()} is precomputed and constant-time.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and may be run concurrently. Each run has independent mutable state unless callers
 * deliberately share collaborators through options. Builders are mutable, reusable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GraphPhase
 * @see ArtifactSet
 */
public final class PhaseGraph {

    /**
     * Immutable execution-order descriptor array.
     */
    @NotNull
    private final GraphPhase[] executionOrder;

    /**
     * Pre-built execution-order names.
     */
    @NotNull
    private final List<String> orderNames;

    /**
     * Name membership used for dump validation.
     */
    @NotNull
    private final Set<String> nameSet;

    /**
     * Declared seed identities in declaration order.
     */
    @NotNull
    private final List<ArtifactKey<?>> seedKeys;

    /**
     * Stores one prevalidated immutable graph.
     *
     * @param executionOrder the independent topological-order array
     * @param orderNames the immutable topological-order names
     * @param nameSet the independent phase-name set
     * @param seedKeys the immutable seed declaration order
     */
    private PhaseGraph(@NotNull final GraphPhase[] executionOrder,
                       @NotNull final List<String> orderNames,
                       @NotNull final Set<String> nameSet,
                       @NotNull final List<ArtifactKey<?>> seedKeys) {
        this.executionOrder = executionOrder.clone();
        this.orderNames = List.copyOf(orderNames);
        this.nameSet = Set.copyOf(nameSet);
        this.seedKeys = List.copyOf(seedKeys);
    }

    /**
     * Creates an empty reusable graph builder.
     *
     * @return a new builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns phase names in deterministic topological execution order.
     *
     * <p>The pre-built list is returned in O(1) time.
     *
     * @return the pre-built unmodifiable name list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> order() {
        return this.orderNames;
    }

    /**
     * Returns declared seed keys in declaration order.
     *
     * @return the pre-built unmodifiable seed list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ArtifactKey<?>> seeds() {
        return this.seedKeys;
    }

    /**
     * Runs all graph phases synchronously with explicit immutable options.
     *
     * <p>Requested dumps are validated before declared seeds, and both precede collector creation. Every declared seed
     * must have a non-null value supplied through {@link RunOptions#withSeed(ArtifactKey, Object)}. Unexpected phase
     * failures are represented in the result; listener and dumper failures follow the same isolation policy as a
     * linear pipeline. Execution costs O(N + E + phase work), with O(requirements + products) graph overhead per phase.
     *
     * @param options the immutable run settings
     * @return the immutable terminal result, with an artifact set only on completion
     * @throws NullPointerException if {@code options} is {@code null}
     * @throws IllegalArgumentException if a dump names no phase or a declared seed has no supplied value
     * @throws IllegalStateException if a requested phase has no dumper or a supplied collector is finished or joined
     * @throws VirtualMachineError if a phase, dumper or listener raises one
     */
    @NotNull
    @Blocking
    public PipelineResult<ArtifactSet> run(@NotNull final RunOptions options) {
        Objects.requireNonNull(options, "options");
        return GraphRunner.run(
                this.executionOrder, this.orderNames, this.nameSet, this.seedKeys, options);
    }

    /**
     * Returns a bounded summary containing phase and seed names but no callbacks or artifact values.
     *
     * @return execution-order phase names and declaration-order seed names
     */
    @NotNull
    @Override
    public String toString() {
        return "PhaseGraph[phases=" + this.orderNames + ", seeds=" + namesOf(this.seedKeys) + "]";
    }

    /**
     * Renders stable seed names without exposing key implementation details.
     *
     * @param keys the ordered keys
     * @return the list-style name rendering
     */
    @NotNull
    private static String namesOf(@NotNull final List<ArtifactKey<?>> keys) {
        final StringBuilder rendered = new StringBuilder("[");
        for (int index = 0; index < keys.size(); index++) {
            if (index > 0) {
                rendered.append(", ");
            }
            rendered.append(keys.get(index).name());
        }
        return rendered.append(']').toString();
    }

    /**
     * Collects seeds and phases before validating and precomputing execution order.
     *
     * <p>Repeated seed identities are idempotent. Phases append, and their insertion index is the stable topological
     * tie-breaker. Each {@link #build()} snapshots the current entries, leaving the builder reusable. Instances are
     * mutable, confined to one thread and not thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see PhaseGraph#builder()
     */
    public static final class Builder {

        /**
         * Mutable seed identities in declaration order.
         */
        @NotNull
        private final Set<ArtifactKey<?>> seeds = new LinkedHashSet<>();

        /**
         * Mutable phase descriptors in insertion order.
         */
        @NotNull
        private final List<GraphPhase> phases = new ArrayList<>();

        /**
         * Creates an empty graph builder.
         */
        public Builder() {
        }

        /**
         * Declares a run seed identity if it has not already been declared.
         *
         * <p>Insertion is expected O(1) and retains the first declaration position.
         *
         * @param key the seed key
         * @return this builder
         * @throws NullPointerException if {@code key} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder seed(@NotNull final ArtifactKey<?> key) {
            this.seeds.add(Objects.requireNonNull(key, "key"));
            return this;
        }

        /**
         * Appends one phase whose insertion index participates in ordering.
         *
         * <p>Appending takes amortized O(1) time.
         *
         * @param phase the immutable phase descriptor
         * @return this builder
         * @throws NullPointerException if {@code phase} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder add(@NotNull final GraphPhase phase) {
            this.phases.add(Objects.requireNonNull(phase, "phase"));
            return this;
        }

        /**
         * Validates and snapshots one independent graph.
         *
         * <p>For N phases, K keys and E requirement edges, validation takes O(N + K + (N + E) log N) time and
         * O(N + K + E) temporary space.
         *
         * @return a new immutable graph with precomputed execution order
         * @throws IllegalStateException if names or producers conflict, a seed is produced, a requirement is
         *         unresolved, or the graph contains a cycle
         */
        @NotNull
        @CheckReturnValue
        public PhaseGraph build() {
            final GraphPhase[] phaseArray = this.phases.toArray(new GraphPhase[0]);
            final Set<String> names = validateNames(phaseArray);
            final Map<ArtifactKey<?>, Integer> producers = validateProducers(phaseArray);
            validateSeeds(phaseArray, this.seeds, producers);
            final Adjacency adjacency = buildAdjacency(phaseArray, this.seeds, producers);
            final int[] order = topologicalOrder(phaseArray, adjacency);
            final GraphPhase[] executionOrder = new GraphPhase[order.length];
            final List<String> orderNames = new ArrayList<>(order.length);
            for (int index = 0; index < order.length; index++) {
                executionOrder[index] = phaseArray[order[index]];
                orderNames.add(executionOrder[index].name());
            }
            return new PhaseGraph(executionOrder, orderNames, names, List.copyOf(this.seeds));
        }

        /**
         * Rejects the first duplicate name in insertion order.
         *
         * @param phases the builder snapshot
         * @return the independent validated name set
         * @throws IllegalStateException if a name repeats
         */
        @NotNull
        private static Set<String> validateNames(@NotNull final GraphPhase[] phases) {
            final Set<String> names = new LinkedHashSet<>();
            for (final GraphPhase phase : phases) {
                if (!names.add(phase.name())) {
                    throw new IllegalStateException("a phase named \"" + phase.name()
                            + "\" already exists in this graph");
                }
            }
            return names;
        }

        /**
         * Builds the identity-keyed producer index and rejects its first conflict.
         *
         * @param phases the builder snapshot
         * @return artifact producer indices in phase and declaration order
         * @throws IllegalStateException if two phases produce the same key identity
         */
        @NotNull
        private static Map<ArtifactKey<?>, Integer> validateProducers(@NotNull final GraphPhase[] phases) {
            final Map<ArtifactKey<?>, Integer> producers = new LinkedHashMap<>();
            for (int phaseIndex = 0; phaseIndex < phases.length; phaseIndex++) {
                final GraphPhase phase = phases[phaseIndex];
                for (final ArtifactKey<?> key : phase.produces()) {
                    final Integer previous = producers.putIfAbsent(key, phaseIndex);
                    if (previous != null) {
                        throw new IllegalStateException("artifact \"" + key.name() + "\" is produced by both phase \""
                                + phases[previous].name() + "\" and phase \"" + phase.name() + "\"");
                    }
                }
            }
            return producers;
        }

        /**
         * Rejects a declared seed that also has a producer.
         *
         * @param phases the builder snapshot
         * @param seeds the ordered seed declarations
         * @param producers the validated producer index
         * @throws IllegalStateException if a seed is produced by a phase
         */
        private static void validateSeeds(@NotNull final GraphPhase[] phases,
                                          @NotNull final Set<ArtifactKey<?>> seeds,
                                          @NotNull final Map<ArtifactKey<?>, Integer> producers) {
            for (final ArtifactKey<?> seed : seeds) {
                final Integer producer = producers.get(seed);
                if (producer != null) {
                    throw new IllegalStateException("artifact \"" + seed.name()
                            + "\" is declared as a seed and produced by phase \""
                            + phases[producer].name() + "\"");
                }
            }
        }

        /**
         * Resolves every requirement and stores producer-to-consumer edges in compact arrays.
         *
         * @param phases the builder snapshot
         * @param seeds the ordered seed declarations
         * @param producers the validated producer index
         * @return immutable adjacency and indegree arrays
         * @throws IllegalStateException if a requirement has neither producer nor seed declaration
         */
        @NotNull
        private static Adjacency buildAdjacency(@NotNull final GraphPhase[] phases,
                                                @NotNull final Set<ArtifactKey<?>> seeds,
                                                @NotNull final Map<ArtifactKey<?>, Integer> producers) {
            final int[] outCounts = new int[phases.length];
            final int[] inDegree = new int[phases.length];
            int edgeCount = 0;
            for (int consumer = 0; consumer < phases.length; consumer++) {
                final GraphPhase phase = phases[consumer];
                for (final ArtifactKey<?> key : phase.requires()) {
                    final Integer producer = producers.get(key);
                    if (producer != null) {
                        outCounts[producer]++;
                        inDegree[consumer]++;
                        edgeCount++;
                    } else if (!seeds.contains(key)) {
                        throw new IllegalStateException("phase \"" + phase.name() + "\" requires artifact \""
                                + key.name() + "\", which no phase produces and no seed declares");
                    }
                }
            }
            final int[] edgeStart = new int[phases.length + 1];
            for (int index = 0; index < phases.length; index++) {
                edgeStart[index + 1] = edgeStart[index] + outCounts[index];
            }
            final int[] edgeTarget = new int[edgeCount];
            final int[] cursor = Arrays.copyOf(edgeStart, phases.length);
            for (int consumer = 0; consumer < phases.length; consumer++) {
                for (final ArtifactKey<?> key : phases[consumer].requires()) {
                    final Integer producer = producers.get(key);
                    if (producer != null) {
                        edgeTarget[cursor[producer]++] = consumer;
                    }
                }
            }
            return new Adjacency(edgeStart, edgeTarget, inDegree);
        }

        /**
         * Computes insertion-stable Kahn order and renders one cycle when nodes remain.
         *
         * @param phases the builder snapshot
         * @param adjacency the compact edge representation
         * @return producer-before-consumer phase indices
         * @throws IllegalStateException if the graph contains a cycle
         */
        @NotNull
        private static int[] topologicalOrder(@NotNull final GraphPhase[] phases,
                                              @NotNull final Adjacency adjacency) {
            final int[] inDegree = adjacency.inDegree().clone();
            final PriorityQueue<Integer> ready = new PriorityQueue<>();
            for (int index = 0; index < inDegree.length; index++) {
                if (inDegree[index] == 0) {
                    ready.add(index);
                }
            }
            final int[] order = new int[phases.length];
            final boolean[] emitted = new boolean[phases.length];
            int count = 0;
            while (!ready.isEmpty()) {
                final int phase = ready.remove();
                order[count] = phase;
                count++;
                emitted[phase] = true;
                for (int edge = adjacency.edgeStart()[phase];
                     edge < adjacency.edgeStart()[phase + 1]; edge++) {
                    final int target = adjacency.edgeTarget()[edge];
                    inDegree[target]--;
                    if (inDegree[target] == 0) {
                        ready.add(target);
                    }
                }
            }
            if (count != phases.length) {
                throw cycleException(phases, adjacency, emitted);
            }
            return order;
        }

        /**
         * Finds one deterministic cycle with an iterative colour-marking walk.
         *
         * @param phases the builder snapshot
         * @param adjacency the compact edge representation
         * @param emitted nodes already removed by Kahn's algorithm
         * @return an exception naming the first discovered cycle
         */
        @NotNull
        private static IllegalStateException cycleException(@NotNull final GraphPhase[] phases,
                                                            @NotNull final Adjacency adjacency,
                                                            @NotNull final boolean[] emitted) {
            final int[] colour = new int[phases.length];
            final int[] stackNodes = new int[phases.length];
            final int[] stackEdges = new int[phases.length];
            for (int start = 0; start < phases.length; start++) {
                if (emitted[start] || colour[start] != 0) {
                    continue;
                }
                int depth = 0;
                stackNodes[0] = start;
                stackEdges[0] = adjacency.edgeStart()[start];
                colour[start] = 1;
                while (depth >= 0) {
                    final int node = stackNodes[depth];
                    int edge = stackEdges[depth];
                    while (edge < adjacency.edgeStart()[node + 1]
                            && emitted[adjacency.edgeTarget()[edge]]) {
                        edge++;
                    }
                    if (edge >= adjacency.edgeStart()[node + 1]) {
                        colour[node] = 2;
                        depth--;
                        continue;
                    }
                    stackEdges[depth] = edge + 1;
                    final int target = adjacency.edgeTarget()[edge];
                    if (colour[target] == 0) {
                        depth++;
                        stackNodes[depth] = target;
                        stackEdges[depth] = adjacency.edgeStart()[target];
                        colour[target] = 1;
                    } else if (colour[target] == 1) {
                        int first = 0;
                        while (stackNodes[first] != target) {
                            first++;
                        }
                        final StringBuilder rendered = new StringBuilder("the phase graph contains a cycle: ");
                        for (int index = first; index <= depth; index++) {
                            if (index > first) {
                                rendered.append(" -> ");
                            }
                            rendered.append(phases[stackNodes[index]].name());
                        }
                        rendered.append(" -> ").append(phases[target].name());
                        return new IllegalStateException(rendered.toString());
                    }
                }
            }
            return new IllegalStateException("the phase graph contains a cycle");
        }

        /**
         * Holds compact graph arrays confined to one graph build.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        private static final class Adjacency {

            /**
             * Start offset per producer, plus one sentinel.
             */
            @NotNull
            private final int[] edgeStart;

            /**
             * Consumer index per edge.
             */
            @NotNull
            private final int[] edgeTarget;

            /**
             * Incoming edge count per phase.
             */
            @NotNull
            private final int[] inDegree;

            /**
             * Defensively copies graph arrays used throughout validation.
             *
             * @param edgeStart start offset per producer, plus one sentinel
             * @param edgeTarget consumer index per edge
             * @param inDegree incoming edge count per phase
             * @throws NullPointerException if an array is {@code null}
             */
            private Adjacency(@NotNull final int[] edgeStart,
                              @NotNull final int[] edgeTarget,
                              @NotNull final int[] inDegree) {
                this.edgeStart = Objects.requireNonNull(edgeStart, "edgeStart").clone();
                this.edgeTarget = Objects.requireNonNull(edgeTarget, "edgeTarget").clone();
                this.inDegree = Objects.requireNonNull(inDegree, "inDegree").clone();
            }

            /**
             * Returns the internal build-local start offsets.
             *
             * @return the mutable array confined to this build
             */
            @NotNull
            private int[] edgeStart() {
                return this.edgeStart;
            }

            /**
             * Returns the internal build-local edge targets.
             *
             * @return the mutable array confined to this build
             */
            @NotNull
            private int[] edgeTarget() {
                return this.edgeTarget;
            }

            /**
             * Returns the internal build-local indegree values.
             *
             * @return the mutable array confined to this build
             */
            @NotNull
            private int[] inDegree() {
                return this.inDegree;
            }
        }
    }
}
