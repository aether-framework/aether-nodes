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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Finds strongly connected components over dense integer nodes with an explicit Tarjan call stack.
 *
 * <p>The algorithm performs linear work in nodes plus edges, uses no input-shaped Java recursion, and polls
 * cancellation
 * after every 1,024 newly visited nodes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StronglyConnected {

    /**
     * Cancellation polling mask for 1,024-node intervals.
     */
    private static final int CANCELLATION_MASK = 1023;

    /**
     * Prevents construction of the graph algorithm.
     */
    private StronglyConnected() {
    }

    /**
     * Computes components in Tarjan completion order.
     *
     * @param edges outgoing dense node ids for each node
     * @param cancellation cancellation token
     * @return immutable list of newly allocated component arrays
     * @throws NullPointerException if an argument or edge array is {@code null}
     * @throws IllegalArgumentException if an edge target is outside the dense node range
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    @Unmodifiable
    static List<int[]> find(@NotNull final List<int[]> edges,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(edges, "edges");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final int nodeCount = edges.size();
        final int[] index = new int[nodeCount];
        Arrays.fill(index, -1);
        final int[] low = new int[nodeCount];
        final boolean[] onStack = new boolean[nodeCount];
        final int[] tarjan = new int[nodeCount];
        int tarjanSize = 0;
        final int[] calls = new int[nodeCount];
        final int[] nextEdge = new int[nodeCount];
        int callSize = 0;
        int nextIndex = 0;
        int visited = 0;
        final List<int[]> components = new ArrayList<>();

        for (int root = 0; root < nodeCount; root++) {
            if (index[root] >= 0) {
                continue;
            }
            calls[callSize] = root;
            nextEdge[callSize] = 0;
            callSize++;
            index[root] = nextIndex;
            low[root] = nextIndex;
            nextIndex++;
            tarjan[tarjanSize++] = root;
            onStack[root] = true;
            visited++;
            if ((visited & CANCELLATION_MASK) == 0) {
                cancellation.checkCancelled();
            }

            while (callSize > 0) {
                final int frame = callSize - 1;
                final int node = calls[frame];
                final int[] outgoing = Objects.requireNonNull(edges.get(node), "edge array");
                if (nextEdge[frame] < outgoing.length) {
                    final int target = outgoing[nextEdge[frame]++];
                    if (target < 0 || target >= nodeCount) {
                        throw new IllegalArgumentException("edge target outside graph: " + target);
                    }
                    if (index[target] < 0) {
                        calls[callSize] = target;
                        nextEdge[callSize] = 0;
                        callSize++;
                        index[target] = nextIndex;
                        low[target] = nextIndex;
                        nextIndex++;
                        tarjan[tarjanSize++] = target;
                        onStack[target] = true;
                        visited++;
                        if ((visited & CANCELLATION_MASK) == 0) {
                            cancellation.checkCancelled();
                        }
                    } else if (onStack[target]) {
                        low[node] = Math.min(low[node], index[target]);
                    }
                    continue;
                }

                callSize--;
                if (callSize > 0) {
                    final int parent = calls[callSize - 1];
                    low[parent] = Math.min(low[parent], low[node]);
                }
                if (low[node] == index[node]) {
                    int count = 0;
                    for (int position = tarjanSize - 1; position >= 0; position--) {
                        count++;
                        if (tarjan[position] == node) {
                            break;
                        }
                    }
                    final int[] component = new int[count];
                    for (int position = 0; position < count; position++) {
                        final int member = tarjan[--tarjanSize];
                        onStack[member] = false;
                        component[position] = member;
                    }
                    components.add(component);
                }
            }
        }
        cancellation.checkCancelled();
        return List.copyOf(components);
    }
}
