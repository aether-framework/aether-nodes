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
import de.splatgames.aether.nodes.ir.cfg.Edge;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;

/**
 * Records exact dataflow hook calls while applying identity transfer functions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CountingAnalysis implements DataflowAnalysis<DfInst, DenseBits> {

    /**
     * Configured propagation direction.
     */
    @NotNull
    private final Direction direction;

    /**
     * Ordered hook-call descriptions.
     */
    @NotNull
    private final ArrayList<String> events = new ArrayList<>();

    /**
     * Number of name-hook calls.
     */
    private int nameCalls;

    /**
     * Number of direction-hook calls.
     */
    private int directionCalls;

    /**
     * Number of bottom-hook calls.
     */
    private int bottomCalls;

    /**
     * Number of boundary-hook calls.
     */
    private int boundaryCalls;

    /**
     * Creates a recorder for one direction.
     *
     * @param direction the direction returned to the solver
     */
    CountingAnalysis(@NotNull final Direction direction) {
        this.direction = direction;
    }

    /**
     * Records and returns the fixture name.
     *
     * @return the fixture name
     */
    @NotNull
    @Override
    public String name() {
        this.nameCalls++;
        this.events.add("name");
        return "counting";
    }

    /**
     * Records and returns the configured direction.
     *
     * @return the configured direction
     */
    @NotNull
    @Override
    public Direction direction() {
        this.directionCalls++;
        this.events.add("direction");
        return this.direction;
    }

    /**
     * Records and returns the empty bottom state.
     *
     * @return the empty state
     */
    @NotNull
    @Override
    public DenseBits bottom() {
        this.bottomCalls++;
        this.events.add("bottom");
        return DenseBits.empty();
    }

    /**
     * Records and returns a one-bit boundary state.
     *
     * @return a set containing bit zero
     */
    @NotNull
    @Override
    public DenseBits boundary() {
        this.boundaryCalls++;
        this.events.add("boundary");
        return DenseBits.of(0);
    }

    /**
     * Records one deterministic join.
     *
     * @param a the first state
     * @param b the second state
     * @return their union
     */
    @NotNull
    @Override
    public DenseBits join(@NotNull final DenseBits a, @NotNull final DenseBits b) {
        this.events.add("join");
        return a.union(b);
    }

    /**
     * Records one identity transfer.
     *
     * @param cfg the analysed CFG
     * @param instruction the visited instruction
     * @param state the unchanged state
     * @return {@code state}
     */
    @NotNull
    @Override
    public DenseBits transfer(@NotNull final Cfg<DfInst> cfg,
            @NotNull final InstId instruction,
            @NotNull final DenseBits state) {
        this.events.add("transfer " + instruction);
        return state;
    }

    /**
     * Records one identity block-start hook.
     *
     * @param cfg the analysed CFG
     * @param block the visited block
     * @param state the unchanged state
     * @return {@code state}
     */
    @NotNull
    @Override
    public DenseBits atBlockStart(@NotNull final Cfg<DfInst> cfg,
            @NotNull final BlockId block,
            @NotNull final DenseBits state) {
        this.events.add("start " + block);
        return state;
    }

    /**
     * Records one identity edge hook.
     *
     * @param cfg the analysed CFG
     * @param edge the visited edge occurrence
     * @param state the unchanged state
     * @return {@code state}
     */
    @NotNull
    @Override
    public DenseBits edge(@NotNull final Cfg<DfInst> cfg,
            @NotNull final Edge edge,
            @NotNull final DenseBits state) {
        this.events.add("edge " + edge.from() + ":" + edge.successorIndex() + "->" + edge.to());
        return state;
    }

    /**
     * Returns an immutable snapshot of the call sequence.
     *
     * @return the recorded events in call order
     */
    @NotNull
    @Unmodifiable
    List<String> events() {
        return List.copyOf(this.events);
    }

    /**
     * Returns the name-hook call count.
     *
     * @return the call count
     */
    int nameCalls() {
        return this.nameCalls;
    }

    /**
     * Returns the direction-hook call count.
     *
     * @return the call count
     */
    int directionCalls() {
        return this.directionCalls;
    }

    /**
     * Returns the bottom-hook call count.
     *
     * @return the call count
     */
    int bottomCalls() {
        return this.bottomCalls;
    }

    /**
     * Returns the boundary-hook call count.
     *
     * @return the call count
     */
    int boundaryCalls() {
        return this.boundaryCalls;
    }
}
