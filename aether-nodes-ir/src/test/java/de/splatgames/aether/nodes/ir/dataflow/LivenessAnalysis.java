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

package de.splatgames.aether.nodes.ir.dataflow;

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.Edge;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Implements backward value liveness for the dataflow test instruction language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LivenessAnalysis implements DataflowAnalysis<DfInst, DenseBits> {

    /**
     * Returns the stable fixture name.
     *
     * @return the fixture name
     */
    @NotNull
    @Override
    public String name() {
        return "liveness";
    }

    /**
     * Selects backward fact propagation.
     *
     * @return {@link Direction#BACKWARD}
     */
    @NotNull
    @Override
    public Direction direction() {
        return Direction.BACKWARD;
    }

    /**
     * Returns the empty live-value set.
     *
     * @return the empty set
     */
    @NotNull
    @Override
    public DenseBits bottom() {
        return DenseBits.empty();
    }

    /**
     * Returns the empty state after successor-free blocks.
     *
     * @return the empty set
     */
    @NotNull
    @Override
    public DenseBits boundary() {
        return DenseBits.empty();
    }

    /**
     * Unions live values from control-flow alternatives.
     *
     * @param a the first live-value set
     * @param b the second live-value set
     * @return their union
     */
    @NotNull
    @Override
    public DenseBits join(@NotNull final DenseBits a, @NotNull final DenseBits b) {
        return a.union(b);
    }

    /**
     * Kills instruction results and generates ordinary operands.
     *
     * @param cfg the analysed CFG
     * @param instruction the instruction being crossed backward
     * @param state the live-out state
     * @return the instruction live-in state
     */
    @NotNull
    @Override
    public DenseBits transfer(@NotNull final Cfg<DfInst> cfg,
            @NotNull final InstId instruction,
            @NotNull final DenseBits state) {
        DenseBits result = state;
        for (final ValueId defined : cfg.results(instruction)) {
            result = result.without(defined.index());
        }
        for (final ValueId used : cfg.instructionSet().operands(cfg.instruction(instruction))) {
            result = result.with(used.index());
        }
        return result;
    }

    /**
     * Removes parameters defined at the beginning of a live block.
     *
     * @param cfg the analysed CFG
     * @param block the block whose definitions are crossed
     * @param state the state before the first instruction, including live block parameters
     * @return the state visible before entering the block
     */
    @NotNull
    @Override
    public DenseBits atBlockStart(@NotNull final Cfg<DfInst> cfg,
            @NotNull final BlockId block,
            @NotNull final DenseBits state) {
        if (!cfg.isLive(block)) {
            return state;
        }
        DenseBits result = state;
        for (final ValueId parameter : cfg.parameters(block)) {
            result = result.without(parameter.index());
        }
        return result;
    }

    /**
     * Replaces live target parameters with the corresponding source arguments as a parallel copy.
     *
     * <p>The implementation removes every target parameter before adding arguments selected from the original state.
     * This preserves an argument that is itself a later target parameter. Malformed calls are handled to the common
     * prefix rather than throwing; CFG verification reports the mismatch.
     *
     * @param cfg the analysed CFG
     * @param edge the exact successor occurrence
     * @param state the target state before block-parameter definitions
     * @return the source-specific edge contribution
     */
    @NotNull
    @Override
    public DenseBits edge(@NotNull final Cfg<DfInst> cfg,
            @NotNull final Edge edge,
            @NotNull final DenseBits state) {
        if (!cfg.isLive(edge.to())) {
            return state;
        }
        final List<ValueId> parameters = cfg.parameters(edge.to());
        final BlockCall call = cfg.successors(edge.from()).get(edge.successorIndex());
        final List<ValueId> arguments = call.arguments();
        DenseBits result = state;
        for (final ValueId parameter : parameters) {
            result = result.without(parameter.index());
        }
        final int common = Math.min(parameters.size(), arguments.size());
        for (int index = 0; index < common; index++) {
            if (state.get(parameters.get(index).index())) {
                result = result.with(arguments.get(index).index());
            }
        }
        return result;
    }
}
