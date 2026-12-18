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

import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Checks structural invariants of trees produced by the structurer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StructureChecks {

    /**
     * Prevents construction of the structural-oracle utility.
     */
    private StructureChecks() {
    }

    /**
     * Verifies block coverage, labels, dispatch metadata, canonical sequences, moves and instance ownership.
     *
     * @param <I> the language-defined instruction type
     * @param cfg the CFG paired with the structured tree
     * @param function the structured function to inspect
     * @throws AssertionError if a structural invariant is broken
     */
    static <I> void check(@NotNull final Cfg<I> cfg,
            @NotNull final StructuredFunction function) {
        final boolean[] labels = new boolean[function.labelCount()];
        final int[] blockOccurrences = new int[cfg.blockCapacity()];
        final Set<LabelId> active = new HashSet<>();
        final Set<StructuredNode> instances = Collections.newSetFromMap(new IdentityHashMap<>());
        final ArrayDeque<Visit> stack = new ArrayDeque<>();
        stack.push(new Visit(function.root(), false));
        int dispatchSwitches = 0;
        int dispatchAssignments = 0;
        while (!stack.isEmpty()) {
            final Visit visit = stack.pop();
            final StructuredNode node = visit.node;
            if (visit.leaving) {
                if (node instanceof StructuredNode.Block block && !active.remove(block.label())) {
                    throw new AssertionError("block label was not active: " + block.label());
                }
                if (node instanceof StructuredNode.Loop loop && !active.remove(loop.label())) {
                    throw new AssertionError("loop label was not active: " + loop.label());
                }
                continue;
            }
            if (!instances.add(node)) {
                throw new AssertionError("structurer shared a node instance: " + node);
            }
            switch (node) {
                case StructuredNode.Sequence(final List<StructuredNode> children) -> {
                    for (final StructuredNode child : children) {
                        if (child instanceof StructuredNode.Sequence) {
                            throw new AssertionError("sequence directly contains another sequence");
                        }
                    }
                    pushChildren(stack, node, children);
                }
                case StructuredNode.Block(final LabelId label, final StructuredNode body) -> {
                    addLabel(function, labels, active, label);
                    stack.push(new Visit(node, true));
                    stack.push(new Visit(body, false));
                }
                case StructuredNode.Loop(final LabelId label, final StructuredNode body) -> {
                    addLabel(function, labels, active, label);
                    stack.push(new Visit(node, true));
                    stack.push(new Visit(body, false));
                }
                case StructuredNode.If(final BlockId _,
                        final StructuredNode whenTrue,
                        final StructuredNode whenFalse) -> {
                    stack.push(new Visit(node, true));
                    stack.push(new Visit(whenFalse, false));
                    stack.push(new Visit(whenTrue, false));
                }
                case StructuredNode.Switch(final BlockId block, final List<LabelId> targets, _) -> {
                    if (block == null) {
                        dispatchSwitches++;
                    }
                    for (final LabelId target : targets) {
                        requireActive(active, target);
                    }
                }
                case StructuredNode.Actions(final BlockId block) -> blockOccurrences[block.index()]++;
                case StructuredNode.Return _ -> { }
                case StructuredNode.Branch(final LabelId target) -> requireActive(active, target);
                case StructuredNode.Unreachable _ -> throw new AssertionError("structurer emitted Unreachable");
                case StructuredNode.Moves(final List<Move> moves) -> checkMoves(moves);
                case StructuredNode.SetDispatch(final ValueId local, _) -> {
                    dispatchAssignments++;
                    if (!local.equals(function.dispatchLocal())) {
                        throw new AssertionError("dispatch assignment uses a different local: " + local);
                    }
                }
            }
        }
        if (!active.isEmpty()) {
            throw new AssertionError("labels remained active after traversal: " + active);
        }
        for (int index = 0; index < labels.length; index++) {
            if (!labels[index]) {
                throw new AssertionError("label index is missing: " + index);
            }
        }
        final boolean dispatch = function.dispatchLocal() != null;
        if (dispatch != (dispatchSwitches != 0) || dispatch != (dispatchAssignments != 0)) {
            throw new AssertionError(
                    "dispatch metadata disagrees with nodes: local=" + function.dispatchLocal()
                            + ", switches=" + dispatchSwitches + ", assignments=" + dispatchAssignments);
        }
        checkBlockCoverage(cfg, function, blockOccurrences);
    }

    /**
     * Verifies that exactly the reachable CFG block occurrences, including split copies, appear in the tree.
     *
     * @param <I> the language-defined instruction type
     * @param cfg the paired CFG
     * @param function the structured result
     * @param occurrences block occurrence counts from {@link StructuredNode.Actions} nodes
     */
    private static <I> void checkBlockCoverage(@NotNull final Cfg<I> cfg,
            @NotNull final StructuredFunction function,
            @NotNull final int[] occurrences) {
        final boolean[] reachable = new boolean[cfg.blockCapacity()];
        final ArrayDeque<BlockId> pending = new ArrayDeque<>();
        reachable[cfg.entry().index()] = true;
        pending.push(cfg.entry());
        while (!pending.isEmpty()) {
            final BlockId source = pending.pop();
            for (final de.splatgames.aether.nodes.ir.cfg.BlockCall call : cfg.successors(source)) {
                final int target = call.target().index();
                if (!reachable[target]) {
                    reachable[target] = true;
                    pending.push(call.target());
                }
            }
        }
        int reachableBlocks = 0;
        int emittedBlocks = 0;
        for (final BlockId block : cfg.blocks()) {
            final int index = block.index();
            if (!reachable[index]) {
                if (occurrences[index] != 0) {
                    throw new AssertionError("unreachable block occurs in tree: " + block);
                }
                continue;
            }
            reachableBlocks++;
            if (occurrences[index] == 0) {
                throw new AssertionError("reachable block is missing from tree: " + block);
            }
            emittedBlocks += occurrences[index];
        }
        if (emittedBlocks - reachableBlocks != function.splitBlocks()) {
            throw new AssertionError(
                    "block occurrence count disagrees with split metadata: emitted=" + emittedBlocks
                            + ", reachable=" + reachableBlocks + ", split=" + function.splitBlocks());
        }
    }

    /**
     * Pushes children in reverse so the first child is visited first.
     *
     * @param stack the explicit visit stack
     * @param parent the sequence parent
     * @param children ordered children
     */
    private static void pushChildren(@NotNull final ArrayDeque<Visit> stack,
            @NotNull final StructuredNode parent,
            @NotNull final List<StructuredNode> children) {
        stack.push(new Visit(parent, true));
        for (int index = children.size() - 1; index >= 0; index--) {
            stack.push(new Visit(children.get(index), false));
        }
    }

    /**
     * Adds one unique dense label to global and active sets.
     *
     * @param function the function that declares the label space
     * @param labels global seen-label bits
     * @param active labels enclosing the current position
     * @param label the label being opened
     */
    private static void addLabel(@NotNull final StructuredFunction function,
            @NotNull final boolean[] labels,
            @NotNull final Set<LabelId> active,
            @NotNull final LabelId label) {
        if (label.index() >= function.labelCount()) {
            throw new AssertionError("label is outside dense range: " + label);
        }
        if (labels[label.index()]) {
            throw new AssertionError("label is declared more than once: " + label);
        }
        labels[label.index()] = true;
        if (!active.add(label)) {
            throw new AssertionError("label is already active: " + label);
        }
    }

    /**
     * Requires one branch target to be lexically enclosing.
     *
     * @param active labels enclosing the current position
     * @param target the branch or switch target
     */
    private static void requireActive(@NotNull final Set<LabelId> active,
            @NotNull final LabelId target) {
        if (!active.contains(target)) {
            throw new AssertionError("target is not enclosing: " + target);
        }
    }

    /**
     * Verifies one sequentialized move list has no self move or duplicate target.
     *
     * @param moves the moves to check
     */
    private static void checkMoves(@NotNull final List<Move> moves) {
        final Set<ValueId> targets = new HashSet<>();
        for (final Move move : moves) {
            if (move.target().equals(move.source())) {
                throw new AssertionError("self move remains: " + move);
            }
            if (!targets.add(move.target())) {
                throw new AssertionError("duplicate sequential move target: " + move.target());
            }
        }
    }

    /**
     * Stores one explicit traversal event.
     *
     * @param node the visited node
     * @param leaving whether the event closes the node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Visit(@NotNull StructuredNode node, boolean leaving) {
    }
}
