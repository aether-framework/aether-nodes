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

import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;

/**
 * Implements forward may-reaching definitions for the dataflow test instruction language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReachingDefinitions implements DataflowAnalysis<DfInst, DenseBits> {

    /**
     * Returns the stable fixture name.
     *
     * @return the fixture name
     */
    @NotNull
    @Override
    public String name() {
        return "reaching-definitions";
    }

    /**
     * Selects forward fact propagation.
     *
     * @return {@link Direction#FORWARD}
     */
    @NotNull
    @Override
    public Direction direction() {
        return Direction.FORWARD;
    }

    /**
     * Returns the empty reaching-definition set.
     *
     * @return the empty set
     */
    @NotNull
    @Override
    public DenseBits bottom() {
        return DenseBits.empty();
    }

    /**
     * Returns the empty entry boundary.
     *
     * @return the empty set
     */
    @NotNull
    @Override
    public DenseBits boundary() {
        return DenseBits.empty();
    }

    /**
     * Unions definitions reaching along alternative paths.
     *
     * @param a the first reaching set
     * @param b the second reaching set
     * @return their union
     */
    @NotNull
    @Override
    public DenseBits join(@NotNull final DenseBits a, @NotNull final DenseBits b) {
        return a.union(b);
    }

    /**
     * Adds all values defined by one instruction.
     *
     * @param cfg the analysed CFG
     * @param instruction the instruction being crossed
     * @param state the reaching state before the instruction
     * @return the reaching state after the instruction
     */
    @NotNull
    @Override
    public DenseBits transfer(@NotNull final Cfg<DfInst> cfg,
            @NotNull final InstId instruction,
            @NotNull final DenseBits state) {
        DenseBits result = state;
        for (final ValueId value : cfg.results(instruction)) {
            result = result.with(value.index());
        }
        return result;
    }

    /**
     * Adds live block parameters as definitions at block entry.
     *
     * @param cfg the analysed CFG
     * @param block the entered block
     * @param state the joined incoming state
     * @return the state seen by the first instruction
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
            result = result.with(parameter.index());
        }
        return result;
    }
}
