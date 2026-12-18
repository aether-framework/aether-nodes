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

package de.splatgames.aether.nodes.ir.structure;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.graph.DirectedGraph;
import de.splatgames.aether.nodes.ir.graph.Dominators;
import de.splatgames.aether.nodes.ir.graph.GraphOrder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Analyses a reducible expanded graph and emits its structured tree with an explicit task machine.
 *
 * <p>Merge points open labelled blocks along the dominator tree, back-edge targets open loops, and non-merge forward
 * targets are inlined. Separate label arrays distinguish a merge that is also a loop header. Builders live on the heap,
 * so tree depth proportional to block count never consumes the Java call stack.
 *
 * @param <I> the language-defined instruction type of the paired CFG
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StructureEmitter<I> {

    /**
     * Number of task or edge operations between cancellation polls.
     */
    private static final int CANCELLATION_MASK = 4_095;

    /**
     * Reducible expanded graph to emit.
     */
    @NotNull
    private final ExpandedGraph<I> graph;

    /**
     * Immutable adjacency snapshot used by graph analyses.
     */
    @NotNull
    private final DirectedGraph directed;

    /**
     * Reverse-postorder indices for branch classification.
     */
    @NotNull
    private final GraphOrder order;

    /**
     * Forward dominators and deterministic dominator-tree children.
     */
    @NotNull
    private final Dominators dominators;

    /**
     * Marks targets of at least one dominated retreating edge.
     */
    @NotNull
    private final boolean[] loopHeaders;

    /**
     * Marks nodes with at least two forward incoming edge occurrences.
     */
    @NotNull
    private final boolean[] mergeNodes;

    /**
     * Selected labelled dominator children per node, in descending reverse-postorder index.
     */
    @NotNull
    private final int[][] selected;

    /**
     * Currently open block label index per target node, or {@code -1}.
     */
    @NotNull
    private final int[] blockLabels;

    /**
     * Currently open loop label index per target node, or {@code -1}.
     */
    @NotNull
    private final int[] loopLabels;

    /**
     * Targets reached by falling off currently open block frames.
     */
    @NotNull
    private final int[] fallthrough;

    /**
     * Number of active entries in {@link #fallthrough}.
     */
    private int fallthroughSize;

    /**
     * Next dense label index.
     */
    private int nextLabel;

    /**
     * LIFO machine tasks.
     */
    @NotNull
    private final ArrayDeque<Task> tasks;

    /**
     * Root, region and conditional-arm sequence builders.
     */
    @NotNull
    private final ArrayDeque<Builder> builders;

    /**
     * Cancellation token polled throughout analysis and emission.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Computes graph facts needed by the emission task machine.
     *
     * @param graph the already reducible expanded graph
     * @param cancellation the token polled by analyses and local scans
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if a backward edge is not dominated by its target
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    StructureEmitter(@NotNull final ExpandedGraph<I> graph,
            @NotNull final Cancellation cancellation) {
        this.graph = Objects.requireNonNull(graph, "graph");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.directed = graph.asDirectedGraph(cancellation);
        this.order = GraphOrder.of(this.directed, cancellation);
        this.dominators = Dominators.compute(this.directed, cancellation);
        final int nodeCount = graph.nodeCount();
        this.loopHeaders = new boolean[nodeCount];
        this.mergeNodes = new boolean[nodeCount];
        final int[] forwardInEdges = new int[nodeCount];
        int work = 0;
        for (int source = 0; source < nodeCount; source++) {
            for (final ExpandedGraph.Edge edge : graph.node(source).edges) {
                if ((work++ & CANCELLATION_MASK) == 0) {
                    cancellation.checkCancelled();
                }
                if (this.order.rpoIndex(edge.target) <= this.order.rpoIndex(source)) {
                    if (!this.dominators.dominates(edge.target, source)) {
                        throw new IllegalStateException(
                                "expanded edge " + source + " -> " + edge.target
                                        + " has no dominating loop header; this indicates a defect");
                    }
                    this.loopHeaders[edge.target] = true;
                } else {
                    forwardInEdges[edge.target]++;
                }
            }
        }
        for (int node = 0; node < nodeCount; node++) {
            this.mergeNodes[node] = forwardInEdges[node] >= 2;
        }
        this.selected = new int[nodeCount][];
        for (int node = 0; node < nodeCount; node++) {
            if ((work++ & CANCELLATION_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final ExpandedGraph.Node expanded = graph.node(node);
            final boolean selectAll = expanded.kind == ExpandedGraph.NodeKind.DISPATCH
                    || (expanded.kind == ExpandedGraph.NodeKind.BLOCK && expanded.edges.size() >= 3);
            final int[] children = this.dominators.children(node);
            this.selected[node] = this.selectedChildren(children, selectAll);
        }
        this.blockLabels = new int[nodeCount];
        this.loopLabels = new int[nodeCount];
        Arrays.fill(this.blockLabels, -1);
        Arrays.fill(this.loopLabels, -1);
        this.fallthrough = new int[nodeCount];
        this.fallthroughSize = 0;
        this.nextLabel = 0;
        this.tasks = new ArrayDeque<>();
        this.builders = new ArrayDeque<>();
    }

    /**
     * Selects and orders one node's dominator children by descending reverse-postorder index.
     *
     * @param children the ascending dominator children
     * @param selectAll whether every child belongs to the selected set
     * @return the selected children in the required output order
     */
    @NotNull
    private int[] selectedChildren(@NotNull final int[] children, final boolean selectAll) {
        int count = 0;
        for (final int child : children) {
            if ((count & CANCELLATION_MASK) == 0) {
                this.cancellation.checkCancelled();
            }
            if (selectAll || this.mergeNodes[child]) {
                count++;
            }
        }
        final int[] selectedChildren = new int[count];
        int cursor = 0;
        for (final int child : children) {
            if ((cursor & CANCELLATION_MASK) == 0) {
                this.cancellation.checkCancelled();
            }
            if (selectAll || this.mergeNodes[child]) {
                selectedChildren[cursor++] = child;
            }
        }
        this.sortByDescendingRpo(selectedChildren);
        return selectedChildren;
    }

    /**
     * Sorts selected children by descending reverse-postorder index without an unbounded library sort.
     *
     * @param values the selected child identifiers to reorder in place
     */
    private void sortByDescendingRpo(@NotNull final int[] values) {
        if (values.length < 2) {
            return;
        }
        int[] source = values;
        int[] target = new int[values.length];
        boolean sourceIsValues = true;
        int width = 1;
        int work = 0;
        while (width < values.length) {
            for (int start = 0; start < values.length; start += 2 * width) {
                final int middle = Math.min(start + width, values.length);
                final int end = Math.min(start + 2 * width, values.length);
                int left = start;
                int right = middle;
                int output = start;
                while (left < middle && right < end) {
                    if ((work++ & CANCELLATION_MASK) == 0) {
                        this.cancellation.checkCancelled();
                    }
                    if (this.order.rpoIndex(source[left]) >= this.order.rpoIndex(source[right])) {
                        target[output++] = source[left++];
                    } else {
                        target[output++] = source[right++];
                    }
                }
                while (left < middle) {
                    if ((work++ & CANCELLATION_MASK) == 0) {
                        this.cancellation.checkCancelled();
                    }
                    target[output++] = source[left++];
                }
                while (right < end) {
                    if ((work++ & CANCELLATION_MASK) == 0) {
                        this.cancellation.checkCancelled();
                    }
                    target[output++] = source[right++];
                }
            }
            final int[] previous = source;
            source = target;
            target = previous;
            sourceIsValues = !sourceIsValues;
            if (width > values.length / 2) {
                break;
            }
            width *= 2;
        }
        if (!sourceIsValues) {
            for (int index = 0; index < values.length; index++) {
                if ((work++ & CANCELLATION_MASK) == 0) {
                    this.cancellation.checkCancelled();
                }
                values[index] = source[index];
            }
        }
    }

    /**
     * Emits the complete structured function with no recursive tree operation.
     *
     * @return the immutable tree and its label, splitting and dispatch metadata
     * @throws IllegalStateException if an expected enclosing label or builder is absent
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    StructuredFunction emit() {
        this.cancellation.checkCancelled();
        this.builders.push(Builder.root());
        this.tasks.push(Task.tree(this.directed.entry()));
        int processed = 0;
        while (!this.tasks.isEmpty()) {
            if ((processed++ & CANCELLATION_MASK) == 0) {
                this.cancellation.checkCancelled();
            }
            final Task task = this.tasks.pop();
            switch (task.kind) {
                case TREE -> this.expandTree(task.node);
                case OPEN_LOOP -> this.openLoop(task.node);
                case OPEN_BLOCK -> this.openBlock(task.node);
                case CLOSE_BLOCK -> this.closeBlock(task.node);
                case LEAF -> this.emitLeaf(task.node);
                case CLOSE_LOOP -> this.closeLoop(task.node);
                case OPEN_ARM -> this.builders.push(Builder.arm());
                case EMIT_EDGE -> this.emitEdge(task.node, Objects.requireNonNull(task.edge, "task edge"));
                case FINISH_TRUE -> this.finishArm(Objects.requireNonNull(task.conditional, "conditional"), true);
                case FINISH_FALSE -> this.finishArm(Objects.requireNonNull(task.conditional, "conditional"), false);
                case FINISH_IF -> this.finishIf(Objects.requireNonNull(task.conditional, "conditional"));
            }
        }
        if (this.builders.size() != 1) {
            throw new IllegalStateException("structured builder stack did not close; this indicates a defect");
        }
        final Builder rootBuilder = this.builders.pop();
        if (rootBuilder.kind != BuilderKind.ROOT) {
            throw new IllegalStateException("structured root builder is missing; this indicates a defect");
        }
        final StructuredNode root = rootBuilder.finish();
        return new StructuredFunction(
                root,
                this.graph.dispatchLocal(),
                this.nextLabel,
                this.graph.splitBlocks());
    }

    /**
     * Expands one tree task into loop, labelled-child, leaf and continuation tasks.
     *
     * @param node the expanded node to emit
     */
    private void expandTree(final int node) {
        if (this.loopHeaders[node]) {
            this.tasks.push(Task.closeLoop(node));
        }
        final int[] children = this.selected[node];
        for (int index = 0; index < children.length; index++) {
            this.tasks.push(Task.tree(children[index]));
            this.tasks.push(Task.closeBlock(children[index]));
        }
        this.tasks.push(Task.leaf(node));
        for (int index = children.length - 1; index >= 0; index--) {
            this.tasks.push(Task.openBlock(children[index]));
        }
        if (this.loopHeaders[node]) {
            this.tasks.push(Task.openLoop(node));
        }
    }

    /**
     * Opens a loop builder and records its repeat label.
     *
     * @param node the loop header
     * @throws IllegalStateException if a loop frame is already open for the node
     */
    private void openLoop(final int node) {
        if (this.loopLabels[node] >= 0) {
            throw new IllegalStateException(
                    "loop label is already open for node " + node + "; this indicates a defect");
        }
        final LabelId label = this.newLabel();
        this.loopLabels[node] = label.index();
        this.builders.push(Builder.loop(node, label));
    }

    /**
     * Opens a block builder and records its fallthrough continuation.
     *
     * @param node the continuation reached after the block
     * @throws IllegalStateException if a block frame is already open for the node
     */
    private void openBlock(final int node) {
        if (this.blockLabels[node] >= 0) {
            throw new IllegalStateException(
                    "block label is already open for node " + node + "; this indicates a defect");
        }
        final LabelId label = this.newLabel();
        this.blockLabels[node] = label.index();
        this.fallthrough[this.fallthroughSize++] = node;
        this.builders.push(Builder.block(node, label));
    }

    /**
     * Closes a labelled block into its parent builder.
     *
     * @param node the expected continuation node
     * @throws IllegalStateException if builder or fallthrough stacks do not match the task
     */
    private void closeBlock(final int node) {
        final Builder builder = this.requireBuilder(BuilderKind.BLOCK, node);
        if (this.fallthroughSize == 0 || this.fallthrough[this.fallthroughSize - 1] != node) {
            throw new IllegalStateException(
                    "fallthrough stack does not end at node " + node + "; this indicates a defect");
        }
        this.builders.pop();
        this.fallthroughSize--;
        this.blockLabels[node] = -1;
        this.current().append(new StructuredNode.Block(
                Objects.requireNonNull(builder.label, "block label"),
                builder.finish()));
    }

    /**
     * Closes a loop into its parent builder.
     *
     * @param node the expected loop header
     * @throws IllegalStateException if the builder stack does not match the task
     */
    private void closeLoop(final int node) {
        final Builder builder = this.requireBuilder(BuilderKind.LOOP, node);
        this.builders.pop();
        this.loopLabels[node] = -1;
        this.current().append(new StructuredNode.Loop(
                Objects.requireNonNull(builder.label, "loop label"),
                builder.finish()));
    }

    /**
     * Emits one expanded node's own operations and schedules any inline successor trees.
     *
     * @param node the expanded node to emit
     * @throws IllegalStateException if a synthetic node has an invalid edge shape or required label is absent
     */
    private void emitLeaf(final int node) {
        final ExpandedGraph.Node expanded = this.graph.node(node);
        switch (expanded.kind) {
            case HELPER -> {
                if (expanded.edges.size() != 1) {
                    throw new IllegalStateException(
                            "helper node " + node + " has " + expanded.edges.size()
                                    + " outgoing edges; this indicates a defect");
                }
                this.appendMoves(expanded.moves);
                if (expanded.dispatchIndex >= 0) {
                    this.current().append(new StructuredNode.SetDispatch(
                            Objects.requireNonNull(this.graph.dispatchLocal(), "dispatch local"),
                            expanded.dispatchIndex));
                }
                this.emitEdge(node, expanded.edges.getFirst());
            }
            case DISPATCH -> this.emitSwitch(node, null, expanded.edges);
            case BLOCK -> this.emitBlock(node, Objects.requireNonNull(expanded.block, "block node"), expanded.edges);
        }
    }

    /**
     * Emits actions and the terminal control node for one CFG block occurrence.
     *
     * @param node the expanded block node
     * @param block the represented CFG block
     * @param edges the terminator's ordered successor occurrences
     */
    private void emitBlock(final int node,
            @NotNull final BlockId block,
            @NotNull final List<ExpandedGraph.Edge> edges) {
        this.current().append(new StructuredNode.Actions(block));
        switch (edges.size()) {
            case 0 -> this.current().append(new StructuredNode.Return(block));
            case 1 -> this.emitEdge(node, edges.getFirst());
            case 2 -> {
                final ConditionalBuild conditional = new ConditionalBuild(block);
                this.tasks.push(Task.finishIf(conditional));
                this.tasks.push(Task.finishFalse(conditional));
                this.tasks.push(Task.emitEdge(node, edges.get(1)));
                this.tasks.push(Task.openArm());
                this.tasks.push(Task.finishTrue(conditional));
                this.tasks.push(Task.emitEdge(node, edges.get(0)));
                this.tasks.push(Task.openArm());
            }
            default -> this.emitSwitch(node, block, edges);
        }
    }

    /**
     * Emits a multi-way branch whose every edge target already has an enclosing label.
     *
     * @param source the expanded source node
     * @param block the controlling CFG block, or {@code null} for dispatch
     * @param edges the non-empty ordered successor occurrences
     * @throws IllegalStateException if an edge still carries moves or has no enclosing label
     */
    private void emitSwitch(final int source,
            @Nullable final BlockId block,
            @NotNull final List<ExpandedGraph.Edge> edges) {
        if (edges.isEmpty()) {
            throw new IllegalStateException(
                    "switch node " + source + " has no targets; this indicates a defect");
        }
        final ArrayList<LabelId> targets = new ArrayList<>(edges.size());
        for (final ExpandedGraph.Edge edge : edges) {
            if (!edge.moves.isEmpty()) {
                throw new IllegalStateException(
                        "switch edge " + source + " -> " + edge.target
                                + " still carries moves; this indicates a defect");
            }
            final boolean backward = this.order.rpoIndex(edge.target) <= this.order.rpoIndex(source);
            targets.add(this.requireLabel(source, edge.target, backward));
        }
        this.current().append(new StructuredNode.Switch(block, targets, targets.getLast()));
    }

    /**
     * Emits or schedules one ordinary edge according to forward, fallthrough and labelled-branch rules.
     *
     * @param source the expanded source node
     * @param edge the edge occurrence to lower
     * @throws IllegalStateException if a required enclosing label is absent
     */
    private void emitEdge(final int source, @NotNull final ExpandedGraph.Edge edge) {
        final int target = edge.target;
        final boolean backward = this.order.rpoIndex(target) <= this.order.rpoIndex(source);
        if (!backward && !this.mergeNodes[target]) {
            this.appendMoves(edge.moves);
            this.tasks.push(Task.tree(target));
            return;
        }
        if (!backward
                && edge.moves.isEmpty()
                && this.fallthroughSize != 0
                && this.fallthrough[this.fallthroughSize - 1] == target) {
            return;
        }
        this.appendMoves(edge.moves);
        this.current().append(new StructuredNode.Branch(this.requireLabel(source, target, backward)));
    }

    /**
     * Appends a move node only when at least one assignment is present.
     *
     * @param moves the already sequentialized assignments
     */
    private void appendMoves(@NotNull final List<Move> moves) {
        if (!moves.isEmpty()) {
            this.current().append(new StructuredNode.Moves(moves));
        }
    }

    /**
     * Returns the currently open loop or block label for an edge target.
     *
     * @param source the source node used in a defect message
     * @param target the branch target node
     * @param backward whether the edge returns to a loop head
     * @return the required enclosing label
     * @throws IllegalStateException if no corresponding frame is open
     */
    @NotNull
    private LabelId requireLabel(final int source, final int target, final boolean backward) {
        final int label = backward ? this.loopLabels[target] : this.blockLabels[target];
        if (label < 0) {
            throw new IllegalStateException(
                    "expanded edge " + source + " -> " + target + " has no enclosing "
                            + (backward ? "loop" : "block") + " label; this indicates a defect");
        }
        return new LabelId(label);
    }

    /**
     * Stores one completed conditional arm and removes its plain arm builder.
     *
     * @param conditional the pending conditional assembly
     * @param whenTrue whether the completed arm is the true arm
     * @throws IllegalStateException if the active builder is not an arm
     */
    private void finishArm(@NotNull final ConditionalBuild conditional, final boolean whenTrue) {
        final Builder builder = this.requireBuilder(BuilderKind.ARM, -1);
        this.builders.pop();
        final StructuredNode arm = builder.finish();
        if (whenTrue) {
            conditional.whenTrue = arm;
        } else {
            conditional.whenFalse = arm;
        }
    }

    /**
     * Appends a conditional after both arms have completed.
     *
     * @param conditional the completed conditional assembly
     * @throws IllegalStateException if either arm is missing
     */
    private void finishIf(@NotNull final ConditionalBuild conditional) {
        if (conditional.whenTrue == null || conditional.whenFalse == null) {
            throw new IllegalStateException(
                    "conditional arms for " + conditional.block + " did not complete; this indicates a defect");
        }
        this.current().append(new StructuredNode.If(
                conditional.block,
                conditional.whenTrue,
                conditional.whenFalse));
    }

    /**
     * Returns the active builder.
     *
     * @return the non-empty builder-stack head
     * @throws IllegalStateException if no builder is active
     */
    @NotNull
    private Builder current() {
        final Builder builder = this.builders.peek();
        if (builder == null) {
            throw new IllegalStateException("structured builder stack is empty; this indicates a defect");
        }
        return builder;
    }

    /**
     * Checks the active builder kind and associated expanded node.
     *
     * @param kind the expected builder kind
     * @param node the expected node, ignored for arm and root builders
     * @return the matching active builder
     * @throws IllegalStateException if the builder does not match
     */
    @NotNull
    private Builder requireBuilder(@NotNull final BuilderKind kind, final int node) {
        final Builder builder = this.current();
        if (builder.kind != kind
                || ((kind == BuilderKind.BLOCK || kind == BuilderKind.LOOP) && builder.node != node)) {
            throw new IllegalStateException(
                    "expected " + kind + " builder for node " + node + "; this indicates a defect");
        }
        return builder;
    }

    /**
     * Allocates the next dense label.
     *
     * @return a fresh label in opening order
     * @throws IllegalStateException if the label index space is exhausted
     */
    @NotNull
    private LabelId newLabel() {
        if (this.nextLabel == Integer.MAX_VALUE) {
            throw new IllegalStateException("structured label space is exhausted; this indicates a defect");
        }
        return new LabelId(this.nextLabel++);
    }

    /**
     * Classifies task-machine operations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum TaskKind {

        /**
         * Expands one graph node into frame, leaf and continuation tasks.
         */
        TREE,

        /**
         * Opens a labelled loop frame.
         */
        OPEN_LOOP,

        /**
         * Opens a labelled block frame.
         */
        OPEN_BLOCK,

        /**
         * Closes a labelled block frame.
         */
        CLOSE_BLOCK,

        /**
         * Emits one graph node's own operations.
         */
        LEAF,

        /**
         * Closes a labelled loop frame.
         */
        CLOSE_LOOP,

        /**
         * Opens a plain conditional-arm builder.
         */
        OPEN_ARM,

        /**
         * Emits one ordinary edge into the active builder.
         */
        EMIT_EDGE,

        /**
         * Stores a completed true arm.
         */
        FINISH_TRUE,

        /**
         * Stores a completed false arm.
         */
        FINISH_FALSE,

        /**
         * Appends a completed conditional node.
         */
        FINISH_IF
    }

    /**
     * Stores one compact machine task and optional edge or conditional payload.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Task {

        /**
         * Operation performed when the task reaches the stack head.
         */
        @NotNull
        private final TaskKind kind;

        /**
         * Expanded node used by graph-related operations, or {@code -1}.
         */
        private final int node;

        /**
         * Edge payload for {@link TaskKind#EMIT_EDGE}, otherwise {@code null}.
         */
        @Nullable
        private final ExpandedGraph.Edge edge;

        /**
         * Conditional payload for arm and finish tasks, otherwise {@code null}.
         */
        @Nullable
        private final ConditionalBuild conditional;

        /**
         * Stores one task payload.
         *
         * @param kind the operation kind
         * @param node the expanded node or {@code -1}
         * @param edge the edge payload or {@code null}
         * @param conditional the conditional payload or {@code null}
         */
        private Task(@NotNull final TaskKind kind,
                final int node,
                @Nullable final ExpandedGraph.Edge edge,
                @Nullable final ConditionalBuild conditional) {
            this.kind = kind;
            this.node = node;
            this.edge = edge;
            this.conditional = conditional;
        }

        /**
         * Creates a tree-expansion task.
         *
         * @param node the expanded node
         * @return the new task
         */
        @NotNull
        private static Task tree(final int node) {
            return new Task(TaskKind.TREE, node, null, null);
        }

        /**
         * Creates a loop-opening task.
         *
         * @param node the loop header
         * @return the new task
         */
        @NotNull
        private static Task openLoop(final int node) {
            return new Task(TaskKind.OPEN_LOOP, node, null, null);
        }

        /**
         * Creates a block-opening task.
         *
         * @param node the continuation node
         * @return the new task
         */
        @NotNull
        private static Task openBlock(final int node) {
            return new Task(TaskKind.OPEN_BLOCK, node, null, null);
        }

        /**
         * Creates a block-closing task.
         *
         * @param node the continuation node
         * @return the new task
         */
        @NotNull
        private static Task closeBlock(final int node) {
            return new Task(TaskKind.CLOSE_BLOCK, node, null, null);
        }

        /**
         * Creates a leaf-emission task.
         *
         * @param node the expanded node
         * @return the new task
         */
        @NotNull
        private static Task leaf(final int node) {
            return new Task(TaskKind.LEAF, node, null, null);
        }

        /**
         * Creates a loop-closing task.
         *
         * @param node the loop header
         * @return the new task
         */
        @NotNull
        private static Task closeLoop(final int node) {
            return new Task(TaskKind.CLOSE_LOOP, node, null, null);
        }

        /**
         * Creates a plain arm-opening task.
         *
         * @return the new task
         */
        @NotNull
        private static Task openArm() {
            return new Task(TaskKind.OPEN_ARM, -1, null, null);
        }

        /**
         * Creates an edge-emission task.
         *
         * @param node the expanded source node
         * @param edge the edge occurrence
         * @return the new task
         */
        @NotNull
        private static Task emitEdge(final int node, @NotNull final ExpandedGraph.Edge edge) {
            return new Task(TaskKind.EMIT_EDGE, node, edge, null);
        }

        /**
         * Creates a true-arm completion task.
         *
         * @param conditional the pending conditional
         * @return the new task
         */
        @NotNull
        private static Task finishTrue(@NotNull final ConditionalBuild conditional) {
            return new Task(TaskKind.FINISH_TRUE, -1, null, conditional);
        }

        /**
         * Creates a false-arm completion task.
         *
         * @param conditional the pending conditional
         * @return the new task
         */
        @NotNull
        private static Task finishFalse(@NotNull final ConditionalBuild conditional) {
            return new Task(TaskKind.FINISH_FALSE, -1, null, conditional);
        }

        /**
         * Creates a conditional completion task.
         *
         * @param conditional the pending conditional
         * @return the new task
         */
        @NotNull
        private static Task finishIf(@NotNull final ConditionalBuild conditional) {
            return new Task(TaskKind.FINISH_IF, -1, null, conditional);
        }
    }

    /**
     * Classifies sequence builders by the wrapper produced when they close.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum BuilderKind {

        /**
         * Top-level builder returned without a wrapper.
         */
        ROOT,

        /**
         * Builder wrapped in a labelled block.
         */
        BLOCK,

        /**
         * Builder wrapped in a labelled loop.
         */
        LOOP,

        /**
         * Plain conditional-arm builder.
         */
        ARM
    }

    /**
     * Accumulates a canonical flat sequence for one open region or conditional arm.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Builder {

        /**
         * Wrapper classification.
         */
        @NotNull
        private final BuilderKind kind;

        /**
         * Associated expanded node for block and loop builders, otherwise {@code -1}.
         */
        private final int node;

        /**
         * Associated label for block and loop builders, otherwise {@code null}.
         */
        @Nullable
        private final LabelId label;

        /**
         * Flat ordered children accumulated for the region.
         */
        @NotNull
        private final ArrayList<StructuredNode> children;

        /**
         * Creates an empty sequence builder.
         *
         * @param kind the wrapper classification
         * @param node the associated expanded node or {@code -1}
         * @param label the associated label or {@code null}
         */
        private Builder(@NotNull final BuilderKind kind,
                final int node,
                @Nullable final LabelId label) {
            this.kind = kind;
            this.node = node;
            this.label = label;
            this.children = new ArrayList<>();
        }

        /**
         * Creates the top-level builder.
         *
         * @return a new empty root builder
         */
        @NotNull
        private static Builder root() {
            return new Builder(BuilderKind.ROOT, -1, null);
        }

        /**
         * Creates a labelled block builder.
         *
         * @param node the continuation node
         * @param label the block label
         * @return a new empty builder
         */
        @NotNull
        private static Builder block(final int node, @NotNull final LabelId label) {
            return new Builder(BuilderKind.BLOCK, node, label);
        }

        /**
         * Creates a labelled loop builder.
         *
         * @param node the loop header
         * @param label the loop label
         * @return a new empty builder
         */
        @NotNull
        private static Builder loop(final int node, @NotNull final LabelId label) {
            return new Builder(BuilderKind.LOOP, node, label);
        }

        /**
         * Creates a plain conditional-arm builder.
         *
         * @return a new empty builder
         */
        @NotNull
        private static Builder arm() {
            return new Builder(BuilderKind.ARM, -1, null);
        }

        /**
         * Appends one node, splicing a sequence child into the current sequence.
         *
         * @param child the node to append
         */
        private void append(@NotNull final StructuredNode child) {
            if (child instanceof StructuredNode.Sequence sequence) {
                this.children.addAll(sequence.children());
            } else {
                this.children.add(child);
            }
        }

        /**
         * Canonicalizes zero, one or several accumulated nodes.
         *
         * @return an empty sequence, the sole node or a flat sequence
         */
        @NotNull
        private StructuredNode finish() {
            return switch (this.children.size()) {
                case 0 -> new StructuredNode.Sequence(List.of());
                case 1 -> this.children.getFirst();
                default -> new StructuredNode.Sequence(this.children);
            };
        }
    }

    /**
     * Holds two arm results while their shared conditional task is suspended.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ConditionalBuild {

        /**
         * CFG block whose terminator chooses an arm.
         */
        @NotNull
        private final BlockId block;

        /**
         * Completed true arm, or {@code null} while pending.
         */
        @Nullable
        private StructuredNode whenTrue;

        /**
         * Completed false arm, or {@code null} while pending.
         */
        @Nullable
        private StructuredNode whenFalse;

        /**
         * Starts a conditional assembly with both arms pending.
         *
         * @param block the controlling CFG block
         */
        private ConditionalBuild(@NotNull final BlockId block) {
            this.block = block;
            this.whenTrue = null;
            this.whenFalse = null;
        }
    }
}
