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

import de.splatgames.aether.nodes.ir.cfg.Cfg;
import org.jetbrains.annotations.NotNull;

import java.util.ConcurrentModificationException;
import java.util.Objects;

/**
 * Solves monotone forward and backward dataflow analyses over a control-flow graph.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=dataflowConstants :
 * final DataflowAnalysis<DemoInst, Integer> constants = new DataflowAnalysis<>() {
 *     @NotNull
 *     @Override
 *     public String name() {
 *         return "constants";
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Direction direction() {
 *         return Direction.FORWARD;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Integer bottom() {
 *         return Integer.MIN_VALUE;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Integer boundary() {
 *         return Integer.MIN_VALUE;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Integer join(@NotNull final Integer left, @NotNull final Integer right) {
 *         return left.equals(right) ? left : Integer.MIN_VALUE;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Integer transfer(@NotNull final Cfg<DemoInst> cfg,
 *             @NotNull final InstId instruction,
 *             @NotNull final Integer state) {
 *         return cfg.instruction(instruction) instanceof DemoInst.Literal literal
 *                 ? Math.toIntExact(literal.value())
 *                 : state;
 *     }
 * };
 * final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
 * final ValueId value = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(42)));
 * cfg.append(cfg.entry(), new DemoInst.Return(value));
 * return DataflowSolver.solve(cfg, constants).atBlockEnd(cfg.entry());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * The solver processes only blocks reachable from the entry. Removed reachable blocks are treated as empty blocks, and
 * open blocks are treated as successor-free blocks; structural CFG problems remain the responsibility of {@link
 * de.splatgames.aether.nodes.ir.cfg.CfgVerifier}. Parallel edges remain distinct. Work is iterative, deterministic and
 * bounded by {@link DataflowOptions#maxBlockVisitsFor(int)}.
 *
 * <p>The CFG is mutable but must remain unchanged for the whole call, including while analysis hooks execute. A changed
 * version causes {@link ConcurrentModificationException}. Hook exceptions propagate unchanged. A null hook result
 * causes a contextual {@link NullPointerException}. Cancellation is polled by graph ordering and at least every 1,024
 * block visits.
 *
 * <h2>Thread safety</h2>
 * Static entry points hold no shared state. Each call is confined to its calling thread; concurrent calls are safe only
 * when they use distinct CFGs or otherwise guarantee that the shared CFG remains unchanged and every analysis object is
 * safe for concurrent use.
 *
 * <h2>Performance</h2>
 * Setup takes {@code O(V + E + N)} time and memory for blocks, edge occurrences and reachable instructions. A block
 * visit performs its edge hooks and transfers plus logarithmic worklist operations. Instruction states add one lattice
 * reference per captured instruction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DataflowAnalysis
 * @see DataflowResult
 */
public final class DataflowSolver {

    /**
     * Prevents construction of the static facade.
     *
     * @throws AssertionError always
     */
    private DataflowSolver() {
        throw new AssertionError("no instances");
    }

    /**
     * Solves an analysis with {@link DataflowOptions#defaults()}.
     *
     * @param <I> the language-defined CFG instruction type
     * @param <L> the lattice state type
     * @param cfg the CFG that remains unchanged for the call
     * @param analysis the monotone analysis hooks
     * @return the converged or visit-limited immutable result
     * @throws NullPointerException if an argument or analysis hook result is {@code null}
     * @throws ConcurrentModificationException if the CFG changes during the call
     * @throws IllegalArgumentException if the CFG graph view violates graph invariants
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public static <I, L> DataflowResult<L> solve(@NotNull final Cfg<I> cfg,
            @NotNull final DataflowAnalysis<I, L> analysis) {
        return solve(cfg, analysis, DataflowOptions.defaults());
    }

    /**
     * Solves an analysis with explicit bounds, cancellation and state-retention options.
     *
     * @param <I> the language-defined CFG instruction type
     * @param <L> the lattice state type
     * @param cfg the CFG that remains unchanged for the call
     * @param analysis the monotone analysis hooks
     * @param options the immutable solve options
     * @return the converged or visit-limited immutable result
     * @throws NullPointerException if an argument or analysis hook result is {@code null}
     * @throws ConcurrentModificationException if the CFG changes during the call
     * @throws IllegalArgumentException if the CFG graph view violates graph invariants
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public static <I, L> DataflowResult<L> solve(@NotNull final Cfg<I> cfg,
            @NotNull final DataflowAnalysis<I, L> analysis,
            @NotNull final DataflowOptions options) {
        Objects.requireNonNull(cfg, "cfg");
        Objects.requireNonNull(analysis, "analysis");
        Objects.requireNonNull(options, "options");
        return new DataflowRun<>(cfg, analysis, options).solve();
    }
}
