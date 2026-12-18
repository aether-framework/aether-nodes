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
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Interprets structured test trees with explicit label unwinding and no recursive calls.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TreeInterpreter {

    /**
     * Prevents construction of the interpreter utility.
     */
    private TreeInterpreter() {
    }

    /**
     * Runs a structured tree against its unchanged CFG.
     *
     * @param function the structured function to execute
     * @param cfg the unchanged CFG paired with the tree
     * @param initial initial local values; absent locals read as zero
     * @param fuel maximum entered CFG blocks
     * @return outcome and complete block-entry trace
     * @throws IllegalArgumentException if {@code fuel} is negative
     * @throws IllegalStateException if a node does not match the paired CFG or a branch target is not enclosing
     */
    @NotNull
    static CfgInterpreter.Result run(@NotNull final StructuredFunction function,
            @NotNull final Cfg<StructInst> cfg,
            @NotNull final Map<ValueId, Long> initial,
            final int fuel) {
        Objects.requireNonNull(function, "function");
        Objects.requireNonNull(cfg, "cfg");
        final Map<ValueId, Long> values = new HashMap<>(Objects.requireNonNull(initial, "initial"));
        if (fuel < 0) {
            throw new IllegalArgumentException("fuel must not be negative: " + fuel);
        }
        int remaining = fuel;
        final ArrayList<BlockId> trace = new ArrayList<>();
        final ArrayDeque<Frame> frames = new ArrayDeque<>();
        frames.push(new Frame(function.root()));
        LabelId branch = null;
        while (!frames.isEmpty()) {
            if (branch != null) {
                final Frame frame = frames.peek();
                if (frame.node instanceof StructuredNode.Block block && block.label().equals(branch)) {
                    frames.pop();
                    branch = null;
                    continue;
                }
                if (frame.node instanceof StructuredNode.Loop loop && loop.label().equals(branch)) {
                    frame.state = 0;
                    branch = null;
                    continue;
                }
                frames.pop();
                continue;
            }

            final Frame frame = frames.peek();
            switch (frame.node) {
                case StructuredNode.Sequence(final List<StructuredNode> children) -> {
                    if (frame.state == children.size()) {
                        frames.pop();
                    } else {
                        frames.push(new Frame(children.get(frame.state++)));
                    }
                }
                case StructuredNode.Block(_, final StructuredNode body) -> {
                    if (frame.state == 0) {
                        frame.state = 1;
                        frames.push(new Frame(body));
                    } else {
                        frames.pop();
                    }
                }
                case StructuredNode.Loop(_, final StructuredNode body) -> {
                    if (frame.state == 0) {
                        frame.state = 1;
                        frames.push(new Frame(body));
                    } else {
                        frames.pop();
                    }
                }
                case StructuredNode.If(final BlockId block,
                        final StructuredNode whenTrue,
                        final StructuredNode whenFalse) -> {
                    if (frame.state != 0) {
                        frames.pop();
                    } else {
                        frame.state = 1;
                        final StructInst terminator = terminator(cfg, block);
                        if (!(terminator instanceof StructInst.Branch conditional)) {
                            throw new IllegalStateException(block + " does not end in a branch");
                        }
                        frames.push(new Frame(CfgInterpreter.value(values, conditional.condition()) != 0L
                                ? whenTrue
                                : whenFalse));
                    }
                }
                case StructuredNode.Switch(final BlockId block,
                        final List<LabelId> targets,
                        final LabelId defaultTarget) -> {
                    final long selector;
                    if (block == null) {
                        selector = CfgInterpreter.value(
                                values,
                                Objects.requireNonNull(function.dispatchLocal(), "dispatch local"));
                    } else {
                        final StructInst terminator = terminator(cfg, block);
                        if (!(terminator instanceof StructInst.Switch switchInst)) {
                            throw new IllegalStateException(block + " does not end in a switch");
                        }
                        selector = CfgInterpreter.value(values, switchInst.selector());
                    }
                    branch = selector >= 0L && selector < targets.size()
                            ? targets.get((int) selector)
                            : defaultTarget;
                    frames.pop();
                }
                case StructuredNode.Actions(final BlockId block) -> {
                    if (remaining == 0) {
                        return new CfgInterpreter.Result(
                                new CfgInterpreter.Outcome(CfgInterpreter.OutcomeKind.FUEL, 0L),
                                trace);
                    }
                    remaining--;
                    trace.add(block);
                    CfgInterpreter.executeActions(cfg, block, values);
                    frames.pop();
                }
                case StructuredNode.Branch(final LabelId target) -> {
                    branch = target;
                    frames.pop();
                }
                case StructuredNode.Return(final BlockId block) -> {
                    final StructInst terminator = terminator(cfg, block);
                    final CfgInterpreter.Outcome outcome = switch (terminator) {
                        case StructInst.Return(final ValueId value) -> new CfgInterpreter.Outcome(
                                CfgInterpreter.OutcomeKind.RETURN,
                                CfgInterpreter.value(values, value));
                        case StructInst.Trap _ -> new CfgInterpreter.Outcome(
                                CfgInterpreter.OutcomeKind.TRAP,
                                0L);
                        case StructInst.Const _, StructInst.Add _, StructInst.Less _, StructInst.Jump _,
                             StructInst.Branch _, StructInst.Switch _ ->
                                throw new IllegalStateException(block + " does not leave the function");
                    };
                    return new CfgInterpreter.Result(outcome, trace);
                }
                case StructuredNode.Unreachable _ -> {
                    return new CfgInterpreter.Result(
                            new CfgInterpreter.Outcome(CfgInterpreter.OutcomeKind.TRAP, 0L),
                            trace);
                }
                case StructuredNode.Moves(final List<Move> moves) -> {
                    for (final Move move : moves) {
                        values.put(move.target(), CfgInterpreter.value(values, move.source()));
                    }
                    frames.pop();
                }
                case StructuredNode.SetDispatch(final ValueId local, final int index) -> {
                    values.put(local, (long) index);
                    frames.pop();
                }
            }
        }
        if (branch != null) {
            throw new IllegalStateException("branch target is not enclosing: " + branch);
        }
        throw new IllegalStateException("structured tree fell out of the function");
    }

    /**
     * Returns one block's terminal instruction.
     *
     * @param cfg the paired CFG
     * @param block the block to inspect
     * @return the terminal instruction value
     */
    @NotNull
    private static StructInst terminator(@NotNull final Cfg<StructInst> cfg,
            @NotNull final BlockId block) {
        final InstId terminator = Objects.requireNonNull(cfg.terminator(block), "terminator");
        return cfg.instruction(terminator);
    }

    /**
     * Stores one explicit interpreter frame and its next child state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {

        /**
         * Structured node represented by the frame.
         */
        @NotNull
        private final StructuredNode node;

        /**
         * Next sequence child or entered-body marker.
         */
        private int state;

        /**
         * Starts one node at state zero.
         *
         * @param node the node to execute
         */
        private Frame(@NotNull final StructuredNode node) {
            this.node = node;
            this.state = 0;
        }
    }
}
