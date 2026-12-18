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

package de.splatgames.aether.nodes.pipeline.query;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Fuzzes bounded query graphs against an independent memoized reference walk.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryEvaluatorFuzzTest {

    /**
     * Maximum generated graph size.
     */
    private static final int MAX_NODES = 16;

    @FuzzTest
    @DisplayName("bounded query graphs match an independent memoized reference evaluation")
    void fuzzQueryGraph(@NotNull final FuzzedDataProvider data) {
        final int size = data.consumeInt(1, MAX_NODES);
        final int[][] dependencies = new int[size][];
        final boolean[] emits = new boolean[size];
        final boolean[] forks = new boolean[size];
        for (int node = 0; node < size; node++) {
            final int count = data.consumeInt(0, Math.min(size, 4));
            dependencies[node] = new int[count];
            for (int edge = 0; edge < count; edge++) {
                dependencies[node][edge] = data.consumeInt(0, size - 1);
            }
            emits[node] = data.consumeBoolean();
            forks[node] = data.consumeBoolean();
        }
        final int failureNode = data.consumeBoolean() ? data.consumeInt(0, size - 1) : -1;
        final int root = data.consumeInt(0, size - 1);
        final Accumulator<Integer> emitted = Accumulator.of("emitted");
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef.of("node", (context, key) -> {
            if (key == failureNode) {
                throw new IllegalArgumentException("generated failure " + key);
            }
            if (emits[key]) {
                context.accumulate(emitted, key);
            }
            int result = key;
            if (forks[key]) {
                final ArrayList<Integer> keys = new ArrayList<>(dependencies[key].length);
                for (final int dependency : dependencies[key]) {
                    keys.add(dependency);
                }
                for (final int value : context.forkAll(reference.get(), keys)) {
                    result += value;
                }
            } else {
                for (final int dependency : dependencies[key]) {
                    result += context.get(reference.get(), dependency);
                }
            }
            return result;
        });
        reference.set(query);
        final ReferenceResult expected = evaluateReference(root, dependencies, failureNode);
        final QueryEvaluator evaluator = QueryEvaluator.builder().maxDepth(128).build();

        if (expected.kind == ResultKind.VALUE) {
            assertThat(evaluator.get(query, root)).isEqualTo(expected.value);
            final List<Integer> expectedValues = accumulatedReference(root, dependencies, emits);
            final List<Integer> values = evaluator.accumulated(query, root, emitted);
            final long executions = evaluator.statistics().executions();
            final List<Integer> repeated = evaluator.accumulated(query, root, emitted);
            assertThat(values).containsExactlyElementsOf(expectedValues);
            assertThat(repeated).isEqualTo(values);
            assertThat(evaluator.get(query, root)).isEqualTo(expected.value);
            assertThat(evaluator.statistics().executions()).isEqualTo(executions).isLessThanOrEqualTo(size);
        } else if (expected.kind == ResultKind.CYCLE) {
            assertThatThrownBy(() -> evaluator.get(query, root)).isInstanceOf(QueryCycleException.class);
            assertThatThrownBy(() -> evaluator.get(query, root)).isInstanceOf(QueryCycleException.class);
        } else {
            assertThatThrownBy(() -> evaluator.get(query, root))
                    .isInstanceOf(QueryFailedException.class)
                    .hasRootCauseInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> evaluator.get(query, root)).isInstanceOf(QueryFailedException.class);
        }
        assertThat(evaluator.statistics().liveMemos()).isBetween(0L, (long) size);
    }

    @FuzzTest
    @DisplayName("fixpoint reachability equals an independent transitive closure for every entry")
    void fixpointReachabilityMatchesClosure(@NotNull final byte[] data) {
        final int[][] edges = decodeGraph(data);
        final AtomicReference<QueryDef<Integer, Set<Integer>>> reference = new AtomicReference<>();
        final QueryDef<Integer, Set<Integer>> reachability = QueryDef
                .<Integer, Set<Integer>>builder("reachability", (context, node) -> {
                    final TreeSet<Integer> result = new TreeSet<>();
                    result.add(node);
                    for (final int successor : edges[node]) {
                        result.addAll(context.get(reference.get(), successor));
                    }
                    return Collections.unmodifiableSortedSet(result);
                })
                .cycleStrategy(CycleStrategy.fixpoint(node -> Set.of(), QueryEvaluatorFuzzTest::union))
                .build();
        reference.set(reachability);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        for (int entry = 0; entry < edges.length; entry++) {
            assertThat(evaluator.get(reachability, entry))
                    .isEqualTo(transitiveClosure(entry, edges));
        }
    }

    @FuzzTest
    @DisplayName("fallback graphs return stable memoized values for every entry")
    void fallbackCyclesReturnStableValues(@NotNull final byte[] data) {
        final int[][] edges = decodeGraph(data);
        final boolean[] recovered = new boolean[edges.length];
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("sum", (context, node) -> {
                    int result = node;
                    for (final int successor : edges[node]) {
                        result += context.get(reference.get(), successor);
                    }
                    return result;
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> {
                    recovered[key] = true;
                    return -1;
                }))
                .build();
        reference.set(query);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        for (int entry = 0; entry < edges.length; entry++) {
            final int first = evaluator.get(query, entry);
            assertThat(evaluator.get(query, entry)).isEqualTo(first);
        }
        for (int node = 0; node < recovered.length; node++) {
            if (recovered[node]) {
                assertThat(evaluator.get(query, node)).isEqualTo(-1);
            }
        }
    }

    /**
     * Decodes up to eight adjacency bitmasks from a compact seed.
     *
     * <p>The first byte selects one through eight nodes. Each following byte is one row whose low bits identify
     * outgoing edges. Missing row bytes encode no edges, making the empty fuzz input a valid one-node graph.
     *
     * @param data the compact graph bytes
     * @return adjacency arrays with ascending unique targets
     */
    @NotNull
    private static int[][] decodeGraph(@NotNull final byte[] data) {
        final int size = data.length == 0 ? 1 : 1 + (Byte.toUnsignedInt(data[0]) & 7);
        final int[][] result = new int[size][];
        for (int node = 0; node < size; node++) {
            final int mask = node + 1 < data.length ? Byte.toUnsignedInt(data[node + 1]) : 0;
            final int count = Integer.bitCount(mask & ((1 << size) - 1));
            final int[] successors = new int[count];
            int index = 0;
            for (int target = 0; target < size; target++) {
                if ((mask & (1 << target)) != 0) {
                    successors[index] = target;
                    index++;
                }
            }
            result[node] = successors;
        }
        return result;
    }

    /**
     * Computes one entry's closure with an iterative independent graph walk.
     *
     * @param entry the starting node
     * @param edges adjacency arrays
     * @return the immutable sorted closure including the entry
     */
    @NotNull
    private static Set<Integer> transitiveClosure(final int entry, @NotNull final int[][] edges) {
        final boolean[] visited = new boolean[edges.length];
        final ArrayDeque<Integer> pending = new ArrayDeque<>();
        pending.add(entry);
        while (!pending.isEmpty()) {
            final int node = pending.removeLast();
            if (visited[node]) {
                continue;
            }
            visited[node] = true;
            for (final int successor : edges[node]) {
                pending.add(successor);
            }
        }
        final TreeSet<Integer> result = new TreeSet<>();
        for (int node = 0; node < visited.length; node++) {
            if (visited[node]) {
                result.add(node);
            }
        }
        return Collections.unmodifiableSortedSet(result);
    }

    /**
     * Returns an immutable sorted union used as the generated fixpoint join.
     *
     * @param left the previous assumption
     * @param right the provider result
     * @return the immutable sorted union
     */
    @NotNull
    private static Set<Integer> union(@NotNull final Set<Integer> left,
                                      @NotNull final Set<Integer> right) {
        final TreeSet<Integer> result = new TreeSet<>(left);
        result.addAll(right);
        return Collections.unmodifiableSortedSet(result);
    }

    /**
     * Replays emitted node ids in first-reachable dependency order.
     *
     * @param root the successful root node
     * @param dependencies adjacency arrays
     * @param emits whether each node emits its id before dependency reads
     * @return the exact distinct execution-ordered emissions
     */
    @NotNull
    private static List<Integer> accumulatedReference(final int root, @NotNull final int[][] dependencies,
                                                      @NotNull final boolean[] emits) {
        final ArrayList<Integer> values = new ArrayList<>();
        collect(root, dependencies, emits, new boolean[dependencies.length], values);
        return List.copyOf(values);
    }

    /**
     * Collects one first-reached node and its dependencies in provider execution order.
     *
     * @param node the node to enter
     * @param dependencies adjacency arrays
     * @param emits whether each node emits its id
     * @param visited identity-by-index visitation state
     * @param values ordered output accumulator
     */
    private static void collect(final int node, @NotNull final int[][] dependencies,
                                @NotNull final boolean[] emits, @NotNull final boolean[] visited,
                                @NotNull final List<Integer> values) {
        if (visited[node]) {
            return;
        }
        visited[node] = true;
        if (emits[node]) {
            values.add(node);
        }
        for (final int dependency : dependencies[node]) {
            collect(dependency, dependencies, emits, visited, values);
        }
    }

    /**
     * Evaluates one generated graph independently with tri-state DFS and explicit memo arrays.
     *
     * @param root the root node
     * @param dependencies adjacency arrays
     * @param failureNode the generated failing node, or {@code -1}
     * @return value, cycle or failure result
     */
    @NotNull
    private static ReferenceResult evaluateReference(final int root, @NotNull final int[][] dependencies,
                                                     final int failureNode) {
        final byte[] states = new byte[dependencies.length];
        final int[] values = new int[dependencies.length];
        return visit(root, dependencies, failureNode, states, values);
    }

    /**
     * Visits one bounded reference node recursively; generated depth is at most sixteen.
     *
     * @param node the node to visit
     * @param dependencies adjacency arrays
     * @param failureNode the generated failing node, or {@code -1}
     * @param states zero for unseen, one for running and two for memoized
     * @param values memoized integer values
     * @return value, cycle or failure result
     */
    @NotNull
    private static ReferenceResult visit(final int node, @NotNull final int[][] dependencies,
                                         final int failureNode, @NotNull final byte[] states,
                                         @NotNull final int[] values) {
        if (node == failureNode) {
            return new ReferenceResult(ResultKind.FAILURE, 0);
        }
        if (states[node] == 1) {
            return new ReferenceResult(ResultKind.CYCLE, 0);
        }
        if (states[node] == 2) {
            return new ReferenceResult(ResultKind.VALUE, values[node]);
        }
        states[node] = 1;
        int result = node;
        for (final int dependency : dependencies[node]) {
            final ReferenceResult child = visit(dependency, dependencies, failureNode, states, values);
            if (child.kind != ResultKind.VALUE) {
                states[node] = 0;
                return child;
            }
            result += child.value;
        }
        states[node] = 2;
        values[node] = result;
        return new ReferenceResult(ResultKind.VALUE, result);
    }

    /**
     * Classifies independent reference outcomes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum ResultKind {
        /**
         * Successful memoized value.
         */
        VALUE,
        /**
         * Back-edge into one running node.
         */
        CYCLE,
        /**
         * Generated provider failure.
         */
        FAILURE
    }

    /**
     * Carries one independent reference outcome.
     *
     * @param kind the outcome class
     * @param value the successful value, or zero otherwise
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ReferenceResult(@NotNull ResultKind kind, int value) {
    }
}
