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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Defines the lattice and transfer hooks evaluated by {@link DataflowSolver}.
 *
 * <h2>Type parameters</h2>
 * The instruction parameter {@code I} is invariant because {@link #transfer(Cfg, InstId, Object)} receives a
 * {@code Cfg<I>}, which is itself invariant. The lattice parameter {@code L} may be any immutable value type whose
 * equality can express convergence.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=dataflowLiveness :
 * final DataflowAnalysis<DemoInst, DenseBits> liveness = new DataflowAnalysis<>() {
 *     @NotNull
 *     @Override
 *     public String name() {
 *         return "liveness";
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Direction direction() {
 *         return Direction.BACKWARD;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public DenseBits bottom() {
 *         return DenseBits.empty();
 *     }
 *
 *     @NotNull
 *     @Override
 *     public DenseBits boundary() {
 *         return DenseBits.empty();
 *     }
 *
 *     @NotNull
 *     @Override
 *     public DenseBits join(@NotNull final DenseBits left, @NotNull final DenseBits right) {
 *         return left.union(right);
 *     }
 *
 *     @NotNull
 *     @Override
 *     public DenseBits transfer(@NotNull final Cfg<DemoInst> cfg,
 *             @NotNull final InstId instruction,
 *             @NotNull final DenseBits state) {
 *         DenseBits live = state;
 *         for (final ValueId result : cfg.results(instruction)) {
 *             live = live.without(result.index());
 *         }
 *         for (final ValueId operand : cfg.instructionSet().operands(cfg.instruction(instruction))) {
 *             live = live.with(operand.index());
 *         }
 *         return live;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public DenseBits atBlockStart(@NotNull final Cfg<DemoInst> cfg,
 *             @NotNull final BlockId block,
 *             @NotNull final DenseBits state) {
 *         DenseBits live = state;
 *         for (final ValueId parameter : cfg.parameters(block)) {
 *             live = live.without(parameter.index());
 *         }
 *         return live;
 *     }
 * };
 * final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
 * final ValueId parameter = cfg.addParameter(cfg.entry());
 * final InstId returned = cfg.append(cfg.entry(), new DemoInst.Return(parameter));
 * final DataflowOptions options = DataflowOptions.defaults().withInstructionStates(true);
 * return DataflowSolver.solve(cfg, liveness, options).beforeInstruction(returned).cardinality();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Monotone-framework contract</h2>
 * {@link #join(Object, Object)} is commutative, associative and idempotent, and {@link #bottom()} is its identity.
 * Transfer, edge and block-start hooks are monotone. {@link #same(Object, Object)} is an equivalence relation implied
 * by equality of lattice elements. Reporting unequal values as the same can stop with a wrong result; reporting equal
 * values as different can consume the visit limit.
 *
 * <p>All methods are pure and must not mutate the CFG. The solver calls them on one thread and reports mutation as a
 * {@link java.util.ConcurrentModificationException}. {@link #name()}, {@link #direction()}, {@link #bottom()} and
 * {@link #boundary()} are each called exactly once per solve before the first block visit; their results are cached.
 * A null return from any method causes a {@link NullPointerException} that identifies the method and, for a
 * program-point hook, the affected point.
 *
 * <p>{@link #atBlockStart(Cfg, BlockId, Object)} transforms a forward block-start state before its first instruction.
 * In backward flow, it runs after the reverse instruction sweep and only shapes the externally visible block-start
 * state; neither an instruction nor a predecessor edge sees its result. A backward analysis that must transform a fact
 * propagated to predecessors does so in {@link #edge(Cfg, Edge, Object)}. That hook receives the target state
 * immediately before the target block-start hook so it can replace live parameters with source arguments. The edge
 * hook receives each occurrence separately, including parallel branch arms with different successor indices.
 *
 * <p>An infinite-height lattice supplies {@link #widen(Object, Object)} to force convergence. Widening is applied at
 * retreating-edge headers after the configured number of visits; without it the solver returns a non-converged result
 * at the visit cap.
 *
 * <h2>Thread safety</h2>
 * One solve confines the analysis and CFG to its calling thread. Separate solves may share an implementation only when
 * that implementation and all returned lattice values are thread-safe.
 *
 * @param <I> the language-defined CFG instruction type
 * @param <L> the non-null lattice state type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DataflowSolver
 * @see DataflowOptions
 */
@ApiStatus.OverrideOnly
public interface DataflowAnalysis<I, L> {

    /**
     * Returns the stable display name captured in the result.
     *
     * @return the non-null analysis name
     */
    @NotNull
    String name();

    /**
     * Selects edge traversal and worklist order.
     *
     * @return the direction in which facts flow
     */
    @NotNull
    Direction direction();

    /**
     * Returns the identity element of {@link #join(Object, Object)}.
     *
     * @return the non-null least lattice state
     */
    @NotNull
    L bottom();

    /**
     * Returns the fact entering a forward graph or leaving a backward graph.
     *
     * @return the non-null boundary state
     */
    @NotNull
    L boundary();

    /**
     * Combines two contributions to one program point.
     *
     * @param a the first non-null contribution
     * @param b the second non-null contribution
     * @return the non-null least upper bound
     */
    @NotNull
    L join(@NotNull final L a, @NotNull final L b);

    /**
     * Applies one instruction in flow direction.
     *
     * <p>Forward analyses receive the state immediately before the instruction. Backward analyses receive the state
     * immediately after it.
     *
     * @param cfg the CFG being analysed
     * @param instruction the instruction to transfer
     * @param state the non-null incoming state in flow direction
     * @return the non-null state on the other side of the instruction
     */
    @NotNull
    L transfer(@NotNull final Cfg<I> cfg,
            @NotNull final InstId instruction,
            @NotNull final L state);

    /**
     * Crosses a block-start point in flow direction.
     *
     * <p>For forward flow, this runs before program-order transfers and its result is the state seen by the first
     * instruction. For backward flow, it runs after reverse transfers and its result is reported by {@link
     * DataflowResult#atBlockStart(BlockId)}; neither reverse transfer nor a predecessor edge sees that result. Apply a
     * transformation that must affect predecessor contributions in {@link #edge(Cfg, Edge, Object)} instead.
     *
     * <p>The default is the identity function.
     *
     * @param cfg the CFG being analysed
     * @param block the block whose start is crossed
     * @param state the non-null state at that boundary
     * @return {@code state} by default
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    default L atBlockStart(@NotNull final Cfg<I> cfg,
            @NotNull final BlockId block,
            @NotNull final L state) {
        Objects.requireNonNull(cfg, "cfg");
        Objects.requireNonNull(block, "block");
        return Objects.requireNonNull(state, "state");
    }

    /**
     * Maps a state across one control-flow edge occurrence.
     *
     * <p>For forward flow, {@code state} is the source block's end state. For backward flow, it is the target block's
     * state after reverse transfers and before its block-start hook. The default is the identity function.
     *
     * @param cfg the CFG being analysed
     * @param edge the exact edge occurrence being crossed
     * @param state the non-null state crossing this edge in flow direction
     * @return {@code state} by default
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    default L edge(@NotNull final Cfg<I> cfg,
            @NotNull final Edge edge,
            @NotNull final L state) {
        Objects.requireNonNull(cfg, "cfg");
        Objects.requireNonNull(edge, "edge");
        return Objects.requireNonNull(state, "state");
    }

    /**
     * Tests whether two lattice states represent the same fact.
     *
     * <p>The default delegates to {@link Object#equals(Object)}.
     *
     * @param a the first non-null state
     * @param b the second non-null state
     * @return whether the solver may treat the states as equal
     * @throws NullPointerException if an argument is {@code null}
     */
    default boolean same(@NotNull final L a, @NotNull final L b) {
        return Objects.requireNonNull(a, "a").equals(Objects.requireNonNull(b, "b"));
    }

    /**
     * Accelerates an ascending chain at a retreating-edge header.
     *
     * <p>The default keeps the newly computed state unchanged.
     *
     * @param previous the non-null state stored by the preceding visit
     * @param next the non-null state computed by the current visit
     * @return {@code next} by default
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    default L widen(@NotNull final L previous, @NotNull final L next) {
        Objects.requireNonNull(previous, "previous");
        return Objects.requireNonNull(next, "next");
    }
}
