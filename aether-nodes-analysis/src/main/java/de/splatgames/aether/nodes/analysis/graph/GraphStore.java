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

package de.splatgames.aether.nodes.analysis.graph;

import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;

/**
 * Stores frozen scope-graph edges in CSR order beside the shared declaration index.
 *
 * <p>Two stable counting sorts order edges by source scope, label ordinal and original insertion order. Static edges
 * precede resolved deferred edges, so that order also defines the public target and DOT order.
 *
 * @param <S> the declaration symbol type
 * @param <L> the edge-label enum
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GraphStore<S extends Symbol, L extends Enum<L>> {

    /**
     * First edge index for each scope and the terminal total.
     */
    @NotNull
    private final int[] edgeStart;

    /**
     * Label ordinals in CSR order.
     */
    @NotNull
    private final int[] edgeLabel;

    /**
     * Target scope indices in CSR order.
     */
    @NotNull
    private final int[] edgeTarget;

    /**
     * Cached scope identifiers shared by every public view.
     */
    @NotNull
    private final ScopeId[] scopeIds;

    /**
     * Enum constants in ordinal order.
     */
    @NotNull
    private final Object[] labels;

    /**
     * Frozen declarations shared by snapshots and the final graph.
     */
    @NotNull
    private final DeclarationIndex<S> declarations;

    /**
     * Captures arrays produced by the stable counting sorts.
     *
     * @param edgeStart CSR starts
     * @param edgeLabel label ordinals
     * @param edgeTarget target indices
     * @param scopeIds cached scope identifiers
     * @param labels enum constants
     * @param declarations frozen declarations
     */
    private GraphStore(@NotNull final int[] edgeStart,
            @NotNull final int[] edgeLabel,
            @NotNull final int[] edgeTarget,
            @NotNull final ScopeId[] scopeIds,
            @NotNull final Object[] labels,
            @NotNull final DeclarationIndex<S> declarations) {
        this.edgeStart = edgeStart;
        this.edgeLabel = edgeLabel;
        this.edgeTarget = edgeTarget;
        this.scopeIds = scopeIds;
        this.labels = labels;
        this.declarations = declarations;
    }

    /**
     * Builds one frozen store, polling cancellation after every 4,096 processed edges.
     *
     * @param <S> the symbol type
     * @param <L> the label enum
     * @param scopeIds cached identifiers in scope order
     * @param labels enum constants in ordinal order
     * @param edges edges in insertion order
     * @param declarations the already frozen declarations
     * @param cancellation the build cancellation token
     * @return a new immutable store
     */
    @NotNull
    static <S extends Symbol, L extends Enum<L>> GraphStore<S, L> create(@NotNull final ScopeId[] scopeIds,
            @NotNull final Object[] labels,
            @NotNull final List<Edge> edges,
            @NotNull final DeclarationIndex<S> declarations,
            @NotNull final Cancellation cancellation) {
        final int edgeCount = edges.size();
        final int[] labelCounts = new int[labels.length];
        for (int index = 0; index < edgeCount; index++) {
            labelCounts[edges.get(index).label]++;
            poll(cancellation, index);
        }
        final int[] labelCursor = starts(labelCounts);
        final int[] byLabelFrom = new int[edgeCount];
        final int[] byLabelOrdinal = new int[edgeCount];
        final int[] byLabelTarget = new int[edgeCount];
        for (int index = 0; index < edgeCount; index++) {
            final Edge edge = edges.get(index);
            final int position = labelCursor[edge.label]++;
            byLabelFrom[position] = edge.from;
            byLabelOrdinal[position] = edge.label;
            byLabelTarget[position] = edge.target;
            poll(cancellation, index);
        }

        final int[] scopeCounts = new int[scopeIds.length];
        for (int index = 0; index < edgeCount; index++) {
            scopeCounts[byLabelFrom[index]]++;
            poll(cancellation, index);
        }
        final int[] scopeCursor = starts(scopeCounts);
        final int[] sortedLabel = new int[edgeCount];
        final int[] sortedTarget = new int[edgeCount];
        for (int index = 0; index < edgeCount; index++) {
            final int from = byLabelFrom[index];
            final int position = scopeCursor[from]++;
            sortedLabel[position] = byLabelOrdinal[index];
            sortedTarget[position] = byLabelTarget[index];
            poll(cancellation, index);
        }
        final int[] edgeStart = new int[scopeIds.length + 1];
        for (int scope = 0; scope < scopeIds.length; scope++) {
            edgeStart[scope + 1] = edgeStart[scope] + scopeCounts[scope];
        }
        return new GraphStore<>(
                edgeStart, sortedLabel, sortedTarget, scopeIds, labels, declarations);
    }

    /**
     * Returns the scope count.
     *
     * @return the number of cached identifiers
     */
    @Contract(pure = true)
    int scopeCount() {
        return this.scopeIds.length;
    }

    /**
     * Returns the edge count.
     *
     * @return the number of frozen edges
     */
    @Contract(pure = true)
    int edgeCount() {
        return this.edgeTarget.length;
    }

    /**
     * Returns the frozen declaration index.
     *
     * @return the shared index
     */
    @NotNull
    @Contract(pure = true)
    DeclarationIndex<S> declarations() {
        return this.declarations;
    }

    /**
     * Returns one cached scope identifier.
     *
     * @param scope the validated scope index
     * @return the cached identifier
     */
    @NotNull
    @Contract(pure = true)
    ScopeId scopeId(final int scope) {
        return this.scopeIds[scope];
    }

    /**
     * Returns one enum label by ordinal.
     *
     * @param ordinal the label ordinal
     * @return the enum constant
     */
    @NotNull
    @SuppressWarnings("unchecked")
    L label(final int ordinal) {
        return (L) this.labels[ordinal];
    }

    /**
     * Returns the source scope of a CSR edge index.
     *
     * @param edge the edge index
     * @return the source scope index
     */
    int edgeFrom(final int edge) {
        int low = 0;
        int high = this.edgeStart.length - 1;
        while (low + 1 < high) {
            final int middle = (low + high) >>> 1;
            if (this.edgeStart[middle] <= edge) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return low;
    }

    /**
     * Returns one edge label ordinal.
     *
     * @param edge the edge index
     * @return the label ordinal
     */
    int edgeLabel(final int edge) {
        return this.edgeLabel[edge];
    }

    /**
     * Returns one edge target scope index.
     *
     * @param edge the edge index
     * @return the target scope index
     */
    int edgeTarget(final int edge) {
        return this.edgeTarget[edge];
    }

    /**
     * Returns the inclusive CSR start of one source scope.
     *
     * @param scope the source scope
     * @return the inclusive edge start
     */
    int edgeStart(final int scope) {
        return this.edgeStart[scope];
    }

    /**
     * Returns the exclusive CSR end of one source scope.
     *
     * @param scope the source scope
     * @return the exclusive edge end
     */
    int edgeEnd(final int scope) {
        return this.edgeStart[scope + 1];
    }

    /**
     * Returns the first edge with a label in one source scope.
     *
     * @param scope the source scope
     * @param label the label ordinal
     * @return the inclusive sub-range start
     */
    int targetStart(final int scope, final int label) {
        return this.lowerBound(this.edgeStart(scope), this.edgeEnd(scope), label);
    }

    /**
     * Returns the first edge after a label in one source scope.
     *
     * @param scope the source scope
     * @param label the label ordinal
     * @return the exclusive sub-range end
     */
    int targetEnd(final int scope, final int label) {
        return this.lowerBound(this.edgeStart(scope), this.edgeEnd(scope), label + 1);
    }

    /**
     * Copies one edge group into a public immutable target list.
     *
     * @param scope the source scope
     * @param label the label ordinal
     * @return cached identifiers in insertion order with duplicates retained
     */
    @NotNull
    @Unmodifiable
    List<ScopeId> targets(final int scope, final int label) {
        final int start = this.targetStart(scope, label);
        final int end = this.targetEnd(scope, label);
        final List<ScopeId> result = new ArrayList<>(end - start);
        for (int edge = start; edge < end; edge++) {
            result.add(this.scopeIds[this.edgeTarget[edge]]);
        }
        return List.copyOf(result);
    }

    /**
     * Finds the first label ordinal not less than a key in one sorted CSR sub-range.
     *
     * @param start the inclusive search start
     * @param end the exclusive search end
     * @param label the ordinal key
     * @return the lower-bound index
     */
    private int lowerBound(final int start, final int end, final int label) {
        int low = start;
        int high = end;
        while (low < high) {
            final int middle = (low + high) >>> 1;
            if (this.edgeLabel[middle] < label) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    /**
     * Converts counts to mutable stable-sort cursors.
     *
     * @param counts bucket counts
     * @return bucket starts without a terminal element
     */
    @NotNull
    private static int[] starts(@NotNull final int[] counts) {
        final int[] result = new int[counts.length];
        int next = 0;
        for (int index = 0; index < counts.length; index++) {
            result[index] = next;
            next += counts[index];
        }
        return result;
    }

    /**
     * Polls cancellation after each complete group of 4,096 processed edges.
     *
     * @param cancellation the build token
     * @param zeroBasedIndex the processed edge index
     */
    private static void poll(@NotNull final Cancellation cancellation, final int zeroBasedIndex) {
        if ((zeroBasedIndex & 4_095) == 4_095) {
            cancellation.checkCancelled();
        }
    }

    /**
     * Stores one builder edge using integer graph coordinates.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Edge {

        /**
         * Source scope index.
         */
        private final int from;

        /**
         * Label ordinal.
         */
        private final int label;

        /**
         * Target scope index.
         */
        private final int target;

        /**
         * Captures one validated edge.
         *
         * @param from the source scope
         * @param label the label ordinal
         * @param target the target scope
         */
        Edge(final int from, final int label, final int target) {
            this.from = from;
            this.label = label;
            this.target = target;
        }

        /**
         * Returns the source scope index.
         *
         * @return the source scope
         */
        int from() {
            return this.from;
        }

        /**
         * Returns the label ordinal.
         *
         * @return the label ordinal
         */
        int label() {
            return this.label;
        }

        /**
         * Returns the target scope index.
         *
         * @return the target scope
         */
        int target() {
            return this.target;
        }
    }
}
